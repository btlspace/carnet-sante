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
}
