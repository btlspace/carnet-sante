package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.*

class JournalReportTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val profile = Profile("p1", "Sam")
    private fun mood(at: String, value: String, details: Map<String, String> = emptyMap(), notes: String = "", profileId: String = "p1") =
        Clinical.create(profileId, ClinicalInput(Category.MOOD, "Humeur", at, notes, value = value, details = details))
    private fun state(vararg e: Entry) = Snapshot(profiles = listOf(profile, Profile("p2", "Lou")), entries = e.toList())
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun weekStartsOnMonday() {
        assertEquals(Period(d("2026-11-30"), d("2026-12-06"), "Semaine du 30/11/2026"), Periods.of(d("2026-12-03"), Granularity.WEEK))
        assertEquals(Period(d("2026-12-01"), d("2026-12-31"), "Décembre 2026"), Periods.of(d("2026-12-15"), Granularity.MONTH))
        assertEquals("01/12/2026", Periods.of(d("2026-12-01"), Granularity.DAY).label)
    }
    @Test fun lateEveningMoodBelongsToItsLocalDay() {
        val rows = JournalReport.mood(state(mood("2026-11-30T23:30:00+01:00", "2")), "p1", Granularity.DAY, d("2026-11-01"), d("2026-12-31"), paris)
        assertEquals(d("2026-11-30"), rows.single().period.start)
    }
    @Test fun twoMoodsTheSameDayAreAveraged() {
        val row = JournalReport.mood(state(mood("2026-12-01T08:00:00+01:00", "2"), mood("2026-12-01T20:00:00+01:00", "5")),
            "p1", Granularity.DAY, d("2026-12-01"), d("2026-12-01"), paris).single()
        assertEquals(2, row.count); assertEquals(3.5, row.average, 0.001); assertEquals(2, row.min); assertEquals(5, row.max)
    }
    @Test fun absentFactorsDoNotLowerAverages() {
        val row = JournalReport.mood(state(mood("2026-12-01T08:00:00+01:00", "3", mapOf("stress" to "8")), mood("2026-12-02T08:00:00+01:00", "3")),
            "p1", Granularity.WEEK, d("2026-11-30"), d("2026-12-06"), paris).single()
        assertEquals(mapOf("stress" to 8.0), row.factors)
    }
    @Test fun otherProfilesInactiveAndOutOfRangeAreIgnored() {
        val gone = mood("2026-12-01T08:00:00+01:00", "1").copy(active = false)
        val rows = JournalReport.mood(state(gone, mood("2026-12-01T09:00:00+01:00", "1", profileId = "p2"), mood("2026-10-01T09:00:00+02:00", "1")),
            "p1", Granularity.MONTH, d("2026-11-01"), d("2026-12-31"), paris)
        assertTrue(rows.isEmpty())
    }
    @Test fun localDayReadsPlainDatesAndOffsetDateTimes() {
        assertEquals(d("2026-12-01"), Periods.localDay("2026-12-01", paris))
        assertEquals(d("2026-12-01"), Periods.localDay("2026-11-30T23:30:00-05:00", paris))
        assertNull(Periods.localDay("hier", paris))
    }
    @Test fun emptyRangeGivesHeaderOnly() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD), Granularity.WEEK, d("2026-12-01"), d("2026-12-31"))
        val files = JournalExport.csv(state(), request, paris)
        assertEquals(setOf("humeur-semaine.csv"), files.keys)
        assertEquals(1, files.values.single().lines().size)
        assertTrue(JournalExport.lines(state(), request, paris).contains("Aucune note d'humeur sur la période."))
    }
    @Test fun pdfLinesReadTheFrenchWay() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD), Granularity.DAY, d("2026-12-01"), d("2026-12-02"))
        val lines = JournalExport.lines(state(mood("2026-12-01T08:00:00+01:00", "2", mapOf("stress" to "8")), mood("2026-12-01T20:00:00+01:00", "5", notes = "Mieux ce soir"),
            mood("2026-12-02T08:00:00+01:00", "4")), request, paris)
        assertEquals(listOf("CARNET SANTÉ — JOURNAL", "Sam", "Du 01/12/2026 au 02/12/2026 · par jour"), lines.take(3))
        assertTrue(lines.contains("01/12/2026 — humeur moyenne 3,5/5 (de 2 à 5), 2 notes"))
        assertTrue(lines.contains("Stress 8/10")); assertTrue(lines.contains("« Mieux ce soir »"))
        assertTrue(lines.contains("02/12/2026 — humeur moyenne 4/5, 1 note"))
    }
    @Test fun csvHasOneLinePerPeriodAndEscapesComments() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD), Granularity.DAY, d("2026-12-01"), d("2026-12-01"))
        val csv = JournalExport.csv(state(mood("2026-12-01T08:00:00+01:00", "4", mapOf("fatigue" to "6"), "=bonne journée")), request, paris).values.single()
        assertEquals("periode,debut,fin,notes,humeur_moyenne,humeur_min,humeur_max,stress,anxiete,fatigue,energie,ennui,irritabilite,commentaires", csv.lines()[0])
        assertEquals("\"01/12/2026\",\"2026-12-01\",\"2026-12-01\",\"1\",\"4.0\",\"4\",\"4\",\"\",\"\",\"6.0\",\"\",\"\",\"\",\"'=bonne journée\"", csv.lines()[1])
    }
    @Test fun rangeIsWrittenOnlyWhenNotesDiffer() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD), Granularity.DAY, d("2026-12-01"), d("2026-12-01"))
        val lines = JournalExport.lines(state(mood("2026-12-01T08:00:00+01:00", "4"), mood("2026-12-01T20:00:00+01:00", "4")), request, paris)
        assertTrue(lines.contains("01/12/2026 — humeur moyenne 4/5, 2 notes"), lines.toString())
    }
    @Test fun monthExportIsCutToTheChosenRange() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD), Granularity.MONTH, d("2026-12-10"), d("2026-12-20"))
        val notes = state(mood("2026-12-05T08:00:00+01:00", "1"), mood("2026-12-10T00:30:00+01:00", "3"), mood("2026-12-20T23:30:00+01:00", "5"), mood("2026-12-21T08:00:00+01:00", "1"))
        val row = JournalReport.mood(notes, "p1", Granularity.MONTH, request.from, request.to, paris).single()
        assertEquals(Period(d("2026-12-01"), d("2026-12-31"), "Décembre 2026"), row.period)
        assertEquals(2, row.count); assertEquals(4.0, row.average, 0.001)
        val csv = JournalExport.csv(notes, request, paris)
        assertEquals(setOf("humeur-mois.csv"), csv.keys)
        assertEquals("\"Décembre 2026\",\"2026-12-01\",\"2026-12-31\",\"2\",\"4.0\",\"3\",\"5\",\"\",\"\",\"\",\"\",\"\",\"\",\"\"", csv.values.single().lines()[1])
        assertTrue(JournalExport.lines(notes, request, paris).contains("Décembre 2026 — humeur moyenne 4/5 (de 3 à 5), 2 notes"))
    }
}
