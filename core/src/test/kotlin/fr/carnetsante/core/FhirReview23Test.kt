package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64

/** The import and export points of the full review of 23 December 2026 (B27, B28, B29, B32). */
class FhirReview23Test {
    private val pdf = "%PDF-1.4\nun compte rendu fictif assez long pour que le base64 passe la ligne".toByteArray()

    private fun bundle(vararg resources: JsonObject) = buildJsonObject {
        put("resourceType", "Bundle"); put("type", "collection")
        putJsonArray("entry") { resources.forEach { r -> add(buildJsonObject { put("resource", r) }) } }
    }.toString()

    private fun binary(id: String, data: String) = buildJsonObject {
        put("resourceType", "Binary"); put("id", id); put("contentType", "application/pdf"); put("data", data)
    }

    private fun report(id: String, patient: String, binary: String) = buildJsonObject {
        put("resourceType", "DiagnosticReport"); put("id", id); put("status", "final")
        putJsonObject("code") { put("text", "Compte rendu $id") }
        putJsonObject("subject") { put("reference", "Patient/$patient") }
        putJsonArray("presentedForm") { add(buildJsonObject { put("contentType", "application/pdf"); put("url", "Binary/$binary"); put("title", "$id.pdf") }) }
    }

    private fun patient(id: String, name: String) = buildJsonObject { put("resourceType", "Patient"); put("id", id); putJsonArray("name") { add(buildJsonObject { put("text", name) }) } }

    @Test fun base64WithLineBreaksIsRead() {
        // MIME style: 76 characters a line, CRLF, as other software writes it (FHIR base64Binary allows blanks).
        val wrapped = Base64.getMimeEncoder().encodeToString(pdf)
        assertTrue(wrapped.contains("\r\n"))
        val attachment = buildJsonObject {
            put("resourceType", "DocumentReference"); put("id", "doc"); put("status", "current")
            putJsonObject("subject") { put("reference", "Patient/p") }
            putJsonArray("content") { add(buildJsonObject { putJsonObject("attachment") { put("contentType", "application/pdf"); put("data", " $wrapped\n") } }) }
        }
        val preview = Fhir.preview(bundle(patient("p", "Patient fictif"), binary("b", wrapped), report("r", "p", "b"), attachment))
        assertContentEquals(pdf, preview.binaries.getValue("Binary/b"))
        assertContentEquals(pdf, preview.binaries.getValue("DocumentReference/doc/attachment-0"))
    }

    @Test fun unreadableBase64IsSaidInFrench() {
        val error = assertFailsWith<IllegalArgumentException> { Fhir.preview(bundle(patient("p", "Patient fictif"), binary("b", "JVBERi0x*!"), report("r", "p", "b"))) }
        assertEquals("Le PDF de Binary/b est illisible : son contenu (base64) est abîmé.", error.message)
    }

    @Test fun aDossierWithoutPatientIsLeftOutOfAFileOfSeveral() {
        fun obs(id: String, patient: String) = buildJsonObject {
            put("resourceType", "Observation"); put("id", id); put("status", "final")
            putJsonObject("code") { put("text", "Poids") }; putJsonObject("subject") { put("reference", "Patient/$patient") }
        }
        val empty = buildJsonObject { put("resourceType", "List"); put("id", "vide"); put("status", "current"); put("mode", "working"); put("title", "Dossier vide") }
        val owned = buildJsonObject {
            put("resourceType", "List"); put("id", "genou"); put("status", "current"); put("mode", "working"); put("title", "Genou")
            putJsonArray("entry") { add(buildJsonObject { putJsonObject("item") { put("reference", "Observation/o1") } }) }
        }
        val preview = Fhir.preview(bundle(patient("p1", "Alice"), patient("p2", "Lou"), obs("o1", "p1"), obs("o2", "p2"), empty, owned))
        assertNull(preview.resources.find { it.key == "List/vide" })
        assertEquals("Patient/p1", preview.resources.single { it.key == "List/genou" }.patient)
        assertTrue(preview.warnings.contains("Dossier « Dossier vide » sans patient : non importé."))
        val state = Snapshot(profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")))
        val imported = Fhir.apply(state, preview, mapOf("Patient/p1" to "a", "Patient/p2" to "b"))
        assertEquals(listOf("Genou"), imported.dossiers.map { it.title })
        assertEquals(2, imported.entries.size)
    }

    @Test fun aPassedAppointmentExportsFinished() {
        val zone = ZoneId.of("Europe/Paris")
        val p = Profile("p", "Patient fictif", "1980-01-01")
        val noted = ZonedDateTime.of(2026, 12, 1, 9, 0, 0, 0, zone)
        // Saved on 1 December for the 8th: « planned » in the record, and still so in the data once the day is passed.
        val visit = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Endocrinologie", "2026-12-08T10:30:00+01:00", practitioner = "Dr Martin"), id = "rdv")
        val planned = visit.copy(resource = JsonObject(visit.resource + ("status" to JsonPrimitive("planned"))))
        val toBook = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Ophtalmologie", "2026-11-20", details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK)), id = "a-prendre")
        val state = Snapshot(profiles = listOf(p), entries = listOf(planned, toBook))
        fun status(at: ZonedDateTime, id: String) = Fhir.export(state, Selection(p.id), emptyMap(), at).array("entry").map { it.jsonObject.obj("resource") }
            .single { it.text("resourceType") == "Encounter" && it.text("id") == id }.text("status")
        assertEquals("planned", status(noted, "rdv"))
        assertEquals("finished", status(ZonedDateTime.of(2026, 12, 8, 11, 0, 0, 0, zone), "rdv"))
        // An appointment still to book has no date yet: it stays planned.
        assertEquals("planned", status(ZonedDateTime.of(2027, 1, 8, 11, 0, 0, 0, zone), "a-prendre"))
        assertEquals("planned", planned.resource.text("status"))
        // An encounter imported « planned » without any date: nothing says it took place.
        val undated = Snapshot(profiles = listOf(p), entries = listOf(planned.copy(id = "sans-date", date = "")))
        assertEquals("planned", Fhir.export(undated, Selection(p.id), emptyMap(), ZonedDateTime.of(2027, 1, 8, 11, 0, 0, 0, zone)).array("entry")
            .map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "Encounter" }.text("status"))
    }

    @Test fun onePdfForManyRecordsIsStoredOnce() {
        val b64 = Base64.getEncoder().encodeToString(pdf)
        val reports = (1..30).map { report("r$it", "p", "b") }
        val preview = Fhir.preview(bundle(patient("p", "Patient fictif"), binary("b", b64), *reports.toTypedArray()))
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("a", "Alice"))), preview, mapOf("Patient/p" to "a"))
        assertEquals(1, imported.documents.size)
        assertEquals(Crypto.sha256(pdf), imported.documents.single().sha256)
        assertTrue(imported.entries.all { it.attachmentIds == listOf(imported.documents.single().id) })
    }
}
