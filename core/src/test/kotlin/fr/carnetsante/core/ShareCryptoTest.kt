package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class ShareCryptoTest {
    private val key = Crypto.randomKey()
    private val packet = SharePacket(space = "s", device = "0123456789abcdef", number = 3, ops = listOf(
        ShareOp("PROFILE/a", "name", JsonPrimitive("Camille Dupont-Lefèvre"), "0001-0123456789abcdef"),
        ShareOp("ENTRY/e", "notes", JsonPrimitive("valeur-secrète-éàü"), "0002-0123456789abcdef", prev = "0001-0123456789abcdef"),
    ))

    private fun refused(message: String, block: () -> Unit) = assertEquals(message, assertFailsWith<IllegalArgumentException> { block() }.message)

    @Test fun packetRoundTrip() {
        val sealed = ShareCrypto.seal(key, packet)
        assertEquals(packet, ShareCrypto.open(key, sealed, "s", "0123456789abcdef", 3))
    }

    @Test fun renamedPacketIsRefused() {
        val sealed = ShareCrypto.seal(key, packet)
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(key, sealed, "s", "0123456789abcdef", 4) }
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(key, sealed, "s", "fedcba9876543210", 3) }
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(key, sealed, "other", "0123456789abcdef", 3) }
    }

    @Test fun mismatchedContentIsRefusedEvenWithValidSeal() {
        // Sealed under the context of number 4 but carrying number 3 inside.
        val clear = java.io.ByteArrayOutputStream().also { out -> java.util.zip.GZIPOutputStream(out).use { it.write(json.encodeToString(SharePacket.serializer(), packet).toByteArray()) } }.toByteArray()
        val forged = Crypto.encrypt(key, clear, "share/v1/s/paquet/0123456789abcdef/4")
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(key, forged, "s", "0123456789abcdef", 4) }
    }

    @Test fun unknownFormatIsRefused() {
        val sealed = ShareCrypto.seal(key, packet.copy(format = 2))
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(key, sealed, "s", "0123456789abcdef", 3) }
    }

    @Test fun wrongKeyIsRefused() {
        val sealed = ShareCrypto.seal(key, packet)
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(Crypto.randomKey(), sealed, "s", "0123456789abcdef", 3) }
    }

    @Test fun tamperedAndGarbageBytesAreRefused() {
        val sealed = ShareCrypto.seal(key, packet)
        val tampered = sealed.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() }
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(key, tampered, "s", "0123456789abcdef", 3) }
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(key, ByteArray(3), "s", "0123456789abcdef", 3) }
        refused("Paquet de synchronisation illisible.") { ShareCrypto.open(key, ByteArray(0), "s", "0123456789abcdef", 3) }
    }

    @Test fun packetWithUnknownFieldIsRead() {
        val tree = json.encodeToJsonElement(SharePacket.serializer(), packet).jsonObject
        val ops = JsonArray(tree.getValue("ops").jsonArray.map { JsonObject(it.jsonObject + ("auteur" to JsonPrimitive("Lou"))) })
        val newer = JsonObject(tree + ("ops" to ops) + ("compression" to JsonPrimitive("zstd")))
        val clear = java.io.ByteArrayOutputStream().also { out -> java.util.zip.GZIPOutputStream(out).use { it.write(newer.toString().toByteArray()) } }.toByteArray()
        assertEquals(packet, ShareCrypto.open(key, Crypto.encrypt(key, clear, "share/v1/s/paquet/0123456789abcdef/3"), "s", "0123456789abcdef", 3))
        val cp = JsonObject(json.encodeToJsonElement(ShareCheckpoint.serializer(), checkpoint).jsonObject + ("nouveau" to JsonPrimitive(1)))
        val cpClear = java.io.ByteArrayOutputStream().also { out -> java.util.zip.GZIPOutputStream(out).use { it.write(cp.toString().toByteArray()) } }.toByteArray()
        assertEquals(checkpoint, ShareCrypto.openCheckpoint(key, "s", Crypto.encrypt(key, cpClear, "share/v1/s/instantane")))
    }

    @Test fun pieceRoundTrip() {
        val clear = "contenu de la pièce".toByteArray()
        val hash = Crypto.sha256(clear)
        val sealed = ShareCrypto.sealPiece(key, "s", hash, clear)
        assertContentEquals(clear, ShareCrypto.openPiece(key, "s", hash, sealed))
    }

    @Test fun pieceHashIsChecked() {
        val clear = "contenu".toByteArray()
        val other = Crypto.sha256("autre".toByteArray())
        // Sealed under the wrong hash: AAD matches the name it is opened under, but the content hash does not.
        val sealed = ShareCrypto.sealPiece(key, "s", other, clear)
        refused("Pièce jointe de synchronisation illisible.") { ShareCrypto.openPiece(key, "s", other, sealed) }
        // Renamed: opened under a different hash than it was sealed with.
        val hash = Crypto.sha256(clear)
        val good = ShareCrypto.sealPiece(key, "s", hash, clear)
        refused("Pièce jointe de synchronisation illisible.") { ShareCrypto.openPiece(key, "s", other, good) }
        refused("Pièce jointe de synchronisation illisible.") { ShareCrypto.openPiece(Crypto.randomKey(), "s", hash, good) }
    }

    private val checkpoint = ShareCheckpoint(
        space = "s", profileId = "a",
        rows = mapOf("PROFILE/a" to mapOf("name" to JsonPrimitive("Camille"))),
        stamps = mapOf("PROFILE/a#name" to Stamp("0001-0123456789abcdef")),
        tombstones = mapOf("ENTRY/x" to Tombstone("0003-0123456789abcdef", mapOf("notes" to "0002-0123456789abcdef"), mapOf("notes" to JsonPrimitive("n")))),
        applied = mapOf("0123456789abcdef" to 3L), creators = mapOf("PROFILE/a" to "0123456789abcdef"), devices = mapOf("0123456789abcdef" to "Téléphone"),
        parked = listOf(ShareOp("ENTRY/y", "notes", JsonPrimitive("v"), "0004-0123456789abcdef")),
        quarantine = listOf(ShareOp("ENTRY/q", "entry", JsonPrimitive("bad"), "0005-0123456789abcdef")),
    )

    @Test fun checkpointRoundTrip() {
        val sealed = ShareCrypto.sealCheckpoint(key, checkpoint)
        assertEquals(checkpoint, ShareCrypto.openCheckpoint(key, "s", sealed))
        assertEquals(emptyList(), ShareCheckpoint(space = "s", profileId = "a", rows = emptyMap(), stamps = emptyMap(), tombstones = emptyMap(), applied = emptyMap(), creators = emptyMap(), devices = emptyMap()).parked)
    }

    @Test fun checkpointIsBoundToItsSpaceAndKey() {
        val sealed = ShareCrypto.sealCheckpoint(key, checkpoint)
        refused("Paquet de synchronisation illisible.") { ShareCrypto.openCheckpoint(key, "other", sealed) }
        refused("Paquet de synchronisation illisible.") { ShareCrypto.openCheckpoint(Crypto.randomKey(), "s", sealed) }
        val mismatched = ShareCrypto.sealCheckpoint(key, checkpoint.copy(space = "t"))
        refused("Paquet de synchronisation illisible.") { ShareCrypto.openCheckpoint(key, "s", mismatched) }
    }

    @Test fun sealedBytesHoldNoClearText() {
        val name = "Camille Dupont-Lefèvre"; val value = "valeur-secrète-éàü"
        val sealed = ShareCrypto.seal(key, packet)
        val text = String(sealed, Charsets.ISO_8859_1)
        for (secret in listOf(name, value)) {
            val raw = secret.toByteArray(Charsets.UTF_8)
            assertFalse(text.contains(String(raw, Charsets.ISO_8859_1)), "raw bytes of $secret")
            assertFalse(String(sealed, Charsets.UTF_8).contains(secret), "utf-8 text of $secret")
        }
        val cp = ShareCrypto.sealCheckpoint(key, checkpoint)
        assertFalse(String(cp, Charsets.ISO_8859_1).contains("Camille"))
        val piece = ShareCrypto.sealPiece(key, "s", Crypto.sha256(value.toByteArray()), value.toByteArray())
        assertFalse(String(piece, Charsets.ISO_8859_1).contains(String(value.toByteArray(), Charsets.ISO_8859_1)))
    }
}
