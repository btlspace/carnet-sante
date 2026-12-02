package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.*

class SleepTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun d(s: String) = LocalDate.parse(s)
    private fun session(start: String, minutes: Int, source: Source = Source.HEALTH_CONNECT, app: String = "montre", profileId: String = "p1") =
        Clinical.create(profileId, ClinicalInput(Category.ACTIVITY, "Sommeil", start, measure = "SleepSession", value = "$minutes"))
            .copy(source = source, sourceLabel = app, sourceKey = "$app|$start")
    /** Adds Health Connect stages the way HealthMapper.fromRecord stores them. */
    private fun withStages(e: Entry, vararg stages: Triple<String, String, Int>): Entry {
        val payload = buildJsonObject { putJsonArray("stages") { stages.forEach { (s, t, k) -> add(buildJsonObject { put("start", s); put("end", t); put("stage", k) }) } } }
        val ext = buildJsonObject { put("url", "https://carnet.invalid/fhir/StructureDefinition/health-connect-record"); put("valueString", payload.toString()) }
        return e.copy(resource = JsonObject(e.resource + ("extension" to JsonArray(listOf(ext)))))
    }
    private fun note(date: String, value: String) = Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", date, value = value))
    private fun state(vararg e: Entry, sync: SyncConfig = SyncConfig()) = Snapshot(profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou")), entries = e.toList(), sync = sync)

    @Test fun nightBelongsToWakeDate() {
        val night = Sleep.nights(state(session("2026-11-30T23:10:00+01:00", 475)), "p1", d("2026-11-29"), d("2026-12-02"), paris).single()
        assertEquals(d("2026-12-01"), night.wakeDate); assertEquals(475, night.inBedMinutes)
    }
    @Test fun overlappingSessionsCountOnce() {
        val nights = Sleep.nights(state(session("2026-11-30T23:00:00+01:00", 480), session("2026-11-30T23:20:00+01:00", 440, app = "téléphone")),
            "p1", d("2026-12-01"), d("2026-12-01"), paris)
        assertEquals(480, nights.single().inBedMinutes); assertEquals(1, nights.single().sessions.size)
    }
    @Test fun stagesGiveAsleepTime() {
        val s = withStages(session("2026-11-30T23:00:00+01:00", 480),
            Triple("2026-11-30T22:00:00Z", "2026-11-30T22:10:00Z", 1), Triple("2026-11-30T22:10:00Z", "2026-11-30T23:10:00Z", 5),
            Triple("2026-11-30T23:10:00Z", "2026-12-01T04:30:00Z", 4), Triple("2026-12-01T04:30:00Z", "2026-12-01T06:00:00Z", 6))
        val night = Sleep.nights(state(s), "p1", d("2026-12-01"), d("2026-12-01"), paris).single()
        assertEquals(SleepStages(deep = 60, light = 320, rem = 90, awake = 10, other = 0), night.stages)
        assertEquals(470, night.asleepMinutes)
    }
    @Test fun stageSecondsAreSummedBeforeRounding() {
        val s = withStages(session("2026-11-30T23:00:00+01:00", 480),
            Triple("2026-11-30T22:00:00Z", "2026-11-30T22:00:30Z", 1), Triple("2026-11-30T22:00:30Z", "2026-11-30T22:31:00Z", 5),
            Triple("2026-11-30T22:31:00Z", "2026-11-30T22:31:30Z", 1), Triple("2026-11-30T22:31:30Z", "2026-12-01T06:00:00Z", 4))
        val night = Sleep.nights(state(s), "p1", d("2026-12-01"), d("2026-12-01"), paris).single()
        assertEquals(SleepStages(deep = 30, light = 448, rem = 0, awake = 1, other = 0), night.stages)
        assertEquals(479, night.asleepMinutes)
    }
    @Test fun sessionWithoutStagesHasNoStages() {
        val night = Sleep.nights(state(session("2026-11-30T23:00:00+01:00", 420, Source.MANUAL)), "p1", d("2026-12-01"), d("2026-12-01"), paris).single()
        assertNull(night.stages); assertEquals(420, night.asleepMinutes)
    }
    @Test fun noteWithoutSessionIsANightWithoutDuration() {
        val night = Sleep.night(state(note("2026-12-02", "2")), "p1", d("2026-12-02"), paris)!!
        assertTrue(night.sessions.isEmpty()); assertEquals(0, night.inBedMinutes); assertEquals(2, Journal.level(night.note!!))
    }
    @Test fun otherProfilesAndInactiveSessionsAreIgnored() {
        val gone = session("2026-11-30T23:00:00+01:00", 420).copy(active = false)
        assertTrue(Sleep.nights(state(gone, session("2026-11-30T23:00:00+01:00", 400, profileId = "p2")), "p1", d("2026-12-01"), d("2026-12-01"), paris).isEmpty())
    }
    @Test fun sourceExplainsMissingData() {
        assertEquals(SleepSource.NOT_LINKED, Sleep.source(state(), "p1"))
        assertEquals(SleepSource.OTHER_PROFILE, Sleep.source(state(sync = SyncConfig(profileId = "p2")), "p1"))
        assertEquals(SleepSource.NOT_READ, Sleep.source(state(sync = SyncConfig(profileId = "p1", readTypes = setOf("Steps"))), "p1"))
        assertEquals(SleepSource.HEALTH_CONNECT, Sleep.source(state(sync = SyncConfig(profileId = "p1", readTypes = setOf("SleepSession"))), "p1"))
    }
    @Test fun durationsReadLikeTheApp() { assertEquals("7 h 12", Sleep.duration(432)); assertEquals("45 min", Sleep.duration(45)) }

    @Test fun hypnogramFollowsStages() {
        val s = withStages(session("2026-11-30T23:00:00+01:00", 480),
            Triple("2026-11-30T21:00:00Z", "2026-11-30T22:10:00Z", 1), Triple("2026-11-30T22:10:00Z", "2026-11-30T23:10:00Z", 5), Triple("2026-11-30T23:10:00Z", "2026-12-01T06:00:00Z", 6))
        val seg = Sleep.hypnogram(Sleep.nights(state(s), "p1", d("2026-12-01"), d("2026-12-01"), paris).single())
        assertEquals(listOf(SleepLevel.AWAKE, SleepLevel.DEEP, SleepLevel.REM), seg.map { it.level })
        assertEquals(java.time.Instant.parse("2026-11-30T22:00:00Z"), seg.first().start)
        assertEquals(java.time.Instant.parse("2026-12-01T06:00:00Z"), seg.last().end)
    }
    @Test fun hypnogramWithoutStagesIsUnknown() {
        val seg = Sleep.hypnogram(Sleep.nights(state(session("2026-11-30T23:00:00+01:00", 420, Source.MANUAL)), "p1", d("2026-12-01"), d("2026-12-01"), paris).single())
        assertEquals(1, seg.size); assertEquals(SleepLevel.UNKNOWN, seg.single().level)
    }
    @Test fun statsAverageBedtimeAcrossMidnight() {
        val n = Sleep.nights(state(session("2026-11-30T22:30:00+01:00", 480), session("2026-12-02T00:30:00+01:00", 420, app = "x")), "p1", d("2026-12-01"), d("2026-12-02"), paris)
        val st = Sleep.stats(n, paris)
        assertEquals(2, st.nights); assertEquals(23 * 60 + 30, st.bedtimeMinute); assertEquals(450, st.asleepMinutes)
        assertEquals(7 * 60, st.wakeMinute)
    }
    @Test fun statsPercentsOnlyFromStagedNights() {
        val staged = withStages(session("2026-11-30T23:00:00+01:00", 480), Triple("2026-11-30T22:00:00Z", "2026-11-30T23:00:00Z", 5), Triple("2026-11-30T23:00:00Z", "2026-12-01T04:00:00Z", 4), Triple("2026-12-01T04:00:00Z", "2026-12-01T06:00:00Z", 6))
        val plain = session("2026-12-01T23:00:00+01:00", 420, Source.MANUAL)
        val st = Sleep.stats(Sleep.nights(state(staged, plain), "p1", d("2026-12-01"), d("2026-12-02"), paris), paris)
        assertEquals(2, st.nights); assertEquals(13, st.deepPercent); assertEquals(25, st.remPercent)
        val none = Sleep.stats(Sleep.nights(state(plain), "p1", d("2026-12-02"), d("2026-12-02"), paris), paris)
        assertNull(none.deepPercent); assertNull(none.remPercent)
    }

    @Test fun clockFormatsMinutesAndInstants() {
        assertEquals("23:10", Sleep.clock(23 * 60 + 10)); assertEquals("07:05", Sleep.clock(7 * 60 + 5)); assertEquals("00:00", Sleep.clock(1440))
        assertEquals("23:10", Sleep.clock(java.time.Instant.parse("2026-11-30T22:10:00Z"), paris))
    }
    @Test fun boundsSpanAllSessions() {
        val night = Sleep.nights(state(session("2026-11-30T23:10:00+01:00", 120), session("2026-12-01T02:00:00+01:00", 300, app = "x")), "p1", d("2026-12-01"), d("2026-12-01"), paris).single()
        val (start, end) = Sleep.bounds(night, paris)!!
        assertEquals("23:10", Sleep.clock(start, paris)); assertEquals("07:00", Sleep.clock(end, paris))
        assertNull(Sleep.bounds(Night(d("2026-12-01"), emptyList(), 0, 0, null, null), paris))
    }
    @Test fun aNapLeavesBedtimeAndWakeTimeAlone() {
        val nights = Sleep.nights(state(session("2026-11-30T23:00:00+01:00", 480), session("2026-12-01T14:00:00+01:00", 40, app = "x")), "p1", d("2026-12-01"), d("2026-12-01"), paris)
        val night = nights.single(); assertEquals(2, night.sessions.size)
        val (start, end) = Sleep.bounds(night, paris)!!
        assertEquals("23:00", Sleep.clock(start, paris)); assertEquals("07:00", Sleep.clock(end, paris))
        val st = Sleep.stats(nights, paris)
        assertEquals(23 * 60, st.bedtimeMinute); assertEquals(7 * 60, st.wakeMinute)
        // A nap alone is still a night with its own bounds.
        val nap = Sleep.nights(state(session("2026-12-01T14:00:00+01:00", 40)), "p1", d("2026-12-01"), d("2026-12-01"), paris).single()
        assertEquals("14:40", Sleep.clock(Sleep.bounds(nap, paris)!!.second, paris))
    }
    @Test fun hourTicksAreRoundThinnedAndClearOfTheEnds() {
        fun ticks(a: String, b: String) = Sleep.hourTicks(java.time.Instant.parse(a), java.time.Instant.parse(b), paris).map { Sleep.clock(it, paris) }
        // 23:10 → 07:05: 00:00 … 06:00 qualify (07:00 is too close to the end), thinned to three.
        assertEquals(listOf("00:00", "03:00", "06:00"), ticks("2026-11-30T22:10:00Z", "2026-12-01T06:05:00Z"))
        // 23:50 → 02:20: 00:00 is too close to the start.
        assertEquals(listOf("01:00"), ticks("2026-11-30T22:50:00Z", "2026-12-01T01:20:00Z"))
        assertEquals(emptyList(), ticks("2026-11-30T22:10:00Z", "2026-11-30T22:50:00Z"))
    }
}
