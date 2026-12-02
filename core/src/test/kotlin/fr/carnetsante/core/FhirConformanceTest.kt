package fr.carnetsante.core

import ca.uhn.fhir.context.FhirContext
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator
import org.junit.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlinx.serialization.json.jsonObject

class FhirConformanceTest {
    @Test fun manualClinicalBundleConformsToOfficialR4BaseDefinitions() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val entries = Category.entries.filter { it !in setOf(Category.DOCUMENT, Category.OTHER, Category.ACTIVITY) && it !in Journal.categories }.map { category ->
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
            ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03", practitioner = "Dr Durand", details = mapOf("specialty" to "Cardiologue", "setting" to "VR", "reason" to "Palpitations")),
            ClinicalInput(Category.MOOD, "Humeur", "2026-11-17T21:00:00+01:00", "Bonne soirée", value = "4", details = mapOf("stress" to "2", "energy" to "6")),
            ClinicalInput(Category.SLEEP, "Nuit", "2026-11-17", "Plusieurs réveils", value = "2"),
            ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-11-17T08:04:00+01:00", "Avant le café", details = mapOf("dose" to "1 comprimé", "treatment" to "levothyrox", "scheduled" to "2026-11-17T08:00:00+01:00")),
            ClinicalInput(Category.INTAKE, "Sirop", "2026-11-17T20:00:00+01:00", details = mapOf("dose" to "une cuillère", "intakeStatus" to "not-done")),
        ).map { if (it.category == Category.TREATMENT && it.details["reminder"] == "named") Clinical.create(p.id, it, id = "levothyrox") else Clinical.create(p.id, it) }
        val directory = listOf(
            DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Docteur Martin", phone = "01 23 45 67 89", email = "cabinet@example.org", address = "1 rue de la Paix, Paris", specialty = "Médecin généraliste"),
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
}
