package fr.carnetsante.core

import java.io.IOException

/** The file store a space lives in (WebDAV, a folder…): three blocking calls on paths relative to the space's root. */
interface ShareTransport {
    /** Stores [bytes] at [path]; without [overwrite], an existing path with other bytes throws `IllegalStateException("Ce paquet existe déjà sur le stockage.")` and the same bytes are a no-op. */
    fun put(path: String, bytes: ByteArray, overwrite: Boolean)
    /** The bytes at [path], or null when absent. */
    fun get(path: String): ByteArray?
    /** The immediate children of the folder [prefix] (ending with '/', or "" for the space root), as full paths; a child folder ends with '/'. Empty when absent. */
    fun list(prefix: String): List<String>
    /**
     * The store's clock as its last answer gave it (the HTTP `Date` header), with this phone's clock at that moment; null when the
     * store gives none (a phone folder). Read by [ShareLocal.learnClock] so that this phone stamps its edits on the store's time.
     */
    fun serverClock(): ServerClock? = null
    /** Deletes the file [path], or the folder [path] (ending with '/') and all it holds; absent is not an error. Only the cleanup of format 1 uses it. */
    fun delete(path: String) {}
}

/** The store's time [server] read at this phone's time [local] (both epoch milliseconds). */
data class ServerClock(val server: Long, val local: Long)

/** What [ShareEngine.reload] brought: the pull, and the last packet of this phone it holds ([sent]: 0 when none). */
data class Reloaded(val pulled: Pulled, val sent: Long)

/** What a pull brought: the merge result, the clear bytes of the attachments it downloaded by document id, and the paths of the packets it could not read. */
data class Pulled(val result: ShareResult, val pieces: Map<String, ByteArray>, val unreadable: List<String> = emptyList())

/**
 * Drives a shared profile through a [ShareTransport]: sends the pending ops, merges the other devices' sends, downloads every attachment.
 *
 * Format 2 (see docs/superpowers/specs/2026-12-23-partage-stockage-v2-design.md), at the root of the space: `journal-{device}` (the
 * only file a device rewrites at each send: its name, what it merged, its sends still needed, its documents files), `archive` (the
 * merged state, for a phone that joins) and `documents-{device}-{k}` (the PDFs, at most [PACK_MAX] bytes a file but for one bigger
 * PDF). Format 1 (`paquets/`, `pieces/`, `appareils/`, `instantane`) is still read, never written, and deleted once every device of
 * the space has a journal and has merged every format 1 send of the others.
 *
 * [checked]: the hashes of the pieces known to be in a documents file of the space (kept in [ShareStatus.packedPieces]), so a
 * push does not pack a PDF again. [now] dates the journal.
 */
class ShareEngine(
    private val transport: ShareTransport,
    private val key: ByteArray,
    checked: Set<String> = emptySet(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val ARCHIVE = "archive"
        /** The notice of a closed space (rule 55): the only file left in it. */
        const val NOTICE = "avis"
        const val JOURNAL = "journal-"
        const val DOCUMENTS = "documents-"
        /** A documents file is not filled past this size (a single bigger PDF gets one of its own). */
        const val PACK_MAX = 4L * 1024 * 1024
        /** A journal not written for this long no longer holds back the trimming of the others' journals. */
        const val STALE_MS = 180L * 86_400_000L
        /** A phone rewrites its journal at least this often while it syncs, even with nothing to send ([acknowledge]). */
        const val ACK_MS = 30L * 86_400_000L
        /** Format 1, read until every device has a journal. */
        const val CHECKPOINT_V1 = "instantane"
        const val PACKETS = "paquets/"
        const val PIECES = "pieces/"
        const val NAMES = "appareils/"
        private const val PIECE_MISSING = "Pièce jointe absente du stockage."
        private const val PACKET_REFUSED = "Paquet de synchronisation illisible."
        private const val EXISTS = "Ce paquet existe déjà sur le stockage."
        /** This phone's journal does not open, or is older than what this phone sent: never replaced (a sync app may still be copying it). */
        const val OWN_JOURNAL = "Le journal de ce téléphone est illisible sur le stockage : rien n'a été envoyé. Nouvel essai à la prochaine synchronisation."
        private val DEVICE = Regex("[0-9a-f]{16}")
        /** The id [reload] reads a space under: never a phone's ([ShareRunner] draws 8 random bytes), so no journal is skipped. */
        private const val READER = "0000000000000000"
        private val DEVICE_FOLDER = Regex("""paquets/([0-9a-f]{16})/""")
        private val JOURNAL_FILE = Regex("""journal-([0-9a-f]{16})""")
        private val PACK_NUMBER = Regex("""documents-[0-9a-f]{16}-(\d{1,9})""")

        /** True when the root listing [root] of a space holds a state to join from (format 2 or 1). */
        fun hasState(root: List<String>): Boolean = ARCHIVE in root || CHECKPOINT_V1 in root
    }

    private fun packetPath(device: String, number: Long) = PACKETS + device + "/" + number.toString().padStart(12, '0')
    private fun piecePath(sha256: String) = PIECES + sha256

    /** Hashes of the pieces known to be in a documents file of the space. */
    private val sound = HashSet(checked)

    /** The hashes of the pieces known to be in a documents file of the space: those given at construction, plus those read in a journal or packed here. */
    val checked: Set<String> get() = sound

    /** This device's journal as last read or written by this engine (only this device writes it); null until first needed. */
    private var own: ShareJournal? = null

    /** The other devices' journals read by the last [pull], by device. */
    private val others = HashMap<String, ShareJournal>()

    /** The names the other devices gave in their journals at the last [pull] (format 2 only; format 1 names are in `appareils/`). */
    val names: Map<String, String> get() = others.mapValues { it.value.name }.filterValues { it.isNotEmpty() }

    /** This device's journal: the one this engine holds, else the one on the store, else a fresh one starting at [ShareMeta.nextPacket]. */
    private fun ownJournal(meta: ShareMeta): ShareJournal {
        own?.let { return it }
        val bytes = transport.get(JOURNAL + meta.device)
        val stored = bytes?.let { runCatching { ShareCrypto.openJournal(key, meta.space, meta.device, it) }.getOrNull() ?: throw IOException(OWN_JOURNAL) }
        // A journal that knows fewer sends than this phone made (an old copy brought back), or none while this phone already sent in
        // format 2 (its last send is not in `paquets/`), would lose sends the others still need if it were rewritten: refused.
        if (stored != null && stored.next < meta.nextPacket && stored.packets.none { it.number == meta.nextPacket - 1 } &&
            transport.get(packetPath(meta.device, meta.nextPacket - 1)) == null) throw IOException(OWN_JOURNAL)
        if (stored == null && meta.nextPacket > 1 && transport.get(packetPath(meta.device, meta.nextPacket - 1)) == null) throw IOException(OWN_JOURNAL)
        val journal = stored ?: ShareJournal(space = meta.space, device = meta.device, since = meta.nextPacket, next = meta.nextPacket)
        journal.packs.forEach { sound += it.pieces }
        own = journal
        return journal
    }

    /** The notice of [space] when it was closed (rule 55), or null: none, or one that does not open with this key (ignored). */
    fun notice(space: String): ShareNotice? =
        transport.get(NOTICE)?.let { bytes -> runCatching { ShareCrypto.openNotice(key, space, bytes) }.getOrNull() }

    /**
     * Closes the space (rule 55): writes [notice], then deletes every other file and folder at its root. True when everything else
     * is gone; false when a delete failed (called again later: the notice is written again, the rest retried).
     */
    fun close(notice: ShareNotice): Boolean {
        // Another phone closed it too, at the same time: both removals stand, so every removed phone reads that it was removed.
        val other = notice(notice.space)?.takeIf { it.device != notice.device }
        val written = if (other == null) notice else notice.copy(removed = notice.removed + other.removed)
        transport.put(NOTICE, ShareCrypto.sealNotice(key, written), overwrite = true)
        var done = true
        for (path in transport.list("")) {
            if (path == NOTICE) continue
            if (runCatching { transport.delete(path) }.isFailure) done = false
        }
        return done
    }

    /** True when this device's journal is on the store (listed in [root]). */
    fun journalWritten(root: List<String>, device: String): Boolean = JOURNAL + device in root

    /**
     * Writes this device's journal: [journal] with [meta]'s applied, name and next number, without the sends numbered up to [floor]
     * (those every reader has, see [checkpoint]).
     */
    private fun writeJournal(meta: ShareMeta, journal: ShareJournal, floor: Long = 0): ShareJournal {
        val applied = meta.applied.filterKeys { it != meta.device }
        val written = journal.copy(name = meta.devices[meta.device] ?: journal.name, applied = applied, next = maxOf(journal.next, meta.nextPacket),
            packets = journal.packets.filter { it.number > floor }, written = now())
        transport.put(JOURNAL + meta.device, ShareCrypto.sealJournal(key, written), overwrite = true)
        own = written
        return written
    }

    /** Writes this device's journal as it stands (name, what it merged): a renamed phone, a phone that just joined or migrated. */
    fun publish(meta: ShareMeta) { writeJournal(meta, ownJournal(meta)) }

    /**
     * Writes this device's journal when it no longer tells what [meta] merged, or was written more than [ACK_MS] ago: a phone that
     * only receives says so (the others then trim their journals), and stays counted as active.
     */
    fun acknowledge(meta: ShareMeta) {
        val journal = ownJournal(meta)
        if (journal.applied != meta.applied.filterKeys { it != meta.device } || now() - journal.written > ACK_MS) writeJournal(meta, journal)
    }

    /**
     * Packs the pieces of [docs] (out of the profile's [all]) that no documents file of the space holds yet into this device's last documents file (downloaded
     * and rewritten with them, nothing it holds is dropped) while it stays under [PACK_MAX], then into new ones. Returns the journal
     * listing the new files' content, not yet written: the caller writes it after, so a journal never names a missing piece.
     */
    private fun pack(meta: ShareMeta, docs: List<Document>, all: List<Document>, readDocument: (Document) -> ByteArray): ShareJournal {
        var journal = ownJournal(meta)
        val queue = ArrayDeque(docs.filter { it.sha256 !in sound }.distinctBy { it.sha256 })
        if (queue.isEmpty()) return journal
        val packs = journal.packs.toMutableList()
        var open: JournalPack? = null
        var content: LinkedHashMap<String, ByteArray>? = null
        // The last documents file, while it has room: downloaded once, rewritten with the new pieces. Gone or broken, it is dropped
        // from the journal and the pieces it listed are packed again from this phone.
        packs.lastOrNull()?.takeIf { it.size < PACK_MAX }?.let { last ->
            val stored = readPack(meta.space, last)
            if (stored != null) { open = last; content = LinkedHashMap(stored) }
            else {
                packs.remove(last)
                sound.clear(); (packs + others.values.flatMap { it.packs }).forEach { sound += it.pieces }
                all.filter { it.sha256 in last.pieces && it.sha256 !in sound && queue.none { q -> q.sha256 == it.sha256 } }.distinctBy { it.sha256 }.forEach { queue += it }
            }
        }
        fun flush() {
            val pack = open ?: return
            val bytes = content ?: return
            val sealed = ShareCrypto.sealDocuments(key, meta.space, pack.name, bytes)
            transport.put(pack.name, sealed, overwrite = true)
            val done = pack.copy(pieces = bytes.keys.toList(), size = bytes.values.sumOf { it.size.toLong() })
            val at = packs.indexOfFirst { it.name == pack.name }
            if (at >= 0) packs[at] = done else packs += done
            open = done
        }
        var size = open?.size ?: 0L
        while (queue.isNotEmpty()) {
            val doc = queue.removeFirst()
            val clear = readDocument(doc)
            if (open == null || (size > 0 && size + clear.size > PACK_MAX)) {
                flush()
                val number = (packs.mapNotNull { PACK_NUMBER.matchEntire(it.name)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1
                open = JournalPack("$DOCUMENTS${meta.device}-$number", emptyList(), 0)
                content = LinkedHashMap()
                size = 0
            }
            content!![doc.sha256] = clear
            size += clear.size
        }
        flush()
        packs.forEach { sound += it.pieces }
        journal = journal.copy(packs = packs)
        own = journal
        return journal
    }

    /** The pieces of [pack], or null when the file is gone or does not open (it is then written again from what is packed next). */
    private fun readPack(space: String, pack: JournalPack): Map<String, ByteArray>? =
        transport.get(pack.name)?.let { runCatching { ShareCrypto.openDocuments(key, space, pack.name, it) }.getOrNull() }

    /**
     * Sends `pending` as send `nextPacket` of this device, in its journal, after packing the piece of every document a non-delete op
     * touches (creates, undos, file changes), so a send never names a missing piece. Returns [meta] with nothing pending and the next
     * number; unchanged when nothing is pending. A send of that number already in the journal whose ops start `pending` (a retry
     * after a lost reply, maybe with edits since) counts as sent and only the rest goes into the next one; one with other ops is refused.
     */
    fun push(meta: ShareMeta, state: Snapshot, readDocument: (Document) -> ByteArray): ShareMeta {
        if (meta.pending.isEmpty()) return meta
        val touched = meta.pending.filter { it.row.startsWith("${RowKind.DOCUMENT.name}/") && it.field != "*" }.mapTo(HashSet()) { it.row.substringAfter('/') }
        val profile = state.documents.filter { it.profileId == meta.profileId }
        var journal = pack(meta, profile.filter { it.id in touched }, profile, readDocument)
        var next = meta
        // A send already stored under this number (a lost reply), in the journal or, for the first send after the move, in format 1.
        val stored = journal.packets.find { it.number == next.nextPacket }?.ops
            ?: if (journal.packets.isEmpty() && journal.since == next.nextPacket) transport.get(packetPath(next.device, next.nextPacket))?.let {
                runCatching { ShareCrypto.open(key, it, next.space, next.device, next.nextPacket) }.getOrNull()?.ops ?: emptyList()
            } else null
        if (stored != null) {
            if (stored.isEmpty() || stored.size > next.pending.size || next.pending.subList(0, stored.size) != stored) throw IllegalStateException(EXISTS)
            // A format 1 send stays in `paquets/`: the journal starts after it.
            if (journal.packets.isEmpty() && journal.since == next.nextPacket) journal = journal.copy(since = next.nextPacket + 1)
            next = next.copy(pending = next.pending.drop(stored.size), nextPacket = next.nextPacket + 1)
        }
        if (next.pending.isNotEmpty()) {
            journal = journal.copy(packets = journal.packets + JournalPacket(next.nextPacket, next.pending))
            next = next.copy(pending = emptyList(), nextPacket = next.nextPacket + 1)
        }
        writeJournal(next, journal)
        return next
    }

    /**
     * Lists the space, then reads the new sends of every other device in sequence (from `applied + 1` up to the first missing number),
     * from its journal or, below the journal's start, from `paquets/`; merges all their ops at once in stamp order, then downloads the
     * piece of every document of the profile that [hasPiece] (by hash) says is missing here, from a documents file or `pieces/`. A send
     * that cannot be read is a gap for its device only: that device stops before it and its path goes to [Pulled.unreadable]; so does a
     * missing send that later ones of the same device follow (a trimmed journal, a deleted file, a sync app that has not copied it yet).
     * A missing piece throws `IllegalStateException("Pièce jointe absente du stockage.")` and nothing of the pull is kept.
     * With [keep], each downloaded piece is handed to it (by hash) as soon as it is read and is not kept in [Pulled.pieces].
     * The caller writes the merged state to the vault WITHOUT running [ShareDiff.record] on it (see [ShareMerge.apply]).
     */
    fun pull(state: Snapshot, meta: ShareMeta, clock: ShareClock, keep: ((String, ByteArray) -> Unit)? = null, hasPiece: (String) -> Boolean): Pulled {
        val root = transport.list("")
        val unreadable = ArrayList<String>()
        others.clear()
        for (path in root) {
            val device = JOURNAL_FILE.matchEntire(path)?.groupValues?.get(1) ?: continue
            if (device == meta.device) continue
            val bytes = transport.get(path) ?: continue
            val journal = runCatching { ShareCrypto.openJournal(key, meta.space, device, bytes) }.getOrNull()
            if (journal == null) { unreadable += path; continue }
            others[device] = journal
            journal.packs.forEach { sound += it.pieces }
        }
        val legacy = if (PACKETS in root) transport.list(PACKETS).mapNotNull { DEVICE_FOLDER.matchEntire(it)?.groupValues?.get(1) } else emptyList()
        val devices = (others.keys + legacy + root.mapNotNull { p -> JOURNAL_FILE.matchEntire(p)?.groupValues?.get(1) }).filter { it != meta.device }.toSortedSet()
        val ops = ArrayList<ShareOp>()
        val applied = HashMap(meta.applied)
        for (device in devices) {
            val journal = others[device]
            if (journal == null && JOURNAL + device in root) continue   // unreadable journal: told above, nothing read from this device
            val sends = journal?.packets?.associateBy { it.number }.orEmpty()
            var n = (meta.applied[device] ?: 0) + 1
            while (true) {
                if (journal != null && n >= journal.since) {
                    val sent = sends[n]
                    if (sent == null) {
                        if (n < journal.next) unreadable += JOURNAL + device
                        break
                    }
                    ops += sent.ops
                    applied[device] = n++
                    continue
                }
                val path = packetPath(device, n)
                val bytes = transport.get(path)
                if (bytes == null) {
                    if (journal != null || laterPacket(device, n)) unreadable += path
                    break
                }
                val packet = runCatching { ShareCrypto.open(key, bytes, meta.space, device, n) }.getOrNull()
                if (packet == null) { unreadable += path; break }
                ops += packet.ops
                applied[device] = n++
            }
        }
        val merged = ShareMerge.apply(state, meta, ops.sortedBy { it.at }, clock)
        val result = merged.copy(meta = merged.meta.copy(applied = applied))
        val needed = LinkedHashMap<String, MutableList<Document>>()
        for (doc in result.state.documents) {
            if (doc.profileId != meta.profileId || hasPiece(doc.sha256)) continue
            needed.getOrPut(doc.sha256) { ArrayList() } += doc
        }
        val pieces = HashMap<String, ByteArray>()
        fun take(sha: String, clear: ByteArray) {
            val docs = needed.remove(sha) ?: return
            if (keep != null) { try { keep(sha, clear) } finally { clear.fill(0) } }
            else docs.forEach { pieces[it.id] = clear }
        }
        if (needed.isNotEmpty()) {
            // Each documents file holding a needed piece is read once.
            val packs = (listOfNotNull(ownJournal(meta)) + others.values).flatMap { it.packs }.distinctBy { it.name }
            for (pack in packs) {
                if (needed.isEmpty()) break
                if (pack.pieces.none { it in needed }) continue
                val content = readPack(meta.space, pack) ?: continue
                for ((sha, clear) in content) if (sha in needed) take(sha, clear) else clear.fill(0)
            }
            for (sha in needed.keys.toList()) take(sha, readPiece(meta.space, sha))
        }
        return Pulled(result, pieces, unreadable)
    }

    /** The clear bytes of the format 1 piece [sha256], checked against its hash ([ShareCrypto.openPiece]); a missing one throws. */
    private fun readPiece(space: String, sha256: String): ByteArray {
        val sealed = transport.get(piecePath(sha256)) ?: throw IllegalStateException(PIECE_MISSING)
        return ShareCrypto.openPiece(key, space, sha256, sealed)
    }

    /** True when the format 1 folder of [device] holds a send numbered above [missing]: [missing] is then a gap, not the end. */
    private fun laterPacket(device: String, missing: Long): Boolean {
        val folder = "$PACKETS$device/"
        return transport.list(folder).any { path -> path.removePrefix(folder).takeIf { name -> name.length == 12 && name.all(Char::isDigit) }?.toLong()?.let { it > missing } == true }
    }

    /**
     * Opens a new space for [profileId] on its first phone: one stamp per current field (no ops: the archive carries the initial
     * state), this device (named [name]) as creator of every row, every piece packed, then the archive and the journal written.
     * [space] names the space in the sealed files and must match the folder the transport writes to.
     */
    fun start(state: Snapshot, profileId: String, device: String, clock: ShareClock, space: String = newId(), name: String = "", readDocument: (Document) -> ByteArray): ShareMeta {
        val rows = ShareRows.of(state, profileId)
        val stamps = LinkedHashMap<String, Stamp>()
        for ((row, fields) in rows) fields.keys.sorted().forEach { stamps["$row#$it"] = Stamp(clock.tick().toString()) }
        val meta = ShareMeta(space, profileId, device, stamps = stamps, creators = rows.keys.associate { it.toString() to device },
            devices = if (name.isEmpty()) emptyMap() else mapOf(device to name), clock = clock.latest?.toString().orEmpty())
        checkpoint(state, meta, readDocument)
        return meta
    }

    /**
     * Writes `archive`: the shared profile's rows (and the cards the share knows out of the scope, see [ShareRows.knownCards]) and
     * [meta]'s merge state, after packing every piece of the profile no documents file holds (a phone may join before the next
     * push; the pieces of format 1 move there too); this device's own sends count as applied. An archive on the store that has
     * merged more of some device than [meta] is kept (a phone that is behind does not replace it). Then rewrites this device's
     * journal without the sends that the archive and every other active device have, and deletes format 1 once it is no longer needed.
     */
    fun checkpoint(state: Snapshot, meta: ShareMeta, readDocument: (Document) -> ByteArray) {
        val docs = state.documents.filter { it.profileId == meta.profileId }
        // A piece whose documents file is gone (a cleaned folder), this phone's or another's, is packed again.
        val root = transport.list("")
        resound(meta, root)
        var current = pack(meta, docs, docs, readDocument)
        val applied = if (meta.nextPacket > 1) meta.applied + (meta.device to meta.nextPacket - 1) else meta.applied
        val stored = if (ARCHIVE in root) transport.get(ARCHIVE)?.let { runCatching { ShareCrypto.openArchive(key, meta.space, it) }.getOrNull() } else null
        val ahead = stored != null && stored.applied.any { (device, n) -> (applied[device] ?: 0) < n }
        val archived = if (ahead) stored!!.applied else {
            val scope = ShareRows.of(state, meta.profileId)
            val rows = (scope + ShareRows.knownCards(state, meta.profileId, scope, meta.stamps)).entries.associate { (k, v) -> k.toString() to v }
            val archive = ShareCheckpoint(format = 2, space = meta.space, profileId = meta.profileId, rows = rows, stamps = meta.stamps,
                tombstones = meta.tombstones, applied = applied, creators = meta.creators, devices = meta.devices, parked = meta.parked, quarantine = meta.quarantine)
            transport.put(ARCHIVE, ShareCrypto.sealArchive(key, archive), overwrite = true)
            applied
        }
        // The previous archive bounds the trimming too: a phone joining meanwhile may have read it (or a sync app brought it back).
        val previous = if (stored == null) 0 else stored.applied[meta.device] ?: 0
        writeJournal(meta, current, minOf(previous, floor(meta, root, archived[meta.device] ?: 0)))
        tidy(state, meta)
    }

    /**
     * Sets the known packed pieces to those listed by the journals read (this phone's, and the others' at the last [pull]) in a
     * documents file still on the store ([root]); this phone's journal forgets its files that are gone.
     */
    private fun resound(meta: ShareMeta, root: List<String>) {
        val journal = ownJournal(meta)
        val kept = journal.packs.filter { it.name in root }
        if (kept.size != journal.packs.size) own = journal.copy(packs = kept)
        sound.clear()
        (kept + others.values.flatMap { it.packs }.filter { it.name in root }).forEach { sound += it.pieces }
    }

    /**
     * The last send of this device that every reader has: the archive's ([archived]) and every other active device's, by its journal.
     * A device of format 1 only (a folder in `paquets/`, a name in `appareils/`, no journal) holds it at 0: it reads nothing yet.
     */
    private fun floor(meta: ShareMeta, root: List<String>, archived: Long): Long {
        if (legacyOnly(meta, root).isNotEmpty()) return 0
        val time = now()
        val readers = others.values.filter { time - it.written < STALE_MS }
        if (root.any { p -> JOURNAL_FILE.matchEntire(p)?.groupValues?.get(1)?.let { it != meta.device && it !in others } == true }) return 0
        return readers.fold(archived) { low, j -> minOf(low, j.applied[meta.device] ?: 0) }
    }

    /** The devices of the space that have no journal yet (seen only in format 1). */
    private fun legacyOnly(meta: ShareMeta, root: List<String>): Set<String> {
        val legacy = HashSet<String>()
        if (PACKETS in root) transport.list(PACKETS).mapNotNullTo(legacy) { DEVICE_FOLDER.matchEntire(it)?.groupValues?.get(1) }
        if (NAMES in root) transport.list(NAMES).mapNotNullTo(legacy) { it.removePrefix(NAMES).takeIf(DEVICE::matches) }
        legacy -= meta.device
        legacy.removeAll { JOURNAL + it in root }
        return legacy
    }

    /**
     * Deletes format 1 (`paquets/`, `pieces/`, `appareils/`, `instantane`) once the archive is written, every device of the space has
     * a journal (read at the last [pull]), every one of them, this device included, has merged every format 1 send of the others
     * (those below their journal's start), every piece of the profile in [state] is in a documents file, and the archive holds every
     * format 1 send. Does nothing otherwise, and nothing when the space has no format 1 left. A failed delete is retried at the next
     * call. True when only the archive is behind: a [checkpoint] then rewrites it (and tidies again).
     */
    fun tidy(state: Snapshot, meta: ShareMeta): Boolean {
        val root = transport.list("")
        val legacy = listOf(PACKETS, PIECES, NAMES, CHECKPOINT_V1).filter { it in root }
        if (legacy.isEmpty() || ARCHIVE !in root || JOURNAL + meta.device !in root) return false
        resound(meta, root)
        if (state.documents.any { it.profileId == meta.profileId && it.sha256 !in sound }) return false
        if (legacyOnly(meta, root).isNotEmpty()) return false
        val journal = ownJournal(meta)
        if (root.any { p -> JOURNAL_FILE.matchEntire(p)?.groupValues?.get(1)?.let { it != meta.device && it !in others } == true }) return false
        val journals = others.values + journal
        val all = journals.all { reader -> journals.all { writer -> writer === reader || (reader.applied[writer.device] ?: 0) >= writer.since - 1 } }
        if (!all) return false
        // A phone that joins starts from the archive: it must hold every format 1 send too, else it is written again first.
        val archive = transport.get(ARCHIVE)?.let { runCatching { ShareCrypto.openArchive(key, meta.space, it) }.getOrNull() } ?: return true
        if (journals.any { writer -> (archive.applied[writer.device] ?: 0) < writer.since - 1 }) return true
        for (path in legacy) runCatching { transport.delete(path) }
        return false
    }

    /**
     * Joins [space] from this device: rebuilds the profile in [state] from `archive` (or format 1 `instantane`; empty when absent),
     * every loaded stamp observed by [clock], then pulls the newer sends and every piece that [hasPiece] says is missing here, each
     * handed to [keep] when given (see [pull]). A card of this phone only with the name of a shared card merges into it
     * ([ShareRows.withHomonymsMerged]): its details become pending ops of this phone. A state of another profile, or one the vault
     * refuses, throws `IllegalArgumentException("Paquet de synchronisation illisible.")`.
     */
    fun join(state: Snapshot, space: String, profileId: String, device: String, clock: ShareClock, keep: ((String, ByteArray) -> Unit)? = null, hasPiece: (String) -> Boolean = { false }): Pulled {
        val first = joinOnce(state, space, profileId, device, clock, keep, hasPiece)
        // A gap in a journal right after joining: another phone rewrote the archive and trimmed its journal between the two reads.
        // The newer archive holds what was trimmed: joined again from it once.
        if (first.unreadable.none { it.startsWith(JOURNAL) }) return first
        return joinOnce(state, space, profileId, device, clock, keep, hasPiece)
    }

    /**
     * Loads [profileId] again from this space for this phone [device] itself (rule 60: a share paused by the restore of a file): the
     * archive, then every journal, this phone's own included (a [pull] skips it: what it sent after the archive would be missing).
     * Read as an outsider ([READER]), then given back to [device]: [Reloaded.sent] is the last send of [device] the result holds.
     */
    fun reload(state: Snapshot, space: String, profileId: String, device: String, clock: ShareClock, keep: ((String, ByteArray) -> Unit)? = null, hasPiece: (String) -> Boolean = { false }): Reloaded {
        val pulled = join(state, space, profileId, READER, clock, keep, hasPiece)
        val meta = pulled.result.meta
        val sent = meta.applied[device] ?: 0
        val own = meta.copy(device = device, applied = meta.applied - device - READER,
            creators = meta.creators.mapValues { if (it.value == READER) device else it.value })
        others.remove(device)
        return Reloaded(pulled.copy(result = pulled.result.copy(meta = own)), sent)
    }

    private fun joinOnce(state: Snapshot, space: String, profileId: String, device: String, clock: ShareClock, keep: ((String, ByteArray) -> Unit)?, hasPiece: (String) -> Boolean): Pulled {
        val checkpoint = transport.get(ARCHIVE)?.let { ShareCrypto.openArchive(key, space, it) }
            ?: transport.get(CHECKPOINT_V1)?.let { ShareCrypto.openCheckpoint(key, space, it) }
        var meta = ShareMeta(space, profileId, device)
        var joined = state
        if (checkpoint != null) {
            require(checkpoint.profileId == profileId) { PACKET_REFUSED }
            joined = try {
                (checkpoint.stamps.values.map { it.at } + checkpoint.tombstones.values.map { it.at }).forEach { clock.observe(Hlc.parse(it)) }
                ShareRows.into(state, profileId, checkpoint.rows.mapKeys { RowKey.parse(it.key) }).validate()
            } catch (e: Exception) { throw IllegalArgumentException(PACKET_REFUSED) }
            meta = meta.copy(stamps = checkpoint.stamps, tombstones = checkpoint.tombstones, applied = checkpoint.applied, creators = checkpoint.creators,
                devices = checkpoint.devices, parked = checkpoint.parked, quarantine = checkpoint.quarantine, clock = clock.latest?.toString().orEmpty())
            // A card of this phone that a shared card of the same name replaced lends it its details, sent at the next push.
            val cards = checkpoint.rows.keys.filter { it.startsWith("${RowKind.DIRECTORY.name}/") }.mapTo(HashSet()) { it.substringAfter('/') }
            val adopted = ShareRows.withHomonymsMerged(state, joined, profileId, cards)
            if (adopted !== joined) { meta = ShareDiff.record(joined, adopted, meta, clock); joined = adopted }
        }
        return pull(joined, meta, clock, keep, hasPiece)
    }
}
