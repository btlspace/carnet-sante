package fr.carnetsante.core

import kotlinx.serialization.json.*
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
        assertEquals("\"03/12/2026\",\"2026-12-03\",\"2026-12-03\",\"0\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"2.0\",\"Insomnie\"", row)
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
    /** Adds Health Connect stages the way HealthMapper.fromRecord stores them. */
    private fun withStages(e: Entry, vararg stages: Triple<String, String, Int>): Entry {
        val payload = buildJsonObject { putJsonArray("stages") { stages.forEach { (s, t, k) -> add(buildJsonObject { put("start", s); put("end", t); put("stage", k) }) } } }
        val ext = buildJsonObject { put("url", "https://carnet.invalid/fhir/StructureDefinition/health-connect-record"); put("valueString", payload.toString()) }
        return e.copy(resource = JsonObject(e.resource + ("extension" to JsonArray(listOf(ext)))))
    }
    /** Two staged nights (8 h in bed each) and one plain night in the same week. */
    private val staged = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(
        withStages(session("2026-11-30T23:00:00+01:00", 480), Triple("2026-11-30T22:00:00Z", "2026-11-30T22:20:00Z", 1),
            Triple("2026-11-30T22:20:00Z", "2026-11-30T23:20:00Z", 5), Triple("2026-11-30T23:20:00Z", "2026-12-01T05:00:00Z", 4), Triple("2026-12-01T05:00:00Z", "2026-12-01T06:00:00Z", 6)),
        withStages(session("2026-12-01T23:00:00+01:00", 480), Triple("2026-12-01T22:00:00Z", "2026-12-01T22:40:00Z", 1),
            Triple("2026-12-01T22:40:00Z", "2026-12-02T00:40:00Z", 5), Triple("2026-12-02T00:40:00Z", "2026-12-02T05:00:00Z", 4), Triple("2026-12-02T05:00:00Z", "2026-12-02T06:00:00Z", 6)),
        session("2026-12-02T23:00:00+01:00", 420)))

    @Test fun stagesAreAveragedPerStagedNight() {
        val row = JournalReport.sleep(staged, "p1", Granularity.WEEK, d("2026-11-30"), d("2026-12-06"), paris).single()
        assertEquals(3, row.nights); assertEquals(2, row.stagedNights)
        assertEquals(SleepStages(deep = 90, light = 300, rem = 60, awake = 30, other = 0), row.stages)
        assertEquals(440, row.asleepAverage); assertEquals(460, row.inBedAverage); assertEquals(1320, row.asleepTotal)
    }
    @Test fun pdfStagesLineSaysItIsAnAveragePerNight() {
        val request = JournalExportRequest("p1", setOf(Category.SLEEP), Granularity.WEEK, d("2026-11-30"), d("2026-12-06"))
        val lines = JournalExport.lines(staged, request, paris)
        assertTrue(lines.contains("Semaine du 30/11/2026 — 7 h 20 de sommeil en moyenne sur 3 nuits (au lit 7 h 40)"), lines.toString())
        assertTrue(lines.contains("Phases en moyenne sur 2 nuits : Profond 1 h 30 · Léger 5 h 00 · Paradoxal 1 h 00 · Éveil 30 min"), lines.toString())
    }
    @Test fun csvStageColumnsArePerNightAverages() {
        val request = JournalExportRequest("p1", setOf(Category.SLEEP), Granularity.WEEK, d("2026-11-30"), d("2026-12-06"))
        val csv = JournalExport.csv(staged, request, paris)
        assertEquals(setOf("sommeil-semaine.csv"), csv.keys)
        val (header, row) = csv.getValue("sommeil-semaine.csv").lines()
        assertEquals("periode,debut,fin,nuits,sommeil_moyen_min,au_lit_moyen_min,sommeil_total_min,nuits_avec_phases,profond_moyen_min,leger_moyen_min,paradoxal_moyen_min,eveil_moyen_min,qualite_moyenne,commentaires", header)
        assertEquals("\"Semaine du 30/11/2026\",\"2026-11-30\",\"2026-12-06\",\"3\",\"440\",\"460\",\"1320\",\"2\",\"90\",\"300\",\"60\",\"30\",\"\",\"\"", row)
    }
}
