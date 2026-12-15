package fr.carnetsante.core

import kotlinx.serialization.json.JsonElement

/** The file store a space lives in (WebDAV, a folder…): three blocking calls on paths relative to the space's root. */
interface ShareTransport {
    /** Stores [bytes] at [path]; without [overwrite], an existing path with other bytes throws `IllegalStateException("Ce paquet existe déjà sur le stockage.")` and the same bytes are a no-op. */
    fun put(path: String, bytes: ByteArray, overwrite: Boolean)
    /** The bytes at [path], or null when absent. */
    fun get(path: String): ByteArray?
    /** The full paths starting with [prefix]. */
    fun list(prefix: String): List<String>
}

/** What a pull brought: the merge result and the clear bytes of the attachments it downloaded, by document id. */
data class Pulled(val result: ShareResult, val pieces: Map<String, ByteArray>)

/** Drives a shared profile through a [ShareTransport]: sends the pending ops, merges the other devices' packets, downloads every attachment. */
class ShareEngine(private val transport: ShareTransport, private val key: ByteArray) {
    private companion object {
        const val CHECKPOINT = "instantane"
        const val PACKETS = "paquets/"
        const val PIECE_MISSING = "Pièce jointe absente du stockage."
        val PACKET_PATH = Regex("""paquets/([0-9a-f]{16})/(\d{12})""")
    }

    private fun packetPath(device: String, number: Long) = PACKETS + device + "/" + number.toString().padStart(12, '0')
    private fun piecePath(sha256: String) = "pieces/$sha256"

    /** Uploads the piece of [doc] unless the store already has it (pieces are named by their hash). */
    private fun upload(space: String, doc: Document, readDocument: (Document) -> ByteArray) {
        val path = piecePath(doc.sha256)
        if (transport.get(path) == null) transport.put(path, ShareCrypto.sealPiece(key, space, doc.sha256, readDocument(doc)), overwrite = true)
    }

    /**
     * Sends `pending` as packet `nextPacket` of this device, after the piece of every document a non-delete op touches (creates, undos,
     * file changes), so a packet never names a missing piece. Returns [meta] with nothing pending and the next number; unchanged when
     * nothing is pending. A stored packet whose ops start `pending` (a retry after a lost reply, maybe with edits since) counts as sent
     * and only the rest goes into the next packet; one with other ops is refused.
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
                val sent = transport.get(path)?.let { runCatching { ShareCrypto.open(key, it, next.space, next.device, next.nextPacket) }.getOrNull() }?.ops
                if (sent.isNullOrEmpty() || sent.size > next.pending.size || next.pending.subList(0, sent.size) != sent) throw e
                next = next.copy(pending = next.pending.drop(sent.size), nextPacket = next.nextPacket + 1)
                if (next.pending.isEmpty()) return next
            }
        }
    }

    /**
     * Gathers the new packets of every other device (from `applied + 1` up to the first missing number), merges all their ops at once
     * in stamp order, then downloads the piece of every document of the profile that [hasPiece] (by hash) says is missing here.
     * A missing piece throws `IllegalStateException("Pièce jointe absente du stockage.")` and nothing of the pull is kept.
     */
    fun pull(state: Snapshot, meta: ShareMeta, clock: ShareClock, hasPiece: (String) -> Boolean): Pulled {
        val listed = transport.list(PACKETS).mapNotNull { PACKET_PATH.matchEntire(it) }
            .map { it.groupValues[1] to it.groupValues[2].toLong() }.filter { it.first != meta.device }
        val ops = ArrayList<ShareOp>()
        val applied = HashMap(meta.applied)
        for ((device, numbers) in listed.groupBy({ it.first }, { it.second }).toSortedMap()) {
            val present = numbers.toHashSet()
            var n = (meta.applied[device] ?: 0) + 1
            while (n in present) {
                val bytes = transport.get(packetPath(device, n)) ?: break
                ops += ShareCrypto.open(key, bytes, meta.space, device, n).ops
                applied[device] = n++
            }
        }
        val merged = ShareMerge.apply(state, meta, ops.sortedBy { it.at }, clock)
        val result = merged.copy(meta = merged.meta.copy(applied = applied))
        val bytes = HashMap<String, ByteArray>()
        val pieces = LinkedHashMap<String, ByteArray>()
        for (doc in result.state.documents) {
            if (doc.profileId != meta.profileId || hasPiece(doc.sha256)) continue
            pieces[doc.id] = bytes.getOrPut(doc.sha256) {
                val sealed = transport.get(piecePath(doc.sha256)) ?: throw IllegalStateException(PIECE_MISSING)
                ShareCrypto.openPiece(key, meta.space, doc.sha256, sealed)
            }
        }
        return Pulled(result, pieces)
    }

    /**
     * Opens a new space for [profileId] on its first phone: one stamp per current field (no ops: the checkpoint carries the initial
     * state), this device as creator of every row, every piece uploaded, then the checkpoint written.
     */
    fun start(state: Snapshot, profileId: String, device: String, clock: ShareClock, readDocument: (Document) -> ByteArray): ShareMeta {
        val rows = ShareRows.of(state, profileId)
        val stamps = LinkedHashMap<String, Stamp>()
        for ((row, fields) in rows) fields.keys.sorted().forEach { stamps["$row#$it"] = Stamp(clock.tick().toString()) }
        val meta = ShareMeta(newId(), profileId, device, stamps = stamps, creators = rows.keys.associate { it.toString() to device },
            clock = clock.latest?.toString().orEmpty())
        checkpoint(state, meta, readDocument)
        return meta
    }

    /**
     * Overwrites `instantane` with the shared profile's rows and [meta]'s merge state, after uploading every piece of the profile the
     * store lacks (a phone may join before the next push); this device's own sent packets count as applied.
     */
    fun checkpoint(state: Snapshot, meta: ShareMeta, readDocument: (Document) -> ByteArray) {
        state.documents.filter { it.profileId == meta.profileId }.distinctBy { it.sha256 }.forEach { upload(meta.space, it, readDocument) }
        val applied = if (meta.nextPacket > 1) meta.applied + (meta.device to meta.nextPacket - 1) else meta.applied
        val rows = ShareRows.of(state, meta.profileId).entries.associate { (k, v) -> k.toString() to v }
        val checkpoint = ShareCheckpoint(space = meta.space, profileId = meta.profileId, rows = rows, stamps = meta.stamps,
            tombstones = meta.tombstones, applied = applied, creators = meta.creators, devices = meta.devices, parked = meta.parked)
        transport.put(CHECKPOINT, ShareCrypto.sealCheckpoint(key, checkpoint), overwrite = true)
    }

    /**
     * Joins [space] from this device: rebuilds the profile in [state] from `instantane` (empty when absent), every loaded stamp
     * observed by [clock], then pulls the newer packets and every piece. A checkpoint of another profile throws
     * `IllegalArgumentException("Paquet de synchronisation illisible.")`.
     */
    fun join(state: Snapshot, space: String, profileId: String, device: String, clock: ShareClock): Pulled {
        val checkpoint = transport.get(CHECKPOINT)?.let { ShareCrypto.openCheckpoint(key, space, it) }
        var meta = ShareMeta(space, profileId, device)
        var joined = state
        if (checkpoint != null) {
            require(checkpoint.profileId == profileId) { "Paquet de synchronisation illisible." }
            (checkpoint.stamps.values.map { it.at } + checkpoint.tombstones.values.map { it.at }).forEach { clock.observe(Hlc.parse(it)) }
            val rows: Map<RowKey, Map<String, JsonElement>> = checkpoint.rows.mapKeys { RowKey.parse(it.key) }
            joined = ShareRows.into(state, profileId, rows)
            meta = meta.copy(stamps = checkpoint.stamps, tombstones = checkpoint.tombstones, applied = checkpoint.applied, creators = checkpoint.creators,
                devices = checkpoint.devices, parked = checkpoint.parked, clock = clock.latest?.toString().orEmpty())
        }
        return pull(joined, meta, clock) { false }
    }
}
