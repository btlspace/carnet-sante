package fr.carnetsante.core

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** JSON of the share formats (packets, checkpoints, invitations): unknown keys are skipped, so a newer phone's additions stay readable. */
internal val shareJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** The ops of one device, numbered from 1 with no gap; the unit uploaded to the store. */
@Serializable
data class SharePacket(val format: Int = 1, val space: String, val device: String, val number: Long, val ops: List<ShareOp>)

/** The merged state of a shared profile at some point, for a phone that joins without replaying every packet. */
@Serializable
data class ShareCheckpoint(
    val format: Int = 1,
    val space: String,
    val profileId: String,
    val rows: Map<String, Map<String, JsonElement>>,
    val stamps: Map<String, Stamp>,
    val tombstones: Map<String, Tombstone>,
    val applied: Map<String, Long>,
    val creators: Map<String, String>,
    val devices: Map<String, String>,
    /** Edits waiting for their row's create. */
    val parked: List<ShareOp> = emptyList(),
    /** Refused ops still retried at each apply (a dependency may arrive later): a joiner must keep retrying them too. */
    val quarantine: List<ShareOp> = emptyList(),
)

/** One send of a device inside its journal (format 2): the same number and ops as a [SharePacket]. */
@Serializable
data class JournalPacket(val number: Long, val ops: List<ShareOp>)

/** A documents file of a device (format 2) as its journal lists it: its name, the hashes it holds, the clear size of its pieces. */
@Serializable
data class JournalPack(val name: String, val pieces: List<String>, val size: Long)

/**
 * The journal of one device (format 2, file `journal-{device}`), the only file it rewrites at each send: its name, the packets of the
 * other devices it has merged ([applied]), its sends still needed ([packets], numbered as in format 1; [since] is the first number it
 * wrote in this format, the ones below are in `paquets/`), the number of its next send ([next]) and its documents files ([packs]).
 */
@Serializable
data class ShareJournal(
    val format: Int = 2,
    val space: String,
    val device: String,
    val name: String = "",
    val since: Long = 1,
    val next: Long = 1,
    val applied: Map<String, Long> = emptyMap(),
    val packets: List<JournalPacket> = emptyList(),
    val packs: List<JournalPack> = emptyList(),
    /** When the device last wrote it (its wall clock): a journal left alone for long no longer holds back the others' trimming. */
    val written: Long = 0,
)

/**
 * The notice a phone leaves in a space it closed when it removed a phone (rule 55, file `avis`, sealed with the space's key): who
 * closed it ([device], named [name]), when ([at], its wall clock) and the devices it removed. Every other file of the space is then
 * erased; the phones still syncing there read it and stop.
 */
@Serializable
data class ShareNotice(val format: Int = 2, val space: String, val device: String, val name: String, val at: Long, val removed: Set<String>)

/** Seals and opens what goes to the file store: gzip, then AES-256-GCM bound to the object's name, so a renamed or foreign object is refused. */
object ShareCrypto {
    private const val PACKET_REFUSED = "Paquet de synchronisation illisible."
    private const val PIECE_REFUSED = "Pièce jointe de synchronisation illisible."

    fun seal(key: ByteArray, packet: SharePacket): ByteArray =
        Crypto.encrypt(key, gzip(shareJson.encodeToString(SharePacket.serializer(), packet).toByteArray(Charsets.UTF_8)), packetContext(packet.space, packet.device, packet.number))

    fun open(key: ByteArray, bytes: ByteArray, space: String, device: String, number: Long): SharePacket = refuse(PACKET_REFUSED) {
        val packet = shareJson.decodeFromString(SharePacket.serializer(), String(gunzip(Crypto.decrypt(key, bytes, packetContext(space, device, number))), Charsets.UTF_8))
        require(packet.format == 1 && packet.space == space && packet.device == device && packet.number == number)
        packet
    }

    fun sealPiece(key: ByteArray, space: String, sha256: String, bytes: ByteArray): ByteArray = Crypto.encrypt(key, gzip(bytes), pieceContext(space, sha256))

    fun openPiece(key: ByteArray, space: String, sha256: String, bytes: ByteArray): ByteArray = refuse(PIECE_REFUSED) {
        val clear = gunzip(Crypto.decrypt(key, bytes, pieceContext(space, sha256)))
        require(Crypto.sha256(clear) == sha256)
        clear
    }

    fun sealCheckpoint(key: ByteArray, checkpoint: ShareCheckpoint): ByteArray =
        Crypto.encrypt(key, gzip(shareJson.encodeToString(ShareCheckpoint.serializer(), checkpoint).toByteArray(Charsets.UTF_8)), checkpointContext(checkpoint.space))

    fun openCheckpoint(key: ByteArray, space: String, bytes: ByteArray): ShareCheckpoint = refuse(PACKET_REFUSED) {
        val checkpoint = shareJson.decodeFromString(ShareCheckpoint.serializer(), String(gunzip(Crypto.decrypt(key, bytes, checkpointContext(space))), Charsets.UTF_8))
        require(checkpoint.format == 1 && checkpoint.space == space)
        checkpoint
    }

    fun sealJournal(key: ByteArray, journal: ShareJournal): ByteArray =
        Crypto.encrypt(key, gzip(shareJson.encodeToString(ShareJournal.serializer(), journal).toByteArray(Charsets.UTF_8)), journalContext(journal.space, journal.device))

    fun openJournal(key: ByteArray, space: String, device: String, bytes: ByteArray): ShareJournal = refuse(PACKET_REFUSED) {
        val journal = shareJson.decodeFromString(ShareJournal.serializer(), String(gunzip(Crypto.decrypt(key, bytes, journalContext(space, device))), Charsets.UTF_8))
        require(journal.format == 2 && journal.space == space && journal.device == device)
        journal
    }

    /** The archive (format 2): a [ShareCheckpoint] of format 2, under its own name. */
    fun sealArchive(key: ByteArray, archive: ShareCheckpoint): ByteArray =
        Crypto.encrypt(key, gzip(shareJson.encodeToString(ShareCheckpoint.serializer(), archive.copy(format = 2)).toByteArray(Charsets.UTF_8)), archiveContext(archive.space))

    fun openArchive(key: ByteArray, space: String, bytes: ByteArray): ShareCheckpoint = refuse(PACKET_REFUSED) {
        val archive = shareJson.decodeFromString(ShareCheckpoint.serializer(), String(gunzip(Crypto.decrypt(key, bytes, archiveContext(space))), Charsets.UTF_8))
        require(archive.format == 2 && archive.space == space)
        archive
    }

    /**
     * A documents file (format 2) named [name]: the clear bytes of each piece by hash, framed (`CSD2`, count, then hash, length and
     * bytes for each), gzipped and sealed under its name.
     */
    fun sealDocuments(key: ByteArray, space: String, name: String, pieces: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        java.io.DataOutputStream(GZIPOutputStream(out)).use { data ->
            data.writeInt(DOCUMENTS_MAGIC)
            data.writeInt(pieces.size)
            for ((sha, bytes) in pieces) { data.writeUTF(sha); data.writeInt(bytes.size); data.write(bytes) }
        }
        return Crypto.encrypt(key, out.toByteArray(), documentsContext(space, name))
    }

    /** Opens what [sealDocuments] sealed as [name] of [space]; every piece is checked against its hash. */
    fun openDocuments(key: ByteArray, space: String, name: String, bytes: ByteArray): Map<String, ByteArray> = refuse(PIECE_REFUSED) {
        val pieces = LinkedHashMap<String, ByteArray>()
        java.io.DataInputStream(GZIPInputStream(Crypto.decrypt(key, bytes, documentsContext(space, name)).inputStream())).use { data ->
            require(data.readInt() == DOCUMENTS_MAGIC)
            repeat(data.readInt()) {
                val sha = data.readUTF()
                val size = data.readInt()
                require(size >= 0)
                val clear = ByteArray(size).also { data.readFully(it) }
                require(Crypto.sha256(clear) == sha)
                pieces[sha] = clear
            }
        }
        pieces
    }

    fun sealNotice(key: ByteArray, notice: ShareNotice): ByteArray =
        Crypto.encrypt(key, gzip(shareJson.encodeToString(ShareNotice.serializer(), notice).toByteArray(Charsets.UTF_8)), noticeContext(notice.space))

    fun openNotice(key: ByteArray, space: String, bytes: ByteArray): ShareNotice = refuse(PACKET_REFUSED) {
        val notice = shareJson.decodeFromString(ShareNotice.serializer(), String(gunzip(Crypto.decrypt(key, bytes, noticeContext(space))), Charsets.UTF_8))
        require(notice.format == 2 && notice.space == space)
        notice
    }

    private const val DOCUMENTS_MAGIC = 0x43534432   // "CSD2"

    private fun journalContext(space: String, device: String) = "share/v2/$space/journal/$device"
    private fun archiveContext(space: String) = "share/v2/$space/archive"
    private fun noticeContext(space: String) = "share/v2/$space/avis"
    private fun documentsContext(space: String, name: String) = "share/v2/$space/documents/$name"
    private fun packetContext(space: String, device: String, number: Long) = "share/v1/$space/paquet/$device/$number"
    private fun pieceContext(space: String, sha256: String) = "share/v1/$space/piece/$sha256"
    private fun checkpointContext(space: String) = "share/v1/$space/instantane"

    /** Any failure (GCM tag, gzip, JSON, mismatch) becomes the same user-facing refusal, without leaking which one. */
    private inline fun <T> refuse(message: String, block: () -> T): T = try { block() } catch (e: Exception) { throw IllegalArgumentException(message) }

    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
    private fun gunzip(bytes: ByteArray): ByteArray = GZIPInputStream(bytes.inputStream()).use { it.readBytes() }
}
