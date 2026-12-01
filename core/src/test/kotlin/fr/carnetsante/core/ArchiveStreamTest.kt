package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.encodeToString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveStreamTest {
    private val password = "correct horse battery"
    private val profile = Profile("parent", "Alice Martin")
    private val small = pdf(40_000, 1)
    private val large = pdf(2_621_440, 2)
    private val documents = listOf(document("small", small), document("large", large))
    private val snapshot = Snapshot(profiles = listOf(profile), documents = documents)
    private val contents = mapOf("small" to small, "large" to large)

    private fun pdf(size: Int, seed: Int): ByteArray { val random = java.util.Random(seed.toLong()); return ByteArray(size).also { random.nextBytes(it); "%PDF-".toByteArray().copyInto(it) } }
    private fun document(id: String, bytes: ByteArray) = Document(id, "parent", "$id.pdf", Crypto.sha256(bytes), bytes.size.toLong())
    private fun backup(state: Snapshot = snapshot): ByteArray = ByteArrayOutputStream().also { out -> Archives.backup(state, { d -> contents.getValue(d.id).copyOf() }, password.toCharArray(), out) }.toByteArray()
    private fun restoreAll(bytes: ByteArray, secret: String = password): Pair<Snapshot, Map<String, ByteArray>> {
        val received = linkedMapOf<String, ByteArray>()
        val restored = Archives.restore(ByteArrayInputStream(bytes), secret.toCharArray()) { d, data -> received[d.id] = data }
        return restored to received
    }
    /** Byte ranges of each frame (length prefix included), after the 24-byte header. */
    private fun frames(bytes: ByteArray): List<IntRange> {
        val ranges = mutableListOf<IntRange>(); var at = 24
        while (at < bytes.size) { val length = ByteBuffer.wrap(bytes, at, 4).int; ranges += at until at + 4 + length; at += 4 + length }
        return ranges
    }
    /** The old in-memory CSBK0001 writer, kept to produce legacy files. */
    private fun legacyBackup(state: Snapshot, docs: Map<String, ByteArray>, secret: CharArray): ByteArray {
        val files = mutableMapOf("snapshot.json" to json.encodeToString(state).toByteArray())
        state.documents.forEach { files["documents/${it.id}.pdf"] = docs.getValue(it.id) }
        val zipped = zipFiles(files)
        val salt = Crypto.randomBytes(16); val key = Crypto.passwordKey(secret, salt)
        return "CSBK0001".toByteArray() + salt + Crypto.encrypt(key, zipped, "CSBK0001:${salt.joinToString("") { "%02x".format(it) }}")
    }

    @Test fun roundTripKeepsSnapshotAndDocuments() {
        val bytes = backup()
        assertTrue(frames(bytes).size >= 3, "the 2.5 MiB document spans several frames")
        val (restored, received) = restoreAll(bytes)
        assertEquals(snapshot, restored)
        assertEquals(setOf("small", "large"), received.keys)
        assertContentEquals(small, received.getValue("small")); assertContentEquals(large, received.getValue("large"))
    }
    @Test fun backupStartsWithTheNewMagicAndNeverHoldsClearText() {
        val bytes = backup()
        assertEquals("CSBK0002", bytes.copyOfRange(0, 8).decodeToString())
        assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("Alice Martin"))
        assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("snapshot.json"))
    }
    @Test(expected = javax.crypto.AEADBadTagException::class) fun wrongPassphraseIsRejected() { restoreAll(backup(), "another long passphrase") }
    @Test fun truncatedBackupIsRejected() {
        val bytes = backup(); val last = frames(bytes).last()
        assertFails { restoreAll(bytes.copyOfRange(0, last.first)) }
        assertFails { restoreAll(bytes.copyOfRange(0, bytes.size - 10)) }
        val second = frames(bytes)[1]
        assertFails { restoreAll(bytes.copyOfRange(0, second.last - 10)) }
    }
    @Test fun reorderedFramesAreRejected() {
        val bytes = backup(); val (_, one, two) = frames(bytes)
        val swapped = bytes.copyOfRange(0, one.first) + bytes.copyOfRange(two.first, two.last + 1) + bytes.copyOfRange(one.first, one.last + 1) + bytes.copyOfRange(two.last + 1, bytes.size)
        assertEquals(bytes.size, swapped.size)
        assertFails { restoreAll(swapped) }
    }
    @Test fun dataAfterFinalFrameIsRejected() {
        val bytes = backup()
        assertFails { restoreAll(bytes + byteArrayOf(0)) }
    }
    @Test fun documentMissingFromTheArchiveIsRejected() {
        val out = ByteArrayOutputStream()
        val frames = FrameOutputStream(out, password.toCharArray())
        try {
            ZipOutputStream(frames).also { zip ->
                zip.putNextEntry(ZipEntry("snapshot.json")); zip.write(json.encodeToString(snapshot).toByteArray()); zip.closeEntry()
                zip.putNextEntry(ZipEntry("documents/small.pdf")); zip.write(small); zip.closeEntry()
                zip.finish()
            }
            frames.finish()
        } finally { frames.close() }
        val error = assertFailsWith<IllegalArgumentException> { restoreAll(out.toByteArray()) }
        assertEquals("Pièce jointe manquante.", error.message)
    }
    @Test fun unexpectedEntryIsRejected() {
        val out = ByteArrayOutputStream()
        val frames = FrameOutputStream(out, password.toCharArray())
        try {
            ZipOutputStream(frames).also { zip ->
                zip.putNextEntry(ZipEntry("snapshot.json")); zip.write(json.encodeToString(Snapshot(profiles = listOf(profile))).toByteArray()); zip.closeEntry()
                zip.putNextEntry(ZipEntry("documents/small.pdf")); zip.write(small); zip.closeEntry()
                zip.finish()
            }
            frames.finish()
        } finally { frames.close() }
        val error = assertFailsWith<IllegalArgumentException> { restoreAll(out.toByteArray()) }
        assertEquals("Archive invalide.", error.message)
    }
    @Test fun oversizedManifestIsRefusedBeforeWriting() {
        val manifest = json.encodeToString(snapshot).toByteArray().size
        val out = ByteArrayOutputStream()
        val error = assertFailsWith<IllegalArgumentException> { Archives.backup(snapshot, { d -> contents.getValue(d.id).copyOf() }, password.toCharArray(), out, manifest - 1) }
        assertEquals("Sauvegarde impossible : le carnet dépasse 64 Mio hors pièces jointes.", error.message)
        assertEquals(0, out.size())
        // At the limit the backup is written, and the restore (which checks the same constant) accepts it.
        Archives.backup(snapshot, { d -> contents.getValue(d.id).copyOf() }, password.toCharArray(), out, manifest)
        assertEquals(snapshot, restoreAll(out.toByteArray()).first)
        assertTrue(manifest <= Archives.MAX_SNAPSHOT)
    }
    @Test fun legacyBackupStillRestores() {
        val bytes = legacyBackup(snapshot, contents, password.toCharArray())
        val (restored, received) = restoreAll(bytes)
        assertEquals(snapshot, restored)
        assertContentEquals(small, received.getValue("small")); assertContentEquals(large, received.getValue("large"))
    }
    @Test fun unknownHeaderIsRefused() {
        val error = assertFailsWith<IllegalArgumentException> { restoreAll("CSBK0003".toByteArray() + ByteArray(64)) }
        assertEquals("Sauvegarde invalide ou version incompatible.", error.message)
    }
    @Test fun shortPassphraseIsRefused() {
        val error = assertFailsWith<IllegalArgumentException> { Archives.backup(snapshot, { d -> contents.getValue(d.id).copyOf() }, "eleven char".toCharArray(), ByteArrayOutputStream()) }
        assertEquals("Utilisez une phrase secrète d'au moins 12 caractères.", error.message)
    }
}
