package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*
import kotlinx.serialization.json.*

class ReviewRegressionTest {
    @Test fun pdfClassifiedAsLabRemainsDocumentAfterMetadataEdit() {
        val doc = Clinical.create("p", ClinicalInput(Category.DOCUMENT, "Bilan", "2026-11-17")).copy(category = Category.LAB)
        val updated = Clinical.revise(doc, ClinicalInput(Category.LAB, "Bilan corrigé", "2026-11-16"))
        assertEquals("DocumentReference", updated.resource.text("resourceType"))
        assertEquals(Category.LAB, updated.category)
    }
    @Test fun incompleteObservationIsRejectedBeforeImport() {
        assertFailsWith<IllegalArgumentException> { Fhir.preview("""{"resourceType":"Observation","id":"o","valueQuantity":{"value":123}}""") }
    }
    @Test fun standalonePdfBinaryIsNotSilentlyLost() {
        val preview = Fhir.preview("""{"resourceType":"Binary","id":"b","contentType":"application/pdf","data":"JVBERi0xLjQK"}""")
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("p", "Patient"))), preview, mapOf("unassigned" to "p"))
        assertTrue(imported.entries.any { it.resource.text("resourceType") == "Binary" })
    }
    @Test fun unfamiliarResourceShapeIsPreservedOnExport() {
        val raw = """{"resourceType":"RelatedPerson","id":"r","patient":{"reference":"Patient/a"},"name":[{"text":"Proche"}]}"""
        val preview = Fhir.preview(raw)
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("p", "Patient"))), preview, mapOf("Patient/a" to "p"))
        val bundle = Fhir.export(imported, Selection("p"))
        val resource = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "RelatedPerson" }
        assertFalse("subject" in resource)
        assertEquals("Patient/p", resource.obj("patient").text("reference"))
    }
    @Test fun externalAttachmentsAndLocalMetadataSurviveExport() {
        val raw = """{"resourceType":"DocumentReference","id":"d","status":"current","subject":{"reference":"Patient/a"},"content":[
          {"attachment":{"contentType":"application/pdf","language":"fr","data":"JVBERi0xLjQK","title":"Compte rendu","creation":"2026-01-01"},"format":{"system":"https://example.test/formats","code":"pdf"}},
          {"attachment":{"contentType":"text/plain","url":"https://hospital.example/report.txt","title":"Annexe externe"}}
        ]}"""
        val preview = Fhir.preview(raw)
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("p", "Patient"))), preview, mapOf("Patient/a" to "p"))
        val docs = imported.documents.associate { it.id to "%PDF-1.4\n".toByteArray() }
        val bundle = Fhir.export(imported, Selection("p"), docs)
        val resource = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "DocumentReference" }
        assertEquals(2, resource.array("content").size)
        val first = resource.array("content")[0].jsonObject
        assertEquals("fr", first.obj("attachment").text("language"))
        assertEquals("2026-01-01", first.obj("attachment").text("creation"))
        assertEquals("pdf", first.obj("format").text("code"))
        assertTrue(first.obj("attachment").text("url").startsWith("Binary/"))
        assertEquals("https://hospital.example/report.txt", resource.array("content")[1].jsonObject.obj("attachment").text("url"))
    }
    @Test fun binarySecurityContextCannotCrossPatientBoundary() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[
          {"resource":{"resourceType":"Patient","id":"a"}},
          {"resource":{"resourceType":"Patient","id":"b"}},
          {"resource":{"resourceType":"Binary","id":"pdf","contentType":"application/pdf","data":"JVBERi0xLjQK","securityContext":{"reference":"Patient/b"}}},
          {"resource":{"resourceType":"DocumentReference","id":"doc","status":"current","subject":{"reference":"Patient/a"},"content":[{"attachment":{"contentType":"application/pdf","url":"Binary/pdf"}}]}}
        ]}"""
        assertFailsWith<IllegalArgumentException> { Fhir.preview(raw) }
    }
    @Test fun containedPatientsCannotBypassExplicitPatientMapping() {
        val raw = """{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Mesure"},"contained":[{"resourceType":"Patient","id":"child","name":[{"text":"Enfant"}]}],"subject":{"reference":"#child"}}"""
        assertFailsWith<IllegalArgumentException> { Fhir.preview(raw) }
    }
    @Test fun editingPublishedMeasurementCannotLeaveAnOrphanHealthType() {
        val prior = Clinical.create("p", ClinicalInput(Category.MEASURE, "Poids", "2026-11-17T10:00:00Z", measure = "Weight", value = "70"))
            .copy(publishedId = "health-record", publishedVersion = 1)
        assertFailsWith<IllegalArgumentException> {
            Clinical.revise(prior, ClinicalInput(Category.MEASURE, "Taille", prior.date, measure = "Height", value = "170"))
        }
        val updated = Clinical.revise(prior, ClinicalInput(Category.MEASURE, "Poids", prior.date, measure = "Weight", value = "71"))
        assertEquals(prior.id, updated.id)
        assertEquals(2, updated.version)
        assertEquals("health-record", updated.publishedId)
    }
}
