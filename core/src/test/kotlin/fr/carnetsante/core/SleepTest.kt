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
}
