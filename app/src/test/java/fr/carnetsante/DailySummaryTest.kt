package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.health.DailySummary
import fr.carnetsante.health.DailySummary.firstDay
import fr.carnetsante.health.DailyValue
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DailySummaryTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val now = Instant.parse("2026-12-01T10:00:00Z")
    private val nov30 = LocalDate.of(2026, 11, 30)
    private val base = Snapshot(profiles = listOf(Profile("p1", "Camille"), Profile("p2", "Alex")))

    private fun steps(day: LocalDate, count: Double) = DailyValue("Steps", day, count)
    private fun merge(state: Snapshot, values: List<DailyValue>, type: String = "Steps", from: LocalDate = LocalDate.of(2026, 11, 28), to: LocalDate = LocalDate.of(2026, 12, 1)) =
        DailySummary.merge(state, "p1", type, from, to, values, zone, now)
    private fun summary(state: Snapshot, day: LocalDate, type: String = "Steps") = state.entries.single { it.sourceKey == DailySummary.sourceKey(type, day) }
    private fun extension(e: Entry) = e.resource.array("extension").single().let { (it as kotlinx.serialization.json.JsonObject).text("valueString") }

    @Test fun stepsOfADayBecomeOneActivityEntry() {
        val e = DailySummary.entry(steps(nov30, 8421.0), "p1", zone, now)
        assertEquals(Category.ACTIVITY, e.category)
        assertEquals("Steps", e.healthType)
        assertEquals(8421.0, Clinical.value(e)!!, 0.0)
        assertEquals("daily:Steps:2026-11-30", e.sourceKey)
        assertEquals(Source.HEALTH_CONNECT, e.source)
        assertEquals("Pas", e.title)
        assertEquals("2026-11-29T23:00:00Z", e.date)
        assertEquals("2026-11-29T23:00:00Z", e.resource.obj("effectivePeriod").text("start"))
        assertEquals("2026-11-30T23:00:00Z", e.resource.obj("effectivePeriod").text("end"))
        assertTrue(e.resource.toString().contains("\"activity\""))
        assertEquals("{\"daily\":true}", extension(e))
    }
    @Test fun todayEndsNow() {
        val e = DailySummary.entry(steps(LocalDate.of(2026, 12, 1), 1200.0), "p1", zone, now)
        assertEquals("2026-12-01T10:00:00Z", e.resource.obj("effectivePeriod").text("end"))
    }
    @Test fun heartRateKeepsAverageMinAndMaxButNoSamples() {
        val e = DailySummary.entry(DailyValue("HeartRate", nov30, 64.0, 48.0, 131.0), "p1", zone, now)
        assertEquals(Category.MEASURE, e.category)
        assertEquals("Fréquence cardiaque (moyenne)", e.title)
        assertEquals(64.0, Clinical.value(e)!!, 0.0)
        assertTrue(e.resource.toString().contains("\"vital-signs\""))
        assertTrue(extension(e).contains("\"min\":48.0"))
        assertTrue(extension(e).contains("\"max\":131.0"))
        assertFalse(e.resource.toString().contains("samples"))
    }
    @Test fun secondMergeWithSameValuesChangesNothing() {
        val values = listOf(steps(LocalDate.of(2026, 11, 29), 5000.0), steps(nov30, 8421.0), steps(LocalDate.of(2026, 12, 1), 1200.0))
        val first = merge(base, values)
        val second = merge(first, values)
        assertEquals(3, second.entries.size)
        first.entries.zip(second.entries).forEach { (a, b) -> assertSame(a, b) }
        assertTrue(second.changesFrom(first).isEmpty)
    }
    @Test fun changedDayKeepsItsId() {
        val first = merge(base, listOf(steps(nov30, 8421.0)))
        val second = merge(first, listOf(steps(nov30, 9000.0)))
        assertEquals(summary(first, nov30).id, summary(second, nov30).id)
        assertEquals(9000.0, Clinical.value(summary(second, nov30))!!, 0.0)
        assertEquals(1, second.entries.size)
    }
    @Test fun dayWithoutDataLosesItsSummary() {
        val early = LocalDate.of(2026, 11, 20)
        val first = merge(base, listOf(steps(early, 3000.0), steps(nov30, 8421.0)), from = early)
        val second = merge(first, emptyList(), from = LocalDate.of(2026, 11, 29))
        assertEquals(listOf(DailySummary.sourceKey("Steps", early)), second.entries.map { it.sourceKey })
    }
    @Test fun legacyPerRecordEntriesAreRemoved() {
        val legacy = DailySummary.entry(steps(nov30, 100.0), "p1", zone, now).copy(id = "legacy", sourceKey = "abc-123")
        val weight = DailySummary.entry(steps(nov30, 70.0), "p1", zone, now).copy(id = "weight", sourceKey = "w-1", healthType = "Weight", category = Category.MEASURE)
        val merged = merge(base.copy(entries = listOf(legacy, weight)), listOf(steps(nov30, 8421.0)))
        assertNull(merged.entries.find { it.id == "legacy" })
        assertSame(weight, merged.entries.single { it.id == "weight" })
        assertEquals(2, merged.entries.size)
    }
    @Test fun manualEntriesAreKept() {
        val manual = DailySummary.entry(steps(nov30, 100.0), "p1", zone, now).copy(id = "manual", source = Source.MANUAL, sourceKey = "")
        val other = DailySummary.entry(steps(nov30, 200.0), "p2", zone, now).copy(id = "other", sourceKey = "abc-456")
        val merged = merge(base.copy(entries = listOf(manual, other)), emptyList())
        assertEquals(listOf("manual", "other"), merged.entries.map { it.id })
    }
    @Test fun firstReadStartsAtTheAllowedDayAndLaterReadsADayBeforeTheLastSync() {
        assertEquals(LocalDate.of(2026, 11, 2), firstDay("", Instant.parse("2026-11-02T10:00:00Z"), now, zone))
        assertEquals(LocalDate.of(2016, 12, 3), firstDay("", Instant.EPOCH, now, zone))
        assertEquals(LocalDate.of(2026, 11, 29), firstDay("2026-11-30T08:00:00Z", Instant.EPOCH, now, zone))
    }
}
