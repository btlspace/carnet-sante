package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.*

class IntakeReportTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun d(s: String) = LocalDate.parse(s)
    private val treatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01", details = mapOf("status" to "active")), id = "levo")
    private fun intake(at: String, status: String = "completed", title: String = "Lévothyroxine", treatmentId: String = "levo", notes: String = "") =
        Clinical.create("p1", ClinicalInput(Category.INTAKE, title, at, notes, details = mapOf("intakeStatus" to status, "treatment" to treatmentId)))
    private val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(treatment,
        intake("2026-12-01T08:00:00+01:00"), intake("2026-12-02T08:00:00+01:00", "not-done"),
        intake("2026-12-02T14:00:00+01:00", title = "Paracétamol 1 g", treatmentId = "")))

    @Test fun weekCountsTakenAndSkippedPerMedication() {
        val rows = JournalReport.intakes(state, "p1", Granularity.WEEK, d("2026-11-30"), d("2026-12-06"), paris)
        assertEquals(listOf("Lévothyroxine 75 µg" to (1 to 1), "Paracétamol 1 g" to (1 to 0)), rows.map { it.medication to (it.taken to it.skipped) })
    }
    @Test fun exportAddsAnIntakeFileAndSection() {
        val request = JournalExportRequest("p1", setOf(Category.INTAKE), Granularity.DAY, d("2026-12-02"), d("2026-12-02"))
        assertEquals("periode,debut,fin,medicament,prises,non_prises", JournalExport.csv(state, request, paris).getValue("prises-jour.csv").lines()[0])
        assertTrue(JournalExport.lines(state, request, paris).contains("02/12/2026 — Lévothyroxine 75 µg : 0 prise, 1 non prise"))
    }
    @Test fun csvRowsAreQuotedAndHideTreatmentIds() {
        val request = JournalExportRequest("p1", setOf(Category.INTAKE), Granularity.WEEK, d("2026-11-30"), d("2026-12-06"))
        val csv = JournalExport.csv(state, request, paris).getValue("prises-semaine.csv")
        assertEquals(listOf("periode,debut,fin,medicament,prises,non_prises",
            "\"Semaine du 30/11/2026\",\"2026-11-30\",\"2026-12-06\",\"Lévothyroxine 75 µg\",\"1\",\"1\"",
            "\"Semaine du 30/11/2026\",\"2026-11-30\",\"2026-12-06\",\"Paracétamol 1 g\",\"1\",\"0\""), csv.split("\r\n"))
        assertFalse(csv.contains("levo"))
    }
    @Test fun formulaLikeMedicationNameIsNeutralised() {
        val s = state.copy(entries = listOf(intake("2026-12-01T08:00:00+01:00", title = "=HYPERLINK(\"x\")", treatmentId = "")))
        val request = JournalExportRequest("p1", setOf(Category.INTAKE), Granularity.DAY, d("2026-12-01"), d("2026-12-01"))
        assertTrue(JournalExport.csv(s, request, paris).getValue("prises-jour.csv").lines()[1].contains("\"'=HYPERLINK"))
    }
    @Test fun renamedTreatmentTitleWinsAndSpellingsMerge() {
        val s = state.copy(entries = listOf(treatment, intake("2026-12-01T08:00:00+01:00", title = "Ancien nom"),
            intake("2026-12-01T09:00:00+01:00", title = " paracétamol 1 g ", treatmentId = ""), intake("2026-12-01T10:00:00+01:00", title = "Paracétamol 1 G", treatmentId = "")))
        val rows = JournalReport.intakes(s, "p1", Granularity.DAY, d("2026-12-01"), d("2026-12-01"), paris)
        assertEquals(listOf("Lévothyroxine 75 µg" to 1, "paracétamol 1 g" to 2), rows.map { it.medication to it.taken })
    }
    @Test fun periodsWithoutDataOtherProfilesInactiveAndOutOfRangeAreOmitted() {
        val other = Clinical.create("p2", ClinicalInput(Category.INTAKE, "Autre", "2026-12-01T08:00:00+01:00", details = mapOf("intakeStatus" to "completed")))
        val s = state.copy(entries = state.entries + other + intake("2026-12-01T20:00:00+01:00", title = "Vieux", treatmentId = "").copy(active = false) + intake("2026-12-20T08:00:00+01:00"))
        val rows = JournalReport.intakes(s, "p1", Granularity.DAY, d("2026-12-01"), d("2026-12-05"), paris)
        assertEquals(listOf("01/12/2026" to "Lévothyroxine 75 µg", "02/12/2026" to "Lévothyroxine 75 µg", "02/12/2026" to "Paracétamol 1 g"), rows.map { it.period.label to it.medication })
    }
    @Test fun pluralsAndEmptyRange() {
        val s = state.copy(entries = listOf(treatment) + (1..2).map { intake("2026-12-01T0$it:00:00+01:00") } + (1..2).map { intake("2026-12-01T1$it:00:00+01:00", "not-done") })
        val request = JournalExportRequest("p1", setOf(Category.INTAKE), Granularity.DAY, d("2026-12-01"), d("2026-12-01"))
        assertTrue(JournalExport.lines(s, request, paris).contains("01/12/2026 — Lévothyroxine 75 µg : 2 prises, 2 non prises"))
        val empty = request.copy(from = d("2027-01-01"), to = d("2027-01-31"), granularity = Granularity.MONTH)
        assertEquals(listOf("PRISES DE MÉDICAMENTS", "Aucune prise sur la période."), JournalExport.lines(state, empty, paris).takeLast(2))
        assertEquals("periode,debut,fin,medicament,prises,non_prises", JournalExport.csv(state, empty, paris).getValue("prises-mois.csv"))
    }
    @Test fun intakeSectionComesLastAfterBlankLineAndOthersAreUnchanged() {
        val all = JournalExportRequest("p1", setOf(Category.MOOD, Category.SLEEP, Category.INTAKE), Granularity.DAY, d("2026-12-01"), d("2026-12-01"))
        val lines = JournalExport.lines(state, all, paris)
        assertTrue(lines.indexOf("SOMMEIL") < lines.indexOf("PRISES DE MÉDICAMENTS")); assertEquals("", lines[lines.indexOf("PRISES DE MÉDICAMENTS") - 1])
        assertEquals(setOf("humeur-jour.csv", "sommeil-jour.csv", "prises-jour.csv", "humeur-prises-jour.csv"), JournalExport.csv(state, all, paris).keys)
        val moodSleep = all.copy(kinds = setOf(Category.MOOD, Category.SLEEP))
        assertEquals(lines.take(lines.indexOf("PRISES DE MÉDICAMENTS") - 1), JournalExport.lines(state, moodSleep, paris))
    }
}
