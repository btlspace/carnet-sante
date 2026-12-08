package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.*

class SleepDiaryTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.parse("2026-12-06")
    private fun t(s: String) = LocalTime.parse(s)
    private fun at(s: String) = java.time.LocalDateTime.parse(s).atZone(zone).toInstant()
    private val clocks = DiaryClocks(t("23:10"), t("23:30"), t("23:50"), listOf(t("03:10") to t("03:40"), t("05:40") to t("05:50")), t("07:05"), t("07:20"),
        listOf(Triple(t("14:00"), t("14:30"), false), Triple(t("16:00"), t("16:45"), true)))
    private fun note(diary: SleepDiary?, value: String = "3", notes: String = "") =
        Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", day.toString(), notes, value = value, details = diary?.let { SleepDiaries.details(it, zone) }.orEmpty()))

    @Test fun eveningHoursBelongToTheDayBeforeTheWakeUp() {
        val d = SleepDiaries.resolve(day, clocks, zone)
        assertEquals(at("2026-12-05T23:10"), d.bed); assertEquals(at("2026-12-05T23:30"), d.lightsOff); assertEquals(at("2026-12-05T23:50"), d.onset)
        assertEquals(at("2026-12-06T07:05"), d.wake); assertEquals(at("2026-12-06T07:20"), d.rise)
        assertEquals(listOf(Span(at("2026-12-06T03:10"), at("2026-12-06T03:40")), Span(at("2026-12-06T05:40"), at("2026-12-06T05:50"))), d.awakenings)
        assertEquals(listOf(Span(at("2026-12-06T14:00"), at("2026-12-06T14:30"))), d.sleepiness)
        assertEquals(listOf(Span(at("2026-12-06T16:00"), at("2026-12-06T16:45"))), d.naps)
    }
    @Test fun hoursAfterMidnightStayOnTheWakeUpDay() {
        val d = SleepDiaries.resolve(day, DiaryClocks(bed = t("23:50"), lightsOff = t("00:05"), onset = t("00:30"), wake = t("08:45")), zone)
        assertEquals(at("2026-12-05T23:50"), d.bed); assertEquals(at("2026-12-06T00:05"), d.lightsOff); assertEquals(at("2026-12-06T00:30"), d.onset)
    }
    @Test fun derivedDurations() {
        val d = SleepDiaries.resolve(day, clocks, zone)
        assertEquals(490, d.inBedMinutes); assertEquals(20, d.latencyMinutes); assertEquals(40, d.awakeMinutes)
        assertEquals(435 - 40, d.asleepMinutes); assertEquals(81, d.efficiency)
    }
    @Test fun aNightWithoutWakeUpEndsByNoon() {
        val d = SleepDiaries.resolve(day, DiaryClocks(bed = t("23:00"), onset = t("01:00")), zone)
        assertEquals(at("2026-12-05T23:00"), d.bed); assertEquals(at("2026-12-06T01:00"), d.onset)
        assertNull(d.asleepMinutes); assertNull(d.inBedMinutes); assertNull(d.efficiency)
    }
    @Test fun anAwakeningWithoutEndCountsNoTimeAwake() {
        val d = SleepDiaries.resolve(day, DiaryClocks(onset = t("23:50"), awakenings = listOf(t("03:00") to null), wake = t("07:00")), zone)
        assertEquals(1, d.awakenings.size); assertEquals(0, d.awakeMinutes); assertEquals(430, d.asleepMinutes)
    }
    @Test fun inconsistentHoursAreRefused() {
        fun bad(c: DiaryClocks) { assertFailsWith<IllegalArgumentException> { SleepDiaries.resolve(day, c, zone) } }
        bad(DiaryClocks(bed = t("08:00"), lightsOff = t("07:30"), onset = t("07:10"), wake = t("07:05")))               // more than 24 hours
        bad(DiaryClocks(onset = t("23:50"), awakenings = listOf(t("23:00") to t("23:20")), wake = t("07:00")))            // awake before falling asleep
        bad(DiaryClocks(onset = t("23:50"), awakenings = listOf(t("06:50") to t("07:30")), wake = t("07:00")))            // ends after the wake-up
        bad(DiaryClocks(onset = t("23:50"), awakenings = listOf(t("03:00") to t("04:00"), t("03:30") to t("03:45")), wake = t("07:00")))
        bad(DiaryClocks(daytime = listOf(Triple(t("15:00"), t("14:00"), false))))
    }
    @Test fun diaryIsStoredInTheSleepNoteAndReadBack() {
        val d = SleepDiaries.resolve(day, clocks, zone)
        val e = note(d, notes = "Réveillée deux fois.")
        assertEquals("sleep-quality", Journal.code(e.resource)); assertEquals(3, Journal.level(e)); assertEquals(Category.SLEEP, Fhir.category(e.resource))
        assertEquals("2026-12-05T23:10:00+01:00", e.resource.array("component")[0].jsonObject.text("valueDateTime"))
        assertEquals(d, SleepDiaries.of(e))
        assertEquals(clocks, SleepDiaries.clocks(SleepDiaries.of(e)!!, zone))
    }
    @Test fun revisingANoteKeepsItsHours() {
        val e = note(SleepDiaries.resolve(day, clocks, zone))
        val revised = Clinical.revise(e, ClinicalInput(Category.SLEEP, "Nuit", day.toString(), "Mieux", value = "4", details = Clinical.details(e)))
        assertEquals(SleepDiaries.of(e), SleepDiaries.of(revised)); assertEquals(4, Journal.level(revised))
    }
    @Test fun hoursAloneMakeANoteButNothingDoesNot() {
        val e = note(SleepDiaries.resolve(day, DiaryClocks(wake = t("07:00")), zone), value = "")
        assertNull(Journal.level(e)); assertNull(e.resource["valueInteger"]); assertEquals("Carnet du sommeil", Clinical.summary(e))
        assertFailsWith<IllegalArgumentException> { note(null, value = "") }
    }
    @Test fun aNoteWithoutHoursHasNoDiary() { assertNull(SleepDiaries.of(note(null))); assertNull(note(null).resource["component"]) }
    @Test fun hoursFarFromTheNightAreRefused() {
        assertFailsWith<IllegalArgumentException> { Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", day.toString(), value = "3", details = mapOf("bed" to "2026-11-05T23:10:00+01:00"))) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", day.toString(), value = "3", details = mapOf("bed" to "23:10"))) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", day.toString(), value = "3", details = mapOf("stress" to "3"))) }
    }

    private fun session(start: String, end: String): Entry {
        val resource = buildJsonObject {
            put("resourceType", "Observation"); put("id", "s$start")
            putJsonObject("effectivePeriod") { put("start", at(start).toString()); put("end", at(end).toString()) }
        }
        return Entry("s$start", "p1", Category.ACTIVITY, "Sommeil", at(end).toString(), source = Source.HEALTH_CONNECT, sourceLabel = "Montre", healthType = "SleepSession", resource = resource)
    }
    @Test fun reportListsEveryNightWithNotedAndMeasuredSleep() {
        val noted = note(SleepDiaries.resolve(day, clocks, zone), notes = "Réveillée deux fois.")
        val snapshot = Snapshot(profiles = listOf(Profile("p1", "Camille")), entries = listOf(noted, session("2026-12-05T23:48", "2026-12-06T07:04"), session("2026-12-04T23:30", "2026-12-05T06:30")))
        val nights = SleepDiaryReport.nights(snapshot, "p1", LocalDate.parse("2026-12-04"), day, zone)
        assertEquals(listOf("2026-12-04", "2026-12-05", "2026-12-06"), nights.map { it.wakeDate.toString() })
        assertNull(nights[0].diary); assertNull(nights[0].measured)
        assertNull(nights[1].diary); assertEquals(420, nights[1].measured?.asleepMinutes)
        assertEquals(3, nights[2].quality); assertEquals("Réveillée deux fois.", nights[2].notes); assertEquals(listOf("Montre"), nights[2].measured?.sources)
        assertEquals(listOf(Span(at("2026-12-05T23:48"), at("2026-12-06T07:04"))), nights[2].measured?.asleep)
        val a = SleepDiaryReport.averages(nights, zone)
        assertEquals(3, a.nights); assertEquals(1, a.noted); assertEquals(2, a.measured)
        assertEquals(23 * 60 + 10, a.bed); assertEquals(7 * 60 + 5, a.wake); assertEquals(20, a.latency); assertEquals(395, a.asleep); assertEquals(81, a.efficiency)
        assertEquals(2.0, a.awakenings); assertEquals(40, a.awake); assertEquals(3.0, a.quality); assertEquals(1, a.sleepyDays); assertEquals(1, a.napDays)
        assertEquals(23 * 60 + 39, a.measuredOnset); assertEquals(6 * 60 + 47, a.measuredWake); assertEquals(428, a.measuredAsleep); assertNull(a.measuredAwake)
    }
    @Test fun aMeasuredNapIsDrawnButLeftOutOfTheNightTotals() {
        val snapshot = Snapshot(profiles = listOf(Profile("p1", "Camille")), entries = listOf(session("2026-12-05T23:00", "2026-12-06T07:00"), session("2026-12-06T14:00", "2026-12-06T15:00")))
        val measured = SleepDiaryReport.nights(snapshot, "p1", day, day, zone).single().measured!!
        assertEquals(at("2026-12-06T07:00"), measured.end); assertEquals(480, measured.asleepMinutes)
        assertEquals(2, measured.asleep.size)
    }
    @Test fun aNapDoesNotChangeTheTotalsOfANightWithPartialStages() {
        val staged = session("2026-12-05T23:00", "2026-12-06T07:00").let { s ->
            val stages = """{"stages":[{"start":"${at("2026-12-06T03:00")}","end":"${at("2026-12-06T03:10")}","stage":1}]}"""
            s.copy(resource = JsonObject(s.resource + ("extension" to buildJsonArray { addJsonObject { put("url", "https://carnet.invalid/fhir/StructureDefinition/health-connect-record"); put("valueString", stages) } })))
        }
        fun measured(vararg entries: Entry) = SleepDiaryReport.nights(Snapshot(profiles = listOf(Profile("p1", "Camille")), entries = entries.toList()), "p1", day, day, zone).single().measured!!
        val alone = measured(staged); val withNap = measured(staged, session("2026-12-06T14:00", "2026-12-06T15:00"))
        assertEquals(470, alone.asleepMinutes); assertEquals(470, withNap.asleepMinutes); assertEquals(10, withNap.awakeMinutes)
    }
    @Test fun clockAveragesCrossMidnight() {
        val a = SleepDiaryReport.averages(listOf(
            DiaryNight(day, SleepDiary(bed = at("2026-12-05T23:30")), null, "", null), DiaryNight(day.plusDays(1), SleepDiary(bed = at("2026-12-07T00:30")), null, "", null)), zone)
        assertEquals(0, a.bed); assertNull(a.asleep); assertNull(a.efficiency); assertNull(a.awakenings)
    }
    @Test fun clockAveragesCrossNoon() {
        val a = SleepDiaryReport.averages(listOf(
            DiaryNight(day, SleepDiary(wake = at("2026-12-06T11:30")), null, "", null), DiaryNight(day.plusDays(1), SleepDiary(wake = at("2026-12-07T12:30")), null, "", null)), zone)
        assertEquals(12 * 60, a.wake)
    }
    @Test fun awakeningsCountEvenWithoutSleepOnset() {
        val a = SleepDiaryReport.averages(listOf(DiaryNight(day, SleepDiaries.resolve(day, DiaryClocks(bed = t("23:00"), awakenings = listOf(t("03:00") to t("03:30")), wake = t("07:00")), zone), null, "", null)), zone)
        assertEquals(1.0, a.awakenings); assertEquals(30, a.awake)
    }
}
