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
        assertEquals(Category.entries.toSet() - setOf(Category.MEASURE, Category.ACTIVITY), HealthData.recordCategories.toSet())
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

    @Test fun oneAnalyteInTwoUnitsGivesTwoSeries() {
        val series = HealthData.labSeries(listOf(lab("2025-01-10", ResultInput("Glycémie à jeun", "1", "g/L")), lab("2026-01-10", ResultInput("Glycémie à jeun", "100", "mg/dL"))))
        assertEquals(setOf("a:Glycémie à jeun|g/L", "a:Glycémie à jeun|mg/dL"), series.keys)
        assertEquals("Glycémie à jeun (mg/dL)", HealthData.analyteLabel("a:Glycémie à jeun|mg/dL", series.getValue("a:Glycémie à jeun|mg/dL")))
        assertTrue(series.values.all { it.size == 1 })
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
}
