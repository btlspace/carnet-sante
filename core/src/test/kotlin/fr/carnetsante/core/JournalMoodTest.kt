package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.OffsetDateTime
import org.junit.Test
import kotlin.test.*

class JournalMoodTest {
    private val at = "2026-12-01T20:15:00+01:00"
    private fun mood(value: String = "4", details: Map<String, String> = emptyMap(), notes: String = "") =
        Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", at, notes, value = value, details = details))

    @Test fun moodIsASurveyObservationWithFactors() {
        val e = mood(details = mapOf("stress" to "7", "fatigue" to "3"), notes = "Journée chargée")
        val r = e.resource
        assertEquals("Observation", r.text("resourceType"))
        assertEquals("mood", Journal.code(r))
        assertEquals(4, Journal.level(e))
        assertEquals(mapOf("stress" to 7, "fatigue" to 3), Journal.factors(e))
        assertTrue(r.array("category").toString().contains("survey"))
        assertEquals("Journée chargée", r.array("note")[0].jsonObject.text("text"))
        assertEquals("Content", Clinical.summary(e))
        assertEquals("", e.healthType)
    }
    @Test fun secondlessDatesAreStoredWithSeconds() {
        val e = Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01T20:15+01:00", value = "4"))
        assertEquals("2026-12-01T20:15:00+01:00", e.resource.text("effectiveDateTime"))
        assertEquals("2026-12-01T20:15:00+01:00", e.date)
    }
    @Test fun unsetFactorsAreNotStored() {
        val e = mood(details = mapOf("stress" to "", "energy" to "0"))
        assertEquals(mapOf("energy" to 0), Journal.factors(e))
        assertEquals(1, e.resource.array("component").size)
    }
    @Test fun invalidMoodsAreRejected() {
        assertFailsWith<IllegalArgumentException> { mood(value = "6") }
        assertFailsWith<IllegalArgumentException> { mood(value = "") }
        assertFailsWith<IllegalArgumentException> { mood(details = mapOf("stress" to "11")) }
        assertFailsWith<IllegalArgumentException> { mood(details = mapOf("joie" to "5")) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01", value = "3")) }
    }
    @Test fun detailsReadBackForEditing() {
        val e = mood(details = mapOf("anxiety" to "5"))
        assertEquals(mapOf("anxiety" to "5"), Clinical.details(e))
        val revised = Clinical.revise(e, ClinicalInput(Category.MOOD, "Humeur", at, value = "2"))
        assertEquals(2, Journal.level(revised)); assertEquals(2L, revised.version)
    }
    @Test fun dateTimesAlwaysCarrySeconds() {
        assertEquals("2026-07-01T08:00:00+02:00", fhirDateTime(OffsetDateTime.parse("2026-07-01T08:00+02:00")))
        assertEquals("2026-07-01T08:00:42+02:00", fhirDateTime(OffsetDateTime.parse("2026-07-01T08:00:42.123+02:00")))
    }
    @Test fun exportedMoodIsImportedAsMood() {
        val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(mood()))
        val preview = Fhir.preview(Fhir.export(state, Selection("p1")).toString())
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("p2", "Sam"))), preview, preview.patients.associate { it.key to "p2" })
        // Every exported resource comes with a Provenance, which the importer keeps as OTHER (existing behaviour).
        assertEquals(listOf(Category.MOOD), imported.entries.map { it.category }.filter { it != Category.OTHER })
    }
}
