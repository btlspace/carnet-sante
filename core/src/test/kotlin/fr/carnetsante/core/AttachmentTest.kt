package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*
import ca.uhn.fhir.context.FhirContext
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator
import java.util.Base64

class AttachmentTest {
    private fun entry(id: String, docs: List<String>, profile: String = "a", refs: Map<String, String> = emptyMap()) = Entry(
        id = id, profileId = profile, category = Category.EXAM, title = id, attachmentIds = docs, attachmentReferences = refs,
        resource = buildJsonObject { put("resourceType", "DiagnosticReport") }
    )
    private val d1 = Document("d1", "a", "compte-rendu.pdf", "h1", 10)
    private val d2 = Document("d2", "a", "image.pdf", "h2", 20)
    private val state = Snapshot(
        profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")), documents = listOf(d1, d2),
        entries = listOf(entry("e1", listOf("d1", "d2")), entry("e2", listOf("d1"))),
        dossiers = listOf(Dossier("f1", "a", "Genou"), Dossier("f2", "a", "Dos"), Dossier("g1", "b", "Lou")),
        links = listOf(Link("f1", "e1")),
    ).validate()

    @Test fun detachKeepsDocumentUsedElsewhere() {
        val next = state.detach("e1", "d1")
        assertEquals(listOf("d2"), next.entries.single { it.id == "e1" }.attachmentIds)
        assertEquals(listOf("d1"), next.entries.single { it.id == "e2" }.attachmentIds)
        assertEquals(listOf("d1", "d2"), next.documents.map { it.id })
    }
    @Test fun detachDropsUnusedDocument() {
        val next = state.detach("e1", "d2")
        assertEquals(listOf("d1"), next.entries.single { it.id == "e1" }.attachmentIds)
        assertEquals(listOf("d1"), next.documents.map { it.id })
    }
    @Test fun detachClearsAttachmentReference() {
        val withRef = state.copy(entries = state.entries.map { if (it.id == "e1") it.copy(attachmentReferences = mapOf("Binary/x" to "d2", "Binary/y" to "d1")) else it }).validate()
        val next = withRef.detach("e1", "d2")
        assertEquals(mapOf("Binary/y" to "d1"), next.entries.single { it.id == "e1" }.attachmentReferences)
    }
    @Test fun putEntryAppendsNewAndKnownDocumentsOnce() {
        val d3 = Document("d3", "a", "ordonnance.pdf", "h3", 30)
        val next = state.putEntry(entry("e2", listOf("d1")), listOf(d1, d3, d3))
        assertEquals(listOf("d1", "d3"), next.entries.single { it.id == "e2" }.attachmentIds)
        assertEquals(listOf("d1", "d2", "d3"), next.documents.map { it.id })
        assertEquals(state.links, next.links)
    }
    @Test fun putEntryWithoutDossiersKeepsItsLinks() {
        val next = state.putEntry(entry("e1", listOf("d1", "d2")).copy(title = "Revu"))
        assertEquals("Revu", next.entries.single { it.id == "e1" }.title)
        assertEquals(listOf(Link("f1", "e1")), next.links)
    }
    @Test fun putEntryReplacesItsLinksByDossiersOfItsProfile() {
        val next = state.putEntry(entry("e1", listOf("d1", "d2")), dossierIds = setOf("f2", "g1", "inconnu"))
        assertEquals(listOf(Link("f2", "e1")), next.links)
        assertEquals(emptyList(), state.putEntry(entry("e1", listOf("d1", "d2")), dossierIds = emptySet()).links)
    }
    @Test fun putEntryAddsANewEntry() {
        val next = state.putEntry(entry("e3", emptyList()), dossierIds = setOf("f1"))
        assertEquals(listOf("e1", "e2", "e3"), next.entries.map { it.id })
        assertEquals(setOf(Link("f1", "e1"), Link("f1", "e3")), next.links.toSet())
    }
    @Test fun detachOfAnUnknownEntryFails() {
        assertEquals("Élément introuvable.", assertFailsWith<IllegalArgumentException> { state.detach("absent", "d1") }.message)
    }
    @Test fun detachOfAPdfTheEntryDoesNotHaveChangesNothing() {
        assertEquals(state, state.detach("e2", "d2"))
    }
    @Test fun detachCountsAsARevision() {
        assertEquals(2, state.detach("e1", "d2").entries.single { it.id == "e1" }.version)
    }

    private val pdfs = (1..4).associate { "scan-$it.pdf" to "%PDF-1.4\nscan $it".toByteArray() }
    private fun attachment(name: String) = buildJsonObject {
        put("contentType", "application/pdf"); put("title", name); put("data", Base64.getEncoder().encodeToString(pdfs.getValue(name)))
    }
    /** A file with a scanned document of two PDFs and a report presenting two PDFs, imported in Alice's carnet. */
    private fun imported(): Snapshot {
        val bundle = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                add(buildJsonObject { putJsonObject("resource") { put("resourceType", "Patient"); put("id", "p"); putJsonArray("name") { add(buildJsonObject { put("text", "Alice") }) } } })
                add(buildJsonObject { putJsonObject("resource") {
                    put("resourceType", "DocumentReference"); put("id", "scan"); put("status", "current"); put("date", "2026-11-17T09:00:00+01:00")
                    putJsonObject("subject") { put("reference", "Patient/p") }
                    putJsonArray("content") { listOf("scan-1.pdf", "scan-2.pdf").forEach { n -> add(buildJsonObject { put("attachment", attachment(n)) }) } }
                } })
                add(buildJsonObject { putJsonObject("resource") {
                    put("resourceType", "DiagnosticReport"); put("id", "irm"); put("status", "final"); put("effectiveDateTime", "2026-11-17")
                    putJsonObject("code") { put("text", "IRM du genou") }; putJsonObject("subject") { put("reference", "Patient/p") }
                    putJsonArray("presentedForm") { add(attachment("scan-3.pdf")); add(attachment("scan-4.pdf")) }
                } })
            }
        }
        val preview = Fhir.preview(bundle.toString())
        return Fhir.apply(Snapshot(profiles = listOf(Profile("a", "Alice"))), preview, mapOf(preview.patients.single().key to "a")).validate()
    }
    private fun docId(s: Snapshot, name: String) = s.documents.single { it.name == name }.id
    private fun exported(s: Snapshot): JsonObject {
        val bytes = s.documents.associate { d -> d.id to pdfs.getValue(d.name) }
        return Fhir.export(s, Selection("a"), bytes)
    }
    private fun titles(bundle: JsonObject, type: String): List<String> {
        val r = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == type }
        return if (type == "DocumentReference") r.array("content").map { it.jsonObject.obj("attachment").text("title") } else r.array("presentedForm").map { it.jsonObject.text("title") }
    }
    @Test fun exportAfterDetachNoLongerListsThePdfAndStaysValid() {
        val state = imported()
        assertEquals(listOf("scan-1.pdf", "scan-2.pdf"), titles(exported(state), "DocumentReference"))
        val scan = state.entries.single { it.resource.text("resourceType") == "DocumentReference" }
        val report = state.entries.single { it.resource.text("resourceType") == "DiagnosticReport" }
        val next = state.detach(scan.id, docId(state, "scan-1.pdf")).detach(report.id, docId(state, "scan-3.pdf"))
        assertEquals(listOf("scan-2.pdf", "scan-4.pdf").map { docId(state, it) }.toSet(), next.documents.map { it.id }.toSet())
        val bundle = exported(next)
        assertEquals(listOf("scan-2.pdf"), titles(bundle, "DocumentReference"))
        assertEquals(listOf("scan-4.pdf"), titles(bundle, "DiagnosticReport"))
        val context = FhirContext.forR4()
        val result = context.newValidator().registerValidatorModule(FhirInstanceValidator(context)).validateWithResult(bundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
        // The file reads back with the remaining PDFs only.
        assertEquals(setOf("scan-2.pdf", "scan-4.pdf"), Fhir.preview(bundle.toString()).binaries.values.map { b -> pdfs.entries.single { it.value.contentEquals(b) }.key }.toSet())
    }
    @Test fun theOnlyPdfOfADocumentIsNotDetached() {
        val state = imported()
        val scan = state.entries.single { it.resource.text("resourceType") == "DocumentReference" }
        val one = state.detach(scan.id, docId(state, "scan-1.pdf"))
        val error = assertFailsWith<IllegalArgumentException> { one.detach(scan.id, docId(state, "scan-2.pdf")) }
        assertEquals("Supprimez le document pour retirer son seul PDF.", error.message)
        // A report keeps working without any PDF.
        val report = state.entries.single { it.resource.text("resourceType") == "DiagnosticReport" }
        val bare = state.detach(report.id, docId(state, "scan-3.pdf")).detach(report.id, docId(state, "scan-4.pdf"))
        assertTrue(titles(exported(bare), "DiagnosticReport").isEmpty())
    }
}
