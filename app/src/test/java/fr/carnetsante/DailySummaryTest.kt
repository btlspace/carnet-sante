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
    private fun merge(state: Snapshot, values: List<DailyValue>, type: String = "Steps", from: LocalDate = LocalDate.of(2026, 11, 28), to: LocalDate = LocalDate.of(2026, 12, 1), cleared: Set<LocalDate> = emptySet()) =
        DailySummary.merge(state, "p1", type, from, to, values, cleared, zone, now)
    private fun summary(state: Snapshot, day: LocalDate, type: String = "Steps") = state.entries.single { it.sourceKey == DailySummary.sourceKey(type, day) }
    private fun extension(e: Entry) = e.resource.array("extension").single().let { (it as kotlinx.serialization.json.JsonObject).text("valueString") }

    @Test fun ownStepsOnlyWhenPublished() {
        assertFalse(DailySummary.hasOwnSteps(base, "p1"))
        val manual = Entry(id = "s1", profileId = "p1", category = Category.ACTIVITY, title = "Pas", date = "2026-11-30T10:00:00+01:00", resource = kotlinx.serialization.json.JsonObject(emptyMap()), healthType = "Steps")
        assertFalse(DailySummary.hasOwnSteps(base.copy(entries = listOf(manual)), "p1"))
        val published = base.copy(entries = listOf(manual.copy(publishedId = "hc1", publishedVersion = 1)))
        assertTrue(DailySummary.hasOwnSteps(published, "p1"))
        assertFalse(DailySummary.hasOwnSteps(published, "p2"))
        // A restore marks every entry published without inserting it: nothing of this app is in Health Connect.
        assertFalse(DailySummary.hasOwnSteps(SyncPolicy.afterRestore(published), "p1"))
        assertTrue(DailySummary.hasOwnSteps(base.copy(pendingDeletes = listOf(PendingDelete("p1", "Steps", "s1"))), "p1"))
    }
    @Test fun stepsOfADayBecomeOneActivityEntry() {
        val e = DailySummary.entry(steps(nov30, 8421.0), "p1", zone, now)
        assertEquals(Category.ACTIVITY, e.category)
        assertEquals("Steps", e.healthType)
        assertEquals(8421.0, Clinical.value(e)!!, 0.0)
        assertEquals("daily:Steps:2026-11-30", e.sourceKey)
        assertEquals(Source.HEALTH_CONNECT, e.source)
        assertEquals("Pas", e.title)
        assertEquals("2026-11-30T00:00:00+01:00", e.date)
        // The entry is filed under its local day, which the export period filter reads from the date.
        assertEquals("2026-11-30", e.date.take(10))
        assertEquals("2026-11-30T00:00:00+01:00", e.resource.obj("effectivePeriod").text("start"))
        assertEquals("2026-12-01T00:00:00+01:00", e.resource.obj("effectivePeriod").text("end"))
        assertTrue(e.resource.toString().contains("\"activity\""))
        assertEquals("{\"daily\":true}", extension(e))
    }
    @Test fun todayEndsNow() {
        val e = DailySummary.entry(steps(LocalDate.of(2026, 12, 1), 1200.0), "p1", zone, now)
        assertEquals("2026-12-01T11:00:00+01:00", e.resource.obj("effectivePeriod").text("end"))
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
    @Test fun windowReReadWithoutValuesKeepsTheSummaryAndLegacyEntries() {
        // A restore on a new phone: the window is read again, but Health Connect no longer has these days.
        val first = merge(base, listOf(steps(LocalDate.of(2026, 11, 29), 3000.0), steps(nov30, 8421.0)))
        val legacy = DailySummary.entry(steps(nov30, 100.0), "p1", zone, now).copy(id = "legacy", sourceKey = "abc-123")
        val restored = first.copy(entries = first.entries + legacy)
        val second = merge(restored, emptyList())
        assertEquals(restored.entries, second.entries)
        val third = merge(restored, listOf(steps(LocalDate.of(2026, 11, 29), 3200.0)))
        assertEquals(3200.0, Clinical.value(summary(third, LocalDate.of(2026, 11, 29)))!!, 0.0)
        assertSame(summary(restored, nov30), summary(third, nov30))
        assertNotNull(third.entries.find { it.id == "legacy" })
    }
    @Test fun dayDroppedByWithoutOwnIsCleared() {
        val first = merge(base, listOf(steps(nov30, 1500.0)))
        val legacy = DailySummary.entry(steps(nov30, 100.0), "p1", zone, now).copy(id = "legacy", sourceKey = "abc-123")
        // Every step of that day now comes from this app: the day is dropped, and its summary and legacy entries go.
        val all = listOf(steps(nov30, 1200.0)); val values = DailySummary.withoutOwn(all, listOf(steps(nov30, 1200.0)))
        assertTrue(values.isEmpty())
        val merged = merge(first.copy(entries = first.entries + legacy), values, cleared = all.map { it.day }.toSet() - values.map { it.day }.toSet())
        assertTrue(merged.entries.isEmpty())
    }
    @Test fun legacyPerRecordEntriesAreRemoved() {
        val legacy = DailySummary.entry(steps(nov30, 100.0), "p1", zone, now).copy(id = "legacy", sourceKey = "abc-123")
        val weight = DailySummary.entry(steps(nov30, 70.0), "p1", zone, now).copy(id = "weight", sourceKey = "w-1", healthType = "Weight", category = Category.MEASURE)
        val merged = merge(base.copy(entries = listOf(legacy, weight)), listOf(steps(nov30, 8421.0)))
        assertNull(merged.entries.find { it.id == "legacy" })
        assertSame(weight, merged.entries.single { it.id == "weight" })
        assertEquals(2, merged.entries.size)
    }
    @Test fun legacyEntriesOutsideTheReadWindowAreKept() {
        val old = DailySummary.entry(steps(LocalDate.of(2026, 11, 20), 100.0), "p1", zone, now).copy(id = "old", sourceKey = "abc-old")
        val inside = DailySummary.entry(steps(nov30, 100.0), "p1", zone, now).copy(id = "inside", sourceKey = "abc-in")
        val merged = merge(base.copy(entries = listOf(old, inside)), listOf(steps(nov30, 8421.0)))
        assertEquals(listOf("old", DailySummary.sourceKey("Steps", nov30)), merged.entries.map { if (it.id == "old") it.id else it.sourceKey })
    }
    private val knee = Dossier("d1", "p1", "Genou")
    private fun legacy(id: String, day: LocalDate) = DailySummary.entry(steps(day, 100.0), "p1", zone, now).copy(id = id, sourceKey = "abc-$id")
    @Test fun linkOfARemovedEntryMovesToTheSummaryOfItsDay() {
        val state = base.copy(entries = listOf(legacy("l1", nov30)), dossiers = listOf(knee), links = listOf(Link("d1", "l1"))).validate()
        val merged = merge(state, listOf(steps(nov30, 8421.0))).validate()
        assertEquals(listOf(Link("d1", summary(merged, nov30).id)), merged.links)
    }
    @Test fun twoRemovedEntriesOfADayLinkedToOneDossierLeaveOneLink() {
        val state = base.copy(entries = listOf(legacy("l1", nov30), legacy("l2", nov30)), dossiers = listOf(knee), links = listOf(Link("d1", "l1"), Link("d1", "l2"))).validate()
        val merged = merge(state, listOf(steps(nov30, 8421.0))).validate()
        assertEquals(listOf(Link("d1", summary(merged, nov30).id)), merged.links)
    }
    @Test fun linkOfAnEntryOfAClearedDayIsDropped() {
        val first = merge(base, listOf(steps(nov30, 1500.0)))
        val state = first.copy(entries = first.entries + legacy("l1", nov30), dossiers = listOf(knee), links = listOf(Link("d1", "l1"), Link("d1", summary(first, nov30).id))).validate()
        val merged = merge(state, emptyList(), cleared = setOf(nov30)).validate()
        assertTrue(merged.entries.isEmpty())
        assertTrue(merged.links.isEmpty())
    }
    @Test fun linkOfAnUntouchedDayIsKept() {
        val nov29 = LocalDate.of(2026, 11, 29)
        val state = base.copy(entries = listOf(legacy("l1", nov29)), dossiers = listOf(knee), links = listOf(Link("d1", "l1"))).validate()
        val merged = merge(state, listOf(steps(nov30, 8421.0))).validate()
        assertEquals(listOf(Link("d1", "l1")), merged.links)
    }
    @Test fun fullReadWhenNoSummaryYetOrATokenIsLeft() {
        val summary = DailySummary.entry(steps(nov30, 8421.0), "p1", zone, now)
        val legacy = summary.copy(id = "legacy", sourceKey = "abc-123")
        assertTrue(DailySummary.needsFullRead(base, "p1", "Steps"))
        assertTrue(DailySummary.needsFullRead(base.copy(entries = listOf(legacy)), "p1", "Steps"))
        assertTrue(DailySummary.needsFullRead(base.copy(entries = listOf(summary)), "p2", "Steps"))
        assertTrue(DailySummary.needsFullRead(base.copy(entries = listOf(summary)), "p1", "HeartRate"))
        assertTrue(DailySummary.needsFullRead(base.copy(entries = listOf(summary), sync = SyncConfig(profileId = "p1", tokens = mapOf("Steps" to "t"))), "p1", "Steps"))
        assertFalse(DailySummary.needsFullRead(base.copy(entries = listOf(summary), sync = SyncConfig(profileId = "p1", tokens = mapOf("HeartRate" to "t"))), "p1", "Steps"))
    }
    @Test fun stepsWrittenByThisAppAreSubtracted() {
        val d1 = LocalDate.of(2026, 11, 28); val d2 = LocalDate.of(2026, 11, 29)
        val all = listOf(steps(d1, 5000.0), steps(d2, 1000.0), steps(nov30, 0.0), steps(LocalDate.of(2026, 12, 1), 300.0))
        val own = listOf(steps(d1, 1200.0), steps(d2, 1000.0), steps(LocalDate.of(2026, 12, 1), 500.0))
        assertEquals(listOf(steps(d1, 3800.0), steps(nov30, 0.0)), DailySummary.withoutOwn(all, own))
        assertEquals(all, DailySummary.withoutOwn(all, emptyList()))
    }
    @Test fun existingSummaryKeepsItsActiveFlag() {
        val first = merge(base, listOf(steps(nov30, 8421.0)))
        val hidden = first.copy(entries = first.entries.map { it.copy(active = false) })
        val same = merge(hidden, listOf(steps(nov30, 8421.0)))
        assertSame(hidden.entries.single(), same.entries.single())
        val changed = merge(hidden, listOf(steps(nov30, 9000.0)))
        assertFalse(changed.entries.single().active)
        assertEquals(9000.0, Clinical.value(changed.entries.single())!!, 0.0)
    }
    @Test fun manualEntriesAreKept() {
        val manual = DailySummary.entry(steps(nov30, 100.0), "p1", zone, now).copy(id = "manual", source = Source.MANUAL, sourceKey = "")
        val other = DailySummary.entry(steps(nov30, 200.0), "p2", zone, now).copy(id = "other", sourceKey = "abc-456")
        val merged = merge(base.copy(entries = listOf(manual, other)), emptyList())
        assertEquals(listOf("manual", "other"), merged.entries.map { it.id })
    }
    @Test fun firstReadStartsAtTheAllowedDayAndLaterReadsTheLast30DaysOrFromTheDayBeforeTheLastSync() {
        assertEquals(LocalDate.of(2026, 11, 2), firstDay("", Instant.parse("2026-11-02T10:00:00Z"), now, zone))
        assertEquals(LocalDate.of(2016, 12, 3), firstDay("", Instant.EPOCH, now, zone))
        // Data that arrives late (a watch synced a week later) is still read: at least the last 30 days.
        assertEquals(LocalDate.of(2026, 11, 1), firstDay("2026-11-30T08:00:00Z", Instant.EPOCH, now, zone))
        assertEquals(LocalDate.of(2026, 9, 30), firstDay("2026-10-01T08:00:00Z", Instant.EPOCH, now, zone))
        // Never before the allowed history start.
        assertEquals(LocalDate.of(2026, 11, 20), firstDay("2026-11-30T08:00:00Z", Instant.parse("2026-11-20T10:00:00Z"), now, zone))
    }
}
