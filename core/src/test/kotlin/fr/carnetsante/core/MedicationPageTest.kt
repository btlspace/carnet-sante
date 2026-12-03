package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import kotlin.test.*

class MedicationPageTest {
    private val profiles = listOf(Profile("p1", "Camille"))
    private fun treatment(status: String, date: String, dose: String = "1 comprimé", frequency: String = "le matin") =
        Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", date, practitioner = "Dr Martin",
            details = mapOf("status" to status, "dose" to dose, "frequency" to frequency, "route" to "Voie orale", "times" to "08:00", "reminder" to "on")))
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
        assertEquals("1 comprimé", d["dose"]); assertEquals("le matin", d["frequency"]); assertEquals("Voie orale", d["route"]); assertEquals("08:00", d["times"])
        assertEquals(t.title, stopped.title); assertEquals(t.date, stopped.date); assertEquals("Dr Martin", stopped.practitioner)
        assertFalse(MedicationPage.inProgress(stopped))
        assertFailsWith<IllegalArgumentException> { MedicationPage.stopInput(prescription("2026-11-12", PrescriptionLine("X")), LocalDate.of(2026, 12, 3)) }
    }

    @Test fun theRouteBelongsToTheMedication() {
        val old = treatment("completed", "2025-03-01")
        val bare = card(old)
        assertEquals("Voie orale", MedicationPage.route(bare), "an older treatment gives its route until the card has one")
        assertEquals("voie orale", MedicationPage.describe(bare))
        assertEquals("Voie rectale", MedicationPage.withRoute(mapOf("route" to "Voie rectale"), bare)["route"], "no route on the card: an older treatment keeps its own")
        assertEquals("Voie orale", MedicationPage.withRoute(mapOf("dose" to "1 comprimé"), bare)["route"], "a new treatment takes the route of the others")
        var s = Snapshot(profiles = profiles, entries = listOf(old)).validate()
        s = Directory.save(s, DirectoryItem(kind = DirectoryKind.MEDICATION, name = "Lévothyroxine 75 µg", profileId = "p1", form = "comprimé", route = "Sublinguale"))
        val stored = Directory.cards(s, DirectoryKind.MEDICATION, "p1").single()
        assertEquals("Comprimés · sublinguale", MedicationPage.describe(stored))
        assertEquals("Sublinguale", MedicationPage.withRoute(mapOf("dose" to "1 comprimé", "route" to "Voie orale"), stored)["route"])
        assertEquals(mapOf("route" to "Voie orale"), MedicationPage.withRoute(mapOf("route" to "Voie orale"), null), "no card: the route already written stays")
        // Merging keeps the route of either card.
        val merged = Directory.merge(s, stored, DirectoryItem(kind = DirectoryKind.MEDICATION, name = "Levothyrox", profileId = "p1"))
        assertEquals("Sublinguale", merged.directory.single().route)
    }
}
