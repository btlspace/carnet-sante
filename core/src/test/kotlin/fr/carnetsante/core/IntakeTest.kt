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
        assertFailsWith<IllegalArgumentException> { Clinical.create("p1", ClinicalInput(Category.INTAKE, "Paracétamol", "2026-12-01")) }
    }
    @Test fun intakeCannotPointToAnotherProfilesTreatment() {
        val profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou"))
        assertFailsWith<IllegalArgumentException> { Snapshot(profiles = profiles, entries = listOf(treatment, intake("p2"))).validate() }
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
