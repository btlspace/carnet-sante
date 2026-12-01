package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.HealthData
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class HealthDataTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val profile = Profile("p1", "Camille")

    private fun reading(type: String, date: String, value: String, app: String = "", second: String = "", source: Source = Source.HEALTH_CONNECT): Entry {
        val category = if (type in HealthData.activityTypes) Category.ACTIVITY else Category.MEASURE
        val e = Clinical.create("p1", ClinicalInput(category, HealthData.label(type), date, measure = type, value = value, secondValue = second))
        return e.copy(source = source, sourceLabel = app, sourceKey = "$app|$date|$type")
    }

    private fun span(type: String, start: String, end: String, value: String, app: String): Entry {
        val e = reading(type, start, value, app, second = if (type == "Steps") "60" else "")
        val period = JsonObject(mapOf("start" to JsonPrimitive(start), "end" to JsonPrimitive(end)))
        return e.copy(resource = JsonObject(e.resource - "effectivePeriod" + ("effectivePeriod" to period)))
    }

    @Test fun sameReadingFromTwoAppsIsShownOnce() {
        val a = reading("HeartRate", "2026-11-17T07:30:12+01:00", "62", "Samsung Health")
        val b = reading("HeartRate", "2026-11-17T07:30:48+01:00", "62", "Google Fit")
        val c = reading("HeartRate", "2026-11-17T07:30:48+01:00", "63", "Google Fit")
        val manual = reading("HeartRate", "2026-11-17T07:30:00+01:00", "62", source = Source.MANUAL)
        val shown = HealthData.series(Snapshot(profiles = listOf(profile), entries = listOf(a, b, c, manual)), "p1", "HeartRate")
        assertEquals(2, shown.size)
        assertTrue("manual entry is preferred", manual in shown)
        assertTrue(c in shown)
    }

    @Test fun overlappingSessionsFromTwoAppsAreShownOnce() {
        val watch = span("SleepSession", "2026-11-16T23:10:00+01:00", "2026-11-17T07:10:00+01:00", "480", "Montre")
        val phone = span("SleepSession", "2026-11-17T00:05:00+01:00", "2026-11-17T06:55:00+01:00", "410", "Téléphone")
        val nap = span("SleepSession", "2026-11-17T14:00:00+01:00", "2026-11-17T14:30:00+01:00", "30", "Téléphone")
        val shown = HealthData.series(Snapshot(profiles = listOf(profile), entries = listOf(phone, watch, nap)), "p1", "SleepSession")
        assertEquals(listOf(nap, watch), shown)
    }

    @Test fun stepsAreSummedPerDayAndNightsCountForTheWakeUpDay() {
        val morning = span("Steps", "2026-11-17T08:00:00+01:00", "2026-11-17T09:00:00+01:00", "1200", "Pixel")
        val evening = span("Steps", "2026-11-17T18:00:00+01:00", "2026-11-17T19:00:00+01:00", "800", "Pixel")
        val points = HealthData.chartPoints(listOf(morning, evening), paris, sum = true)
        assertEquals(listOf(LocalDate.of(2026, 11, 17) to listOf(2000.0)), points)
        val night = span("SleepSession", "2026-11-16T23:10:00+01:00", "2026-11-17T07:10:00+01:00", "480", "Montre")
        assertEquals(LocalDate.of(2026, 11, 17), HealthData.chartPoints(listOf(night), paris, sum = true).single().first)
    }

    @Test fun dailyMeanKeepsBloodPressureAsTwoLines() {
        val a = reading("BloodPressure", "2026-11-17T08:00:00+01:00", "120", second = "80")
        val b = reading("BloodPressure", "2026-11-17T20:00:00+01:00", "130", second = "90")
        assertEquals(listOf(125.0, 85.0), HealthData.chartPoints(listOf(a, b), paris).single().second)
        assertEquals("120 / 80 mmHg", HealthData.summary(a))
    }

    @Test fun importedObservationIsRecognisedByLoincCode() {
        val e = reading("Weight", "2026-11-17", "64.2").copy(healthType = "", source = Source.FHIR)
        assertEquals("Weight", HealthData.measureType(e))
        assertFalse(HealthData.isRecord(e))
        assertTrue(HealthData.isRecord(Clinical.create("p1", ClinicalInput(Category.VACCINE, "Grippe", "2026-10-28"))))
    }

    @Test fun bodyMetricsAndFormatting() {
        assertEquals(22.7, HealthData.bmi(64.2, 168.0)!!, 0.05)
        assertNull(HealthData.bmi(64.2, null))
        assertEquals("Corpulence normale", HealthData.bmiLabel(22.7))
        assertEquals("64,2 kg", HealthData.display("Weight", 64.20, "kg"))
        assertEquals("7 h 05", HealthData.display("SleepSession", 425.0))
        assertEquals("45 min", HealthData.display("ExerciseSession", 45.0))
        assertEquals("8 432 pas", HealthData.display("Steps", 8432.0))
    }

    @Test fun stepIntervalsStartingInTheSameMinuteAreBothCounted() {
        val a = span("Steps", "2026-11-17T08:00:00+01:00", "2026-11-17T08:00:30+01:00", "10", "Montre")
        val b = span("Steps", "2026-11-17T08:00:30+01:00", "2026-11-17T08:01:00+01:00", "10", "Montre")
        val same = span("Steps", "2026-11-17T08:00:00+01:00", "2026-11-17T08:00:30+01:00", "10", "Téléphone")
        assertEquals(2, HealthData.series(Snapshot(profiles = listOf(profile), entries = listOf(a, b, same)), "p1", "Steps").size)
    }

    @Test fun importedMeasuresInAnotherUnitOrOfAnUnknownActivityStayReachable() {
        fun imported(category: Category, code: String, title: String, value: Double, unit: String) = Entry(id = title, profileId = "p1", category = category, title = title, date = "2026-11-17", source = Source.FHIR,
            resource = kotlinx.serialization.json.buildJsonObject {
                put("resourceType", JsonPrimitive("Observation"))
                put("code", JsonObject(mapOf("coding" to kotlinx.serialization.json.JsonArray(listOf(JsonObject(mapOf("code" to JsonPrimitive(code))))))))
                put("valueQuantity", JsonObject(mapOf("value" to JsonPrimitive(value), "unit" to JsonPrimitive(unit))))
            })
        val pounds = imported(Category.MEASURE, "29463-7", "Poids", 154.0, "lb")
        val kilos = imported(Category.MEASURE, "29463-7", "Poids kg", 70.0, "kg")
        val floors = imported(Category.ACTIVITY, "x-floors", "Étages", 12.0, "étages")
        val smoking = Entry(id = "Tabac", profileId = "p1", category = Category.MEASURE, title = "Tabac", date = "2026-11-17", source = Source.FHIR, resource = kotlinx.serialization.json.buildJsonObject {
            put("resourceType", JsonPrimitive("Observation")); put("valueCodeableConcept", JsonObject(mapOf("text" to JsonPrimitive("Ancien fumeur"))))
        })
        val snapshot = Snapshot(profiles = listOf(profile), entries = listOf(pounds, kilos, floors, smoking))
        assertEquals(listOf("Poids kg"), HealthData.series(snapshot, "p1", "Weight").map { it.id })
        assertEquals(setOf("Poids|lb", "Étages|étages", "Tabac|"), HealthData.otherSeries(snapshot, "p1").keys)
        assertEquals("Ancien fumeur", HealthData.summary(smoking))
    }

    @Test fun aDayTotalSynchronisedYesterdayIsNotTodays() {
        val today = LocalDate.of(2026, 12, 2)
        assertTrue(HealthData.syncedToday("2026-12-01T23:30:00Z", today, paris))
        assertFalse(HealthData.syncedToday("2026-12-01T21:30:00Z", today, paris))
        assertFalse(HealthData.syncedToday("", today, paris))
    }
}
