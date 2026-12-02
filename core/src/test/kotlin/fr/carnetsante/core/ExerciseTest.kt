package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class ExerciseTest {
    private fun session(start: String, minutes: Int, title: String = "Course") =
        Clinical.create("p1", ClinicalInput(Category.ACTIVITY, title, start, measure = "ExerciseSession", value = "$minutes"))
    private fun period(e: Entry, start: String, end: String) =
        e.copy(resource = JsonObject(e.resource + ("effectivePeriod" to buildJsonObject { put("start", start); put("end", end) })))
    private fun ext(e: Entry, payload: JsonObject) =
        e.copy(resource = JsonObject(e.resource + ("extension" to JsonArray(listOf(buildJsonObject {
            put("url", "https://carnet.invalid/fhir/StructureDefinition/health-connect-record"); put("valueString", payload.toString()) })))))
    private fun typed(type: Int, start: String, end: String, title: String = "Séance") =
        ext(period(session(start, 1, title), start, end), buildJsonObject { put("exerciseType", type) })

    @Test fun detailsReadTypeAndMetrics() {
        val e = ext(period(session("2026-12-01T10:00:00Z", 45), "2026-12-01T10:00:00Z", "2026-12-01T10:45:00Z"),
            Json.parseToJsonElement("""{"exerciseType":56,"activeCalories":312.4,"distance":5230.0,"metrics":true}""").jsonObject)
        val d = Exercise.details(e)
        assertEquals(56, d.type); assertEquals(312.4, d.calories); assertEquals(5230.0, d.distanceMeters); assertTrue(d.measured); assertEquals(45, d.minutes)
    }
    @Test fun zeroCaloriesCountAsAbsent() {
        fun with(json: String) = ext(period(session("2026-12-01T10:00:00Z", 30), "2026-12-01T10:00:00Z", "2026-12-01T10:30:00Z"), Json.parseToJsonElement(json).jsonObject)
        assertEquals(250.0, Exercise.details(with("""{"activeCalories":0.0,"totalCalories":250.0}""")).calories)
        val none = with("""{"activeCalories":0.0,"totalCalories":0.0,"distance":0.0}""")
        assertNull(Exercise.details(none).calories)
        val stats = Exercise.stats(listOf(none), 7)
        assertNull(stats.calories); assertNull(stats.distanceMeters)
    }
    @Test fun detailsReadOrigin() {
        assertEquals("com.watch", Exercise.details(ext(session("2026-12-01T10:00:00Z", 30), buildJsonObject { put("origin", "com.watch") })).origin)
        assertEquals("", Exercise.details(session("2026-12-01T10:00:00Z", 30)).origin)
    }
    @Test fun carryMetricsOnlyWhenTheRecordDidNotChange() {
        fun read(modified: String) = ext(session("2026-12-01T10:00:00Z", 30), buildJsonObject { put("exerciseType", 56); put("lastModified", modified) })
        val prior = Exercise.withMetrics(read("2026-12-01T11:00:00Z"), 250.0, null, 4000.0)
        val kept = Exercise.details(Exercise.carryMetrics(prior, read("2026-12-01T11:00:00Z")))
        assertTrue(kept.measured); assertEquals(250.0, kept.activeCalories); assertEquals(4000.0, kept.distanceMeters); assertEquals(56, kept.type)
        assertFalse(Exercise.details(Exercise.carryMetrics(prior, read("2026-12-02T08:00:00Z"))).measured)
        assertFalse(Exercise.details(Exercise.carryMetrics(read("2026-12-01T11:00:00Z"), read("2026-12-01T11:00:00Z"))).measured)
        assertFalse(Exercise.details(Exercise.carryMetrics(null, read("2026-12-01T11:00:00Z"))).measured)
    }
    @Test fun detailsWithoutExtensionAreEmpty() {
        val d = Exercise.details(session("2026-12-01T10:00:00Z", 30))
        assertNull(d.type); assertNull(d.calories); assertFalse(d.measured)
    }
    @Test fun withMetricsKeepsStagesAndType() {
        val e = ext(session("2026-12-01T10:00:00Z", 30), Json.parseToJsonElement("""{"exerciseType":8,"stages":[{"start":"2026-12-01T10:00:00Z","end":"2026-12-01T10:10:00Z","stage":5}]}""").jsonObject)
        val d = Exercise.details(Exercise.withMetrics(e, null, 400.0, 3000.0))
        assertEquals(8, d.type); assertNull(d.activeCalories); assertEquals(400.0, d.calories); assertEquals(3000.0, d.distanceMeters); assertTrue(d.measured)
        assertTrue(Sleep.stages(Exercise.withMetrics(e, 1.0, null, null)).isNotEmpty())
        val plain = Exercise.withMetrics(session("2026-12-01T10:00:00Z", 30), 10.0, null, null)
        assertEquals(10.0, Exercise.details(plain).calories)
    }
    @Test fun statsCountAndShare() {
        val s = Exercise.stats(listOf(typed(56, "2026-12-01T10:00:00Z", "2026-12-01T10:30:00Z"), typed(56, "2026-12-02T10:00:00Z", "2026-12-02T10:40:00Z"),
            typed(74, "2026-12-03T10:00:00Z", "2026-12-03T10:50:00Z")), 14)
        assertEquals(3, s.sessions); assertEquals(120, s.minutes); assertEquals(TypeShare56, s.byType.first()); assertEquals(50, s.byType[1].minutes); assertEquals(1.5, s.perWeek)
    }
    @Test fun statsWithoutCaloriesIsNull() {
        val s = Exercise.stats(listOf(typed(56, "2026-12-01T10:00:00Z", "2026-12-01T10:30:00Z")), 7)
        assertNull(s.calories); assertNull(s.distanceMeters)
    }
    private companion object { val TypeShare56 = Exercise.TypeShare(56, 2, 70) }
}
