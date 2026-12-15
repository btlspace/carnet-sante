package fr.carnetsante.core

import ca.uhn.fhir.context.FhirContext
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator
import org.junit.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.assertFalse

class FhirConformanceTest {
    @Test fun manualClinicalBundleConformsToOfficialR4BaseDefinitions() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val entries = Category.entries.filter { it !in setOf(Category.DOCUMENT, Category.OTHER, Category.ACTIVITY, Category.FAMILY) && it !in Journal.categories }.map { category ->
            Clinical.create(p.id, ClinicalInput(category, "Exemple ${category.label}", "2026-11-17T09:30:00+01:00", value = "70", unit = "kg"))
        }
        val detailed = listOf(
            ClinicalInput(Category.LAB, "Bilan annuel", "2026-11-17", "Prélèvement à jeun", "Laboratoire du centre", results = listOf(
                ResultInput("Hémoglobine", "13,2", "g/dL", low = "13", high = "17"),
                ResultInput("CRP", "0.5", "mg/L", comparator = "<", high = "5"),
                ResultInput("Glycémie à jeun", "5,4", "mmol/L"),
                ResultInput("Sérologie toxoplasmose", "Négatif", kind = ResultKind.QUALITATIVE, interpretation = "N"),
                ResultInput("Aspect du sérum", "Limpide", kind = ResultKind.TEXT),
            )),
            ClinicalInput(Category.EXAM, "Échographie abdominale", "2026-10-02", "À jeun depuis la veille.", details = mapOf("examType" to "Échographie", "conclusion" to "Pas d'anomalie."),
                results = listOf(ResultInput("Taille du foie", "14", "cm"))),
            ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2025-01-10", details = mapOf("status" to "active", "dose" to "1 comprimé", "frequency" to "Le matin", "route" to "Voie orale", "times" to "08:00", "reminder" to "named")),
            ClinicalInput(Category.TREATMENT, "Amoxicilline 1 g", "2026-11-01", details = mapOf("status" to "completed", "dose" to "1 comprimé", "endDate" to "2026-11-08", "times" to "08:00,20:00")),
            ClinicalInput(Category.PRESCRIPTION, "Amoxicilline 1 g", "2026-11-01", practitioner = "Dr Martin", details = mapOf("posology" to "1 comprimé matin et soir pendant 7 jours", "renewals" to "2", "medications" to "Paracétamol 1 g\nIbuprofène 400 mg")),
            ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", practitioner = "Dr Martin", lines = listOf(
                PrescriptionLine("Lévothyrox 75 µg", "1 comprimé", "1 fois par jour", "3 mois", 2, "le matin à jeun"),
                PrescriptionLine("Paracétamol 1 g", "1 comprimé si douleur", "3 fois par jour maximum", "5 jours"),
                PrescriptionLine("Vitamine D", "1 ampoule", renewals = 1),
            )),
            ClinicalInput(Category.ALLERGY, "Pénicilline", "2010", details = mapOf("allergyCategory" to "medication", "criticality" to "high", "reaction" to "Urticaire", "verification" to "confirmed")),
            ClinicalInput(Category.VACCINE, "Grippe saisonnière", "2025-10-20", practitioner = "Pharmacie", details = mapOf("doseNumber" to "Rappel", "lot" to "AB123")),
            ClinicalInput(Category.CONDITION, "Appendicectomie", "1998-06", details = mapOf("conditionKind" to "surgery", "clinicalStatus" to "resolved", "endDate" to "1998-07")),
            ClinicalInput(Category.FAMILY, "Diabète de type 2", "2026-11-17", "Traité par insuline", details = mapOf("relationship" to "FTH", "onsetAge" to "52")),
            ClinicalInput(Category.FAMILY, "Cancer du sein", "2026-11-17", details = mapOf("relationship" to "MGRMTH", "onsetAge" to "vers 60 ans", "deceased" to "yes")),
            ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03", practitioner = "Dr Durand", details = mapOf("specialty" to "Cardiologue", "setting" to "VR", "reason" to "Palpitations")),
            ClinicalInput(Category.MOOD, "Humeur", "2026-11-17T21:00:00+01:00", "Bonne soirée", value = "4", details = mapOf("stress" to "2", "energy" to "6")),
            ClinicalInput(Category.SLEEP, "Nuit", "2026-11-17", "Plusieurs réveils", value = "2"),
            ClinicalInput(Category.SLEEP, "Nuit", "2026-11-18", details = mapOf("bed" to "2026-11-17T23:10:00+01:00", "onset" to "2026-11-17T23:50:00+01:00", "wake" to "2026-11-18T07:05:00+01:00",
                "awakenings" to "2026-11-18T03:10:00+01:00/2026-11-18T03:40:00+01:00;2026-11-18T05:00:00+01:00/", "naps" to "2026-11-18T14:00:00+01:00/2026-11-18T14:30:00+01:00")),
            ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-11-17T08:04:00+01:00", "Avant le café", details = mapOf("dose" to "1 comprimé", "treatment" to "levothyrox", "scheduled" to "2026-11-17T08:00:00+01:00")),
            ClinicalInput(Category.INTAKE, "Sirop", "2026-11-17T20:00:00+01:00", details = mapOf("dose" to "une cuillère", "intakeStatus" to "not-done")),
            ClinicalInput(Category.FEEDING, "Tétée", "2026-11-17T11:58:00+01:00", details = mapOf("kind" to "breast", "side" to "both", "left" to "10", "right" to "8", "end" to "2026-11-17T12:16:00+01:00")),
            ClinicalInput(Category.FEEDING, "Biberon · Lait 1er âge", "2026-11-17T14:30:00+01:00", "Hoquet", details = mapOf("kind" to "bottle-other", "milk" to "formula", "milkName" to "Lait 1er âge", "volume" to "120", "prepared" to "150")),
            ClinicalInput(Category.DIAPER, "Couche", "2026-11-17T14:20:00+01:00", "Érythème", details = mapOf("content" to "both", "pee" to "normal", "color" to "beige", "consistency" to "soft", "stoolAmount" to "normal")),
        ).map { if (it.category == Category.TREATMENT && it.details["reminder"] == "named") Clinical.create(p.id, it, id = "levothyrox") else Clinical.create(p.id, it) }
        val directory = listOf(
            DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Docteur Martin", phone = "01 23 45 67 89", email = "cabinet@example.org", address = "1 rue de la Paix, Paris", specialty = "Médecin généraliste", website = "https://www.doctolib.fr/medecin-generaliste/paris/martin"),
            DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Durand", organization = "Hôpital Nord"),
            DirectoryItem(kind = DirectoryKind.ORGANIZATION, name = "Laboratoire du centre", organizationType = "Laboratoire", aliases = listOf("Labo du centre"), phone = "01 00 00 00 00"),
            DirectoryItem(kind = DirectoryKind.ORGANIZATION, name = "Pharmacie"),
            DirectoryItem(kind = DirectoryKind.MEDICATION, name = "Lévothyroxine 75 µg", profileId = p.id, form = "comprimé", stock = listOf(StockEvent(date = "2026-11-01T08:00:00+01:00", quantity = 30.0))),
        )
        val bundle = Fhir.export(Snapshot(profiles = listOf(p), entries = entries + detailed, directory = directory), Selection(p.id))
        val types = bundle.array("entry").map { it.jsonObject.obj("resource").text("resourceType") }
        assertEquals(2, types.count { it == "Practitioner" }, "the practitioners of the records are exported")
        assertEquals(2, types.count { it == "Organization" }, "the laboratory and the pharmacy are exported")
        assertTrue(bundle.toString().contains("\"reference\":\"Practitioner/"), "records point to their practitioner")
        val requests = bundle.array("entry").map { it.jsonObject.obj("resource") }.filter { it.text("resourceType") == "MedicationRequest" && it.containsKey("groupIdentifier") }
        assertEquals(setOf("Amoxicilline 1 g", "Paracétamol 1 g", "Ibuprofène 400 mg", "Lévothyrox 75 µg", "Vitamine D"), requests.map { it.obj("medicationCodeableConcept").text("text") }.toSet(), "one MedicationRequest per line of the prescriptions")
        assertTrue(requests.none { it.containsKey("contained") }, "lines are exported as requests of their own")
        assertTrue(bundle.toString().contains("\"effectivePeriod\":{\"start\":\"2026-11-01\",\"end\":\"2026-11-08\"}"), "a treatment with an end date is validated")
        assertTrue(bundle.toString().contains("À jeun depuis la veille."), "the notes of an exam are validated")
        val context = FhirContext.forR4()
        val validator = context.newValidator().registerValidatorModule(FhirInstanceValidator(context))
        val result = validator.validateWithResult(bundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
    }
    @Test fun consultationPdfExportsAsRelatedDocumentReference() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val pdf = "%PDF-1.4\ncompte rendu".toByteArray()
        val doc = Document("doc-1", p.id, "compte-rendu.pdf", Crypto.sha256(pdf), pdf.size.toLong())
        val visit = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03", practitioner = "Dr Durand", details = mapOf("reason" to "Palpitations")), id = "visit")
            .copy(attachmentIds = listOf(doc.id))
        val bundle = Fhir.export(Snapshot(profiles = listOf(p), entries = listOf(visit), documents = listOf(doc)), Selection(p.id), mapOf(doc.id to pdf))
        val resources = bundle.array("entry").map { it.jsonObject.obj("resource") }
        val reference = resources.single { it.text("resourceType") == "DocumentReference" }
        assertEquals("visit-doc-1", reference.text("id"))
        assertEquals("current", reference.text("status"))
        assertEquals("Patient/${p.id}", reference.obj("subject").text("reference"))
        val attachment = reference.array("content").single().jsonObject.obj("attachment")
        assertEquals(listOf("application/pdf", "Binary/doc-1", "compte-rendu.pdf", pdf.size.toString()), listOf("contentType", "url", "title", "size").map { attachment.text(it) })
        assertEquals("Encounter/visit", reference.obj("context").array("related").single().jsonObject.text("reference"))
        assertEquals(1, resources.count { it.text("resourceType") == "Binary" && it.text("id") == "doc-1" })
        val context = FhirContext.forR4()
        val result = context.newValidator().registerValidatorModule(FhirInstanceValidator(context)).validateWithResult(bundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
    }
    private fun assertValid(bundle: JsonObject) {
        val context = FhirContext.forR4()
        val result = context.newValidator().registerValidatorModule(FhirInstanceValidator(context)).validateWithResult(bundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
    }
    private fun JsonObject.resources() = array("entry").map { it.jsonObject.obj("resource") }
    private fun JsonObject.relatedRecords() = array("extension").map { it.jsonObject }.filter { it.text("url") == Fhir.RELATED_RECORD }.map { it.obj("valueReference").text("reference") }
    @Test fun consultationLinkExportsAsEncounterReference() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val pdf = "%PDF-1.4\nordonnance scannée".toByteArray()
        val scan = Document("doc-1", p.id, "scan.pdf", Crypto.sha256(pdf), pdf.size.toLong())
        val visit = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03", practitioner = "Dr Durand"), id = "visit")
        // The link is stored on either side: the record that is not the consultation always points to it.
        val prescription = Clinical.create(p.id, ClinicalInput(Category.PRESCRIPTION, "", "2026-11-03", lines = listOf(PrescriptionLine("Lévothyrox 75 µg", "1 comprimé"), PrescriptionLine("Vitamine D"))), id = "ord")
            .copy(related = listOf("visit"))
        val lab = Clinical.create(p.id, ClinicalInput(Category.LAB, "Bilan", "2026-11-03", results = listOf(ResultInput("CRP", "0.5", "mg/L"))), id = "lab")
        val treatment = Clinical.create(p.id, ClinicalInput(Category.TREATMENT, "Amoxicilline 1 g", "2026-11-03", details = mapOf("status" to "active", "dose" to "1 comprimé")), id = "treatment")
        val vaccine = Clinical.create(p.id, ClinicalInput(Category.VACCINE, "Grippe", "2026-11-03"), id = "vaccine")
        val condition = Clinical.create(p.id, ClinicalInput(Category.CONDITION, "Hypertension", "2026-11-03"), id = "condition")
        val measure = Clinical.create(p.id, ClinicalInput(Category.MEASURE, "Poids", "2026-11-03T09:30:00+01:00", value = "70", unit = "kg"), id = "measure")
        val document = Clinical.create(p.id, ClinicalInput(Category.DOCUMENT, "Courrier", "2026-11-03"), id = "letter").copy(attachmentIds = listOf(scan.id), related = listOf("visit"))
        val linkedVisit = visit.copy(related = listOf("lab", "treatment", "vaccine", "condition", "measure"))
        val state = Snapshot(profiles = listOf(p), entries = listOf(linkedVisit, prescription, lab, treatment, vaccine, condition, measure, document), documents = listOf(scan)).validate()
        val bundle = Fhir.export(state, Selection(p.id), mapOf(scan.id to pdf))
        val byId = bundle.resources().associateBy { it.text("id") }
        listOf("ord", "lab", "vaccine", "condition", "measure").forEach { assertEquals("Encounter/visit", byId.getValue(it).obj("encounter").text("reference"), it) }
        assertEquals("Encounter/visit", byId.getValue("treatment").obj("context").text("reference"))
        assertEquals(listOf("Encounter/visit"), byId.getValue("letter").obj("context").array("encounter").map { it.jsonObject.text("reference") })
        // A prescription of several lines is linked through its first line only.
        assertFalse(byId.getValue("ord-2").containsKey("encounter"))
        assertTrue(bundle.resources().none { it.relatedRecords().isNotEmpty() }, "a link to a consultation needs no extension")
        assertValid(bundle)
    }
    @Test fun otherLinksExportAsExtension() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val visit = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03"), id = "visit")
        val followUp = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Contrôle", "2026-11-20"), id = "follow-up").copy(related = listOf("visit"))
        val prescription = Clinical.create(p.id, ClinicalInput(Category.PRESCRIPTION, "", "2026-11-03", lines = listOf(PrescriptionLine("Lévothyrox 75 µg"), PrescriptionLine("Vitamine D"))), id = "ord")
        val lab = Clinical.create(p.id, ClinicalInput(Category.LAB, "Bilan", "2026-11-03", results = listOf(ResultInput("CRP", "0.5", "mg/L"))), id = "lab").copy(related = listOf("ord", "old"))
        val old = Clinical.create(p.id, ClinicalInput(Category.EXAM, "Radio", "2020-01-01"), id = "old")
        // A second consultation linked to a record that already points to one: the link goes to the extension.
        val measure = Clinical.create(p.id, ClinicalInput(Category.MEASURE, "Poids", "2026-11-03T09:30:00+01:00", value = "70", unit = "kg"), id = "measure").copy(related = listOf("visit", "follow-up"))
        // A link removed since the record came in a file leaves its extension in the stored resource: it is not exported.
        val stale = kotlinx.serialization.json.buildJsonObject { put("url", Fhir.RELATED_RECORD); putJsonObject("valueReference") { put("reference", "${old.resource.text("resourceType")}/old") } }
        val imported = prescription.copy(resource = JsonObject(prescription.resource + ("extension" to kotlinx.serialization.json.JsonArray(prescription.resource.array("extension") + stale))))
        val state = Snapshot(profiles = listOf(p), entries = listOf(visit, followUp, imported, lab, old, measure)).validate()
        val bundle = Fhir.export(state, Selection(p.id, from = "2026-11-01"), emptyMap())
        val byId = bundle.resources().associateBy { it.text("id") }
        assertEquals(listOf("Encounter/visit"), byId.getValue("follow-up").relatedRecords(), "two consultations are linked through the extension")
        // Only links whose two records are exported: the old exam is outside the selection.
        assertEquals(listOf("MedicationRequest/ord"), byId.getValue("lab").relatedRecords())
        assertFalse("old" in byId, "a stale extension does not pull its record into the export")
        assertFalse(byId.getValue("lab").containsKey("encounter"))
        assertTrue(byId.getValue("ord").relatedRecords().isEmpty() && byId.getValue("ord-2").relatedRecords().isEmpty(), "the link is written on the side that holds it")
        assertEquals("Encounter/visit", byId.getValue("measure").obj("encounter").text("reference"))
        assertEquals(listOf("Encounter/follow-up"), byId.getValue("measure").relatedRecords())
        assertValid(bundle)
    }
    @Test fun linkedBinaryExportsValid() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val visit = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03"), id = "visit")
        fun binary(id: String, related: List<String> = emptyList()) = Entry(id = id, profileId = p.id, category = Category.OTHER, title = "Image", date = "2026-11-03", source = Source.FHIR, sourceKey = "Binary/$id",
            resource = kotlinx.serialization.json.buildJsonObject { put("resourceType", "Binary"); put("contentType", "image/png"); put("data", "iVBORw0KGgo=") }, related = related)
        // A Binary cannot carry an extension: the link goes to the other record, or is left out when neither can.
        val state = Snapshot(profiles = listOf(p), entries = listOf(visit, binary("img", listOf("visit")), binary("img2", listOf("img")))).validate()
        val bundle = Fhir.export(state, Selection(p.id))
        val byId = bundle.resources().associateBy { it.text("id") }
        assertEquals(listOf("Binary/img"), byId.getValue("visit").relatedRecords())
        assertFalse(byId.getValue("img").containsKey("extension")); assertFalse(byId.getValue("img2").containsKey("extension"))
        assertValid(bundle)
    }
    @Test fun documentWithoutPdfExportsValid() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val letter = Clinical.create(p.id, ClinicalInput(Category.DOCUMENT, "Courrier du cardiologue", "2026-11-03"), id = "letter")
        val bundle = Fhir.export(Snapshot(profiles = listOf(p), entries = listOf(letter)).validate(), Selection(p.id))
        val reference = bundle.resources().single { it.text("resourceType") == "DocumentReference" }
        val attachment = reference.array("content").single().jsonObject.obj("attachment")
        assertEquals("Courrier du cardiologue", attachment.text("title")); assertFalse(attachment.containsKey("url"))
        assertValid(bundle)
        // Imported back, it is a document without PDF, then exported the same way.
        val imported = Fhir.apply(Snapshot(profiles = listOf(p)), Fhir.preview(bundle.toString()), mapOf("Patient/${p.id}" to p.id)).validate()
        val document = imported.entries.single { it.resource.text("resourceType") == "DocumentReference" }
        assertEquals(Category.DOCUMENT, document.category); assertEquals("Courrier du cardiologue", document.title)
        assertTrue(document.attachmentIds.isEmpty() && imported.documents.isEmpty())
        val again = Fhir.export(imported, Selection(p.id))
        assertEquals(reference.array("content"), again.resources().single { it.text("resourceType") == "DocumentReference" }.array("content"))
        assertValid(again)
    }
}
