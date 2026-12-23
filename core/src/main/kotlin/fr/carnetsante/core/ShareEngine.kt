package fr.carnetsante.core

/** The file store a space lives in (WebDAV, a folder…): three blocking calls on paths relative to the space's root. */
interface ShareTransport {
    /** Stores [bytes] at [path]; without [overwrite], an existing path with other bytes throws `IllegalStateException("Ce paquet existe déjà sur le stockage.")` and the same bytes are a no-op. */
    fun put(path: String, bytes: ByteArray, overwrite: Boolean)
    /** The bytes at [path], or null when absent. */
    fun get(path: String): ByteArray?
    /** The immediate children of the folder [prefix] (ending with '/'), as full paths; a child folder ends with '/'. Empty when absent. */
    fun list(prefix: String): List<String>
    /**
     * The store's clock as its last answer gave it (the HTTP `Date` header), with this phone's clock at that moment; null when the
     * store gives none (a phone folder). Read by [ShareLocal.clockOffset] so that this phone stamps its edits on the store's time.
     */
    fun serverClock(): ServerClock? = null
}

/** The store's time [server] read at this phone's time [local] (both epoch milliseconds). */
data class ServerClock(val server: Long, val local: Long)

/** What a pull brought: the merge result, the clear bytes of the attachments it downloaded by document id, and the paths of the packets it could not read. */
data class Pulled(val result: ShareResult, val pieces: Map<String, ByteArray>, val unreadable: List<String> = emptyList())

/**
 * Drives a shared profile through a [ShareTransport]: sends the pending ops, merges the other devices' packets, downloads every attachment.
 * [checked]: the hashes of the pieces already uploaded or found sound on the store by an earlier engine of this share (kept in
 * [ShareStatus.checkedPieces]), so a checkpoint does not download every PDF again to check it.
 */
class ShareEngine(private val transport: ShareTransport, private val key: ByteArray, checked: Set<String> = emptySet()) {
    private companion object {
        const val CHECKPOINT = "instantane"
        const val PACKETS = "paquets/"
        const val PIECES = "pieces/"
        const val PIECE_MISSING = "Pièce jointe absente du stockage."
        const val PACKET_REFUSED = "Paquet de synchronisation illisible."
        val DEVICE_FOLDER = Regex("""paquets/([0-9a-f]{16})/""")
    }

    private fun packetPath(device: String, number: Long) = PACKETS + device + "/" + number.toString().padStart(12, '0')
    private fun piecePath(sha256: String) = PIECES + sha256

    /** Hashes of the pieces uploaded, downloaded or found sound on the store: checked once per share, not at every push or checkpoint. */
    private val sound = HashSet(checked)

    /** The hashes of the pieces known whole on the store (those given at construction, plus those this engine uploaded, read or checked). */
    val checked: Set<String> get() = sound

    /**
     * Uploads the piece of [doc] unless the store already has it whole (pieces are named by their hash): a stored piece that does
     * not open or does not match its hash (a cut upload, a broken copy) is uploaded again.
     */
    private fun upload(space: String, doc: Document, readDocument: (Document) -> ByteArray) {
        if (doc.sha256 in sound) return
        val path = piecePath(doc.sha256)
        val stored = transport.get(path)
        if (stored == null || runCatching { ShareCrypto.openPiece(key, space, doc.sha256, stored) }.isFailure)
            transport.put(path, ShareCrypto.sealPiece(key, space, doc.sha256, readDocument(doc)), overwrite = true)
        sound += doc.sha256
    }

    /**
     * Sends `pending` as packet `nextPacket` of this device, after the piece of every document a non-delete op touches (creates, undos,
     * file changes), so a packet never names a missing piece. Returns [meta] with nothing pending and the next number; unchanged when
     * nothing is pending. A stored packet whose ops start `pending` (a retry after a lost reply, maybe with edits since) counts as sent
     * and only the rest goes into the next packet; one with other ops is refused; one that cannot be opened (a broken upload) is overwritten.
     */
    fun push(meta: ShareMeta, state: Snapshot, readDocument: (Document) -> ByteArray): ShareMeta {
        if (meta.pending.isEmpty()) return meta
        val touched = meta.pending.filter { it.row.startsWith("${RowKind.DOCUMENT.name}/") && it.field != "*" }.mapTo(HashSet()) { it.row.substringAfter('/') }
        state.documents.filter { it.profileId == meta.profileId && it.id in touched }.distinctBy { it.sha256 }.forEach { upload(meta.space, it, readDocument) }
        var next = meta
        while (true) {
            val path = packetPath(next.device, next.nextPacket)
            try {
                transport.put(path, ShareCrypto.seal(key, SharePacket(space = next.space, device = next.device, number = next.nextPacket, ops = next.pending)), overwrite = false)
                return next.copy(pending = emptyList(), nextPacket = next.nextPacket + 1)
            } catch (e: IllegalStateException) {
                // Sealing draws a fresh nonce, and `pending` only grows by appending: a lost reply leaves a stored prefix of it.
                val stored = transport.get(path) ?: throw e
                val sent = runCatching { ShareCrypto.open(key, stored, next.space, next.device, next.nextPacket) }.getOrNull()?.ops
                if (sent == null) {
                    transport.put(path, ShareCrypto.seal(key, SharePacket(space = next.space, device = next.device, number = next.nextPacket, ops = next.pending)), overwrite = true)
                    return next.copy(pending = emptyList(), nextPacket = next.nextPacket + 1)
                }
                if (sent.isEmpty() || sent.size > next.pending.size || next.pending.subList(0, sent.size) != sent) throw e
                next = next.copy(pending = next.pending.drop(sent.size), nextPacket = next.nextPacket + 1)
                if (next.pending.isEmpty()) return next
            }
        }
    }

    /**
     * Lists the device folders, then reads the new packets of every other device in sequence (from `applied + 1` up to the first
     * missing number), merges all their ops at once in stamp order, then downloads the piece of every document of the profile that
     * [hasPiece] (by hash) says is missing here. A packet that cannot be opened is a gap for its device only: that device stops
     * before it and its path goes to [Pulled.unreadable]. So does a missing packet that later packets of the same device follow (a
     * deleted file, a sync app that has not copied it yet): the device stops there, and the gap is told instead of being taken for
     * the end. A missing piece throws `IllegalStateException("Pièce jointe absente du stockage.")` and nothing of the pull is kept.
     * With [keep], each downloaded piece is handed to it (by hash) as soon as it is read and is not kept in [Pulled.pieces]: a
     * profile of many PDFs never sits whole in memory, and a retry finds the pieces [keep] stored ([hasPiece] then says so).
     * The caller writes the merged state to the vault WITHOUT running [ShareDiff.record] on it (see [ShareMerge.apply]).
     */
    fun pull(state: Snapshot, meta: ShareMeta, clock: ShareClock, keep: ((String, ByteArray) -> Unit)? = null, hasPiece: (String) -> Boolean): Pulled {
        val devices = transport.list(PACKETS).mapNotNull { DEVICE_FOLDER.matchEntire(it)?.groupValues?.get(1) }.filter { it != meta.device }.toSortedSet()
        val ops = ArrayList<ShareOp>()
        val applied = HashMap(meta.applied)
        val unreadable = ArrayList<String>()
        for (device in devices) {
            var n = (meta.applied[device] ?: 0) + 1
            while (true) {
                val path = packetPath(device, n)
                val bytes = transport.get(path)
                if (bytes == null) {
                    if (laterPacket(device, n)) unreadable += path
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
        val bytes = HashMap<String, ByteArray>()
        val pieces = LinkedHashMap<String, ByteArray>()
        val kept = HashSet<String>()
        for (doc in result.state.documents) {
            if (doc.profileId != meta.profileId || doc.sha256 in kept || hasPiece(doc.sha256)) continue
            if (keep != null) {
                val clear = read(meta.space, doc.sha256)
                try { keep(doc.sha256, clear) } finally { clear.fill(0) }
                kept += doc.sha256
            } else pieces[doc.id] = bytes.getOrPut(doc.sha256) { read(meta.space, doc.sha256) }
        }
        return Pulled(result, pieces, unreadable)
    }

    /** The clear bytes of the piece [sha256], checked against its hash ([ShareCrypto.openPiece]); a missing one throws. */
    private fun read(space: String, sha256: String): ByteArray {
        val sealed = transport.get(piecePath(sha256)) ?: throw IllegalStateException(PIECE_MISSING)
        return ShareCrypto.openPiece(key, space, sha256, sealed).also { sound += sha256 }
    }

    /** True when the folder of [device] holds a packet numbered above [missing]: [missing] is then a gap, not the end. */
    private fun laterPacket(device: String, missing: Long): Boolean {
        val folder = "$PACKETS$device/"
        return transport.list(folder).any { path -> path.removePrefix(folder).takeIf { name -> name.length == 12 && name.all(Char::isDigit) }?.toLong()?.let { it > missing } == true }
    }

    /**
     * Opens a new space for [profileId] on its first phone: one stamp per current field (no ops: the checkpoint carries the initial
     * state), this device as creator of every row, every piece uploaded, then the checkpoint written. [space] names the space in the
     * sealed files and must match the folder the transport writes to (in turnkey mode, the one whose public link was created).
     */
    fun start(state: Snapshot, profileId: String, device: String, clock: ShareClock, space: String = newId(), readDocument: (Document) -> ByteArray): ShareMeta {
        val rows = ShareRows.of(state, profileId)
        val stamps = LinkedHashMap<String, Stamp>()
        for ((row, fields) in rows) fields.keys.sorted().forEach { stamps["$row#$it"] = Stamp(clock.tick().toString()) }
        val meta = ShareMeta(space, profileId, device, stamps = stamps, creators = rows.keys.associate { it.toString() to device },
            clock = clock.latest?.toString().orEmpty())
        checkpoint(state, meta, readDocument)
        return meta
    }

    /**
     * Overwrites `instantane` with the shared profile's rows (and the cards the share knows out of the scope, see
     * [ShareRows.knownCards]) and [meta]'s merge state, after uploading every piece of the profile the store lacks or holds
     * broken (a phone may join before the next push); this device's own sent packets count as applied. The pieces already known
     * whole ([checked]) are not downloaded again, but the store is listed once and those it no longer holds are uploaded again.
     */
    fun checkpoint(state: Snapshot, meta: ShareMeta, readDocument: (Document) -> ByteArray) {
        // One listing: a piece known whole but gone from the store (a cleaned folder, a sync app that lost it) is uploaded again.
        val stored = transport.list(PIECES).mapTo(HashSet()) { it.removePrefix(PIECES) }
        sound.retainAll(stored)
        state.documents.filter { it.profileId == meta.profileId }.distinctBy { it.sha256 }.forEach { upload(meta.space, it, readDocument) }
        val applied = if (meta.nextPacket > 1) meta.applied + (meta.device to meta.nextPacket - 1) else meta.applied
        val scope = ShareRows.of(state, meta.profileId)
        val rows = (scope + ShareRows.knownCards(state, meta.profileId, scope, meta.stamps)).entries.associate { (k, v) -> k.toString() to v }
        val checkpoint = ShareCheckpoint(space = meta.space, profileId = meta.profileId, rows = rows, stamps = meta.stamps,
            tombstones = meta.tombstones, applied = applied, creators = meta.creators, devices = meta.devices, parked = meta.parked, quarantine = meta.quarantine)
        transport.put(CHECKPOINT, ShareCrypto.sealCheckpoint(key, checkpoint), overwrite = true)
    }

    /**
     * Joins [space] from this device: rebuilds the profile in [state] from `instantane` (empty when absent), every loaded stamp
     * observed by [clock], then pulls the newer packets and every piece that [hasPiece] says is missing here, each handed to [keep]
     * when given (see [pull]). A card of this phone only with the name of a shared card
     * merges into it ([ShareRows.withHomonymsMerged]): its details become pending ops of this phone. A checkpoint of another
     * profile, or one the vault refuses, throws `IllegalArgumentException("Paquet de synchronisation illisible.")`.
     */
    fun join(state: Snapshot, space: String, profileId: String, device: String, clock: ShareClock, keep: ((String, ByteArray) -> Unit)? = null, hasPiece: (String) -> Boolean = { false }): Pulled {
        val checkpoint = transport.get(CHECKPOINT)?.let { ShareCrypto.openCheckpoint(key, space, it) }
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
