package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64

/** A Nextcloud public link: its WebDAV root `{server}/public.php/dav/files/{token}/` and its password. */
@Serializable
data class ShareLink(val url: String, val password: String) {
    override fun toString(): String = "ShareLink(url=$url, password=***)"
}

/** How a phone reaches the store of a share ([ShareTarget.access]). */
object ShareAccess {
    /** « Configuration avancée »: the WebDAV access typed by the user of this phone. */
    const val OWN = "own"
    /** Turnkey, sharing phone: its own Nextcloud account (Login Flow app password) and the public link it created. */
    const val OWNER = "owner"
    /** Turnkey, joined phone: the public link of the invitation. */
    const val LINK = "link"
}

/**
 * Where the encrypted files of a shared profile live: the transport ("webdav", "serveur" or "dossier"), its address, credentials
 * and access mode ([ShareAccess]):
 * - [ShareAccess.OWN]: [url] is the WebDAV folder that holds the space folder, [user] / [secret] typed by the user;
 * - [ShareAccess.OWNER]: [url] is [ShareNextcloud.davFolder], [user] the login name, [secret] the Login Flow app password,
 *   [server] the Nextcloud base URL, [link] the public link this phone created and [linkId] its OCS share id;
 * - [ShareAccess.LINK]: [url] is the link's WebDAV root (it is the space folder), [user] `anonymous`, [secret] the link password.
 *
 * [toString] hides [secret] and [link].
 */
@Serializable
data class ShareTarget(
    val transport: String, val url: String, val user: String = "", val secret: String = "", val access: String = ShareAccess.OWN,
    val server: String = "", val link: ShareLink? = null, val linkId: String = "",
) {
    /** The folder of [space] on the store: the link itself for [ShareAccess.LINK], else [url] without its trailing `/`, then `/{space}/`. */
    fun spaceRoot(space: String): String =
        if (access == ShareAccess.LINK) "${url.trimEnd('/')}/" else "${url.trimEnd('/')}/$space/"

    /** The public link an invitation may carry: the one this phone created, or the one it joined with; none in advanced mode. */
    fun publicLink(): ShareLink? = when (access) {
        ShareAccess.OWNER -> link
        ShareAccess.LINK -> ShareLink(url, secret)
        else -> null
    }

    override fun toString(): String =
        "ShareTarget(transport=$transport, url=$url, user=$user, secret=***, access=$access, server=$server, link=${if (link == null) "null" else "***"}, linkId=$linkId)"
}

/**
 * What the last syncs of a shared profile left: when it last succeeded, the last checkpoint (when, and the last packet of this
 * device it covers), the French message of the last failure (empty when it worked), the packets that could not be opened, whether
 * the share clock runs ahead of this phone's, and whether this phone's name is on the store. [damaged]: a local write could not
 * record its ops in this share ([ShareLocal.recordAll] with `failed`); the vault then treats the share as unreadable until it is
 * left, since syncing it again would silently miss that write. [offline]: the last failure was the network (no server found, no
 * connection, no answer), told apart so the screens stay neutral (rule 50: « Hors ligne », never rust).
 * [checkedPieces]: format 1 only, no longer read (the hashes of the pieces this phone had checked in `pieces/`).
 * [packedPieces]: the hashes of the profile's pieces known to be in a documents file of the space (format 2), so a push does not
 * pack them again.
 * [ended]: the space was closed by another phone (rule 55, its notice read at a sync): this phone was removed, or the share moved to
 * a new key; nothing is synced any more until the user keeps the profile alone or joins the new space.
 * [closing]: the space this phone left when it removed a phone, whose notice is still to write (and the rest to erase): done first
 * at the next sync.
 */
@Serializable
data class ShareStatus(
    val lastSync: Long = 0, val lastCheckpoint: Long = 0, val checkpointPacket: Long = 0, val error: String = "",
    val unreadable: Int = 0, val clockAhead: Boolean = false, val namePublished: Boolean = false, val damaged: Boolean = false,
    val offline: Boolean = false, val checkedPieces: Set<String> = emptySet(), val packedPieces: Set<String> = emptySet(),
    /**
     * The store's time ([serverTime], epoch ms) last read at a sync, tied to this phone's uptime at that moment ([serverBoot],
     * [serverElapsed]; 0: never read). This phone stamps its edits on the store's time carried forward by its uptime
     * ([ShareLocal.clockOffset]), so that a phone set to the wrong time, or whose time is changed between two syncs, does not
     * order its edits before or after the others' by that error.
     */
    val serverTime: Long = 0, val serverBoot: Long = 0, val serverElapsed: Long = 0,
    val ended: ShareEnded? = null, val closing: ShareClosing? = null,
    /** Paused by the restore of a file (rule 60, B25): nothing is exchanged until « Reprendre » ([ShareRunner.resume]) or « Quitter ». */
    val restored: ShareRestored? = null,
)

/**
 * A share kept « en pause » by the restore of a file (rule 60): since [at], for the profile named [name] (said even when the file did
 * not hold it); [absent] when the file did not hold the profile: its share stays until « Reprendre » brings it back.
 */
@Serializable
data class ShareRestored(val at: Long, val name: String, val absent: Boolean = false)

/** A reading of the phone's uptime: which start of the phone [boot] and the milliseconds since it [elapsed], deep sleep included. */
data class Uptime(val boot: Long, val elapsed: Long)

/** How the space of a share was closed (rule 55): this phone [removed], or not (the key changed); by the phone named [by], at [at]. */
@Serializable
data class ShareEnded(val removed: Boolean, val by: String, val at: Long)

/** A space to close (rule 55): its id, key (base64url) and store, and the [notice] to leave there. [toString] hides the key and secrets. */
@Serializable
data class ShareClosing(val space: String, val key: String, val target: ShareTarget, val notice: ShareNotice) {
    fun keyBytes(): ByteArray = Base64.getUrlDecoder().decode(key)
    override fun toString(): String = "ShareClosing(space=$space, key=***, target=$target, notice=$notice)"
}

/** The local state of one shared profile, stored in the vault's `share` table and never in backups or exports. */
@Serializable
data class ShareState(
    val meta: ShareMeta,
    /** The space key, base64url without padding, 32 bytes. */
    val key: String,
    val target: ShareTarget,
    val status: ShareStatus = ShareStatus(),
) {
    fun keyBytes(): ByteArray = Base64.getUrlDecoder().decode(key)

    /** Hides the space key ([ShareTarget.toString] hides its secrets) and the meta's operations, which carry the profile's values. */
    override fun toString(): String = "ShareState(space=${meta.space}, profileId=${meta.profileId}, key=***, target=$target, status=$status)"

    /**
     * The invitation another phone scans to join this share: the key and, in turnkey mode, the public link. Never [ShareTarget.user],
     * nor the secret of an [ShareAccess.OWN] or [ShareAccess.OWNER] target.
     */
    fun invite(profileName: String): ShareInvite =
        ShareInvite(target.transport, meta.space, meta.profileId, key, profileName, target.publicLink())

    /** This state as the JSON stored in the vault's `share` table. */
    fun encode(): String = shareJson.encodeToString(serializer(), this)

    companion object {
        /** Reads what [encode] wrote, tolerant of fields an older or newer build added or dropped. */
        fun decode(text: String): ShareState = shareJson.decodeFromString(serializer(), text)
    }
}

/** The vault as it stands and the share of one of its profiles, read together. */
data class ShareView(val state: Snapshot, val share: ShareState)

/** The vault as the sync runner sees it (blocking; implemented by the app over its vault). */
interface ShareVault {
    /** The vault as it stands (to create or join a share, when the profile has no share yet). */
    fun snapshot(): Snapshot

    /** The vault and the share of [profileId], or null when that profile is not shared. */
    fun view(profileId: String): ShareView?

    /** The ids of the shared profiles. */
    fun shared(): List<String>

    /** True when this phone holds the encrypted file of hash [sha256], or has it set aside by [stagePiece]. */
    fun hasPiece(sha256: String): Boolean

    /**
     * Sets aside, encrypted, the clear bytes of the piece of hash [sha256] that a pull just downloaded, before the commit that
     * names its documents: [commit] then takes it from there. A piece is never held in memory with the others, and a commit
     * retried after a local write does not download it again. The caller wipes [bytes] afterwards.
     */
    fun stagePiece(sha256: String, bytes: ByteArray)

    /** The clear bytes of [doc]'s PDF. */
    fun readDocument(doc: Document): ByteArray

    /**
     * Compare-and-set: in one transaction, writes [pieces] (by document id) and the pieces set aside by [stagePiece] that the new
     * documents of [state] need, [state] WITHOUT `ShareDiff.record` and [share], only when the
     * vault state is still [baseState] (the same instance) and the stored meta of the profile is still [baseMeta] (null: no share
     * yet). Returns false, writing nothing, otherwise. The ops of [state] are not recorded in [share] (they come from the store, or
     * are already in its meta), but every OTHER share records what [state] changes in its scope (a family card that two shared
     * profiles cite), as for a local write.
     */
    fun commit(baseState: Snapshot, baseMeta: ShareMeta?, state: Snapshot, pieces: Map<String, ByteArray>, share: ShareState): Boolean

    /** Replaces the share of [profileId] by [update] of it, if there is one. */
    fun updateShare(profileId: String, update: (ShareState) -> ShareState)

    /** Forgets the share of [profileId] (leaving is local: the profile stays and nothing is written to the store). */
    fun removeShare(profileId: String)
}

/** Pure rules of the local share state: recording writes, after-push bookkeeping, checkpoints, device names and conflicts. */
object ShareLocal {
    private const val DAY = 86_400_000L
    private const val CHECKPOINT_PACKETS = 50
    private const val CHECKPOINT_DAYS = 7
    private const val NAME_MAX = 60
    private const val UNREADABLE = "Paquet de synchronisation illisible."

    /**
     * The clock of [meta]'s device, resumed from its saved stamp, on the store's time: this phone's clock moved by [offset]
     * ([clockOffset]).
     */
    fun clock(meta: ShareMeta, offset: Long = 0, now: () -> Long = System::currentTimeMillis): ShareClock =
        clock(meta.device, meta.clock.takeIf { it.isNotEmpty() }?.let(Hlc::parse), offset, now)

    /** A clock for [device] from [last], on this phone's clock moved by [offset]. */
    fun clock(device: String, last: Hlc?, offset: Long = 0, now: () -> Long = System::currentTimeMillis): ShareClock =
        ShareClock(device, last, if (offset == 0L) now else { { now() + offset } })

    /** Below this gap the phone's own clock is kept: the store's time is read to the second only, and a small gap orders nothing wrongly. */
    const val CLOCK_DRIFT = 2 * 60_000L
    /** A store time before this (2025-01-01) is not a time: its clock is not set, the phone's own is kept. */
    private const val SERVER_EPOCH = 1_735_689_600_000L

    /** The phone's uptime: set by the app at start (Android: boot count and `SystemClock.elapsedRealtime`); this JVM's otherwise. */
    @Volatile var uptime: () -> Uptime = { Uptime(JVM_BOOT, System.nanoTime() / 1_000_000) }
    private val JVM_BOOT = System.currentTimeMillis()

    /**
     * [status] with the store's time of [reading] (its last answer, read at [wall] on this phone's clock) tied to the uptime [up].
     * Unchanged without a reading (a phone folder) or with an unset store clock: what was learnt before still holds until the
     * phone restarts.
     */
    fun learnClock(status: ShareStatus, reading: ServerClock?, wall: Long, up: Uptime = uptime()): ShareStatus {
        if (reading == null || reading.server < SERVER_EPOCH) return status
        // The store's time now: its answer plus the few milliseconds since, on this phone's clock.
        val server = reading.server + (wall - reading.local).coerceIn(0, CLOCK_DRIFT)
        return status.copy(serverTime = server, serverBoot = up.boot, serverElapsed = up.elapsed.coerceAtLeast(1))
    }

    /**
     * The offset to stamp with at [wall] (this phone's clock) and uptime [up]: the store's time learnt in [status] carried forward
     * by the uptime, minus [wall], when that gap reaches [CLOCK_DRIFT]; else 0. The uptime does not move when the phone's time is
     * changed, so a time corrected (or broken) between two syncs is still corrected. 0 when nothing was learnt or the phone
     * restarted since (its uptime started again: the phone's own clock until the next sync).
     *
     * Received stamps are never bounded or moved: every phone must order the same ops the same way. A phone set to the wrong
     * time is corrected where its stamps are made instead, from its first answer of the store; the hybrid clock never goes back,
     * so stamps it made ahead before that keep their place until the time catches up.
     */
    fun clockOffset(status: ShareStatus, wall: Long, up: Uptime = uptime()): Long {
        if (status.serverElapsed <= 0 || up.boot != status.serverBoot || up.elapsed < status.serverElapsed) return 0
        val gap = status.serverTime + (up.elapsed - status.serverElapsed) - wall
        return if (kotlin.math.abs(gap) < CLOCK_DRIFT) 0 else gap
    }

    /**
     * [shares] after the vault write [old] → [next]: each share records its ops ([ShareDiff.record]); a share with no new op is
     * returned as the same instance. Shares whose profile is gone from [next] are dropped (leaving is local).
     *
     * Without [failed], a share that cannot record (a damaged meta, such as an unreadable clock) fails the whole write. With it, that
     * share's profile id is added to [failed] and the share is left out of the result, so that one damaged share does not make
     * every write of the vault fail; the caller keeps its row and marks it [ShareStatus.damaged].
     */
    fun recordAll(old: Snapshot, next: Snapshot, shares: Map<String, ShareState>, failed: MutableSet<String>? = null): Map<String, ShareState> {
        if (shares.isEmpty()) return shares
        val alive = next.profiles.mapTo(HashSet()) { it.id }
        val out = LinkedHashMap<String, ShareState>()
        for ((id, share) in shares) {
            // A profile the restored file did not hold keeps its paused share (rule 60): « Reprendre » brings it back.
            if (id !in alive) { if (share.status.restored?.absent == true) out[id] = share; continue }
            val meta = try {
                ShareDiff.record(old, next, share.meta, clock(share.meta, offset = clockOffset(share.status, System.currentTimeMillis())))
            } catch (e: Exception) {
                if (failed == null) throw e
                failed += id
                continue
            }
            out[id] = if (meta.pending.size == share.meta.pending.size) share else share.copy(meta = meta)
        }
        return out
    }

    /**
     * The meta to store after a push of [before] that returned [pushed], when the vault now holds [current]: the ops recorded during
     * the push (appended after those of [before]) stay pending, and the packet number moves on.
     */
    fun afterPush(before: ShareMeta, pushed: ShareMeta, current: ShareMeta): ShareMeta =
        current.copy(pending = current.pending.drop(before.pending.size), nextPacket = pushed.nextPacket)

    /**
     * What this phone holds of the profile that [joined] (the merge state of a space it joins again, rule 55) does not: every field
     * of [local] whose stamp in [localMeta] is not [joined]'s, as the op that set it (same stamp, same `prev`), every delete of a row
     * gone here that [joined] does not hold, and the ops parked here that [joined] does not hold. Applied to the joined profile with
     * [ShareMerge.apply] and sent, they bring back this phone's changes not yet sent (or sent to the closed space and not read
     * there) with the usual rules, as if they had been sent in time: the newer value wins, an older one that the winner had not
     * seen is kept as a conflict, one it had seen is dropped.
     */
    fun localChanges(local: Snapshot, localMeta: ShareMeta, joined: ShareMeta): List<ShareOp> {
        val profileId = localMeta.profileId
        val rows = ShareRows.of(local, profileId)
        val ops = ArrayList<ShareOp>()
        // A row [joined] has never seen (created here, maybe edited since) is sent as a create: an edit of it would wait for ever.
        val known = HashSet<String>().apply { joined.stamps.keys.mapTo(this) { it.substringBeforeLast('#') }; addAll(joined.tombstones.keys) }
        for ((key, stamp) in localMeta.stamps) {
            if (joined.stamps[key]?.at == stamp.at) continue
            val row = key.substringBeforeLast('#')
            val field = key.substringAfterLast('#')
            val rowKey = runCatching { RowKey.parse(row) }.getOrNull() ?: continue
            // A row gone here is a delete (below); a field cleared here was recorded as null.
            val fields = rows[rowKey] ?: ShareRows.card(local, profileId, rowKey) ?: continue
            ops += ShareOp(row, field, fields[field] ?: JsonNull, stamp.at, if (row in known) stamp.prev else "")
        }
        val live = rows.keys.mapTo(HashSet()) { it.toString() }
        for ((row, tombstone) in localMeta.tombstones) {
            if (row in live) continue
            if (joined.tombstones[row]?.at == tombstone.at) continue
            ops += ShareOp(row, "*", JsonObject(tombstone.seen.mapValues { JsonPrimitive(it.value) }), tombstone.at, "")
        }
        val parked = joined.parked.toHashSet()
        localMeta.parked.filterTo(ops) { it !in parked }
        return ops.sortedBy { it.at }
    }

    /**
     * Rule 60: the hashes of the PDFs the ops of [meta] not yet sent bring (a document created, undone or whose file changed): a
     * restore keeps their files aside for « Reprendre », the restored vault may not hold them.
     */
    fun pendingHashes(meta: ShareMeta): Set<String> = meta.pending
        .filter { it.row.startsWith("${RowKind.DOCUMENT.name}/") && it.field == "sha256" }
        .mapNotNullTo(HashSet()) { (it.value as? JsonPrimitive)?.takeIf { v -> v.isString }?.content }

    /**
     * A profile already on this phone, without share, attached to a share it joins (rule 60, board RetrouverCarnetDejaIci; « Rejoindre
     * de nouveau » of rule 55 after « Quitter »): [joined] is the profile as the space holds it. The rows of [local] the space never
     * saw (neither stamped nor deleted there) come along, recorded as creates for the others; every row the space knows takes its
     * version there (this copy has no stamps to compare: the space, kept up to date, is taken as the newer one). Rows of [local] are
     * not deleted by the attach itself: a row the vault refuses beside the space's ones only stays out of the merge.
     */
    fun withLocalRows(local: Snapshot, joined: ShareResult, clock: ShareClock): ShareResult {
        val profileId = joined.meta.profileId
        val mine = ShareRows.of(local, profileId)
        val theirs = ShareRows.of(joined.state, profileId)
        val known = HashSet<String>().apply { joined.meta.stamps.keys.mapTo(this) { it.substringBeforeLast('#') }; addAll(joined.meta.tombstones.keys) }
        val extra = mine.filterKeys { it !in theirs && it.toString() !in known }
        if (extra.isEmpty()) return joined
        val adopted = runCatching { ShareRows.into(joined.state, profileId, theirs + extra).validate() }.getOrNull()
            ?: run {
                // One by one, in passes: a record refused before its document (or a dossier before its records) is tried again once
                // they are in; it stops when a pass adopts nothing more.
                var state = joined.state
                var rows = theirs
                var left = extra.entries.toList()
                while (left.isNotEmpty()) {
                    val refused = left.filter { row ->
                        val next = rows + (row.key to row.value)
                        val ok = runCatching { ShareRows.into(state, profileId, next).validate() }.getOrNull()
                        if (ok != null) { state = ok; rows = next }
                        ok == null
                    }
                    if (refused.size == left.size) break
                    left = refused
                }
                state
            }
        if (adopted === joined.state) return joined
        return joined.copy(state = adopted, meta = ShareDiff.record(joined.state, adopted, joined.meta, clock))
    }

    /** True when at least 50 packets were sent since the last checkpoint, or at least one and 7 days passed. */
    fun checkpointDue(meta: ShareMeta, status: ShareStatus, now: Long): Boolean {
        val sent = meta.nextPacket - 1 - status.checkpointPacket
        return sent >= CHECKPOINT_PACKETS || (sent >= 1 && now - status.lastCheckpoint >= CHECKPOINT_DAYS * DAY)
    }

    /** True when the share clock is more than 24 h ahead of [now] (another phone's wall clock runs fast). */
    fun clockAhead(meta: ShareMeta, now: Long): Boolean =
        meta.clock.isNotEmpty() && Hlc.parse(meta.clock).millis - now > DAY

    /** Seals [device]'s display name (at most 60 characters) for the file `appareils/{device}` of [space]. */
    fun sealName(key: ByteArray, space: String, device: String, name: String): ByteArray {
        require(name.length <= NAME_MAX) { "Le nom de l'appareil ne doit pas dépasser $NAME_MAX caractères." }
        return Crypto.encrypt(key, name.toByteArray(Charsets.UTF_8), nameContext(space, device))
    }

    /** Opens what [sealName] sealed for [device] of [space]; throws [IllegalArgumentException] for anything else. */
    fun openName(key: ByteArray, space: String, device: String, bytes: ByteArray): String {
        val name = try { String(Crypto.decrypt(key, bytes, nameContext(space, device)), Charsets.UTF_8) } catch (e: Exception) { throw IllegalArgumentException(UNREADABLE) }
        if (name.length > NAME_MAX) throw IllegalArgumentException(UNREADABLE)
        return name
    }

    private fun nameContext(space: String, device: String) = "share/v1/$space/appareil/$device"

    /**
     * [state] with the value [conflict] lost put back in its field of [profileId]'s rows. The caller writes it as an ordinary edit,
     * so [ShareDiff.record] sends it. A restored delete conflict is refused, and so is a conflict whose row is no longer here, and,
     * given the share's [meta], one whose field was edited after the conflict ([changedSince]): the lost value is a whole record,
     * and putting it back would silently undo those later edits.
     */
    fun restore(state: Snapshot, profileId: String, conflict: ShareConflict, meta: ShareMeta? = null): Snapshot {
        require(!conflict.restored) { "Ce conflit a déjà été résolu." }
        require(meta == null || !changedSince(meta, conflict)) { "L'élément a été modifié depuis ce conflit : remettre l'autre version effacerait ces modifications." }
        val key = RowKey.parse(conflict.row)
        val rows = ShareRows.of(state, profileId)
        val fields = rows[key] ?: ShareRows.card(state, profileId, key)
        requireNotNull(fields) { "L'élément de ce conflit n'existe plus." }
        val restored = LinkedHashMap(rows).apply { put(key, fields + (conflict.field to (conflict.lost ?: JsonNull))) }
        return ShareRows.into(state, profileId, restored, keepTwinLinks = true)
    }

    /**
     * True when the field of [conflict] holds a value newer than the one that won it (an edit made since, here or on another
     * phone): its lost value would undo that edit too. False when the share holds no stamp for it.
     */
    fun changedSince(meta: ShareMeta, conflict: ShareConflict): Boolean =
        meta.stamps["${conflict.row}#${conflict.field}"]?.at?.let { it > conflict.keptAt } == true

    /** [meta] without [conflict]: the user keeps the value that won. */
    fun dismiss(meta: ShareMeta, conflict: ShareConflict): ShareMeta = meta.copy(conflicts = meta.conflicts - conflict)
}
