package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.*

class SleepReportTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun d(s: String) = LocalDate.parse(s)
    private fun session(start: String, minutes: Int) =
        Clinical.create("p1", ClinicalInput(Category.ACTIVITY, "Sommeil", start, measure = "SleepSession", value = "$minutes")).copy(source = Source.MANUAL)
    private fun note(date: String, value: String, text: String = "") = Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", date, text, value = value))
    private val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(
        session("2026-11-30T23:00:00+01:00", 480), session("2026-12-01T23:30:00+01:00", 420),
        note("2026-12-01", "4", "Calme"), note("2026-12-03", "2", "Insomnie")))

    @Test fun weekAveragesNightsWithSessions() {
        val row = JournalReport.sleep(state, "p1", Granularity.WEEK, d("2026-11-30"), d("2026-12-06"), paris).single()
        assertEquals(2, row.nights); assertEquals(450, row.asleepAverage); assertEquals(900, row.asleepTotal)
        assertEquals(3.0, row.quality!!, 0.001); assertEquals(listOf("Calme", "Insomnie"), row.comments)
    }
    @Test fun noteOnlyNightsCountQualityNotDuration() {
        val row = JournalReport.sleep(state, "p1", Granularity.DAY, d("2026-12-03"), d("2026-12-03"), paris).single()
        assertEquals(0, row.nights); assertEquals(0, row.asleepAverage); assertEquals(2.0, row.quality!!, 0.001)
    }
    @Test fun exportAddsASleepFileAndSection() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD, Category.SLEEP), Granularity.WEEK, d("2026-11-30"), d("2026-12-06"))
        assertEquals(setOf("humeur-semaine.csv", "sommeil-semaine.csv"), JournalExport.csv(state, request, paris).keys)
        val lines = JournalExport.lines(state, request, paris)
        assertTrue(lines.indexOf("HUMEUR") < lines.indexOf("SOMMEIL"))
        assertTrue(lines.any { it.startsWith("Semaine du 30/11/2026 — 7 h 30 de sommeil en moyenne sur 2 nuits") })
    }
    @Test fun noteOnlyPeriodIsWrittenWithoutDuration() {
        val request = JournalExportRequest("p1", setOf(Category.SLEEP), Granularity.DAY, d("2026-12-03"), d("2026-12-03"))
        assertTrue(JournalExport.lines(state, request, paris).contains("03/12/2026 — pas de donnée de sommeil · qualité 2/5"))
        val row = JournalExport.csv(state, request, paris).getValue("sommeil-jour.csv").lines()[1]
        assertEquals("\"03/12/2026\",\"2026-12-03\",\"2026-12-03\",\"0\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"2.0\",\"Insomnie\"", row)
    }
    @Test fun emptyRangeSaysSo() {
        val request = JournalExportRequest("p1", setOf(Category.SLEEP), Granularity.MONTH, d("2027-01-01"), d("2027-01-31"))
        assertTrue(JournalExport.lines(state, request, paris).contains("Aucune nuit sur la période."))
    }
    @Test fun sleepLineSingularAndBedTimeOmittedWhenEqual() {
        val request = JournalExportRequest("p1", setOf(Category.SLEEP), Granularity.DAY, d("2026-12-01"), d("2026-12-01"))
        assertTrue(JournalExport.lines(state, request, paris).contains("01/12/2026 — 8 h 00 de sommeil en moyenne sur 1 nuit · qualité 4/5"))
        assertEquals("sommeil-jour.csv", JournalExport.csv(state, request.copy(kinds = setOf(Category.SLEEP, Category.MOOD)), paris).keys.sorted().last())
    }
}
