package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class ExportSelectionTest {
    private val a = Profile("a", "Alice")
    private val b = Profile("b", "Lou")
    private val pdfA = "%PDF-1.4\nalice".toByteArray()
    private val pdfB = "%PDF-1.4\nlou".toByteArray()
    private fun doc(id: String, profile: String, bytes: ByteArray) = Document(id, profile, "$id.pdf", Crypto.sha256(bytes), bytes.size.toLong())
    private fun entry(id: String, profile: String, category: Category, resourceType: String, attachments: List<String> = emptyList()) = Entry(
        id = id, profileId = profile, category = category, title = id, date = "2026-11-17", attachmentIds = attachments,
        resource = buildJsonObject { put("resourceType", resourceType); put("status", "final"); putJsonObject("code") { put("text", id) } }
    )
    private val state = Snapshot(
        profiles = listOf(a, b),
        entries = listOf(entry("lab-a", "a", Category.LAB, "DiagnosticReport", listOf("doc-a")), entry("measure-a", "a", Category.MEASURE, "Observation"), entry("lab-b", "b", Category.LAB, "DiagnosticReport", listOf("doc-b"))),
        documents = listOf(doc("doc-a", "a", pdfA), doc("doc-b", "b", pdfB))
    ).validate()

    @Test fun onlyAttachmentsOfTheSelectionAreListed() {
        assertEquals(setOf("doc-a"), state.attachmentIds(Selection("a")))
        assertEquals(emptySet<String>(), state.attachmentIds(Selection("a", category = Category.MEASURE)))
    }
    @Test fun fhirAndZipExportsNeedOnlyTheSelectedDocuments() {
        val documents = mapOf("doc-a" to pdfA)          // doc-b is deliberately absent
        Fhir.export(state, Selection("a"), documents)   // must not throw
        val zip = Exports.zip(state, Selection("a"), documents)
        assertTrue(zip.isNotEmpty())
    }
    @Test fun documentsOfEntriesReferencedFromOutsideTheSelectionAreExported() {
        val pdfScan = "%PDF-1.4\nscan".toByteArray()
        val scan = entry("scan", "a", Category.DOCUMENT, "DocumentReference", listOf("doc-scan"))
        val report = entry("lab-ref", "a", Category.LAB, "DiagnosticReport").let { e ->
            e.copy(resource = JsonObject(e.resource + ("result" to buildJsonArray { add(buildJsonObject { put("reference", "DocumentReference/scan") }) })))
        }
        val linked = state.copy(entries = state.entries + scan + report, documents = state.documents + doc("doc-scan", "a", pdfScan)).validate()
        val selection = Selection("a", categories = setOf(Category.LAB))
        val ids = linked.attachmentIds(selection)
        assertEquals(setOf("doc-a", "doc-scan"), ids)
        val documents = mapOf("doc-a" to pdfA, "doc-scan" to pdfScan, "doc-b" to pdfB).filterKeys { it in ids }
        val bundle = Fhir.export(linked, selection, documents)   // must not throw
        val binaries = bundle.array("entry").map { it.jsonObject.obj("resource") }.filter { it.text("resourceType") == "Binary" }.map { it.text("id") }
        assertEquals(setOf("doc-a", "doc-scan"), binaries.toSet())
        val names = mutableListOf<String>()
        java.util.zip.ZipInputStream(Exports.zip(linked, selection, documents).inputStream()).use { zip -> generateSequence { zip.nextEntry }.forEach { names += it.name } }
        assertTrue("documents/doc-a.pdf" in names)
        assertTrue("documents/doc-scan.pdf" in names)
    }
    @Test fun categoriesSetNarrowsTheSelection() {
        assertEquals(setOf(Category.LAB), state.select(Selection("a", categories = setOf(Category.LAB))).map { it.category }.toSet())
        assertEquals(state.select(Selection("a")), state.select(Selection("a", categories = null)))
    }
}
