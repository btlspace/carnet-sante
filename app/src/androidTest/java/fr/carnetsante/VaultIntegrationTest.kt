package fr.carnetsante

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.core.*
import fr.carnetsante.storage.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import org.junit.*
import org.junit.runner.RunWith
import java.io.File
import org.junit.Assert.*

@RunWith(AndroidJUnit4::class)
class VaultIntegrationTest {
    @Test fun cancelledViewerDeletesItsDecryptedTemporaryFile() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ready = CompletableDeferred<File>()
        val job = launch {
            Documents.withTemporaryPdf(context, "%PDF-1.4\n".toByteArray()) { file -> ready.complete(file); awaitCancellation() }
        }
        val file = ready.await()
        assertTrue(file.exists())
        job.cancelAndJoin()
        assertFalse(file.exists())
    }
    @Test fun summaryPdfRendersEverySection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val entries = (1..60).map { i ->
            val input = when (i % 4) {
                0 -> ClinicalInput(Category.ALLERGY, "Allergie $i", "2010", details = mapOf("reaction" to "Urticaire"))
                1 -> ClinicalInput(Category.TREATMENT, "Traitement $i", "2026-01-01", details = mapOf("status" to "active", "dose" to "1 comprimé"))
                2 -> ClinicalInput(Category.LAB, "Bilan $i", "2026-%02d-10".format(i % 12 + 1), results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200")))
                else -> ClinicalInput(Category.VACCINE, "Vaccin $i", "2025-10-20")
            }
            Clinical.create("p", input, id = "e$i")
        }
        val state = Snapshot(profiles = listOf(Profile("p", "Camille", birthDate = "1980-03-12")), entries = entries)
        val bytes = Documents.blocksPdf(SummaryDoc.blocks(state, Selection("p"), java.time.LocalDate.now()), context)
        assertEquals("%PDF", String(bytes, 0, 4, Charsets.ISO_8859_1))
        val file = File(context.cacheDir, "summary-test-${System.nanoTime()}.pdf").apply { writeBytes(bytes) }
        try {
            android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { assertTrue(it.pageCount >= 2) }
        } finally { file.delete() }
    }
    @Test fun encryptedRepositoryRoundTripAndProfileIsolation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "vault-test-${System.nanoTime()}").apply { mkdirs() }
        val key = Crypto.randomKey()
        try {
            val repo = VaultRepository(context, root, key)
            repo.open()
            repo.update { it.copy(profiles = listOf(Profile("adult", "Sensitive Person"), Profile("child", "Child"))) }
            repo.close()
            assertFalse(File(root, "vault.db").readBytes().toString(Charsets.ISO_8859_1).contains("Sensitive Person"))
            val reopened = VaultRepository(context, root, key)
            reopened.open()
            assertEquals(2, reopened.state.value.profiles.size)
            reopened.update { it.deleteProfile("adult") }
            assertEquals("Child", reopened.state.value.profiles.single().name)
            reopened.close()
        } finally { root.deleteRecursively(); key.fill(0) }
    }
    /** Directory cards (practitioners, medications with their stock) are written by the targeted write and survive a lock. */
    @Test fun directorySurvivesReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "vault-test-${System.nanoTime()}").apply { mkdirs() }
        val key = Crypto.randomKey()
        try {
            val repo = VaultRepository(context, root, key)
            repo.open()
            repo.update { it.copy(profiles = listOf(Profile("adult", "Adult"))) }
            repo.update { Directory.save(it, DirectoryItem("p1", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405")) }
            repo.update { Directory.save(it, DirectoryItem("m1", DirectoryKind.MEDICATION, "Doliprane", profileId = "adult", form = "comprimé",
                stock = listOf(StockEvent("s1", "2026-12-01T08:00:00+01:00", 16.0)))) }
            repo.close()
            val reopened = VaultRepository(context, root, key)
            reopened.open()
            assertEquals(setOf("p1", "m1"), reopened.state.value.directory.map { it.id }.toSet())
            assertEquals(16.0, reopened.state.value.directory.single { it.id == "m1" }.stock.single().quantity, 0.0)
            // Deleting the profile removes its medication from the database too: otherwise the next opening would refuse it.
            reopened.update { Directory.delete(it, "p1").deleteProfile("adult") }
            reopened.close()
            val third = VaultRepository(context, root, key)
            third.open()
            assertTrue(third.state.value.directory.isEmpty())
            third.close()
        } finally { root.deleteRecursively(); key.fill(0) }
    }
    /**
     * Every kind of data, written by the targeted write one change at a time, reads back the same after the vault is closed:
     * profiles, records, a PDF, dossiers and links, directory cards, Health Connect settings and pending deletions.
     */
    @Test fun everyKindOfDataSurvivesReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "vault-test-${System.nanoTime()}").apply { mkdirs() }
        val key = Crypto.randomKey()
        try {
            val repo = VaultRepository(context, root, key)
            repo.open()
            repo.update { it.copy(profiles = listOf(Profile("adult", "Adult"), Profile("child", "Child"))) }
            repo.update { s -> s.copy(profiles = s.profiles.map { if (it.id == "adult") it.copy(name = "Adulte", birthDate = "1980-03-12") else it }) }
            repo.update { it.copy(entries = it.entries + Clinical.create("adult", ClinicalInput(Category.ALLERGY, "Pénicilline", "2010"), id = "allergy")) }
            repo.update { it.copy(entries = it.entries + Clinical.create("child", ClinicalInput(Category.VACCINE, "ROR", "2025-10-20"), id = "vaccine")) }
            repo.addPdf("adult", ClinicalInput(Category.EXAM, "Radio", "2026-11-02"), "radio.pdf", "%PDF-1.4\n%%EOF\n".toByteArray())
            repo.update { it.copy(dossiers = it.dossiers + Dossier("d1", "adult", "Genou")) }
            repo.update { it.link("d1", "allergy") }
            repo.update { Directory.save(it, DirectoryItem("p1", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405")) }
            repo.update { Directory.save(it, DirectoryItem("m1", DirectoryKind.MEDICATION, "Doliprane", profileId = "adult", form = "comprimé",
                stock = listOf(StockEvent("s1", "2026-12-01T08:00:00+01:00", 16.0)))) }
            repo.update { it.copy(sync = it.sync.copy(profileId = "adult", readTypes = setOf("Weight"), lastSync = "2026-12-01T08:00:00Z")) }
            repo.update { it.copy(pendingDeletes = listOf(PendingDelete("adult", "Weight", "old"))) }
            val before = repo.state.value
            repo.close()
            val reopened = VaultRepository(context, root, key)
            reopened.open()
            val after = reopened.state.value
            assertEquals(before.profiles.toSet(), after.profiles.toSet()); assertEquals(before.entries.toSet(), after.entries.toSet())
            assertEquals(before.documents.toSet(), after.documents.toSet()); assertEquals(before.dossiers.toSet(), after.dossiers.toSet())
            assertEquals(before.links.toSet(), after.links.toSet()); assertEquals(before.directory.toSet(), after.directory.toSet())
            assertEquals(before.sync, after.sync); assertEquals(before.pendingDeletes, after.pendingDeletes)
            val pdf = after.documents.single()
            assertEquals("%PDF-1.4\n%%EOF\n", reopened.readDocument(pdf.id, "adult").decodeToString())
            reopened.close()
        } finally { root.deleteRecursively(); key.fill(0) }
    }
    @Test fun targetedWritesSurviveReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "vault-test-${System.nanoTime()}").apply { mkdirs() }
        val key = Crypto.randomKey()
        fun entry(id: String, title: String) = Entry(id = id, profileId = "adult", category = Category.MEASURE, title = title, date = "2026-11-17",
            resource = kotlinx.serialization.json.buildJsonObject { put("resourceType", kotlinx.serialization.json.JsonPrimitive("Observation")) })
        try {
            val repo = VaultRepository(context, root, key)
            repo.open()
            repo.update { it.copy(profiles = listOf(Profile("adult", "Adult"), Profile("child", "Child")), entries = listOf(entry("e1", "Poids"), entry("e2", "Tension")),
                dossiers = listOf(Dossier("d1", "adult", "Suivi")), links = listOf(Link("d1", "e1"), Link("d1", "e2"))) }
            repo.update { it.copy(entries = it.entries + entry("e3", "Pouls")) }
            repo.update { s -> s.copy(entries = s.entries.map { if (it.id == "e1") it.copy(title = "Poids révisé", version = 2) else it }) }
            repo.update { it.deleteEntry("e2") }
            repo.update { it.copy(sync = it.sync.copy(lastSync = "2026-12-01T08:00:00Z")) }
            val before = repo.state.value
            repo.close()
            val reopened = VaultRepository(context, root, key)
            reopened.open()
            val after = reopened.state.value
            assertEquals(before.entries.toSet(), after.entries.toSet()); assertEquals(before.links.toSet(), after.links.toSet())
            assertEquals(before.dossiers.toSet(), after.dossiers.toSet()); assertEquals(before.profiles.toSet(), after.profiles.toSet())
            assertEquals(before.sync, after.sync)
            assertEquals(setOf(Link("d1", "e1")), after.links.toSet()); assertEquals("Poids révisé", after.entries.single { it.id == "e1" }.title)
            reopened.close()
        } finally { root.deleteRecursively(); key.fill(0) }
    }
}
