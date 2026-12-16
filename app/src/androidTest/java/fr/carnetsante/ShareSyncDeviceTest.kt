package fr.carnetsante

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.core.*
import fr.carnetsante.share.VaultSharePort
import fr.carnetsante.storage.VaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The store of one space in memory, shared by the two phones of a test (the contract of [ShareTransport]). */
private class MemoryStore : ShareTransport {
    private val files = ConcurrentHashMap<String, ByteArray>()

    @Synchronized override fun put(path: String, bytes: ByteArray, overwrite: Boolean) {
        val old = files[path]
        if (old != null && !overwrite) { check(old.contentEquals(bytes)) { "Ce paquet existe déjà sur le stockage." }; return }
        files[path] = bytes.copyOf()
    }

    override fun get(path: String): ByteArray? = files[path]?.copyOf()

    override fun list(prefix: String): List<String> = files.keys.filter { it.startsWith(prefix) }.map { path ->
        val rest = path.removePrefix(prefix)
        if ('/' in rest) prefix + rest.substringBefore('/') + "/" else path
    }.distinct().sorted()
}

/**
 * Two phones, each with its real vault (SQLCipher, encrypted files) in a temp folder, sync one shared profile through the runner
 * and [VaultSharePort], as the app does; the store is in memory. Runner calls run on `Dispatchers.IO`, as in the app.
 */
@RunWith(AndroidJUnit4::class)
class ShareSyncDeviceTest {
    /** A hang fails the test that hangs, with its stack, instead of stalling the whole device job. */
    @get:Rule val timeout: Timeout = Timeout.seconds(90)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "share-sync-test-${System.nanoTime()}").apply { mkdirs() }
    private val keys = mutableListOf<ByteArray>()
    private val stores = ConcurrentHashMap<String, MemoryStore>()
    private val pdf = "%PDF-1.4\n% partage entre deux telephones\n%%EOF\n".toByteArray()
    private val owner = ShareTarget(
        "webdav", "https://nc.example/remote.php/dav/files/lea/Carnet%20sant%C3%A9", "lea", "app-pw", ShareAccess.OWNER,
        "https://nc.example", ShareLink("https://nc.example/public.php/dav/files/AbCd1234/", "link-pw"), "42",
    )

    @After fun cleanUp() { root.deleteRecursively(); keys.forEach { it.fill(0) } }

    private suspend fun phone(name: String): VaultRepository {
        val key = Crypto.randomKey().also { keys += it }
        return VaultRepository(context, File(root, name), key.copyOf()).also { it.open() }
    }

    /** The runner of [repo]: every target of a space reaches the same in-memory store. */
    private fun runner(repo: VaultRepository) = ShareRunner(VaultSharePort(repo), { _, space -> stores.getOrPut(space) { MemoryStore() } })

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun record(title: String) = Clinical.create("p", ClinicalInput(Category.EXAM, title, "2026-11-02"))

    @Test fun twoPhonesExchangeARecordAndItsPdf() = runBlocking {
        val a = phone("a"); val b = phone("b")
        try {
            a.update { it.copy(profiles = listOf(Profile("p", "Sam"))) }
            val ra = runner(a); val rb = runner(b)
            val share = io { ra.create("p", owner, "Téléphone de Léa") }
            val invite = ShareInvite.decode(share.invite("Sam").encode())
            io { rb.join(invite, "Téléphone de Sam") }
            assertEquals(listOf("p"), b.state.value.profiles.map { it.id })

            val entry = record("Radio du genou")
            a.saveEntry(entry, listOf("radio.pdf" to pdf.copyOf()), null, null)
            assertEquals("", io { ra.sync("p") }.error)
            assertEquals("", io { rb.sync("p") }.error)

            val sent = a.state.value.entries.single { it.id == entry.id }
            val received = b.state.value.entries.single { it.id == entry.id }
            assertEquals(sent.title, received.title)
            assertEquals(sent.attachmentIds, received.attachmentIds)
            val doc = b.state.value.documents.single { it.id == received.attachmentIds.single() }
            assertArrayEquals(pdf, b.readDocument(doc.id, "p"))
        } finally { a.close(); b.close() }
    }

    @Test fun receivedDocumentWithKnownHashGetsItsFile() = runBlocking {
        val a = phone("a"); val b = phone("b")
        try {
            a.update { it.copy(profiles = listOf(Profile("p", "Sam"))) }
            // B already holds the same PDF, in a record of another profile: the pull does not download it.
            b.update { it.copy(profiles = listOf(Profile("q", "Lou"))) }
            b.addPdf("q", ClinicalInput(Category.EXAM, "Radio", "2026-10-01"), "radio.pdf", pdf.copyOf())
            val ra = runner(a); val rb = runner(b)
            val share = io { ra.create("p", owner, "Téléphone de Léa") }
            io { rb.join(ShareInvite.decode(share.invite("Sam").encode()), "Téléphone de Sam") }

            val entry = record("Radio du genou")
            a.saveEntry(entry, listOf("radio.pdf" to pdf.copyOf()), null, null)
            assertEquals("", io { ra.sync("p") }.error)
            assertEquals("", io { rb.sync("p") }.error)

            val received = b.state.value.entries.single { it.id == entry.id }
            val doc = b.state.value.documents.single { it.id == received.attachmentIds.single() }
            assertNotEquals(b.state.value.documents.single { it.profileId == "q" }.id, doc.id)
            assertArrayEquals(pdf, b.readDocument(doc.id, "p"))
            b.close()
            // The copied file is the document's own: it still opens after a reopen.
            val reopened = VaultRepository(context, File(root, "b"), keys[1].copyOf()).also { it.open() }
            try { assertArrayEquals(pdf, reopened.readDocument(doc.id, "p")) } finally { reopened.close() }
        } finally { a.close(); b.close() }
    }

    @Test fun keyOnlyInviteJoinsWithOwnAccess() = runBlocking {
        val a = phone("a"); val b = phone("b")
        try {
            a.update { it.copy(profiles = listOf(Profile("p", "Sam"))) }
            val ra = runner(a); val rb = runner(b)
            val share = io { ra.create("p", ShareTarget("webdav", "https://dav.example/lea", "lea", "pw-lea"), "Téléphone de Léa") }
            val text = share.invite("Sam").encode()
            val invite = ShareInvite.decode(text)
            assertNull(invite.link)
            assertFalse(String(java.util.Base64.getUrlDecoder().decode(text.substringAfterLast(':')), Charsets.UTF_8).contains("pw-lea"))

            val joined = io { rb.join(invite, "Téléphone de Sam", own = ShareTarget("webdav", "https://dav.example/sam", "sam", "pw-sam")) }
            assertEquals(ShareAccess.OWN, joined.target.access)
            val entry = record("Bilan sanguin")
            a.update { it.copy(entries = it.entries + entry) }
            assertEquals("", io { ra.sync("p") }.error)
            assertEquals("", io { rb.sync("p") }.error)
            assertEquals("Bilan sanguin", b.state.value.entries.single { it.id == entry.id }.title)
        } finally { a.close(); b.close() }
    }
}
