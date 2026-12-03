package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import kotlin.test.*

class MedicationPageTest {
    private val profiles = listOf(Profile("p1", "Camille"))
    private fun treatment(status: String, date: String, dose: String = "1 comprimé", frequency: String = "le matin") =
        Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", date, practitioner = "Dr Martin",
            details = mapOf("status" to status, "dose" to dose, "frequency" to frequency, "route" to "Orale", "times" to "08:00", "reminder" to "on")))
    private fun prescription(date: String, vararg lines: PrescriptionLine) =
        Clinical.create("p1", ClinicalInput(Category.PRESCRIPTION, "", date, practitioner = "Dr Martin", lines = lines.toList()))
    private fun card(vararg entries: Entry): DirectoryCard =
        Directory.cards(Snapshot(profiles = profiles, entries = entries.toList()).validate(), DirectoryKind.MEDICATION, "p1").first { it.name.startsWith("Lévothyroxine") }

    @Test fun treatmentsSplitIntoInProgressAndPast() {
        val current = treatment("active", "2026-11-01"); val old = treatment("completed", "2025-03-01"); val stopped = treatment("stopped", "2025-09-01")
        val (now, before) = MedicationPage.treatments(card(old, current, stopped))
        assertEquals(listOf(current.id), now.map { it.id })
        assertEquals(listOf(stopped.id, old.id), before.map { it.id }, "past treatments, most recent first")
        assertEquals("1 comprimé, le matin", MedicationPage.howTaken(current))
        assertNull(MedicationPage.howTaken(treatment("active", "2026-11-01", dose = "", frequency = "")))
    }

    @Test fun startUsesTheLatestPrescriptionLine() {
        val older = prescription("2026-01-10", PrescriptionLine("Lévothyroxine 75 µg", "1/2 comprimé", "le matin"))
        val latest = prescription("2026-11-12", PrescriptionLine("Paracétamol 1 g", "1 comprimé", "si besoin"),
            PrescriptionLine("levothyroxine 75 µg", "1 comprimé", "le matin", "3 mois"))
        // A prescription alone makes no card: a past treatment gives the medication its card.
        val c = card(older, latest, treatment("completed", "2025-03-01"))
        assertEquals(listOf(latest.id, older.id), MedicationPage.prescriptions(c).map { it.id })
        val input = MedicationPage.startInput(c, LocalDate.of(2026, 12, 3))
        assertEquals(Category.TREATMENT, input.category); assertEquals("Lévothyroxine 75 µg", input.title, "named as the card, not as the line spells it")
        assertEquals("2026-11-12", input.date); assertEquals("Dr Martin", input.practitioner)
        assertEquals("1 comprimé", input.details["dose"]); assertEquals("le matin", input.details["frequency"])
        assertEquals("2027-02-11", input.details["endDate"])
    }

    @Test fun aMedicationOnlyPrescribedStillHasItsPage() {
        val p = prescription("2026-11-12", PrescriptionLine("Paracétamol 1 g", "1 comprimé", "si besoin"))
        val s = Snapshot(profiles = profiles, entries = listOf(p, treatment("active", "2026-11-01"))).validate()
        val page = MedicationPage.cardOf(s, "p1", "paracetamol 1 g")!!
        assertNull(page.item); assertEquals(listOf(p.id), page.entries.map { it.id })
        assertEquals("1 comprimé", MedicationPage.startInput(page, LocalDate.of(2026, 12, 3)).details["dose"])
        assertEquals(Directory.find(s, DirectoryKind.MEDICATION, "p1", "Lévothyroxine 75 µg")?.key, MedicationPage.cardOf(s, "p1", "Lévothyroxine 75 µg")?.key)
        assertNull(MedicationPage.cardOf(s, "p1", " "))
    }

    @Test fun startWithoutPrescriptionNamesTheMedicationOnly() {
        val input = MedicationPage.startInput(card(treatment("completed", "2025-03-01")), LocalDate.of(2026, 12, 3))
        assertEquals(ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-12-03"), input)
    }

    @Test fun stopKeepsEverythingButStatusAndEnd() {
        val t = treatment("active", "2026-11-01")
        val stopped = Clinical.revise(t, MedicationPage.stopInput(t, LocalDate.of(2026, 12, 3)))
        val d = Clinical.details(stopped)
        assertEquals("stopped", d["status"]); assertEquals("2026-12-03", d["endDate"])
        assertEquals("1 comprimé", d["dose"]); assertEquals("le matin", d["frequency"]); assertEquals("Orale", d["route"]); assertEquals("08:00", d["times"])
        assertEquals(t.title, stopped.title); assertEquals(t.date, stopped.date); assertEquals("Dr Martin", stopped.practitioner)
        assertFalse(MedicationPage.inProgress(stopped))
        assertFailsWith<IllegalArgumentException> { MedicationPage.stopInput(prescription("2026-11-12", PrescriptionLine("X")), LocalDate.of(2026, 12, 3)) }
    }
}
