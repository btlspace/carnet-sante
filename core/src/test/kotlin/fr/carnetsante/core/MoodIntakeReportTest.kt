package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.*

class MoodIntakeReportTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun d(s: String) = LocalDate.parse(s)
    private fun mood(at: String, value: String) = Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", at, value = value))
    private fun intake(at: String, title: String, status: String = "completed") = Clinical.create("p1", ClinicalInput(Category.INTAKE, title, at, details = mapOf("intakeStatus" to status)))
    private fun snap(vararg e: Entry) = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = e.toList())
    private val week1 = d("2026-11-30") to d("2026-12-06")
    private val week1Intakes = (1..6).map { intake("2026-12-0${it}T08:00:00+01:00", "A") } + intake("2026-12-01T20:00:00+01:00", "A", "not-done") + listOf(intake("2026-12-01T09:00:00+01:00", "B"), intake("2026-12-02T09:00:00+01:00", "B"))
    private val state = snap(*(week1Intakes + mood("2026-12-01T10:00:00+01:00", "3") + mood("2026-12-02T10:00:00+01:00", "4")).toTypedArray())
    private fun rows(s: Snapshot = state) = JournalReport.moodAndIntakes(s, "p1", Granularity.WEEK, week1.first, week1.second, paris)

    @Test fun eachMedicationOfAWeekGetsTheWeeksMood() {
        val r = rows()
        assertEquals(listOf("A", "B"), r.map { it.medication })
        assertTrue(r.all { it.moodAverage == 3.5 && it.moodCount == 2 })
        assertEquals(86, r[0].adherence)
        assertEquals(100, r[1].adherence)
    }
    @Test fun weekWithoutMoodKeepsItsIntakes() {
        val r = rows(snap(*week1Intakes.toTypedArray()))
        assertEquals(2, r.size)
        assertTrue(r.all { it.moodAverage == null && it.moodCount == 0 })
    }
    @Test fun weekWithMoodButNoIntakeHasNoRow() {
        assertTrue(rows(snap(mood("2026-12-01T10:00:00+01:00", "3"))).isEmpty())
    }
    @Test fun pdfSectionOnlyWhenBothKindsAreAsked() {
        fun req(vararg k: Category) = JournalExportRequest("p1", k.toSet(), Granularity.WEEK, week1.first, week1.second)
        assertFalse(JournalExport.lines(state, req(Category.MOOD), paris).contains("HUMEUR ET MÉDICAMENTS"))
        assertFalse(JournalExport.lines(state, req(Category.INTAKE), paris).contains("HUMEUR ET MÉDICAMENTS"))
        val lines = JournalExport.lines(state, req(Category.MOOD, Category.INTAKE), paris)
        assertTrue(lines.contains("HUMEUR ET MÉDICAMENTS"))
        assertTrue(lines.contains("Semaine du 30/11/2026 — A : 6 prises sur 7 (86 %) · humeur moyenne 3,5/5 (2 notes)"))
        assertEquals("Lecture côte à côte : ce tableau ne prouve aucun lien de cause à effet.", lines.last())
        val noMood = JournalExport.lines(snap(intake("2026-12-01T08:00:00+01:00", "A")), req(Category.MOOD, Category.INTAKE), paris)
        assertTrue(noMood.contains("Semaine du 30/11/2026 — A : 1 prise sur 1 (100 %) · pas de note d'humeur"))
        assertTrue(JournalExport.lines(state.copy(entries = emptyList()), req(Category.MOOD, Category.INTAKE), paris).none { it == "HUMEUR ET MÉDICAMENTS" })
    }
    @Test fun singularMoodNote() {
        val s = snap(intake("2026-12-01T08:00:00+01:00", "A"), mood("2026-12-01T10:00:00+01:00", "4"))
        val request = JournalExportRequest("p1", setOf(Category.MOOD, Category.INTAKE), Granularity.WEEK, week1.first, week1.second)
        assertTrue(JournalExport.lines(s, request, paris).contains("Semaine du 30/11/2026 — A : 1 prise sur 1 (100 %) · humeur moyenne 4/5 (1 note)"))
    }
    @Test fun csvHasOneLinePerMedicationAndPeriod() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD, Category.INTAKE), Granularity.WEEK, week1.first, week1.second)
        val csv = JournalExport.csv(state, request, paris).getValue("humeur-prises-semaine.csv").split("\r\n")
        assertEquals("periode,debut,fin,medicament,prises,non_prises,observance_pct,humeur_moyenne,notes_humeur", csv[0])
        assertEquals(3, csv.size)
        assertTrue(csv[1].endsWith("\"86\",\"3.5\",\"2\""), csv[1])
        assertFalse(JournalExport.csv(state, request.copy(kinds = setOf(Category.INTAKE)), paris).containsKey("humeur-prises-semaine.csv"))
    }
}
