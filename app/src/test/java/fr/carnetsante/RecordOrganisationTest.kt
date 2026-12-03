package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.HealthData
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class RecordOrganisationTest {
    private fun lab(date: String, vararg results: ResultInput) = Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", date, results = results.toList()))

    @Test fun analyteSeriesMergesSynonymsAcrossReportsButNotDifferentUnits() {
        val first = lab("2025-01-10", ResultInput("Glycémie", "0,95", "g/L"), ResultInput("Ferritine", "40", "µg/L"))
        val second = lab("2026-01-12", ResultInput("glycemie a jeun", "1,02", "g/L"), ResultInput("Glycémie à jeun", "5,6", "mmol/L"))
        val series = HealthData.labSeries(listOf(first, second))
        val glucose = series.getValue("a:Glycémie à jeun")
        assertEquals(listOf("1,02", "0,95"), glucose.map { it.result.value })
        assertEquals("Glycémie à jeun", HealthData.analyteLabel("a:Glycémie à jeun", glucose))
        assertTrue(series.keys.any { it.startsWith("n:") && it.endsWith("|mmol/L") })
        assertEquals(2, HealthData.labChart(glucose).size)
    }

    @Test fun chartKeepsOnlyTheLatestResultsUnitWithoutConverting() {
        val points = HealthData.labSeries(listOf(
            lab("2024-03-01", ResultInput("Glycémie", "100", "mg/dL")), lab("2025-01-10", ResultInput("Glycémie", "0,95", " g/L")),
            lab("2025-06-10", ResultInput("Glycémie", "98", "mg/dL")), lab("2026-01-12", ResultInput("Glycémie", "1,02", "g/L", low = "0,7", high = "1,1")),
        )).getValue("a:Glycémie à jeun")
        assertEquals("one series in the history, every unit kept", 4, points.size)
        val plot = HealthData.labPlot(points)
        assertEquals(listOf("1,02", "0,95"), plot.points.map { it.result.value })
        assertEquals(2, plot.otherUnit)
        assertEquals(listOf(0.95, 1.02), HealthData.labChart(plot.points).map { it.second.single() })
        assertEquals("2 résultats dans une autre unité ne sont pas sur la courbe.", HealthData.otherUnitNote(plot.otherUnit))
        assertEquals("1 résultat dans une autre unité n'est pas sur la courbe.", HealthData.otherUnitNote(1))
        assertNull(HealthData.otherUnitNote(0))
        assertEquals("Pas de courbe : 2 résultats sont dans une autre unité.", HealthData.otherUnitNote(2, charted = false))
        assertTrue(Units.sameWritten("g / l", "g/L")); assertFalse(Units.sameWritten("mg/dL", "g/L"))
        // A result in another unit that the chart would not show anyway (a comparator) is not counted.
        val bounded = HealthData.labSeries(listOf(lab("2025-01-10", ResultInput("Glycémie", "50", "mg/dL", comparator = "<")), lab("2026-01-12", ResultInput("Glycémie", "1", "g/L")))).getValue("a:Glycémie à jeun")
        assertEquals(0, HealthData.labPlot(bounded).otherUnit)
    }

    @Test fun resultsWithAComparatorStayInHistoryButNotInTheChart() {
        val points = HealthData.labSeries(listOf(lab("2025-01-10", ResultInput("CRP", "3", "mg/L")), lab("2026-01-10", ResultInput("CRP", "0,5", "mg/L", comparator = "<")))).getValue("a:CRP")
        assertEquals(2, points.size)
        assertEquals(1, HealthData.labChart(points).size)
    }

    @Test fun observationsReferencedByAnImportedReportAreShownInsideIt() {
        val obs = Entry(id = "o1", profileId = "p", category = Category.LAB, title = "TSH", date = "2026-01-01", source = Source.FHIR, sourceKey = "Observation/x", resource = buildJsonObject {
            put("resourceType", "Observation"); put("status", "final"); put("code", buildJsonObject { put("text", "TSH") }); put("valueQuantity", buildJsonObject { put("value", 2.1); put("unit", "mUI/L") })
        })
        val report = Entry(id = "r1", profileId = "p", category = Category.LAB, title = "Bilan thyroïdien", date = "2026-01-01", source = Source.FHIR, sourceKey = "DiagnosticReport/y", resource = buildJsonObject {
            put("resourceType", "DiagnosticReport"); put("status", "final"); put("code", buildJsonObject { put("text", "Bilan thyroïdien") })
            putJsonArray("result") { add(buildJsonObject { put("reference", "Observation/x") }) }
        })
        val state = Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(obs, report))
        assertEquals(listOf("r1"), HealthData.records(state, "p", Category.LAB).map { it.id })
        assertEquals(listOf("o1"), HealthData.referencedResults(state, report).map { it.id })
        assertEquals(1, HealthData.labSeries(state.entries).getValue("a:TSH").size)
    }

    private fun importedReport(id: String, date: String, value: Double, high: Double): List<Entry> {
        val obs = Entry(id = "o$id", profileId = "p", category = Category.LAB, title = "TSH", date = date, source = Source.FHIR, sourceKey = "Observation/x$id", resource = buildJsonObject {
            put("resourceType", "Observation"); put("status", "final"); put("code", buildJsonObject { put("text", "TSH") })
            put("valueQuantity", buildJsonObject { put("value", value); put("unit", "mUI/L") })
            putJsonArray("referenceRange") { add(buildJsonObject { put("low", buildJsonObject { put("value", 0.4); put("unit", "mUI/L") }); put("high", buildJsonObject { put("value", high); put("unit", "mUI/L") }) }) }
        })
        val report = Entry(id = "r$id", profileId = "p", category = Category.LAB, title = "Bilan thyroïdien", date = date, source = Source.FHIR, sourceKey = "DiagnosticReport/y$id", resource = buildJsonObject {
            put("resourceType", "DiagnosticReport"); put("status", "final"); put("code", buildJsonObject { put("text", "Bilan thyroïdien") })
            putJsonArray("result") { add(buildJsonObject { put("reference", "Observation/x$id") }) }
        })
        return listOf(obs, report)
    }

    @Test fun anImportedReportCountsItsReferencedResultsForTheAlert() {
        // An abnormal imported report whose results are separate observations raises the alert.
        val abnormal = importedReport("1", "2026-01-01", 6.2, 4.0)
        val state = Snapshot(profiles = listOf(Profile("p", "Alice")), entries = abnormal)
        assertEquals("r1" to 1, HealthData.latestAbnormalReport(state, "p")?.let { it.first.id to it.second })
        // A newer normal imported report clears an older abnormal one, imported or entered by hand.
        val manual = lab("2025-11-05", ResultInput("Glycémie à jeun", "1,12", "g/L", low = "0,7", high = "1,05"))
        val normal = importedReport("2", "2026-06-01", 2.1, 4.0)
        assertNull(HealthData.latestAbnormalReport(state.copy(entries = abnormal + manual + normal), "p"))
        assertNull(HealthData.latestAbnormalReport(state.copy(entries = listOf(manual) + normal), "p"))
    }

    @Test fun currentTreatmentsAllergiesAndHistoryComeFirst() {
        val stopped = Clinical.create("p", ClinicalInput(Category.TREATMENT, "A", "2024-01-01", details = mapOf("status" to "stopped")))
        val current = Clinical.create("p", ClinicalInput(Category.TREATMENT, "B", "2025-01-01", details = mapOf("dose" to "1 comprimé", "frequency" to "Le soir")))
        assertEquals("En cours", HealthData.group(current)); assertEquals("Terminés ou arrêtés", HealthData.group(stopped))
        assertEquals("1 comprimé · Le soir", HealthData.subtitle(current))
        assertEquals("Arrêté", HealthData.subtitle(stopped))
        val surgery = Clinical.create("p", ClinicalInput(Category.CONDITION, "Appendicectomie", "1998", details = mapOf("conditionKind" to "surgery", "clinicalStatus" to "resolved")))
        assertEquals("Passés", HealthData.group(surgery))
        assertEquals("Intervention chirurgicale · Guéri ou terminé", HealthData.subtitle(surgery))
        val report = lab("2026-01-10", ResultInput("Hémoglobine", "11", "g/dL", low = "13", high = "17"), ResultInput("CRP", "2", "mg/L", high = "5"))
        assertEquals("1 hors normes", HealthData.subtitle(report))
    }

    @Test fun everyRecordCategoryHasAPlaceOnTheCarnet() {
        assertEquals(Category.entries.toSet() - setOf(Category.MEASURE, Category.ACTIVITY) - Journal.categories, HealthData.recordCategories.toSet())
        assertEquals(HealthData.recordCategories.size, HealthData.recordCategories.distinct().size)
    }

    @Test fun rangeBarPlacesTheValueAgainstTheReferenceRange() {
        val high = HealthData.rangePosition(ResultInput("Glycémie à jeun", "1,12", "g/L", low = "0,70", high = "1,05"))!!
        assertTrue(high.bandStart > 0f && high.bandEnd < 1f)
        assertTrue("an elevated value sits right of the range", high.value > high.bandEnd)
        val upperOnly = HealthData.rangePosition(ResultInput("Cholestérol LDL", "1,62", "g/L", high = "1,6"))!!
        assertEquals(0f, upperOnly.bandStart, 0.001f)
        assertTrue(upperOnly.value > upperOnly.bandEnd)
        val lowerOnly = HealthData.rangePosition(ResultInput("Cholestérol HDL", "0,55", "g/L", low = "0,4"))!!
        assertEquals(1f, lowerOnly.bandEnd, 0.001f)
        assertTrue(lowerOnly.value > lowerOnly.bandStart)
        assertEquals("far outside the scale, the dot stays on the bar", 1f, HealthData.rangePosition(ResultInput("CRP", "250", "mg/L", high = "5"))!!.value, 0.001f)
        assertNull(HealthData.rangePosition(ResultInput("CRP", "0,5", "mg/L", comparator = "<", high = "5")))
        assertNull(HealthData.rangePosition(ResultInput("Ferritine", "85", "µg/L")))
        assertNull(HealthData.rangePosition(ResultInput("Sérologie", "Négatif", kind = ResultKind.QUALITATIVE)))
    }

    @Test fun timelineMixesEveryRecordKindMostRecentFirstByYear() {
        val vaccine = Clinical.create("p", ClinicalInput(Category.VACCINE, "Grippe saisonnière", "2025-10-20"))
        val visit = Clinical.create("p", ClinicalInput(Category.CONSULTATION, "Consultation", "2026-11-14"))
        val report = lab("2026-11-12", ResultInput("Glycémie à jeun", "1,12", "g/L", low = "0,7", high = "1,05"))
        val allergy = Clinical.create("p", ClinicalInput(Category.ALLERGY, "Pénicilline", "2010"))
        val weight = Clinical.create("p", ClinicalInput(Category.MEASURE, "Poids", "2026-11-17T07:10:00+01:00", value = "64.2"))
        val other = Clinical.create("q", ClinicalInput(Category.VACCINE, "Tétanos", "2026-01-05"))
        val snapshot = Snapshot(profiles = listOf(Profile("p", "Camille"), Profile("q", "Léo")), entries = listOf(vaccine, visit, report, allergy, weight, other))
        val timeline = HealthData.timeline(snapshot, "p")
        assertEquals(listOf("2026", "2025", "2010"), timeline.map { it.first })
        assertEquals(listOf(visit.id, report.id), timeline.first().second.map { it.id })
        assertTrue("measures and other profiles stay out", timeline.flatMap { it.second }.none { it.id == weight.id || it.id == other.id })
        assertEquals(listOf(vaccine.id), HealthData.timeline(snapshot, "p", Category.VACCINE).flatMap { it.second }.map { it.id })
    }

    @Test fun summaryShowsWhatIsCurrentAndOnlyTheLatestReportWhenAbnormal() {
        val active = Clinical.create("p", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2024-11-01", details = mapOf("status" to "active")))
        val done = Clinical.create("p", ClinicalInput(Category.TREATMENT, "Amoxicilline 1 g", "2026-02-01", details = mapOf("status" to "completed")))
        val abnormal = lab("2025-11-05", ResultInput("Glycémie à jeun", "1,12", "g/L", low = "0,7", high = "1,05"))
        val snapshot = Snapshot(profiles = listOf(Profile("p", "Camille")), entries = listOf(active, done, abnormal))
        assertEquals(listOf(active.id), HealthData.current(snapshot, "p", Category.TREATMENT).map { it.id })
        assertEquals(abnormal.id to 1, HealthData.latestAbnormalReport(snapshot, "p")?.let { it.first.id to it.second })
        val normal = lab("2026-11-12", ResultInput("Glycémie à jeun", "0,95", "g/L", low = "0,7", high = "1,05"))
        assertNull(HealthData.latestAbnormalReport(snapshot.copy(entries = snapshot.entries + normal), "p"))
    }

    @Test fun changeSinceThePreviousResultIsWordedForPeople() {
        val older = lab("2025-11-05", ResultInput("Glycémie à jeun", "1,02", "g/L"))
        val newer = lab("2026-11-12", ResultInput("Glycémie à jeun", "1,12", "g/L"))
        val points = HealthData.labSeries(listOf(older, newer)).getValue("a:Glycémie à jeun")
        assertEquals("+ 0,1 g/L par rapport au 5 nov. 2025", HealthData.labChange(points))
        assertEquals("− 0,1 g/L par rapport au 12 nov. 2026", HealthData.labChange(points.reversed()))
        assertNull(HealthData.labChange(points.take(1)))
        val bounded = HealthData.labSeries(listOf(lab("2025-01-10", ResultInput("CRP", "3", "mg/L")), lab("2026-01-10", ResultInput("CRP", "0,5", "mg/L", comparator = "<")))).getValue("a:CRP")
        assertNull("a bounded value has no difference", HealthData.labChange(bounded))
    }
    @Test fun onlyATreatmentEndDateAndAVaccineBoosterMayBeInTheFuture() {
        assertTrue(fr.carnetsante.ui.Dates.futureAllowed(Category.TREATMENT, "endDate"))
        assertTrue(fr.carnetsante.ui.Dates.futureAllowed(Category.VACCINE, "nextDose"))
        // A condition ends when it is cured: a date already reached, like every other date of a record.
        assertFalse(fr.carnetsante.ui.Dates.futureAllowed(Category.CONDITION, "endDate"))
        Vocabulary.fields(Category.PRESCRIPTION).forEach { assertFalse(fr.carnetsante.ui.Dates.futureAllowed(Category.PRESCRIPTION, it.key)) }
    }
    @Test fun boosterTextSaysHowFarTheBoosterIs() {
        val today = java.time.LocalDate.of(2026, 12, 2)
        fun due(date: String) = VaccineDue(Clinical.create("a", ClinicalInput(Category.VACCINE, "Zona", "2026-01-10"), id = "v"), java.time.LocalDate.parse(date))
        assertTrue(fr.carnetsante.ui.boosterText(due("2026-11-20"), today).startsWith("Rappel en retard depuis le 20"))
        assertEquals("Rappel prévu aujourd'hui", fr.carnetsante.ui.boosterText(due("2026-12-02"), today))
        assertEquals("Rappel prévu demain", fr.carnetsante.ui.boosterText(due("2026-12-03"), today))
        assertTrue(fr.carnetsante.ui.boosterText(due("2026-12-14"), today).startsWith("Rappel dans 12 jours, le 14"))
    }
    @Test fun theChartMarksItsLastPointFromTheResultsItShows() {
        val zone = java.time.ZoneId.of("Europe/Paris")
        val normal = lab("2025-01-10", ResultInput("CRP", "3", "mg/L", high = "5"))
        val high = lab("2025-06-10", ResultInput("CRP", "8", "mg/L", high = "5"))
        // The latest result, « < 1 », is not on the chart: the last plotted point is 8, out of range.
        val below = lab("2026-01-10", ResultInput("CRP", "1", "mg/L", comparator = "<", high = "5", interpretation = "L"))
        val plotted = HealthData.labPlot(HealthData.labSeries(listOf(normal, high, below)).getValue("a:CRP")).points
        assertTrue(HealthData.lastPlottedAlert(plotted, zone))
        // A normal last plotted point is not painted, even when the excluded latest result is flagged.
        val lowered = lab("2025-09-10", ResultInput("CRP", "2", "mg/L", high = "5"))
        assertFalse(HealthData.lastPlottedAlert(HealthData.labPlot(HealthData.labSeries(listOf(normal, high, lowered, below)).getValue("a:CRP")).points, zone))
    }
    @Test fun gigaPerLitreAndGramsPerLitreAreNeverChartedTogether() {
        // « g/l » and « g/L » are one unit: one series, one curve.
        val written = HealthData.labSeries(listOf(lab("2025-01-10", ResultInput("Glycémie", "0,95", "g/l")), lab("2026-01-12", ResultInput("Glycémie", "1,02", "g/L")))).getValue("a:Glycémie à jeun")
        assertEquals(2, HealthData.labPlot(written).points.size)
        assertEquals("+ 0,07 g/L par rapport au 10 janv. 2025", HealthData.labChange(written))
        // « G/L » (giga per litre) is not « g/L », nor « MU/L » « mU/L »: left out of the chart and of the change.
        fun point(date: String, value: String, unit: String) = lab(date, ResultInput("Facteur", value, unit)).let { HealthData.LabPoint(it, Clinical.results(it).single()) }
        val giga = listOf(point("2026-01-12", "250", "g/L"), point("2025-01-10", "240", "G/L"))
        assertEquals(1, HealthData.labPlot(giga).points.size); assertEquals(1, HealthData.labPlot(giga).otherUnit)
        assertNull(HealthData.labChange(giga))
        assertEquals(1, HealthData.labPlot(listOf(point("2026-01-12", "2", "mU/L"), point("2025-01-10", "3", "MU/L"))).points.size)
    }
    @Test fun anAbnormalResultOnTheLastChartedDayMarksTheAveragedPoint() {
        val zone = java.time.ZoneId.of("Europe/Paris")
        val earlier = lab("2025-01-10", ResultInput("CRP", "3", "mg/L", high = "5"))
        // Two results the same day, averaged into one point (4,5): one of them is out of range, so the point is marked.
        val morning = lab("2026-01-10T08:00:00+01:00", ResultInput("CRP", "2", "mg/L", high = "5"))
        val evening = lab("2026-01-10T18:00:00+01:00", ResultInput("CRP", "7", "mg/L", high = "5"))
        val points = HealthData.labPlot(HealthData.labSeries(listOf(earlier, morning, evening)).getValue("a:CRP")).points
        assertEquals(listOf(3.0, 4.5), HealthData.labChart(points, zone).map { it.second.single() })
        assertTrue(HealthData.lastPlottedAlert(points, zone))
    }
    @Test fun importedObservationsWithoutANumberAreListedApart() {
        fun observation(id: String, date: String, category: Category = Category.MEASURE, profile: String = "p", value: Pair<String, kotlinx.serialization.json.JsonElement>) =
            Entry(id = id, profileId = profile, category = category, title = "Observation $id", date = date, source = Source.FHIR, sourceKey = "Observation/$id", resource = buildJsonObject {
                put("resourceType", "Observation"); put("status", "final"); put("code", buildJsonObject { put("text", "Observation $id") }); put(value.first, value.second)
            })
        val text = observation("t", "2026-03-01", value = "valueString" to JsonPrimitive("Peau sèche"))
        val coded = observation("c", "2026-05-01", value = "valueCodeableConcept" to buildJsonObject { put("text", "Présent") })
        val activity = observation("a", "2026-04-01", Category.ACTIVITY, value = "valueString" to JsonPrimitive("Marche"))
        val numeric = observation("n", "2026-06-01", value = "valueQuantity" to buildJsonObject { put("value", 3.2); put("unit", "u") })
        val other = observation("x", "2026-07-01", profile = "q", value = "valueString" to JsonPrimitive("Autre profil"))
        val state = Snapshot(profiles = listOf(Profile("p", "Alice"), Profile("q", "Bob")), entries = listOf(text, coded, activity, numeric, other))
        // Most recent first; the numeric one has its own series, the other profile's stays out.
        assertEquals(listOf("c", "a", "t"), HealthData.otherObservations(state, "p").map { it.id })
        assertEquals(listOf("n"), HealthData.otherSeries(state, "p").values.flatten().map { it.id })
    }

    @Test fun oneAnalyteInTwoUnitsIsChartedInTheLatestUnit() {
        val series = HealthData.labSeries(listOf(lab("2025-01-10", ResultInput("Glycémie à jeun", "1", "g/L")), lab("2026-01-10", ResultInput("Glycémie à jeun", "100", "mg/dL"))))
        // Merge with PR #3: one series per analyte, charted in the latest result's unit; the other unit is counted, not mixed.
        assertEquals(setOf("a:Glycémie à jeun"), series.keys)
        assertEquals(2, series.getValue("a:Glycémie à jeun").size)
        assertEquals("Glycémie à jeun", HealthData.analyteLabel("a:Glycémie à jeun", series.getValue("a:Glycémie à jeun")))
        val plot = HealthData.labPlot(series.getValue("a:Glycémie à jeun"))
        assertEquals(listOf("mg/dL"), plot.points.map { it.result.unit }); assertEquals(1, plot.otherUnit)
    }

    @Test fun anImportedReportWithReferencedResultsCountsForTheLatestAlert() {
        fun obs(id: String, value: Double) = Entry(id = id, profileId = "p", category = Category.LAB, title = "Glycémie à jeun", date = "2026-11-12", source = Source.FHIR, sourceKey = "Observation/$id", resource = buildJsonObject {
            put("resourceType", "Observation"); putJsonObject("code") { put("text", "Glycémie à jeun") }
            putJsonObject("valueQuantity") { put("value", value); put("unit", "g/L") }
            putJsonArray("referenceRange") { add(buildJsonObject { putJsonObject("high") { put("value", 1.05) } }) }
        })
        fun report(ref: String) = Entry(id = "r-$ref", profileId = "p", category = Category.LAB, title = "Bilan importé", date = "2026-11-12", source = Source.FHIR, resource = buildJsonObject {
            put("resourceType", "DiagnosticReport"); putJsonArray("result") { add(buildJsonObject { put("reference", "Observation/$ref") }) }
        })
        val older = lab("2025-11-05", ResultInput("Glycémie à jeun", "1,12", "g/L", high = "1,05"))
        val high = Snapshot(profiles = listOf(Profile("p", "Camille")), entries = listOf(report("o1"), obs("o1", 1.2)))
        assertEquals("r-o1" to 1, HealthData.latestAbnormalReport(high, "p")?.let { it.first.id to it.second })
        val normal = Snapshot(profiles = listOf(Profile("p", "Camille")), entries = listOf(older, report("o2"), obs("o2", 0.9)))
        assertNull("a newer normal imported report clears the older alert", HealthData.latestAbnormalReport(normal, "p"))
    }

    @Test fun bodyMeasuresInOtherUnitsAreConvertedForTheBmi() {
        fun measure(value: Double, unit: String) = Entry(id = "m", profileId = "p", category = Category.MEASURE, title = "x", date = "2026-01-01", source = Source.FHIR,
            resource = buildJsonObject { put("resourceType", "Observation"); putJsonObject("valueQuantity") { put("value", value); put("unit", unit) } })
        assertEquals(68.04, HealthData.kilograms(measure(150.0, "lb"))!!, 0.01)
        assertEquals(175.0, HealthData.centimetres(measure(1.75, "m"))!!, 0.001)
        assertNull(HealthData.kilograms(measure(11.0, "st")))
    }

    @Test fun subtitleDropsWhatRepeatsTheTitleAndNamesTheDose() {
        val visit = Clinical.create("p", ClinicalInput(Category.CONSULTATION, "Endocrinologie", "2026-11-12", details = mapOf("specialty" to "Endocrinologie", "reason" to "Suivi")))
        assertEquals("Suivi", HealthData.subtitle(visit))
        val echo = Clinical.create("p", ClinicalInput(Category.EXAM, "Échographie", "2026-09-03", details = mapOf("examType" to "Echographie")), requireResults = false)
        assertEquals("", HealthData.subtitle(echo))
        assertEquals("Dose 2", HealthData.subtitle(Clinical.create("p", ClinicalInput(Category.VACCINE, "Grippe", "2026-10-14", details = mapOf("doseNumber" to "2")))))
        assertEquals("Rappel", HealthData.subtitle(Clinical.create("p", ClinicalInput(Category.VACCINE, "Grippe", "2026-10-14", details = mapOf("doseNumber" to "Rappel")))))
    }
}
