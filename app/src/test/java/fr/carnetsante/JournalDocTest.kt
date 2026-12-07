package fr.carnetsante

import fr.carnetsante.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class JournalDocTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 1)
    private val alice = Profile("a", "Alice Martin", birthDate = "1987-03-14", gender = "female", nir = "287037511604232")
    private fun mood(day: String, level: String, notes: String = "", details: Map<String, String> = emptyMap()) =
        Clinical.create("a", ClinicalInput(Category.MOOD, "Humeur", "${day}T09:00:00+01:00", notes = notes, value = level, details = details))
    private fun intake(day: String, status: String) =
        Clinical.create("a", ClinicalInput(Category.INTAKE, "Lévothyroxine", "${day}T08:00:00+01:00", details = mapOf("intakeStatus" to status)))
    private fun request(vararg kinds: Category) = JournalExportRequest("a", kinds.toSet(), Granularity.WEEK, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 29))
    private fun doc(state: Snapshot, request: JournalExportRequest) = JournalDoc.blocks(state, request, zone, today)
    private fun headings(blocks: List<PdfBlock>) = blocks.filterIsInstance<PdfBlock.Heading>().map { it.text }
    private fun table(blocks: List<PdfBlock>, heading: String) = blocks.dropWhile { it != PdfBlock.Heading(heading) }.drop(1).takeWhile { it !is PdfBlock.Heading }.filterIsInstance<PdfBlock.Table>().single()

    @Test fun headerNamesThePersonAndThePeriodWithoutTheSocialSecurityNumber() {
        val all = doc(Snapshot(profiles = listOf(alice)), request(Category.MOOD))
        assertEquals(PdfBlock.Header("Humeur, sommeil et prises", "Alice Martin", listOf("Née le 14 mars 1987 · 39 ans · Féminin"), "Édité le 1er déc. 2026"), all.first())
        assertTrue(all.any { it is PdfBlock.Text && it.text.startsWith("Du ") && it.text.endsWith(", par semaine") })
        assertEquals(listOf(PdfBlock.Heading("Humeur"), PdfBlock.Text("Aucune note d'humeur sur la période.", muted = true)), all.takeLast(2))
    }

    @Test fun moodHasOneRowPerPeriodAndItsCommentsUnderTheTable() {
        val state = Snapshot(profiles = listOf(alice), entries = listOf(
            mood("2026-11-03", "2", "Mauvaise nuit", mapOf("stress" to "7")), mood("2026-11-05", "4"), mood("2026-11-17", "5")))
        val all = doc(state, request(Category.MOOD))
        val rows = table(all, "Humeur").rows
        assertEquals(2, rows.size)
        assertEquals(listOf("3/5", "2 à 4", "2", "Stress 7"), rows[0].drop(1))
        assertEquals(listOf("5/5", "5", "1", ""), rows[1].drop(1))
        assertTrue(PdfBlock.Text("« Mauvaise nuit »") in all)
        // Notes outside the period stay out.
        assertEquals(1, table(doc(state, request(Category.MOOD).copy(from = LocalDate.of(2026, 11, 16))), "Humeur").rows.size)
    }

    @Test fun intakesAndMoodAreSetSideBySide() {
        val state = Snapshot(profiles = listOf(alice), entries = listOf(
            mood("2026-11-03", "3"), intake("2026-11-03", "completed"), intake("2026-11-04", "completed"), intake("2026-11-05", "not-done")))
        val all = doc(state, request(Category.MOOD, Category.INTAKE))
        assertEquals(listOf("Humeur", "Prises de médicaments", "Humeur et médicaments"), headings(all))
        val intakes = table(all, "Prises de médicaments")
        assertEquals(listOf("Lévothyroxine", "2", "1"), intakes.rows.single().drop(1))
        assertEquals(setOf(0 to 3), intakes.warn)
        assertEquals(listOf("Lévothyroxine", "2 sur 3", "67 %", "3/5 (1 note)"), table(all, "Humeur et médicaments").rows.single().drop(1))
        assertTrue(all.last() is PdfBlock.Note)
        // Intakes alone: no side-by-side table.
        assertEquals(listOf("Prises de médicaments"), headings(doc(state, request(Category.INTAKE))))
    }
}
