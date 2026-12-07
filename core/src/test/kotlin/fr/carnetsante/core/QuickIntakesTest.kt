package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import kotlin.test.*

class QuickIntakesTest {
    @Test fun quantityTakesTheUnitOfTheForm() {
        assertEquals("1 comprimé", QuickIntakes.dose("1", "comprimé"))
        assertEquals("2 comprimés", QuickIntakes.dose("2", "comprimé"))
        assertEquals("0,5 comprimé", QuickIntakes.dose("0,5", "comprimé"))
        assertEquals("1,5 comprimé", QuickIntakes.dose("1,5", "comprimé"))
        assertEquals("10 ml", QuickIntakes.dose("10", "ml"))
        assertEquals("2 patchs", QuickIntakes.dose("2", "patch"))
        // Without a form, or with words, the dose stays as typed.
        assertEquals("2", QuickIntakes.dose("2", ""))
        assertEquals("500 mg", QuickIntakes.dose("500 mg", "comprimé"))
        // The stock still counts it.
        assertEquals(2.0, Directory.units(QuickIntakes.dose("2", "gélule")))
    }

    @Test fun quantityIsReadBackFromADoseInTheSameUnit() {
        assertEquals("1", QuickIntakes.quantity("1 comprimé", "comprimé"))
        assertEquals("2", QuickIntakes.quantity("2 comprimés", "comprimé"))
        assertEquals("3", QuickIntakes.quantity("3", "gélule"))
        assertEquals("0,5", QuickIntakes.quantity("0,5 Comprimé", "comprimé"))
        assertNull(QuickIntakes.quantity("500 mg", "comprimé"))
        assertNull(QuickIntakes.quantity("1 à 2 comprimés", "comprimé"))
        assertNull(QuickIntakes.quantity("1 comprimé", ""))
        assertNull(QuickIntakes.quantity("", "comprimé"))
    }

    private val today = LocalDate.parse("2026-12-06")
    private fun intake(name: String, at: String, dose: String = "", status: String = "completed", scheduled: String? = null) =
        Clinical.create("p1", ClinicalInput(Category.INTAKE, name, at, details = buildMap { put("dose", dose); put("intakeStatus", status); scheduled?.let { put("scheduled", it) } }))
    private fun treatment(name: String, details: Map<String, String>) =
        Clinical.create("p1", ClinicalInput(Category.TREATMENT, name, "2026-11-01", details = mapOf("status" to "active") + details))

    @Test fun listOffersRecentIntakesThenTreatmentsWithoutSetTimes() {
        val asNeeded = treatment("Spasfon", mapOf("dose" to "2 comprimés", "frequency" to "Si besoin"))
        val timed = treatment("Lévothyrox 75 µg", mapOf("dose" to "1 comprimé", "times" to "08:00"))
        val snapshot = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(
            asNeeded, timed,
            intake("Doliprane 1000 mg", "2026-12-05T21:10:00+01:00", "1 comprimé"),
            intake("Doliprane 1000 mg", "2026-12-01T09:00:00+01:00", "2 comprimés"),
            intake("Ibuprofène", "2026-10-01T09:00:00+02:00", "1 comprimé"), // too old
            intake("Smecta", "2026-12-04T10:00:00+01:00", "1 sachet", status = "not-done"), // not taken
            intake("Lévothyrox 75 µg", "2026-12-06T08:02:00+01:00", "1 comprimé", scheduled = "2026-12-06T08:00:00+01:00"), // a planned dose
        ))
        val list = QuickIntakes.list(snapshot, "p1", today)
        assertEquals(listOf("Doliprane 1000 mg", "Spasfon"), list.map { it.name })
        assertEquals("1 comprimé", list[0].dose); assertNull(list[0].treatmentId)
        assertEquals("2 comprimés", list[1].dose); assertEquals(asNeeded.id, list[1].treatmentId)
        assertTrue(QuickIntakes.list(snapshot, "p2", today).isEmpty())
    }
}
