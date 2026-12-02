package fr.carnetsante.core

import java.time.LocalDate
import kotlin.test.*
import org.junit.Test

class VaccinesTest {
    private val today = LocalDate.of(2026, 12, 2)
    private fun vaccine(id: String, title: String, date: String, next: String = "", profile: String = "a") =
        Clinical.create(profile, ClinicalInput(Category.VACCINE, title, date, details = if (next.isEmpty()) emptyMap() else mapOf("nextDose" to next)), id = id)
    private fun state(vararg entries: Entry) = Snapshot(profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")), entries = entries.toList()).validate()

    @Test fun nextDoseIsStoredInTheResourceAndReadBack() {
        val e = vaccine("v1", "Diphtérie, tétanos, poliomyélite (dTP)", "2016-05-10", next = "2026-05-10")
        assertEquals("2026-05-10", Clinical.details(e)["nextDose"])
        assertEquals(LocalDate.of(2026, 5, 10), Clinical.nextDose(e.resource))
        assertTrue(e.resource.toString().contains(Clinical.NEXT_DOSE_EXTENSION))
        assertNull(Clinical.details(vaccine("v2", "Grippe saisonnière", "2025-10-20"))["nextDose"])
    }
    @Test fun invalidNextDoseIsRefused() {
        assertFailsWith<IllegalArgumentException> { vaccine("v1", "Zona", "2026-01-10", next = "2027-02-30") }
    }
    @Test fun onlyTheLatestInjectionOfAVaccineCounts() {
        val old = vaccine("v1", "dTP", "2006-05-10", next = "2016-05-10")
        val booster = vaccine("v2", "DTP", "2016-06-01", next = "2036-06-01")
        val flu = vaccine("v3", "Grippe saisonnière", "2025-10-20", next = "2026-10-20")
        val child = vaccine("v4", "dTP", "2020-01-01", next = "2026-12-20", profile = "b")
        val due = Vaccines.due(state(old, booster, flu, child))
        assertEquals(listOf("v3", "v4", "v2"), due.map { it.entry.id })
        assertEquals(listOf("v3", "v2"), Vaccines.due(state(old, booster, flu, child), "a").map { it.entry.id })
    }
    @Test fun soonListsOverdueAndNextThirtyDays() {
        val s = state(vaccine("v1", "Grippe saisonnière", "2025-10-20", next = "2026-10-20"), vaccine("v2", "Zona", "2026-01-10", next = "2026-12-30"),
            vaccine("v3", "dTP", "2016-01-10", next = "2036-01-10"))
        val soon = Vaccines.soon(s, "a", today)
        assertEquals(listOf("v1", "v2"), soon.map { it.entry.id })
        assertTrue(soon[0].overdue(today)); assertFalse(soon[1].overdue(today))
    }
    @Test fun alertDaysDoNotMoveWithToday() {
        val s = state(vaccine("v1", "Grippe saisonnière", "2025-10-20", next = "2026-10-20"), vaccine("v2", "dTP", "2016-01-10", next = "2027-03-01"))
        // Stable from one unlock to the next: an overdue booster keeps its own days, which the alarm catches up once.
        assertEquals(listOf(LocalDate.of(2026, 9, 20), LocalDate.of(2026, 10, 20), LocalDate.of(2027, 1, 30), LocalDate.of(2027, 3, 1)), Vaccines.alertDays(s))
        assertEquals(emptyList(), Vaccines.alertDays(state()))
    }
    @Test fun aDoseNotGivenNeitherReplacesNorPlansABooster() {
        val given = vaccine("v1", "Zona", "2026-01-10", next = "2026-12-10")
        val refused = Entry(id = "v2", profileId = "a", category = Category.VACCINE, title = "Zona", date = "2026-06-01", source = Source.FHIR,
            resource = kotlinx.serialization.json.buildJsonObject { put("resourceType", kotlinx.serialization.json.JsonPrimitive("Immunization")); put("status", kotlinx.serialization.json.JsonPrimitive("not-done")) })
        assertEquals(listOf("v1"), Vaccines.due(state(given, refused)).map { it.entry.id })
    }
    @Test fun inactiveInjectionIsIgnored() {
        val e = vaccine("v1", "Zona", "2026-01-10", next = "2026-12-10").copy(active = false)
        assertTrue(Vaccines.due(state(e)).isEmpty())
    }
}
