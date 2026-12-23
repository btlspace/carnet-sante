package fr.carnetsante.core

import kotlinx.serialization.SerializationException
import java.io.IOException
import java.util.Base64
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
        /** Rejoining a profile still on the phone (after a restore or « Quitter ») is refused: merging two copies is not supported. */
        private const val ALREADY_HERE = "Ce profil est déjà sur ce téléphone. Pour rejoindre le partage, supprimez d'abord la copie du profil " +
            "sur ce téléphone, puis rejoignez : les modifications faites seulement sur cette copie seront perdues."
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

    /** [transport] that throws [ShareInterrupted] before each request while a user action waits ([userAction]). */
    private fun interruptible(transport: ShareTransport): ShareTransport = object : ShareTransport {
        private fun check() { if (waiting.get() > 0) throw ShareInterrupted() }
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
        } else invite.link?.let { ShareNextcloud.linkTarget(invite.transport, it) } ?: throw IllegalArgumentException(NO_ACCESS)
        require(vault.snapshot().profiles.none { it.id == invite.profileId }) { ALREADY_HERE }
        val key = Base64.getUrlDecoder().decode(invite.key)
        val device = newDevice()
        ShareLocal.sealName(key, invite.space, device, deviceName)   // checks the length
        val transport = transportFor(target, invite.space)
        // `create` always writes an archive (format 1: a checkpoint): without one this is not the share's store, or not yet.
        require(hasState(transport)) { NOTHING_THERE }
        val engine = ShareEngine(transport, key)
        val learnt = ShareLocal.learnClock(ShareStatus(), transport.serverClock(), now())
        val offset = ShareLocal.clockOffset(learnt, now())
        repeat(ATTEMPTS) {
            val state = vault.snapshot()
            require(state.profiles.none { it.id == invite.profileId }) { ALREADY_HERE }
            val clock = ShareLocal.clock(device, null, offset, now)
            // Each PDF is set aside as soon as it is read: never all in memory, and not downloaded again when a local write forces a retry.
            val pulled = engine.join(state, invite.space, invite.profileId, device, clock, vault::stagePiece, vault::hasPiece)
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
    fun leave(profileId: String) = userAction { vault.removeShare(profileId) }

    private fun run(profileId: String): ShareStatus {
        val first = view(profileId)
        val key = first.share.keyBytes()
        val transport = interruptible(transportFor(first.share.target, first.share.meta.space))
        val engine = ShareEngine(transport, key, first.share.status.packedPieces, now)
        val own = first.share.meta
        var published = first.share.status.namePublished
        // This phone's journal (or, before format 2, its name in `appareils/`), once published, stays in the space: gone, the folder
        // was deleted or moved. Said before anything is sent, which would quietly start the space again with this phone's data only.
        val root = transport.list("")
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
