package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class IntakeTest {
    private val treatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01", details = mapOf("status" to "active")))
    private fun intake(profileId: String = "p1", details: Map<String, String> = mapOf("dose" to "1 comprimé", "treatment" to treatment.id, "scheduled" to "2026-12-01T08:00:00+01:00")) =
        Clinical.create(profileId, ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-12-01T08:04:00+01:00", details = details))

    @Test fun intakeIsAMedicationAdministration() {
        val r = intake().resource
        assertEquals("MedicationAdministration", r.text("resourceType")); assertEquals("completed", r.text("status"))
        assertEquals("MedicationStatement/${treatment.id}", r.array("supportingInformation")[0].jsonObject.text("reference"))
        assertEquals("1 comprimé", r.obj("dosage").text("text"))
        assertEquals("Prise · 1 comprimé", Clinical.summary(intake()))
        assertEquals("2026-12-01T08:00:00+01:00", Clinical.details(intake())["scheduled"])
    }
    @Test fun skippedDoseAndOneOffIntake() {
        assertEquals("not-done", intake(details = mapOf("intakeStatus" to "not-done")).resource.text("status"))
        assertFalse(intake(details = emptyMap()).resource.containsKey("supportingInformation"))
        val undated = assertFailsWith<IllegalArgumentException> { Clinical.create("p1", ClinicalInput(Category.INTAKE, "Paracétamol", "2026-12-01")) }
        assertEquals("Indiquez l'heure de la prise.", undated.message)
    }
    @Test fun intakeCannotPointToAnotherProfilesTreatment() {
        val profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou"))
        val crossed = assertFailsWith<IllegalArgumentException> { Snapshot(profiles = profiles, entries = listOf(treatment, intake("p2"))).validate() }
        assertEquals("Prise liée au traitement d'un autre profil.", crossed.message)
        // An imported intake keeps the reference of its file: it is not followed across profiles, and not refused.
        val imported = intake("p2").copy(source = Source.FHIR, sourceKey = "MedicationAdministration/x")
        val state = Snapshot(profiles = profiles, entries = listOf(treatment, imported)).validate()
        assertNull(Journal.treatment(state, imported))
        assertEquals(treatment.id, Journal.treatment(Snapshot(profiles = profiles, entries = listOf(treatment, intake())), intake())?.id)
    }
    @Test fun doseIsKeptAsTypedAndStructuredWhenItStartsWithANumber() {
        val counted = intake(details = mapOf("dose" to "2,5 mL")).resource
        assertEquals("2,5 mL", counted.obj("dosage").text("text")); assertEquals("mL", counted.obj("dosage").obj("dose").text("unit"))
        assertEquals(2.5, counted.obj("dosage").obj("dose")["value"]!!.jsonPrimitive.double, 0.001)
        val worded = intake(details = mapOf("dose" to "une cuillère"))
        assertFalse(worded.resource.containsKey("dosage")); assertEquals("une cuillère", Clinical.details(worded)["dose"])
        assertEquals("Prise · une cuillère", Clinical.summary(worded))
    }
    @Test fun onlyASingleCountedDoseIsStructured() {
        fun dose(text: String) = intake(details = mapOf("dose" to text)).resource
        for (text in listOf("1/2 comprimé", "1 à 2 comprimés", "2x500 mg", "1-2 gélules", "un comprimé")) {
            val r = dose(text)
            assertFalse(r.containsKey("dosage"), text); assertEquals(text, Clinical.details(Clinical.create("p1", ClinicalInput(Category.INTAKE, "M", "2026-12-01T08:00:00+01:00", details = mapOf("dose" to text))))["dose"])
        }
        val ml = dose("2,5 ml").obj("dosage").obj("dose")
        assertEquals(2.5, ml["value"]!!.jsonPrimitive.double, 0.001); assertEquals("ml", ml.text("unit"))
        assertEquals("mg", dose("500 mg").obj("dosage").obj("dose").text("unit"))
        val bare = dose("2").obj("dosage").obj("dose")
        assertEquals(2.0, bare["value"]!!.jsonPrimitive.double, 0.001); assertFalse(bare.containsKey("unit"))
    }
    @Test fun doseFromAnotherSystemIsReadFromDosageText() {
        val r = intake(details = mapOf("dose" to "1 comprimé")).resource
        val foreign = intake().copy(resource = JsonObject(r - "extension"))
        assertEquals("1 comprimé", Clinical.details(foreign)["dose"])
    }
    @Test fun revisingATakenIntakeToNotTaken() {
        val revised = Clinical.revise(intake(), ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-12-01T08:00:00+01:00", details = mapOf("intakeStatus" to "not-done", "treatment" to treatment.id)))
        assertEquals("not-done", revised.resource.text("status")); assertFalse(revised.resource.containsKey("dosage"))
        assertNull(Clinical.details(revised)["dose"]); assertEquals("Non prise", Clinical.summary(revised))
        assertEquals(2, revised.version)
    }
    @Test fun importedIntakeFindsItsImportedTreatment() {
        val profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou"))
        val state = Snapshot(profiles = profiles, entries = listOf(treatment, intake())).validate()
        val preview = Fhir.preview(Fhir.export(state, Selection("p1")).toString())
        val imported = Fhir.apply(state, preview, mapOf(preview.patients.single().key to "p2"))
        val copy = imported.entries.single { it.profileId == "p2" && it.category == Category.INTAKE }
        val copiedTreatment = imported.entries.single { it.profileId == "p2" && it.category == Category.TREATMENT }
        assertEquals(Source.FHIR, copy.source); assertNotEquals(treatment.id, copiedTreatment.id)
        assertEquals(copiedTreatment.id, Journal.treatment(imported.validate(), copy)?.id)
        assertEquals(treatment.id, Journal.treatment(imported, imported.entries.single { it.profileId == "p1" && it.category == Category.INTAKE })?.id)
        // Exported again from the second profile, the intake names that profile and its own treatment.
        val again = Fhir.export(imported, Selection("p2", category = Category.INTAKE)).array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "MedicationAdministration" }
        assertEquals("Patient/p2", again.obj("subject").text("reference"))
        assertEquals("MedicationStatement/${copiedTreatment.id}", again.array("supportingInformation")[0].jsonObject.text("reference"))
    }
    @Test fun hiddenFieldsAreNotShown() {
        assertEquals(listOf("Dose" to "1 comprimé", "Statut" to "Prise"), Clinical.detailLines(intake()))
    }
    @Test fun exportingIntakesBringsTheirTreatmentAndRoundTrips() {
        val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(treatment, intake()))
        val bundle = Fhir.export(state, Selection("p1", category = Category.INTAKE))
        val types = bundle.array("entry").map { it.jsonObject.obj("resource").text("resourceType") }
        assertTrue("MedicationStatement" in types && "MedicationAdministration" in types)
        assertEquals(Category.INTAKE, Fhir.category(intake().resource))
    }
    @Test fun csvNamesWhatWasTaken() {
        val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(intake()))
        assertTrue(Exports.csv(state, Selection("p1", category = Category.INTAKE)).getValue("intake.csv").contains("\"Prise · 1 comprimé\""))
    }
}
