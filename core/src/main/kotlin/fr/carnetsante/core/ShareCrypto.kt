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

    private fun packetContext(space: String, device: String, number: Long) = "share/v1/$space/paquet/$device/$number"
    private fun pieceContext(space: String, sha256: String) = "share/v1/$space/piece/$sha256"
    private fun checkpointContext(space: String) = "share/v1/$space/instantane"

    /** Any failure (GCM tag, gzip, JSON, mismatch) becomes the same user-facing refusal, without leaking which one. */
    private inline fun <T> refuse(message: String, block: () -> T): T = try { block() } catch (e: Exception) { throw IllegalArgumentException(message) }

    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
    private fun gunzip(bytes: ByteArray): ByteArray = GZIPInputStream(bytes.inputStream()).use { it.readBytes() }
}
