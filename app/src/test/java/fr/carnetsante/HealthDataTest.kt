package fr.carnetsante

import fr.carnetsante.core.*
import androidx.health.connect.client.records.ExerciseSessionRecord
import fr.carnetsante.health.ExerciseTypes
import fr.carnetsante.ui.HealthData
import kotlinx.serialization.json.JsonArray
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

    @Test fun aDayOfStepsOpensOnItsEntriesWhenOneWasEnteredByHand() {
        val morning = span("Steps", "2026-11-17T08:00:00+01:00", "2026-11-17T09:00:00+01:00", "1200", "Pixel")
        val typo = span("Steps", "2026-11-17T12:00:00+01:00", "2026-11-17T13:00:00+01:00", "80000", "").copy(source = Source.MANUAL)
        val nextDay = span("Steps", "2026-11-18T08:00:00+01:00", "2026-11-18T09:00:00+01:00", "900", "Pixel")
        val entries = listOf(nextDay, typo, morning)
        assertEquals(setOf(LocalDate.of(2026, 11, 17)), HealthData.editableDays(entries, paris))
        assertEquals(listOf(typo, morning), HealthData.dayEntries(entries, LocalDate.of(2026, 11, 17), paris))
        assertEquals(listOf(nextDay), HealthData.dayEntries(entries, LocalDate.of(2026, 11, 18), paris))
        // A day with a reading imported from a FHIR file (deletable) opens too; Health Connect alone does not.
        val imported = span("Steps", "2026-11-19T08:00:00+01:00", "2026-11-19T09:00:00+01:00", "700", "").copy(source = Source.FHIR)
        val healthConnectOnly = span("Steps", "2026-11-20T08:00:00+01:00", "2026-11-20T09:00:00+01:00", "500", "Pixel")
        assertEquals(setOf(LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 19)), HealthData.editableDays(entries + imported + healthConnectOnly, paris))
        // The same days as the daily totals.
        assertEquals(HealthData.chartPoints(entries, paris, sum = true).map { it.first }.toSet(), entries.mapNotNull { HealthData.day(it, paris) }.toSet())
    }

    @Test fun stepsEnteredByHandStayBesideTheDailySummary() {
        val day = LocalDate.of(2026, 11, 17)
        val summary = fr.carnetsante.health.DailySummary.entry(fr.carnetsante.health.DailyValue("Steps", day, 3000.0), "p1", paris, java.time.Instant.parse("2026-12-01T10:00:00Z"))
        val manual = span("Steps", "2026-11-17T12:00:00+01:00", "2026-11-17T13:00:00+01:00", "2000", "").copy(source = Source.MANUAL)
        val shown = HealthData.series(Snapshot(profiles = listOf(profile), entries = listOf(summary, manual)), "p1", "Steps")
        assertEquals(setOf(summary, manual), shown.toSet())
        assertEquals(listOf(day to listOf(5000.0)), HealthData.chartPoints(shown, paris, sum = true))
        assertEquals(setOf(day), HealthData.editableDays(shown, paris))
    }

    @Test fun dailyMeanKeepsBloodPressureAsTwoLines() {
        val a = reading("BloodPressure", "2026-11-17T08:00:00+01:00", "120", second = "80")
        val b = reading("BloodPressure", "2026-11-17T20:00:00+01:00", "130", second = "90")
        assertEquals(listOf(125.0, 85.0), HealthData.chartPoints(listOf(a, b), paris).single().second)
        assertEquals("120 / 80 mmHg", HealthData.summary(a))
    }

    @Test fun anImportedPressureListingDiastolicFirstIsReadSystolicFirst() {
        val manual = reading("BloodPressure", "2026-11-17T08:00:00+01:00", "130", second = "90")
        val reversed = reading("BloodPressure", "2026-11-17T20:00:00+01:00", "120", second = "80").let { e ->
            e.copy(source = Source.FHIR, resource = JsonObject(e.resource + ("component" to kotlinx.serialization.json.JsonArray(e.resource.array("component").reversed()))))
        }
        assertEquals("8462-4", reversed.resource.array("component").first().let { it as JsonObject }.obj("code").array("coding").first().let { it as JsonObject }.text("code"))
        assertEquals(listOf(120.0, 80.0), HealthData.values(reversed))
        assertEquals(listOf(125.0, 85.0), HealthData.chartPoints(listOf(manual, reversed), paris).single().second)
        assertEquals("120 / 80 mmHg", HealthData.summary(reversed))
        // Without codes, the array order is all there is.
        val uncoded = reversed.copy(resource = JsonObject(reversed.resource + ("component" to kotlinx.serialization.json.JsonArray(
            reversed.resource.array("component").map { JsonObject((it as JsonObject) - "code") }))))
        assertEquals(listOf(80.0, 120.0), HealthData.values(uncoded))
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
    private fun quantity(type: String, value: Double, unit: String, code: String = "", date: String = "2026-11-17"): Entry {
        val e = reading(type, date, "1").copy(source = Source.FHIR)
        val q = JsonObject(buildMap { put("value", JsonPrimitive(value)); if (unit.isNotEmpty()) put("unit", JsonPrimitive(unit)); if (code.isNotEmpty()) put("code", JsonPrimitive(code)) })
        return e.copy(resource = JsonObject(e.resource + ("valueQuantity" to q)))
    }

    @Test fun bmiConvertsOnlyUnambiguousUnits() {
        assertEquals(70.0, HealthData.kilograms(70.0, "kg")!!, 1e-9)
        assertEquals(70.0, HealthData.kilograms(70_000.0, "g")!!, 1e-9)
        assertEquals(69.85, HealthData.kilograms(154.0, "lb")!!, 0.01)
        assertEquals(69.85, HealthData.kilograms(154.0, "[lb_av]")!!, 0.01)
        assertNull(HealthData.kilograms(154.0, "st"))
        assertNull(HealthData.kilograms(154.0, ""))
        assertEquals(175.0, HealthData.centimetres(1.75, "m")!!, 1e-9)
        assertEquals(175.0, HealthData.centimetres(175.0, " CM ")!!, 1e-9)
        assertEquals(177.8, HealthData.centimetres(70.0, "[in_i]")!!, 1e-9)
        assertEquals(177.8, HealthData.centimetres(70.0, "in")!!, 1e-9)
        assertNull(HealthData.centimetres(5.0, "ft"))
        // 154 lb and 175 cm: about 22.8, not the 50.3 of raw numbers.
        assertEquals(22.8, HealthData.bmiFrom(quantity("Weight", 154.0, "lbs", "[lb_av]"), quantity("Height", 175.0, "cm"))!!, 0.05)
        assertEquals(22.8, HealthData.bmiFrom(quantity("Weight", 69.85, "kg"), quantity("Height", 1.75, "m"))!!, 0.05)
        assertNull("unknown unit: no BMI", HealthData.bmiFrom(quantity("Weight", 11.0, "st"), quantity("Height", 175.0, "cm")))
        assertNull(HealthData.bmiFrom(quantity("Weight", 70.0, "kg"), null))
        assertEquals(22.7, HealthData.bmiFrom(reading("Weight", "2026-11-17", "64.2"), reading("Height", "2026-11-17", "168"))!!, 0.05)
    }

    @Test fun measuresInAnotherUnitAreConvertedOrLeftOutOfTheChart() {
        assertEquals(37.0, HealthData.inAppUnit("BodyTemperature", 98.6, "[degF]")!!, 0.001)
        assertEquals(37.0, HealthData.inAppUnit("BodyTemperature", 37.0, "Cel")!!, 0.001)
        assertEquals(100.0, HealthData.inAppUnit("BloodGlucose", 1.0, "g/L")!!, 0.001)
        assertEquals(99.1, HealthData.inAppUnit("BloodGlucose", 5.5, "mmol/L")!!, 0.1)
        assertEquals(69.85, HealthData.inAppUnit("Weight", 154.0, "lb")!!, 0.01)
        assertEquals(175.0, HealthData.inAppUnit("Height", 1.75, "m")!!, 0.001)
        assertEquals(72.0, HealthData.inAppUnit("HeartRate", 72.0, "/min")!!, 0.001)
        assertEquals(90.0, HealthData.inAppUnit("SleepSession", 1.5, "h")!!, 0.001)
        assertNull(HealthData.inAppUnit("BodyTemperature", 310.0, "K"))
        assertNull(HealthData.inAppUnit("HeartRate", 72.0, ""))
        val celsius = quantity("BodyTemperature", 37.0, "°C", "Cel", "2026-11-17T08:00:00+01:00")
        val fahrenheit = quantity("BodyTemperature", 98.6, "°F", "[degF]", "2026-11-17T20:00:00+01:00")
        val kelvin = quantity("BodyTemperature", 310.0, "K", "K", "2026-11-18T08:00:00+01:00")
        // One point for the 17th at 37 °C, not the mean of 37 and 98.6; the kelvin reading is left out and counted.
        assertEquals(listOf(LocalDate.of(2026, 11, 17) to listOf(37.0)), HealthData.chartPoints(listOf(celsius, fahrenheit, kelvin), paris).map { it.first to it.second.map { v -> Math.round(v * 10) / 10.0 } })
        assertEquals(1, HealthData.unplotted(listOf(celsius, fahrenheit, kelvin)))
        assertEquals("1 mesure dans une autre unité n'est ni sur la courbe ni dans les statistiques.", HealthData.unplottedNote(1))
        assertEquals("3 mesures dans une autre unité ne sont ni sur la courbe ni dans les statistiques.", HealthData.unplottedNote(3))
        assertNull(HealthData.unplottedNote(0))
        // The reading itself keeps its own unit.
        assertEquals("98,6 °F", HealthData.summary(fahrenheit))
        // The app's own readings are unchanged.
        assertEquals(listOf(120.0, 80.0), HealthData.values(reading("BloodPressure", "2026-11-17T08:00:00+01:00", "120", second = "80")))
        // Only a reading already in the app's unit shows a change from the previous one.
        assertTrue(HealthData.inAppUnitAsIs(celsius))
        assertFalse(HealthData.inAppUnitAsIs(fahrenheit))
        assertFalse(HealthData.inAppUnitAsIs(kelvin))
        assertTrue(HealthData.inAppUnitAsIs(reading("BloodPressure", "2026-11-17T08:00:00+01:00", "120", second = "80")))
    }

    @Test fun treatmentSubtitleShowsReminderTimes() {
        val t = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "times" to "08:00,20:00", "reminder" to "on")))
        assertTrue(HealthData.subtitle(t).contains("Rappel 08:00 · 20:00"))
        val off = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "times" to "08:00", "reminder" to "off")))
        assertFalse(HealthData.subtitle(off).contains("Rappel"))
        val paused = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "on-hold", "times" to "08:00", "reminder" to "on")))
        assertFalse(HealthData.subtitle(paused).contains("Rappel"))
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
        // Merge with PR #3: the weight in pounds stays in the Weight series, converted to kg (never mixed raw).
        assertEquals(setOf("Poids", "Poids kg"), HealthData.series(snapshot, "p1", "Weight").map { it.id }.toSet())
        assertEquals(69.85, HealthData.values(pounds).single(), 0.01)
        assertEquals(setOf("Étages|étages"), HealthData.otherSeries(snapshot, "p1").keys)
        // Merge with PR #3 (second pass): an observation without a number is listed under « Autres observations », not as a series.
        assertEquals(listOf("Tabac"), HealthData.otherObservations(snapshot, "p1").map { it.id })
        assertEquals("Ancien fumeur", HealthData.summary(smoking))
    }

    @Test fun aDayTotalSynchronisedYesterdayIsNotTodays() {
        val today = LocalDate.of(2026, 12, 2)
        assertTrue(HealthData.syncedToday("2026-12-01T23:30:00Z", today, paris))
        assertFalse(HealthData.syncedToday("2026-12-01T21:30:00Z", today, paris))
        assertFalse(HealthData.syncedToday("", today, paris))
    }
    @Test fun aMeasureLinkedBeforeTheFilterCanStillBeUnlinked() {
        val visit = Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Cardiologue", "2026-11-10"))
        val weight = reading("Weight", "2026-11-12T08:00:00+01:00", "70")
        val pulse = reading("HeartRate", "2026-11-13T08:00:00+01:00", "62")
        val follow = Dossier("d1", "p1", "Suivi cardio"); val other = Dossier("d2", "p1", "Bilan annuel")
        // The weight was linked to d1 before measures were filtered out of dossiers.
        val s = Snapshot(profiles = listOf(profile), entries = listOf(visit, weight, pulse), dossiers = listOf(follow, other), links = listOf(Link("d1", weight.id)))
        assertEquals(listOf(weight.id, visit.id), HealthData.linkCandidates(s, "p1", "d1").map { it.id })
        assertEquals(listOf(visit.id), HealthData.linkCandidates(s, "p1", "d2").map { it.id })
        // Its details keep the dossier it is in, to unlink it, and offer no other.
        assertEquals(listOf("d1"), HealthData.dossierChoices(s, weight).map { it.id })
        assertEquals(emptyList<Dossier>(), HealthData.dossierChoices(s, pulse))
        assertEquals(listOf("d1", "d2"), HealthData.dossierChoices(s, visit).map { it.id })
    }

    @Test fun linkSuggestionsWeighSharedLinksDayPractitionerAndDossier() {
        fun record(id: String, category: Category, date: String, practitioner: String = "", related: List<String> = emptyList()) =
            Clinical.create("p1", ClinicalInput(category, "Élément $id", date, practitioner = practitioner), id = id, requireResults = false).copy(related = related)
        val lab = record("lab", Category.LAB, "2026-11-05")
        val visit = record("visit", Category.CONSULTATION, "2026-11-12", "Dr Martin", related = listOf("lab"))
        // Linked to the same bilan a week earlier: a hint, not an automatic link.
        val gp = record("gp", Category.CONSULTATION, "2026-11-05", "Dr Lefèvre", related = listOf("lab"))
        // Two records of the visit's day: each weighs more for the other.
        val rx = record("rx", Category.PRESCRIPTION, "2026-11-12")
        val doc = record("doc", Category.DOCUMENT, "2026-11-12")
        val follow = record("follow", Category.CONSULTATION, "2025-01-10", "dr martin")
        val echo = record("echo", Category.EXAM, "2024-09-03")
        val far = record("far", Category.VACCINE, "2019-02-01")
        val s = Snapshot(profiles = listOf(profile), entries = listOf(lab, visit, gp, rx, doc, follow, echo, far),
            dossiers = listOf(Dossier("f1", "p1", "Thyroïde")), links = listOf(Link("f1", "visit"), Link("f1", "echo")))
        val suggestions = HealthData.linkSuggestions(s, visit, paris)
        assertEquals(listOf("doc", "rx", "gp"), suggestions.map { it.entry.id })
        assertEquals(4, suggestions.first { it.entry.id == "rx" }.score)
        assertEquals(listOf("Même jour"), suggestions.first { it.entry.id == "rx" }.reasons.map { it.label })
        assertEquals(listOf("Lié à Élément lab", "À 7 jours"), suggestions.first { it.entry.id == "gp" }.reasons.map { it.label })
        // A shared dossier alone (2) or the practitioner alone (2) stays under the threshold of 3; nothing in common: not suggested.
        assertFalse(suggestions.any { it.entry.id in setOf("echo", "follow", "far") })
    }

    @Test fun dateTileAndLinkCounts() {
        fun record(id: String, date: String, related: List<String> = emptyList()) =
            Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "C $id", date), id = id, requireResults = false).copy(related = related)
        assertEquals("12" to "nov.", HealthData.dateTile(record("a", "2026-11-12"), paris))
        assertEquals("mars" to "2020", HealthData.dateTile(record("b", "2020-03"), paris))
        assertEquals("2019" to "", HealthData.dateTile(record("c", "2019"), paris))
        assertEquals("—" to "", HealthData.dateTile(record("d", "2019").copy(date = ""), paris))
        val s = Snapshot(profiles = listOf(profile), entries = listOf(record("a", "2026-11-12", listOf("b", "c")), record("b", "2020-03", listOf("a")), record("c", "2019")))
        assertEquals(mapOf("a" to 2, "b" to 1, "c" to 1), HealthData.linkCounts(s))
    }

    @Test fun listGroupsSearchFilterAndSort() {
        fun record(id: String, title: String, date: String, practitioner: String = "", pdf: Boolean = false) =
            Clinical.create("p1", ClinicalInput(Category.CONSULTATION, title, date, practitioner = practitioner), id = id, requireResults = false)
                .copy(attachmentIds = if (pdf) listOf("d$id") else emptyList())
        val records = listOf(record("a", "Endocrinologie", "2026-11-12", "Dr Martin", pdf = true), record("b", "Généraliste", "2026-09-03", "Dr Lefèvre"),
            record("c", "Généraliste", "2025-05-10", "Dr Lefevre"), record("d", "Dermatologie", "2024-01-02"))
        // « Dr Lefèvre » and « Dr Lefevre » are one practitioner, seen twice: first.
        assertEquals(listOf("Dr Lefèvre", "Dr Martin"), HealthData.practitioners(records))
        fun ids(groups: List<Pair<String, List<Entry>>>) = groups.flatMap { g -> g.second.map { it.id } }
        assertEquals(listOf("a", "b", "c", "d"), ids(HealthData.listGroups(records, Category.CONSULTATION)))
        assertEquals(listOf("d", "c", "b", "a"), ids(HealthData.listGroups(records, Category.CONSULTATION, sort = HealthData.RecordSort.OLDEST)))
        assertEquals(listOf("b", "c"), ids(HealthData.listGroups(records, Category.CONSULTATION, query = "generaliste")))
        assertEquals(listOf("a"), ids(HealthData.listGroups(records, Category.CONSULTATION, withPdf = true)))
        assertEquals(listOf("a"), ids(HealthData.listGroups(records, Category.CONSULTATION, practitioner = "dr martin")))
        // By practitioner: one group each, those without one last.
        assertEquals("Sans soignant", HealthData.listGroups(records, Category.CONSULTATION, sort = HealthData.RecordSort.PRACTITIONER).last().first)
    }

    @Test fun whatIsToComeIsPinnedOnTopAndYearsCountOnlyThePast() {
        val today = LocalDate.of(2026, 12, 2)
        fun visit(id: String, date: String, practitioner: String = "Dr Martin", details: Map<String, String> = emptyMap()) =
            Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Endocrinologie", date, practitioner = practitioner, details = details), id = id)
        val records = listOf(visit("far", "2027-01-04T14:00:00+01:00", "Dr Roux"), visit("soon", "2026-12-08T10:30:00+01:00"), visit("past", "2026-11-12"),
            visit("old", "2025-05-10"), visit("book", "2026-11-20", "Dr Lenoir", mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to "2027-01")))
        fun shape(groups: List<Pair<String, List<Entry>>>) = groups.map { g -> g.first to g.second.map { it.id } }
        val expected = listOf(HealthData.UPCOMING to listOf("soon", "far", "book"), "2026" to listOf("past"), "2025" to listOf("old"))
        assertEquals(expected, shape(HealthData.listGroups(records, Category.CONSULTATION, today = today, zone = paris)))
        // Whatever the sort, soonest first on top; the past follows the sort.
        assertEquals(listOf(HealthData.UPCOMING to listOf("soon", "far", "book"), "2025" to listOf("old"), "2026" to listOf("past")),
            shape(HealthData.listGroups(records, Category.CONSULTATION, sort = HealthData.RecordSort.OLDEST, today = today, zone = paris)))
        assertEquals(HealthData.UPCOMING, HealthData.listGroups(records, Category.CONSULTATION, sort = HealthData.RecordSort.PRACTITIONER, today = today, zone = paris).first().first)
        // The filters apply to the group too.
        assertEquals(listOf(HealthData.UPCOMING to listOf("soon"), "2026" to listOf("past"), "2025" to listOf("old")),
            shape(HealthData.listGroups(records, Category.CONSULTATION, practitioner = "Dr Martin", today = today, zone = paris)))
        // The day after its date, an appointment is a consultation of its year.
        assertEquals(listOf("2026" to listOf("soon", "past"), "2025" to listOf("old")),
            shape(HealthData.listGroups(records, Category.CONSULTATION, practitioner = "Dr Martin", today = LocalDate.of(2026, 12, 9), zone = paris)))
        // The Historique: the past alone in its years, what is to come apart.
        val snapshot = Snapshot(profiles = listOf(profile), entries = records)
        assertEquals(listOf("past", "old"), HealthData.timelineBlocks(snapshot, "p1", zone = paris, today = today).flatMap { it.second }.map { it.first().id })
        assertEquals(listOf("soon", "far", "book"), HealthData.upcoming(snapshot, "p1", null, today, paris).map { it.id })
        assertTrue(HealthData.upcoming(snapshot, "p1", Category.LAB, today, paris).isEmpty())
    }

    @Test fun anAppointmentOfTodayLeavesTheGroupOnceItsTimeHasGoneBy() {
        val today = LocalDate.of(2026, 12, 21)
        fun visit(id: String, date: String) = Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Généraliste", date), id = id)
        val records = listOf(visit("today", "2026-12-21T10:00:00+01:00"), visit("later", "2026-12-28"), visit("past", "2026-11-12"))
        fun shape(groups: List<Pair<String, List<Entry>>>) = groups.map { g -> g.first to g.second.map { it.id } }
        assertEquals(listOf(HealthData.UPCOMING to listOf("today", "later"), "2026" to listOf("past")),
            shape(HealthData.listGroups(records, Category.CONSULTATION, today = today, zone = paris, now = java.time.ZonedDateTime.of(today, java.time.LocalTime.of(9, 30), paris))))
        assertEquals(listOf(HealthData.UPCOMING to listOf("later"), "2026" to listOf("today", "past")),
            shape(HealthData.listGroups(records, Category.CONSULTATION, today = today, zone = paris, now = java.time.ZonedDateTime.of(today, java.time.LocalTime.of(19, 10), paris))))
        val snapshot = Snapshot(profiles = listOf(profile), entries = records)
        assertEquals(listOf("today", "past"), HealthData.timelineBlocks(snapshot, "p1", zone = paris, today = today, now = java.time.ZonedDateTime.of(today, java.time.LocalTime.of(19, 10), paris)).flatMap { it.second }.map { it.first().id })
        assertEquals(listOf("later"), HealthData.upcoming(snapshot, "p1", null, today, paris, java.time.ZonedDateTime.of(today, java.time.LocalTime.of(19, 10), paris)).map { it.id })
    }

    @Test fun relatedCandidatesSameDayFirst() {
        fun record(id: String, category: Category, date: String, profileId: String = "p1") =
            Clinical.create(profileId, ClinicalInput(category, "Élément $id", date, practitioner = "Dr Martin"), id = id, requireResults = false)
        val prescription = record("rx", Category.PRESCRIPTION, "2026-11-12T18:30:00+01:00")
        val exam = record("exam", Category.EXAM, "2026-11-13")
        val lab = record("lab", Category.LAB, "2026-11-05")
        val older = record("old", Category.CONDITION, "2019")
        // Already linked, either way: not offered again.
        val vaccine = record("vac", Category.VACCINE, "2026-11-12")
        val letter = record("doc", Category.DOCUMENT, "2026-11-12").copy(related = listOf("visit"))
        val visit = record("visit", Category.CONSULTATION, "2026-11-12").copy(related = listOf("vac"))
        // Another profile, a measure, a Health Connect entry and a removed record are never offered.
        val elsewhere = record("p2visit", Category.CONSULTATION, "2026-11-12", profileId = "p2")
        val weight = reading("Weight", "2026-11-12T08:00:00+01:00", "70", source = Source.MANUAL)
        val synced = record("hc", Category.CONDITION, "2026-11-12").copy(source = Source.HEALTH_CONNECT)
        val removed = record("gone", Category.EXAM, "2026-11-12").copy(active = false)
        val s = Snapshot(profiles = listOf(profile, Profile("p2", "Léo")),
            entries = listOf(older, lab, exam, prescription, vaccine, letter, visit, elsewhere, weight, synced, removed))
        // Same day first, then by distance in days (one day after before a week before), then the undated.
        assertEquals(listOf("rx", "exam", "lab", "old"), HealthData.relatedCandidates(s, visit, paris).map { it.id })
        // From the prescription, at 18:30 that day: the three records of its day (not linked to it), same-day ties by id.
        assertEquals(listOf("doc", "vac", "visit", "exam", "lab", "old"), HealthData.relatedCandidates(s, prescription, paris).map { it.id })
        assertTrue(HealthData.sameDay(visit, prescription, paris))
        assertFalse(HealthData.sameDay(visit, exam, paris))
        assertFalse(HealthData.sameDay(older, older, paris))
        // A record created from the consultation starts on its day, with its practitioner.
        assertEquals(ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", practitioner = "Dr Martin"), HealthData.linkedInput(prescription, Category.PRESCRIPTION, paris))
        assertEquals("2019", HealthData.linkedInput(older, Category.EXAM, paris).date)
    }

    private fun record(id: String, category: Category, date: String, related: List<String> = emptyList()) =
        Clinical.create("p1", ClinicalInput(category, "Élément $id", date), id = id, requireResults = false).copy(related = related)

    private fun blocks(entries: List<Entry>, category: Category? = null) =
        HealthData.timelineBlocks(Snapshot(profiles = listOf(profile), entries = entries), "p1", category, paris).map { (year, list) -> year to list.map { b -> b.map { it.id } } }

    @Test fun linkedSameDayEntriesFormOneBlock() {
        // The links are stored on one side only, here on the prescription and on the letter; the chain makes one block.
        val visit = record("visit", Category.CONSULTATION, "2026-11-12T09:30:00+01:00")
        val rx = record("rx", Category.PRESCRIPTION, "2026-11-12", related = listOf("visit"))
        val letter = record("doc", Category.DOCUMENT, "2026-11-12", related = listOf("rx"))
        val lab = record("lab", Category.LAB, "2026-11-05")
        val expected = listOf("2026" to listOf(listOf("visit", "rx", "doc"), listOf("lab")))
        assertEquals(expected, blocks(listOf(lab, letter, rx, visit)))
        // Neither the order of the entries nor the side holding a link changes anything.
        assertEquals(expected, blocks(listOf(visit, rx, letter, lab).reversed()))
        assertEquals(expected, blocks(listOf(visit.copy(related = listOf("rx")), rx.copy(related = emptyList()), letter, lab)))
    }

    @Test fun unlinkedSameDayEntriesStaySeparate() {
        val exam = record("exam", Category.EXAM, "2026-09-03")
        val visit = record("visit", Category.CONSULTATION, "2026-09-03")
        val shown = blocks(listOf(exam, visit))
        assertEquals(1, shown.size)
        assertEquals(setOf(listOf("exam"), listOf("visit")), shown.single().second.toSet())
        assertEquals(2, shown.single().second.size)
    }

    @Test fun linkAcrossDaysDoesNotGroup() {
        // A link to the next day, a link through an entry of another day and a link to a month do not group.
        val visit = record("visit", Category.CONSULTATION, "2026-11-12")
        val exam = record("exam", Category.EXAM, "2026-11-13", related = listOf("visit"))
        val rx = record("rx", Category.PRESCRIPTION, "2026-11-12", related = listOf("exam"))
        val old = record("old", Category.CONDITION, "2026-11", related = listOf("visit"))
        val shown = blocks(listOf(visit, exam, rx, old)).single().second
        assertEquals(4, shown.size)
        assertTrue(shown.all { it.size == 1 })
        // The day is read on this device: 22:30 UTC is 23:30 in Paris, still the 12th; 23:30 UTC is already the 13th.
        val late = record("late", Category.PRESCRIPTION, "2026-11-12T22:30:00Z", related = listOf("visit"))
        assertEquals(listOf(listOf("visit", "late")), blocks(listOf(visit, late)).single().second)
        val next = record("next", Category.PRESCRIPTION, "2026-11-12T23:30:00Z", related = listOf("visit"))
        assertEquals(2, blocks(listOf(visit, next)).single().second.size)
    }

    @Test fun consultationLeadsTheBlock() {
        // Without a consultation, the earliest time leads, an entry with a day only after timed ones; then the category order, then the id.
        val rx = record("rx", Category.PRESCRIPTION, "2026-11-12T08:00:00+01:00")
        val lab = record("lab", Category.LAB, "2026-11-12T10:00:00+01:00", related = listOf("rx"))
        val exam2 = record("b-exam", Category.EXAM, "2026-11-12", related = listOf("lab"))
        val exam1 = record("a-exam", Category.EXAM, "2026-11-12", related = listOf("rx"))
        val doc = record("doc", Category.DOCUMENT, "2026-11-12", related = listOf("rx"))
        assertEquals(listOf(listOf("rx", "lab", "a-exam", "b-exam", "doc")), blocks(listOf(doc, exam2, exam1, lab, rx)).single().second)
        // A consultation leads whatever its time.
        val visit = record("visit", Category.CONSULTATION, "2026-11-12T17:00:00+01:00", related = listOf("doc"))
        assertEquals(listOf(listOf("visit", "rx", "lab", "a-exam", "b-exam", "doc")), blocks(listOf(doc, exam2, visit, exam1, lab, rx)).single().second)
        // The block sits in the year list where its head would: before an entry of the 11th, after one of the 13th.
        val before = record("z", Category.VACCINE, "2026-11-13")
        val after = record("a", Category.VACCINE, "2026-11-11")
        assertEquals(listOf(listOf("z"), listOf("visit", "rx", "lab", "a-exam", "b-exam", "doc"), listOf("a")),
            blocks(listOf(after, doc, exam2, visit, before, exam1, lab, rx)).single().second)
    }

    @Test fun categoryFilterUngroups() {
        val visit = record("visit", Category.CONSULTATION, "2026-11-12")
        val rx = record("rx", Category.PRESCRIPTION, "2026-11-12", related = listOf("visit"))
        val rx2 = record("rx2", Category.PRESCRIPTION, "2026-11-12", related = listOf("rx"))
        assertEquals(listOf("2026" to listOf(listOf("rx"), listOf("rx2"))), blocks(listOf(visit, rx, rx2), Category.PRESCRIPTION))
        assertEquals(listOf("2026" to listOf(listOf("visit", "rx", "rx2"))), blocks(listOf(visit, rx, rx2)))
    }

    private fun session(title: String, payload: String, minutes: String = "45"): Entry {
        val e = span("ExerciseSession", "2026-12-01T10:00:00+01:00", "2026-12-01T10:45:00+01:00", minutes, "Montre")
        val ext = JsonObject(mapOf("url" to JsonPrimitive("https://carnet.invalid/fhir/StructureDefinition/health-connect-record"), "valueString" to JsonPrimitive(payload)))
        return e.copy(title = title, resource = JsonObject(e.resource + ("extension" to JsonArray(listOf(ext)))))
    }

    @Test fun heartRangeOfADailySummary() {
        val day = LocalDate.of(2026, 12, 1)
        val now = java.time.Instant.parse("2026-12-02T12:00:00Z")
        val full = fr.carnetsante.health.DailySummary.entry(fr.carnetsante.health.DailyValue("HeartRate", day, 72.4, 54.2, 130.6), "p1", paris, now)
        assertEquals(54.2 to 130.6, HealthData.heartRange(full))
        assertEquals("moy. 72 · 54–131 bpm", HealthData.heartDayText(full))
        val bare = fr.carnetsante.health.DailySummary.entry(fr.carnetsante.health.DailyValue("HeartRate", day, 71.5), "p1", paris, now)
        assertNull(HealthData.heartRange(bare))
        assertEquals("moy. 72 bpm", HealthData.heartDayText(bare))
        // A reading entered by hand has no such extension.
        assertNull(HealthData.heartRange(reading("HeartRate", "2026-12-01T08:00:00+01:00", "62", source = Source.MANUAL)))
    }

    @Test fun exerciseNameFallsBackToType() {
        val running = """{"exerciseType":${ExerciseSessionRecord.EXERCISE_TYPE_RUNNING}}"""
        assertEquals("Course à pied", HealthData.exerciseName(session("Séance d’activité", running)))
        // Sessions read before the fix may carry the generic title with a straight apostrophe.
        assertEquals("Course à pied", HealthData.exerciseName(session("Séance d'activité", running)))
        assertEquals("Course à pied", HealthData.exerciseName(session("", running)))
        assertEquals("Footing du dimanche", HealthData.exerciseName(session("Footing du dimanche", running)))
        assertEquals(ExerciseTypes.FALLBACK, HealthData.exerciseName(session("Séance d’activité", "{}")))
    }

    @Test fun summaryOfASession() {
        val full = session("Course", """{"exerciseType":56,"activeCalories":312.4,"totalCalories":400.0,"distance":5230.0,"metrics":true}""")
        assertEquals("45 min · 312 kcal · 5,2 km", HealthData.summary(full))
        assertEquals("1 h 10 · 400 kcal", HealthData.summary(session("Vélo", """{"totalCalories":400.0}""", minutes = "70")))
        assertEquals("45 min", HealthData.summary(session("Yoga", "{}")))
        assertEquals("2 h 30 · 1\u00A0234 kcal", HealthData.summary(session("Rando", """{"activeCalories":0.0,"totalCalories":1234.0,"distance":0.0}""", minutes = "150")))
    }

    @Test fun examMeasureNamesAreTheProfilesMostUsed() {
        fun exam(id: String, date: String, profileId: String, vararg names: String) =
            Clinical.create(profileId, ClinicalInput(Category.EXAM, "Échographie thyroïdienne", date, results = names.map { ResultInput(it, "12", "mm") })).copy(id = id)
        val older = exam("e1", "2026-01-10", "p1", "Volume thyroïdien", "Nodule")
        val newer = exam("e2", "2026-09-03", "p1", "volume thyroidien", "Lobe droit")
        val removed = exam("e3", "2026-10-01", "p1", "Lobe gauche").copy(active = false)
        val otherProfile = exam("e4", "2026-10-02", "p2", "Tour de taille")
        val lab = Clinical.create("p1", ClinicalInput(Category.LAB, "Bilan", "2026-02-01", results = listOf(ResultInput("Ferritine", "250", "µg/L"))))
        val snapshot = Snapshot(profiles = listOf(profile), entries = listOf(older, newer, removed, otherProfile, lab))
        // Accents and case do not make two names; the most recent spelling is kept; ties stay most recent first.
        assertEquals(listOf("volume thyroidien", "Lobe droit", "Nodule"), HealthData.examMeasureNames(snapshot, "p1"))
        assertEquals(emptyList<String>(), HealthData.examMeasureNames(snapshot, "p3"))
    }
}
