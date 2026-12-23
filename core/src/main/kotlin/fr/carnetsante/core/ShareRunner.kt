package fr.carnetsante.core

import kotlinx.serialization.SerializationException
import java.io.IOException
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Runs the syncs of the shared profiles of a vault: creates and joins shares, pushes and pulls through the [ShareTransport] that
 * [transportFor] gives for a target and a space, and stores the outcome through [vault] with compare-and-set commits. Every public
 * method is blocking and runs under one lock, so two syncs never overlap; local writes may happen at any time in between and are
 * never lost (a failed compare-and-set is retried). The runner never calls [vault] from inside an [ShareVault.updateShare] lambda.
 * [changed] is told the profile id each time a join or a pull stores a vault that differs from the one before (not a sync that
 * brings nothing): received changes count as changes to back up, as local ones do.
 * A user action that needs the lock ([rename], [leave]) does not wait for a slow sync: the sync stops before
 * its next request to the store ([ShareInterrupted]) and keeps its last status; it runs again at the next turn of the schedule.
 */
class ShareRunner(
    private val vault: ShareVault,
    private val transportFor: (ShareTarget, String) -> ShareTransport,
    private val now: () -> Long = System::currentTimeMillis,
    private val changed: (String) -> Unit = {},
    /** What a sync of a profile brought from the other phones, called once its merge is committed (rule 50), when not empty. */
    private val received: (String, ShareNews) -> Unit = { _, _ -> },
) {
    companion object {
        private const val ATTEMPTS = 3
        private const val NAMES = ShareEngine.NAMES
        private const val CHANGED = "Le carnet a changé pendant la synchronisation, nouvel essai plus tard."
        private const val FAILED = "La synchronisation a échoué."
        private const val NOT_SHARED = "Ce profil n'est pas partagé."
        private const val ALREADY_SHARED = "Ce profil est déjà partagé."
        /** The profile turned up on this phone while it was being joined (another join, a restore): nothing stored, tried again. */
        private const val ALREADY_HERE = "Ce profil vient d'arriver sur ce téléphone : réessayez."
        /** An invitation of another space for a profile whose share a restore paused (rule 60). */
        private const val PAUSED_OTHER = "Le partage de ce profil est en pause depuis la restauration : reprenez-le, ou quittez-le d'abord."
        private const val PAUSED = "Le partage de ce profil est en pause depuis la restauration : reprenez-le d'abord."
        // A row the space holds in a journal not read here would be taken for one it never saw, and sent with a newer stamp.
        const val ATTACH_INCOMPLETE = "Une partie du partage est illisible sur le stockage pour l'instant : rien n'a été rattaché. Réessayez dans un moment."
        const val PAUSED_CLOSED = "un autre téléphone a fermé ce partage. Scannez sa nouvelle invitation pour le reprendre."
        const val OWN_BEHIND = "Les derniers envois de ce téléphone ne sont pas encore sur le stockage : le partage reste en pause. Réessayez dans un moment."
        private const val NOT_PAUSED = "Le partage de ce profil n'est pas en pause."
        private const val NO_PROFILE = "Profil introuvable."
        private const val NO_ACCESS = "Cette invitation ne contient que la clé : choisissez WebDAV ou un dossier du téléphone pour rejoindre."
        private const val NOT_OWN = "Saisissez l'adresse et les identifiants de votre propre stockage."
        private const val UNKNOWN_HOST = "Serveur introuvable. Vérifiez l'adresse et la connexion."
        private const val UNREACHABLE = "Connexion impossible au stockage."
        private const val TIMEOUT = "Le stockage ne répond pas."
        private const val TLS = "Connexion sécurisée impossible avec le stockage."
        private const val NOT_CREATOR = "Ce stockage ne permet pas de créer un partage."
        private const val NOTHING_THERE = "Aucun partage de ce profil dans ce stockage : vérifiez l'adresse ou le dossier ; avec une application de " +
            "synchronisation, attendez qu'elle ait copié les fichiers, puis réessayez."
        private const val OTHER_STORAGE = "Choisissez un stockage du même type que celui du partage."
        private const val FOLDER_GONE = "Le dossier du partage est introuvable sur le stockage : il a peut-être été supprimé ou déplacé. " +
            "Rien n'a été envoyé et votre carnet est intact. Vérifiez le stockage, ou quittez puis partagez à nouveau ce profil."
        /** An invitation of a space closed by a removal (rule 55): an old QR code, an old recovery key. */
        private const val REKEYED = "Ce partage a changé de clé : demandez le nouveau QR code."
        private const val NOT_REMOVER = "Seul le téléphone qui a créé le partage peut retirer un téléphone : lui seul a l'accès au compte Nextcloud."
        private const val ENDED = "Ce téléphone ne fait plus partie de ce partage."
        private const val NO_DEVICE = "Ce téléphone ne fait pas partie de ce partage."
        private const val CLOSED_MEANWHILE = "Un autre téléphone vient de changer la clé de ce partage : rien n'a été retiré. Synchronisez ce profil pour voir où il en est."
        private const val NOT_ALL_READ = "Des modifications d'un autre téléphone n'ont pas pu être lues : rien n'a été retiré, pour ne pas les perdre. Réessayez après la prochaine synchronisation."
        private const val STILL_CLOSING = "Le retrait précédent n'est pas encore terminé : synchronisez d'abord ce profil, puis réessayez."
        private const val SAME_SPACE = "Cette invitation est celle du partage fermé : demandez le nouveau QR code."
        private val DEVICE_ID = Regex("[0-9a-f]{16}")

        /** Function words and accents that mark a message written by this app (French); library messages are English. */
        private val FRENCH = Regex("[àâçéèêëîïôùûüœ]|\\b(le|la|les|du|des|ce|cette|votre|pas|est|une|invalide|introuvable|illisible|absente|stockage|partage|carnet|profil|appareil|conflit|horloge|nextcloud|saisissez|vérifiez)\\b", RegexOption.IGNORE_CASE)

        /**
         * The French message to show for [e] (also for the app's own calls around the runner: Nextcloud login, folder pick). Network errors are mapped by type, whatever the transport. The messages of the errors raised
         * by this app (engine, vault, transports) are French and pass through; any other message (a library's, in English) is replaced by
         * a generic one. "Ours" is told by the text: a French accent or function word (see [FRENCH]), which no library message has.
         */
        fun messageOf(e: Exception): String = when (e) {
            is SerializationException, is NumberFormatException -> FAILED
            is java.net.UnknownHostException -> UNKNOWN_HOST
            is java.net.ConnectException, is java.net.NoRouteToHostException -> UNREACHABLE
            is java.io.InterruptedIOException -> TIMEOUT   // includes SocketTimeoutException
            is javax.net.ssl.SSLException -> TLS
            is IOException, is IllegalArgumentException, is IllegalStateException -> e.message?.takeIf { FRENCH.containsMatchIn(it) } ?: FAILED
            else -> FAILED
        }

        /** True when [e] says the store cannot be reached at all (no server found, no connection, no answer): « Hors ligne ». */
        fun offline(e: Exception): Boolean = e is java.net.UnknownHostException || e is java.net.ConnectException ||
            e is java.net.NoRouteToHostException || e is java.io.InterruptedIOException
    }

    private val lock = ReentrantLock()

    /** The user actions waiting for the lock: while there is one, a sync stops before its next request to the store. */
    private val waiting = AtomicInteger()

    /** Runs [block] under the lock, stopping the sync in progress (if any) before its next request instead of waiting for its end. */
    private fun <T> userAction(block: () -> T): T {
        waiting.incrementAndGet()
        try { return lock.withLock(block) } finally { waiting.decrementAndGet() }
    }

    /** Set by [stop]: every sync, the one in progress included, stops before its next request to the store. */
    private val stopped = AtomicBoolean(false)

    /**
     * Stops this runner for good (B26: the vault is about to close and the last sends took too long): the sync in progress stops
     * before its next request ([ShareInterrupted], its status kept) and every later sync stops before its first one. Does not wait.
     */
    fun stop() { stopped.set(true) }

    /**
     * The shared profiles with ops not sent yet (a write made since the last push), the ended and paused ones aside (rules 55, 60: nothing is sent
     * there any more); a share that cannot be read is left out. B26: what must leave before the vault closes.
     */
    fun unsent(): List<String> = vault.shared().filter { id ->
        runCatching { vault.view(id)?.share?.let { it.meta.pending.isNotEmpty() && it.status.ended == null && it.status.restored == null } }.getOrNull() == true
    }

    /** [transport] that throws [ShareInterrupted] before each request while a user action waits ([userAction]) or once [stop]ped. */
    private fun interruptible(transport: ShareTransport): ShareTransport = object : ShareTransport {
        private fun check() { if (waiting.get() > 0 || stopped.get()) throw ShareInterrupted() }
        override fun put(path: String, bytes: ByteArray, overwrite: Boolean) { check(); transport.put(path, bytes, overwrite) }
        override fun get(path: String): ByteArray? { check(); return transport.get(path) }
        override fun list(prefix: String): List<String> { check(); return transport.list(prefix) }
        override fun serverClock(): ServerClock? = transport.serverClock()
        override fun delete(path: String) { check(); transport.delete(path) }
    }

    /** Syncs every shared profile in turn; each one's failure (an unreadable share, a network error) is only its own status. */
    fun syncAll(): Map<String, ShareStatus> = lock.withLock { vault.shared().associateWith { sync(it) } }

    /**
     * One sync of [profileId]: sends its pending ops, reads the other phones' names (every time: a rename must reach the phones that
     * already know the device) and publishes this one's once, pulls and
     * commits the merge (retried up to 3 times when a local write changed the vault meanwhile), sends again the ops the merge added,
     * rewrites the checkpoint when due. Never throws: a failure stores its French message in `status.error`; a success clears it and
     * sets `lastSync`. A failure before the commit (the first push excepted: pushed packets stay counted) leaves the vault and the
     * meta as they were; a failure after the commit (the second push or the checkpoint) leaves the vault updated with the merge, and
     * only the error is stored, `lastSync` unchanged. Returns the stored status.
     */
    fun sync(profileId: String): ShareStatus = lock.withLock {
        try {
            run(profileId)
        } catch (e: ShareInterrupted) {
            // Stopped for a user action: not a failure, the status stays as the last sync left it.
            runCatching { vault.view(profileId)?.share?.status }.getOrNull() ?: ShareStatus()
        } catch (e: Exception) {
            val message = messageOf(e)
            val offline = offline(e)
            var stored: ShareStatus? = null
            try {
                vault.updateShare(profileId) { share -> share.copy(status = share.status.copy(error = message, offline = offline)).also { stored = it.status } }
            } catch (ignored: Exception) {}
            stored ?: ShareStatus(error = message, offline = offline)
        }
    }

    /**
     * Shares [profileId] from this phone into [space] of [target] ([ShareAccess.OWNER] in turnkey mode, whose space folder and public
     * link already exist; [ShareAccess.OWN] in advanced mode): a random key, this phone's device id, the space started on the store
     * (checkpoint and pieces), this phone's [deviceName] published, then the share stored. Throws on a refused target, an unknown or
     * already shared profile, or a store error (nothing stored then).
     */
    fun create(profileId: String, target: ShareTarget, deviceName: String, space: String = newId()): ShareState = lock.withLock {
        require(target.access == ShareAccess.OWN || target.access == ShareAccess.OWNER) { NOT_CREATOR }
        val key = Crypto.randomKey()
        val device = newDevice()
        ShareLocal.sealName(key, space, device, deviceName)   // checks the length
        val transport = transportFor(target, space)
        val engine = ShareEngine(transport, key)
        // One answer of the store first: the first stamps of the space are already on its time (a phone set ahead would otherwise
        // make its first stamps win over the others' edits until the time catches up).
        transport.list("")
        val learnt = ShareLocal.learnClock(ShareStatus(), transport.serverClock(), now())
        val offset = ShareLocal.clockOffset(learnt, now())
        repeat(ATTEMPTS) {
            val state = vault.snapshot()
            require(state.profiles.any { it.id == profileId }) { NO_PROFILE }
            require(vault.view(profileId) == null) { ALREADY_SHARED }
            val clock = ShareLocal.clock(device, null, offset, now)
            val meta = engine.start(state, profileId, device, clock, space, deviceName) { vault.readDocument(it) }
            val share = ShareState(meta, encodeKey(key), target, learnt.copy(lastCheckpoint = now(), namePublished = true, packedPieces = engine.checked.toSet()))
            if (vault.commit(state, null, state, emptyMap(), share)) return share
        }
        throw IllegalStateException(CHANGED)
    }

    /**
     * Joins the share of [invite] as a new device named [deviceName], reaching the store through [own] (WebDAV or a phone folder,
     * an [ShareAccess.OWN] target, whatever the invitation's transport) or else the invitation's public link. Brings the profile and
     * its PDFs, publishes the name, then stores the share. Throws [IllegalArgumentException] when the profile is already on this phone,
     * no access is given or the store has no checkpoint of the space yet (a wrong folder, or a sync app that has not copied the files),
     * and the store's error otherwise (nothing stored then).
     */
    fun join(invite: ShareInvite, deviceName: String, own: ShareTarget? = null): ShareState = lock.withLock {
        val target = if (own != null) {
            require(own.access == ShareAccess.OWN) { NOT_OWN }
            own
        } else invite.link?.let { ShareNextcloud.linkTarget(invite.transport, it) } ?: null
        // A profile whose share was closed by a removal (rule 55) joins the new space with what it holds.
        // Also one a restore paused meanwhile, its profile not in the file included (rule 60).
        vault.view(invite.profileId)?.share?.status?.takeIf { it.ended != null }?.let { status ->
            if (status.restored?.absent == true || vault.snapshot().profiles.any { it.id == invite.profileId }) return rejoin(invite, target)
        }
        // Rule 60: a share a restore paused, scanned again, is resumed (same space) rather than joined twice.
        vault.view(invite.profileId)?.share?.let { paused ->
            require(paused.status.restored != null && paused.meta.space == invite.space) { if (paused.status.restored != null) PAUSED_OTHER else ALREADY_SHARED }
            return resumeLocked(invite.profileId)
        }
        if (target == null) throw IllegalArgumentException(NO_ACCESS)
        // A profile already here without share (after « Quitter », or restored from a file on a phone without the keys) is attached
        // to the share: what the space knows takes its version there, what it never saw comes along (rule 60, board RetrouverCarnetDejaIci).
        val present = vault.snapshot().profiles.any { it.id == invite.profileId }
        val key = Base64.getUrlDecoder().decode(invite.key)
        val device = newDevice()
        ShareLocal.sealName(key, invite.space, device, deviceName)   // checks the length
        val transport = transportFor(target, invite.space)
        // `create` always writes an archive (format 1: a checkpoint): without one this is not the share's store, or not yet.
        requireState(transport)
        val engine = ShareEngine(transport, key)
        val learnt = ShareLocal.learnClock(ShareStatus(), transport.serverClock(), now())
        val offset = ShareLocal.clockOffset(learnt, now())
        repeat(ATTEMPTS) {
            val state = vault.snapshot()
            require(state.profiles.any { it.id == invite.profileId } == present) { ALREADY_HERE }
            require(vault.view(invite.profileId) == null) { ALREADY_SHARED }
            val clock = ShareLocal.clock(device, null, offset, now)
            // Each PDF is set aside as soon as it is read: never all in memory, and not downloaded again when a local write forces a retry.
            val pulled = engine.join(state, invite.space, invite.profileId, device, clock, vault::stagePiece, vault::hasPiece)
                .also { if (present && it.unreadable.isNotEmpty()) throw IOException(ATTACH_INCOMPLETE) }
                .let { if (present) it.copy(result = ShareLocal.withLocalRows(state, it.result, clock)) else it }
            val meta = pulled.result.meta.let { it.copy(devices = it.devices + legacyNames(transport, key, it) + engine.names + (device to deviceName)) }
            // The journal is written once the join is stored (never one for a phone that did not join); failing, the first sync writes it.
            val status = learnt.copy(lastCheckpoint = now(), unreadable = pulled.unreadable.size, namePublished = false,
                clockAhead = clockAhead(meta, offset), packedPieces = engine.checked.toSet())
            val share = ShareState(meta, encodeKey(key), target, status)
            if (vault.commit(state, null, pulled.result.state, pulled.pieces, share)) {
                changed(invite.profileId)
                val published = runCatching { engine.publish(meta) }.isSuccess
                if (!published) return share
                vault.updateShare(invite.profileId) { it.copy(status = it.status.copy(namePublished = true)) }
                return vault.view(invite.profileId)?.share ?: share.copy(status = status.copy(namePublished = true))
            }
        }
        throw IllegalStateException(CHANGED)
    }

    /** Renames this phone in the share of [profileId]; the next sync publishes the new name. At most 60 characters. */
    fun rename(profileId: String, deviceName: String) = userAction {
        val share = vault.view(profileId)?.share ?: throw IllegalArgumentException(NOT_SHARED)
        ShareLocal.sealName(share.keyBytes(), share.meta.space, share.meta.device, deviceName)   // checks the length
        vault.updateShare(profileId) {
            it.copy(meta = it.meta.copy(devices = it.meta.devices + (it.meta.device to deviceName)), status = it.status.copy(namePublished = false))
        }
    }

    /**
     * Points the share of [profileId] at a new [target] of the same transport ([ShareAccess.OWN]): the folder picked again after a
     * revoked permission, or new WebDAV access. The meta and the key stay; the last error is cleared. Throws
     * [IllegalArgumentException] when [target] holds no checkpoint of the space (the parent folder, an empty or a wrong folder: the
     * phone would otherwise sync with nobody and show no error), and the store's error when it cannot be read (nothing stored then).
     */
    fun retarget(profileId: String, target: ShareTarget) = lock.withLock {
        val share = view(profileId).share
        val current = share.target
        require(target.access == ShareAccess.OWN && target.transport == current.transport) { OTHER_STORAGE }
        require(hasState(transportFor(target, share.meta.space))) { NOTHING_THERE }
        // The pieces packed on the old store say nothing of the new one: the next checkpoint packs them again where missing.
        vault.updateShare(profileId) { it.copy(target = target, status = it.status.copy(error = "", checkedPieces = emptySet(), packedPieces = emptySet())) }
    }

    /** Leaves the share of [profileId]: only the local share is forgotten, the profile stays and nothing goes to the store. */
    fun leave(profileId: String) = userAction {
        // A removal not yet closed (rule 55) is closed first, best effort: else the others would go on syncing in the old space.
        runCatching { vault.view(profileId)?.share?.status?.closing }.getOrNull()?.let { runCatching { close(profileId, it) } }
        vault.removeShare(profileId)
    }

    /**
     * Removes the phone [device] from the share of [profileId] (rule 55): a full sync first (its failure is thrown, nothing done), then
     * the share moves to [space] of [target] (the same store for one's own WebDAV access or a phone folder; a new folder and public
     * link on Nextcloud, made by the caller) under a new key: its archive is written from this phone's copy with the share's stamps,
     * every PDF packed, [device] dropped from the phones. Stored, then the old space is closed: its notice written, the rest erased.
     * Returns true when the old space is closed; false when that failed (the next sync closes it before anything else). Refused for
     * a phone that joined a turnkey share (it has only the link) and for this phone itself.
     */
    fun remove(profileId: String, device: String, target: ShareTarget, space: String): Boolean = userAction {
        val before = view(profileId).share
        require(before.target.access == ShareAccess.OWN || before.target.access == ShareAccess.OWNER) { NOT_REMOVER }
        require(target.transport == before.target.transport && target.access == before.target.access) { OTHER_STORAGE }
        require(device != before.meta.device && device in before.meta.devices) { NO_DEVICE }
        require(before.status.closing == null) { STILL_CLOSING }
        require(before.status.restored == null) { PAUSED }
        require(space != before.meta.space) { CHANGED }
        // Every send of the others must be merged here first: the old space, erased next, would take what was not read with it.
        if (run(profileId, stoppable = false).unreadable > 0) throw IllegalStateException(NOT_ALL_READ)
        val key = Crypto.randomKey()
        val fresh = transportFor(target, space)
        val engine = ShareEngine(fresh, key, now = now)
        try { repeat(ATTEMPTS) {
            val view = view(profileId)
            val old = view.share
            if (old.status.ended != null) throw IllegalStateException(ENDED)
            if (old.meta.space != before.meta.space) throw IllegalStateException(CHANGED)
            // The archive carries the whole profile with its stamps: a phone that joins it again merges what it holds by them.
            val meta = old.meta.copy(space = space, pending = emptyList(), nextPacket = 1, applied = emptyMap(), devices = old.meta.devices - device)
            engine.checkpoint(view.state, meta) { vault.readDocument(it) }
            val time = now()
            val notice = ShareNotice(space = old.meta.space, device = old.meta.device, name = old.meta.devices[old.meta.device].orEmpty(), at = time, removed = setOf(device))
            val closing = ShareClosing(old.meta.space, old.key, old.target, notice)
            val share = ShareState(meta, encodeKey(key), target,
                ShareStatus(lastSync = time, lastCheckpoint = time, namePublished = true, packedPieces = engine.checked.toSet(), closing = closing,
                    serverTime = old.status.serverTime, serverBoot = old.status.serverBoot, serverElapsed = old.status.serverElapsed))
            // Closed meanwhile by another phone (it removed this one, or another one): this removal does not go on.
            if (oldTransport(old).get(ShareEngine.NOTICE) != null) throw IllegalStateException(CLOSED_MEANWHILE)
            // Once stored, nothing throws: the old space is closed now or at the next sync.
            if (vault.commit(view.state, old.meta, view.state, emptyMap(), share)) return@userAction close(profileId, closing)
        } } catch (e: Exception) {
            // Nothing stored: the new space, sealed with a key now lost, is removed again (best effort).
            runCatching { fresh.list("").forEach { path -> runCatching { fresh.delete(path) } } }
            throw e
        }
        runCatching { fresh.list("").forEach { path -> runCatching { fresh.delete(path) } } }
        throw IllegalStateException(CHANGED)
    }

    private fun oldTransport(share: ShareState): ShareTransport = transportFor(share.target, share.meta.space)

    /** Closes the old space of [closing] (its notice, then the rest erased); once done, forgets it. True when done. */
    private fun close(profileId: String, closing: ShareClosing, stoppable: Boolean = false): Boolean {
        val transport = transportFor(closing.target, closing.space).let { if (stoppable) interruptible(it) else it }
        val done = runCatching { ShareEngine(transport, closing.keyBytes(), now = now).close(closing.notice) }.getOrDefault(false)
        if (done) runCatching { vault.updateShare(profileId) { if (it.status.closing == closing) it.copy(status = it.status.copy(closing = null)) else it } }
        return done
    }

    /**
     * « Reprendre le partage » (rule 60, board ReprendrePartage) of [profileId], paused by the restore of a file: the profile is loaded
     * again from its space with this phone's own sends ([ShareEngine.reload]), then what this phone noted and did not send (before the
     * restore when it could not leave, or since) is merged and sent; for each element the newer version wins, so the file's older
     * state never reaches the other phones. Same space, key, phone id and name: the others see no new phone. A space closed meanwhile
     * by a removal (rule 55) ends the pause as « Partage en attente ». Throws the store's error (the pause stays then).
     */
    fun resume(profileId: String): ShareState = userAction { resumeLocked(profileId) }

    private fun resumeLocked(profileId: String): ShareState {
        val start = view(profileId).share
        require(start.status.restored != null) { NOT_PAUSED }
        val key = start.keyBytes()
        val transport = transportFor(start.target, start.meta.space)
        val engine = ShareEngine(transport, key, now = now)
        val root = transport.list("")
        // Closed meanwhile by a removal (rule 55): « Partage en attente ». The pause stays recorded (the vault holds the file's
        // state, not what the meta stamps) until the new invitation is joined ([rejoin] then sends only what was noted).
        if (ShareEngine.NOTICE in root) engine.notice(start.meta.space)?.let { notice ->
            val ended = ShareEnded(removed = start.meta.device in notice.removed, by = notice.name, at = notice.at)
            vault.updateShare(profileId) { it.copy(status = it.status.copy(ended = ended, error = "", offline = false)) }
            return view(profileId).share
        }
        if (!ShareEngine.hasState(root)) throw IOException(FOLDER_GONE)
        val learnt = ShareLocal.learnClock(start.status, transport.serverClock(), now())
        val offset = ShareLocal.clockOffset(learnt, now())
        repeat(ATTEMPTS) {
            val view = view(profileId)
            val local = view.share.meta
            val device = local.device
            val clock = ShareLocal.clock(local, offset, now)
            val reloaded = engine.reload(view.state, local.space, profileId, device, clock, vault::stagePiece, vault::hasPiece)
            val pulled = reloaded.pulled
            // This phone's own sends must all be read: a later pull skips its journal, what was missed would never come back.
            if (pulled.unreadable.any { it == ShareEngine.JOURNAL + device || it.startsWith(ShareEngine.PACKETS + device + "/") }) throw IOException(ShareEngine.OWN_JOURNAL)
            // Absent or older on the store for now (a folder still syncing): what it held after the file would be lost. Stays paused.
            if (reloaded.sent < local.nextPacket - 1) throw IOException(OWN_BEHIND)
            val changes = local.pending
            val merged = if (changes.isEmpty()) pulled.result else ShareMerge.apply(pulled.result.state, pulled.result.meta, changes, clock)
            val joined = merged.meta
            val name = local.devices[device].orEmpty()
            val meta = joined.copy(pending = joined.pending + changes, nextPacket = maxOf(local.nextPacket, reloaded.sent + 1),
                conflicts = (local.conflicts + joined.conflicts).distinct(), quarantine = (joined.quarantine + local.quarantine).distinct(),
                creators = local.creators + joined.creators,
                devices = joined.devices + legacyNames(transport, key, joined) + engine.names.filterKeys { it != device } + (if (name.isEmpty()) emptyMap() else mapOf(device to name)))
            val status = view.share.status.copy(restored = null, error = "", offline = false, unreadable = pulled.unreadable.size,
                clockAhead = clockAhead(meta, offset), lastCheckpoint = now(), checkpointPacket = meta.nextPacket - 1, packedPieces = engine.checked.toSet(),
                serverTime = learnt.serverTime, serverBoot = learnt.serverBoot, serverElapsed = learnt.serverElapsed)
            val share = view.share.copy(meta = meta, status = status)
            if (vault.commit(view.state, local, merged.state, pulled.pieces, share)) {
                if (merged.state != view.state) changed(profileId)
                return share
            }
        }
        throw IllegalStateException(CHANGED)
    }

    /**
     * Joins again, from the new space of [invite], the profile here whose share a removal closed (rule 55): this phone keeps its
     * device id and name, the profile is loaded from the new archive, then what this phone holds and the archive lacks
     * ([ShareLocal.localChanges]: its changes not sent, or sent to the closed space and not read there) is merged and sent.
     * [target] is the invitation's link or the access given; else this phone's own access to the same store.
     */
    private fun rejoin(invite: ShareInvite, given: ShareTarget?): ShareState {
        val existing = view(invite.profileId).share
        require(existing.status.ended != null) { ALREADY_HERE }
        // Paused by a restore (rule 60): the vault holds the file's state, which the meta's stamps do not describe; only what was
        // noted and not sent leaves, never the file's older values.
        val paused = existing.status.restored != null
        require(invite.space != existing.meta.space) { SAME_SPACE }
        val target = given ?: existing.target.takeIf { it.access == ShareAccess.OWN && it.transport == invite.transport }
            ?: throw IllegalArgumentException(NO_ACCESS)
        val key = Base64.getUrlDecoder().decode(invite.key)
        val device = existing.meta.device
        val transport = transportFor(target, invite.space)
        requireState(transport)
        val engine = ShareEngine(transport, key, now = now)
        repeat(ATTEMPTS) {
            val view = view(invite.profileId)
            val local = view.share.meta
            // The store's time learnt in the closed space still holds: the same store, or this phone's clock as before.
            val offset = ShareLocal.clockOffset(view.share.status, now())
            val clock = ShareLocal.clock(local, offset, now)
            val pulled = engine.join(view.state, invite.space, invite.profileId, device, clock, vault::stagePiece, vault::hasPiece)
            val changes = if (paused) local.pending else ShareLocal.localChanges(view.state, local, pulled.result.meta)
            val merged = if (changes.isEmpty()) pulled.result else ShareMerge.apply(pulled.result.state, pulled.result.meta, changes, clock)
            val name = local.devices[device].orEmpty()
            val joined = merged.meta
            val meta = joined.copy(pending = joined.pending + changes, conflicts = (local.conflicts + joined.conflicts).distinct(),
                quarantine = (joined.quarantine + local.quarantine).distinct(),
                creators = local.creators + joined.creators,
                devices = joined.devices + legacyNames(transport, key, joined) + engine.names + (if (name.isEmpty()) emptyMap() else mapOf(device to name)))
            val status = ShareStatus(lastCheckpoint = now(), unreadable = pulled.unreadable.size, namePublished = false,
                clockAhead = clockAhead(meta, offset), packedPieces = engine.checked.toSet(),
                serverTime = view.share.status.serverTime, serverBoot = view.share.status.serverBoot, serverElapsed = view.share.status.serverElapsed)
            val share = ShareState(meta, invite.key, target, status)
            if (vault.commit(view.state, local, merged.state, pulled.pieces, share)) {
                changed(invite.profileId)
                return share
            }
        }
        throw IllegalStateException(CHANGED)
    }

    /** One sync (see [sync]); [stoppable] false for the sync a user action runs itself ([remove]), which must not stop for it. */
    private fun run(profileId: String, stoppable: Boolean = true): ShareStatus {
        val start = view(profileId)
        // A space closed by another phone (rule 55): nothing more is synced until the user chooses.
        if (start.share.status.ended != null) return start.share.status
        // Rule 60: paused by a restore, nothing is exchanged until « Reprendre ».
        if (start.share.status.restored != null) return start.share.status
        // The space this phone left when it removed a phone is closed first: until then the others keep syncing there.
        start.share.status.closing?.let { close(profileId, it, stoppable) }
        val first = view(profileId)
        val key = first.share.keyBytes()
        val transport = transportFor(first.share.target, first.share.meta.space).let { if (stoppable) interruptible(it) else it }
        val engine = ShareEngine(transport, key, first.share.status.packedPieces, now)
        val own = first.share.meta
        var published = first.share.status.namePublished
        // This phone's journal (or, before format 2, its name in `appareils/`), once published, stays in the space: gone, the folder
        // was deleted or moved. Said before anything is sent, which would quietly start the space again with this phone's data only.
        val root = transport.list("")
        if (ShareEngine.NOTICE in root) engine.notice(own.space)?.let { notice ->
            val ended = ShareEnded(removed = own.device in notice.removed, by = notice.name, at = notice.at)
            var result = first.share.status
            vault.updateShare(profileId) { it.copy(status = it.status.copy(ended = ended, error = "", offline = false)).also { s -> result = s.status } }
            return result
        }
        val journal = engine.journalWritten(root, own.device)
        val legacy = if (ShareEngine.NAMES in root) transport.list(ShareEngine.NAMES) else emptyList()
        if (published && !journal && ShareEngine.NAMES + own.device !in legacy) throw IOException(FOLDER_GONE)
        // The store's time, read from its first answer: what this sync stamps, and every local edit until the next sync, uses it.
        val learnt = ShareLocal.learnClock(first.share.status, transport.serverClock(), now())
        val offset = ShareLocal.clockOffset(learnt, now())
        push(profileId, engine, first)

        // The name goes in the journal: written by the push when something was sent, else here (a rename, the first sync in format 2).
        if (!published || (!journal && first.share.meta.pending.isEmpty())) {
            engine.publish(view(profileId).share.meta)
            published = true
        }
        val oldNames = readNames(transport, key, own, legacy)

        repeat(ATTEMPTS) {
            val view = view(profileId)
            val share = view.share
            val clock = ShareLocal.clock(share.meta, offset, now)
            val pulled = engine.pull(view.state, share.meta, clock, vault::stagePiece) { vault.hasPiece(it) }
            val merged = pulled.result.meta
            // The store's names win for the other devices (a rename there reaches this phone); this phone's own name stays local.
            // A journal's name wins over the same device's name of format 1.
            val names = oldNames + engine.names
            val meta = merged.copy(devices = merged.devices + names.filterKeys { it != merged.device })
            val status = share.status.copy(unreadable = pulled.unreadable.size, clockAhead = clockAhead(meta, offset), namePublished = published,
                serverTime = learnt.serverTime, serverBoot = learnt.serverBoot, serverElapsed = learnt.serverElapsed)
            if (!vault.commit(view.state, share.meta, pulled.result.state, pulled.pieces, share.copy(meta = meta, status = status))) return@repeat
            if (pulled.result.state != view.state) changed(profileId)
            ShareNews.between(share.meta, meta).takeUnless { it.isEmpty }?.let { news -> runCatching { received(profileId, news) } }
            if (meta.pending.size > share.meta.pending.size) push(profileId, engine, view(profileId))

            val after = view(profileId)
            val time = now()
            // A space still in format 1 gets its archive (and its PDFs packed) at the first sync in format 2.
            val checkpoint = ShareLocal.checkpointDue(after.share.meta, after.share.status, time) || ShareEngine.ARCHIVE !in root
            // A space closed while this sync ran (rule 55): the whole profile is not written back there under the old key.
            if (checkpoint && transport.get(ShareEngine.NOTICE) != null) return this@ShareRunner.view(profileId).share.status
            if (checkpoint) engine.checkpoint(after.state, after.share.meta) { vault.readDocument(it) }
            else if (listOf(ShareEngine.NAMES, ShareEngine.PACKETS, ShareEngine.PIECES, ShareEngine.CHECKPOINT_V1).any { it in root } &&
                engine.tidy(after.state, after.share.meta)) engine.checkpoint(after.state, after.share.meta) { vault.readDocument(it) }
            // What this phone merged reaches the others (they trim their journals), also when it had nothing to send.
            if (!checkpoint) engine.acknowledge(after.share.meta)
            val packet = after.share.meta.nextPacket - 1
            var result = ShareStatus()
            // Only the pieces of documents still in the profile: a removed PDF does not stay listed for ever.
            val hashes = after.state.documents.filter { it.profileId == profileId }.mapTo(HashSet()) { it.sha256 }
            val checked = engine.checked.filterTo(HashSet()) { it in hashes }
            vault.updateShare(profileId) { current ->
                val done = current.status.copy(lastSync = time, error = "", offline = false, packedPieces = checked)
                    .let { if (checkpoint) it.copy(lastCheckpoint = time, checkpointPacket = packet) else it }
                result = done
                current.copy(status = done)
            }
            return result
        }
        throw IllegalStateException(CHANGED)
    }

    /** Sends the pending ops of [view] and stores the meta with [ShareLocal.afterPush], keeping the ops recorded meanwhile. */
    private fun push(profileId: String, engine: ShareEngine, view: ShareView) {
        val before = view.share.meta
        if (before.pending.isEmpty()) return
        val pushed = engine.push(before, view.state) { vault.readDocument(it) }
        vault.updateShare(profileId) { it.copy(meta = ShareLocal.afterPush(before, pushed, it.meta)) }
    }

    /** Throws when the space holds no state to join from: a closed space (rule 55) says so; anything else is not the share's store. */
    private fun requireState(transport: ShareTransport) {
        if (hasState(transport)) return
        require(transport.get(ShareEngine.NOTICE) == null) { REKEYED }
        throw IllegalArgumentException(NOTHING_THERE)
    }

    /** True when the space holds a state to join from: `archive`, or format 1 `instantane`. */
    private fun hasState(transport: ShareTransport): Boolean =
        transport.get(ShareEngine.ARCHIVE) != null || transport.get(ShareEngine.CHECKPOINT_V1) != null

    /** The names of format 1 (`appareils/`) of the other devices, for a phone that joins a space not yet fully in format 2. */
    private fun legacyNames(transport: ShareTransport, key: ByteArray, meta: ShareMeta): Map<String, String> =
        readNames(transport, key, meta, transport.list(ShareEngine.NAMES))

    /**
     * The names the other devices published in `appareils/` (format 1), every one read again at each sync so that a rename reaches the phones
     * that already know the device (one small GET per device); this phone's own name and a name that does not open are skipped.
     */
    private fun readNames(transport: ShareTransport, key: ByteArray, meta: ShareMeta, listed: List<String>): Map<String, String> {
        val names = LinkedHashMap<String, String>()
        for (path in listed) {
            val device = path.removePrefix(NAMES)
            if (!DEVICE_ID.matches(device) || device == meta.device) continue
            val bytes = transport.get(path) ?: continue
            runCatching { ShareLocal.openName(key, meta.space, device, bytes) }.onSuccess { names[device] = it }
        }
        return names
    }

    private fun view(profileId: String): ShareView = vault.view(profileId) ?: throw IllegalArgumentException(NOT_SHARED)

    /** Whether the share clock runs ahead of the store's time ([offset]: this phone's own error is not blamed on another phone). */
    private fun clockAhead(meta: ShareMeta, offset: Long): Boolean = runCatching { ShareLocal.clockAhead(meta, now() + offset) }.getOrDefault(false)

    private fun newDevice(): String = Crypto.randomBytes(8).joinToString("") { "%02x".format(it) }

    private fun encodeKey(key: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(key)
}

/** A sync stopped before a request to the store because a user action waits for the runner; not shown as a failure. */
class ShareInterrupted : java.io.IOException("Synchronisation interrompue.")
