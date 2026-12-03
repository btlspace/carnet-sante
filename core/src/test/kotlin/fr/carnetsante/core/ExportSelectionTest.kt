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
    @Test fun provenanceIsNotImportedAsARecord() {
        val docs = mapOf("doc-a" to pdfA)
        val bundle = Fhir.export(state, Selection("a"), docs)
        assertTrue(bundle.toString().contains("\"resourceType\":\"Provenance\""))
        val first = Fhir.apply(Snapshot(profiles = listOf(a)), Fhir.preview(bundle.toString()), mapOf("Patient/a" to "a")).validate()
        assertEquals(listOf("lab-a", "measure-a"), first.entries.map { it.title }.sorted())
        // Each round trip gives the same records, never one more.
        val second = Fhir.apply(Snapshot(profiles = listOf(a)), Fhir.preview(Fhir.export(first, Selection("a"), first.documents.associate { it.id to pdfA }).toString()), mapOf("Patient/a" to "a")).validate()
        assertEquals(listOf("lab-a", "measure-a"), second.entries.map { it.title }.sorted())
    }
    @Test fun zipLeavesOutThePdfOfARecordNoLongerLinked() {
        // The measure came in a file linked to the lab report, and the link was removed since: its stale extension remains.
        val stale = buildJsonObject { put("url", Fhir.RELATED_RECORD); putJsonObject("valueReference") { put("reference", "DiagnosticReport/lab-a") } }
        val vault = state.copy(entries = state.entries.map { if (it.id == "measure-a") it.copy(resource = JsonObject(it.resource + ("extension" to buildJsonArray { add(stale) }))) else it }).validate()
        val selection = Selection("a", category = Category.MEASURE)
        assertEquals(emptySet(), vault.attachmentIds(selection))
        val names = mutableListOf<String>()
        java.util.zip.ZipInputStream(Exports.zip(vault, selection, mapOf("doc-a" to pdfA)).inputStream()).use { zip -> generateSequence { zip.nextEntry }.forEach { names += it.name } }
        assertTrue(names.none { it.startsWith("documents/") }, names.toString())
    }
    @Test fun categoriesSetNarrowsTheSelection() {
        assertEquals(setOf(Category.LAB), state.select(Selection("a", categories = setOf(Category.LAB))).map { it.category }.toSet())
        assertEquals(state.select(Selection("a")), state.select(Selection("a", categories = null)))
    }
    @Test fun roundTripReattachesPdfWithoutDuplicate() {
        val pdf = "%PDF-1.4\nordonnance".toByteArray()
        val visit = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03", practitioner = "Dr Durand")).copy(attachmentIds = listOf("doc-visit"))
        val vault = state.copy(entries = state.entries + visit, documents = state.documents + doc("doc-visit", "a", pdf)).validate()
        val bundle = Fhir.export(vault, Selection("a"), mapOf("doc-a" to pdfA, "doc-visit" to pdf))
        fun reimport(into: Snapshot): Snapshot {
            val preview = Fhir.preview(bundle.toString())
            return Fhir.apply(into, preview, mapOf(preview.patients.single().key to "a")).validate()
        }
        // Into an empty vault: the consultation comes back with its PDF, and no document record is made of it.
        val fresh = reimport(Snapshot(profiles = listOf(a)))
        val encounter = fresh.entries.single { it.resource.text("resourceType") == "Encounter" }
        assertTrue(fresh.entries.none { it.resource.text("resourceType") == "DocumentReference" })
        assertEquals(listOf(Crypto.sha256(pdf)), encounter.attachmentIds.map { id -> fresh.documents.single { it.id == id }.sha256 })
        assertEquals(2, fresh.documents.size)
        // Into the vault it came from: the PDF already stored is reused, not stored twice.
        val same = reimport(vault)
        val again = same.entries.single { it.resource.text("resourceType") == "Encounter" && it.source == Source.FHIR }
        assertEquals(listOf("doc-visit"), again.attachmentIds)
        assertEquals(vault.documents, same.documents)
        assertTrue(same.entries.none { it.resource.text("resourceType") == "DocumentReference" })
        // Exported again, the reimported consultation still carries its PDF.
        val twice = Fhir.export(fresh, Selection("a"), fresh.documents.associate { it.id to if (it.sha256 == Crypto.sha256(pdf)) pdf else pdfA })
        val related = twice.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "DocumentReference" }
        assertEquals("Encounter/${encounter.id}", related.obj("context").array("related").single().jsonObject.text("reference"))
    }
    @Test fun relatedDocumentWithoutItsRecordStaysADocument() {
        val pdf = "%PDF-1.4\nexterne".toByteArray()
        val raw = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                add(buildJsonObject { putJsonObject("resource") { put("resourceType", "Patient"); put("id", "p"); putJsonArray("name") { add(buildJsonObject { put("text", "Alice") }) } } })
                add(buildJsonObject { putJsonObject("resource") {
                    put("resourceType", "DocumentReference"); put("id", "scan-doc-1"); put("status", "current")
                    putJsonObject("subject") { put("reference", "Patient/p") }
                    putJsonArray("content") { add(buildJsonObject { putJsonObject("attachment") { put("contentType", "application/pdf"); put("url", "Binary/b1"); put("title", "scan.pdf") } }) }
                    putJsonObject("context") { putJsonArray("related") { add(buildJsonObject { put("reference", "Encounter/absent") }) } }
                } })
                add(buildJsonObject { putJsonObject("resource") { put("resourceType", "Binary"); put("id", "b1"); put("contentType", "application/pdf"); put("data", java.util.Base64.getEncoder().encodeToString(pdf)) } })
            }
        }
        val preview = Fhir.preview(raw.toString())
        val imported = Fhir.apply(Snapshot(profiles = listOf(a)), preview, mapOf("Patient/p" to "a")).validate()
        val scan = imported.entries.single()
        assertEquals("DocumentReference", scan.resource.text("resourceType"))
        assertEquals(1, scan.attachmentIds.size)
    }
    private val visitPdf = "%PDF-1.4\nvisite".toByteArray()
    /** A DocumentReference as [Fhir.export] writes a consultation's PDF, changed by [extra]. */
    private fun related(id: String, binary: String = "b1", extra: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
        put("resourceType", "DocumentReference"); put("id", id); put("status", "current")
        putJsonObject("subject") { put("reference", "Patient/p") }
        putJsonArray("content") { add(buildJsonObject { putJsonObject("attachment") { put("contentType", "application/pdf"); put("url", "Binary/$binary"); put("title", "$binary.pdf") } }) }
        putJsonObject("context") { putJsonArray("related") { add(buildJsonObject { put("reference", "Encounter/visit") }) } }
        extra()
    }
    /** Imports a file with Alice, her consultation, [references] and the PDFs [binaries]. */
    private fun importVisit(vararg references: JsonObject, binaries: Map<String, ByteArray> = mapOf("b1" to visitPdf), into: Snapshot = Snapshot(profiles = listOf(a)), replaceConflicts: Boolean = false): Snapshot {
        val raw = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                fun resource(r: JsonObject) = add(buildJsonObject { put("resource", r) })
                resource(buildJsonObject { put("resourceType", "Patient"); put("id", "p"); putJsonArray("name") { add(buildJsonObject { put("text", "Alice") }) } })
                resource(buildJsonObject { put("resourceType", "Encounter"); put("id", "visit"); put("status", "finished"); putJsonObject("class") { put("code", "AMB") }; putJsonObject("subject") { put("reference", "Patient/p") } })
                references.forEach(::resource)
                binaries.forEach { (id, bytes) -> resource(buildJsonObject { put("resourceType", "Binary"); put("id", id); put("contentType", "application/pdf"); put("data", java.util.Base64.getEncoder().encodeToString(bytes)) }) }
            }
        }
        return Fhir.apply(into, Fhir.preview(raw.toString()), mapOf("Patient/p" to "a"), replaceConflicts).validate()
    }
    private fun Snapshot.visit() = entries.single { it.resource.text("resourceType") == "Encounter" }
    private fun Snapshot.documentEntries() = entries.filter { it.resource.text("resourceType") == "DocumentReference" }

    @Test fun relatedDocumentWithMoreThanOurExportStaysADocument() {
        val extras: List<JsonObjectBuilder.() -> Unit> = listOf(
            { put("description", "Courrier du cardiologue") },
            { putJsonObject("type") { put("text", "Courrier") } },
            { putJsonArray("category") { add(buildJsonObject { put("text", "Correspondance") }) } },
            { putJsonArray("author") { add(buildJsonObject { put("display", "Dr Durand") }) } },
            { put("date", "2026-11-03T10:00:00+01:00") },
            { put("status", "superseded") },
        )
        extras.forEach { extra ->
            val state = importVisit(related("visit-doc-1", extra = extra))
            assertEquals(1, state.documentEntries().single().attachmentIds.size)
            assertTrue(state.visit().attachmentIds.isEmpty())
        }
        // A detail inside the attachment or the context is kept too.
        val creation = importVisit(related("visit-doc-1").let { r ->
            val item = r.array("content").single().jsonObject
            JsonObject(r + ("content" to buildJsonArray { add(JsonObject(item + ("attachment" to JsonObject(item.obj("attachment") + ("creation" to JsonPrimitive("2026-11-03")))))) }))
        })
        assertEquals(1, creation.documentEntries().size)
        val period = importVisit(related("visit-doc-1") { putJsonObject("context") { putJsonArray("related") { add(buildJsonObject { put("reference", "Encounter/visit") }) }; putJsonObject("period") { put("start", "2026-11-03") } } })
        assertEquals(1, period.documentEntries().size)
        // Exactly what the export writes is folded into the consultation.
        val plain = importVisit(related("visit-doc-1"))
        assertTrue(plain.documentEntries().isEmpty())
        assertEquals(1, plain.visit().attachmentIds.size)
    }
    @Test fun relatedDocumentWithoutItsBinaryStaysADocument() {
        val state = importVisit(related("visit-doc-1"), binaries = emptyMap())
        assertEquals(1, state.documentEntries().size)
        assertTrue(state.visit().attachmentIds.isEmpty())
        assertTrue(state.documents.isEmpty())
    }
    @Test fun twoRelatedDocumentsAttachEachPdfOnce() {
        val other = "%PDF-1.4\nresultats".toByteArray()
        val state = importVisit(related("visit-doc-1"), related("visit-doc-2", "b2"), related("visit-doc-3"), binaries = mapOf("b1" to visitPdf, "b2" to other))
        assertTrue(state.documentEntries().isEmpty())
        assertEquals(listOf(visitPdf, other).map { Crypto.sha256(it) }, state.visit().attachmentIds.map { id -> state.documents.single { it.id == id }.sha256 })
        assertEquals(2, state.documents.size)
    }
    @Test fun malformedContextKeepsTheDocument() {
        val contexts: List<JsonObjectBuilder.() -> Unit> = listOf(
            { put("context", "Encounter/visit") },
            { putJsonObject("context") { put("related", "Encounter/visit") } },
            { putJsonObject("context") { putJsonArray("related") { add(JsonPrimitive("Encounter/visit")) } } },
            { putJsonObject("context") { putJsonArray("related") { add(buildJsonObject { put("reference", 5) }) } } },
            { putJsonObject("context") { putJsonArray("related") { add(buildJsonObject { putJsonObject("reference") { put("reference", "Encounter/visit") } }) } } },
            { putJsonObject("context") { putJsonArray("related") { } } },
        )
        contexts.forEach { context ->
            val state = importVisit(related("visit-doc-1", extra = context))
            assertEquals(1, state.documentEntries().single().attachmentIds.size)
            assertTrue(state.visit().attachmentIds.isEmpty())
        }
    }
    @Test fun pdfAddedToAnUnchangedRecordIsReimportedOnce() {
        val other = "%PDF-1.4\nresultats".toByteArray()
        val first = importVisit(related("visit-doc-1"))
        // The source vault gave the consultation a second PDF: its resource is unchanged, only a DocumentReference is new.
        val both = mapOf("b1" to visitPdf, "b2" to other)
        listOf(false, true).forEach { replace ->
            val second = importVisit(related("visit-doc-1"), related("visit-doc-2", "b2"), binaries = both, into = first, replaceConflicts = replace)
            val visit = second.visit()
            assertEquals(listOf(visitPdf, other).map { Crypto.sha256(it) }, visit.attachmentIds.map { id -> second.documents.single { it.id == id }.sha256 })
            assertEquals(first.visit().version + 1, visit.version)
            assertEquals(first.visit().id, visit.id)
            assertEquals(2, second.documents.size)
            assertTrue(second.documentEntries().isEmpty())
            // The same file again changes nothing, not even the version.
            assertEquals(second, importVisit(related("visit-doc-1"), related("visit-doc-2", "b2"), binaries = both, into = second, replaceConflicts = replace))
        }
        // A PDF already on the record, sent under another Binary, is not attached twice.
        assertEquals(first, importVisit(related("visit-doc-1", "b9"), binaries = mapOf("b9" to visitPdf), into = first))
    }
    @Test fun relatedDocumentOfADossierStaysADocumentInIt() {
        val folder = buildJsonObject {
            put("resourceType", "List"); put("id", "genou"); put("status", "current"); put("mode", "working"); put("title", "Genou")
            putJsonObject("subject") { put("reference", "Patient/p") }
            putJsonArray("entry") { add(buildJsonObject { putJsonObject("item") { put("reference", "DocumentReference/visit-doc-1") } }) }
        }
        val state = importVisit(related("visit-doc-1"), folder)
        val scan = state.documentEntries().single()
        assertEquals(1, scan.attachmentIds.size)
        assertTrue(state.visit().attachmentIds.isEmpty())
        assertEquals(listOf(scan.id), state.links.filter { l -> state.dossiers.single { it.title == "Genou" }.id == l.dossierId }.map { it.entryId })
        // Our export lists the record in its dossier, never the DocumentReference of its PDF.
        val visit = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03")).copy(attachmentIds = listOf("doc-visit"))
        val vault = state.copy(entries = state.entries + visit, documents = state.documents + doc("doc-visit", "a", visitPdf), dossiers = listOf(Dossier("f", "a", "Cœur")), links = listOf(Link("f", visit.id))).validate()
        val list = Fhir.export(vault, Selection("a", dossierId = "f"), mapOf("doc-visit" to visitPdf)).array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "List" }
        assertEquals(listOf("Encounter/${visit.id}"), list.array("entry").map { it.jsonObject.obj("item").text("reference") })
    }
}
