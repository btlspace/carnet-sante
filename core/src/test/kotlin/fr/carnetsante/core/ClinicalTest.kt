package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*
import kotlinx.serialization.json.*

class ClinicalTest {
    @Test fun negativeWeightIsRejectedBeforeStorage() {
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.MEASURE, "Poids", "2026-11-17T10:00:00Z", measure = "Weight", value = "-2")) }
    }
    @Test fun bloodPressureHasBothComponentsAndUcumUnits() {
        val e = Clinical.create("p", ClinicalInput(Category.MEASURE, "Tension", "2026-11-17T10:00:00Z", measure = "BloodPressure", value = "120", secondValue = "80"))
        val components = e.resource["component"]!!.jsonArray
        assertEquals(2, components.size)
        assertEquals("mm[Hg]", components[0].jsonObject["valueQuantity"]!!.jsonObject["code"]!!.jsonPrimitive.content)
        assertEquals(80.0, components[1].jsonObject["valueQuantity"]!!.jsonObject["value"]!!.jsonPrimitive.double)
    }
    @Test fun partialClinicalDateIsPreserved() {
        val e = Clinical.create("p", ClinicalInput(Category.CONDITION, "Asthme", "2018"))
        assertEquals("2018", e.resource["onsetDateTime"]!!.jsonPrimitive.content)
    }
    @Test fun unknownUnitIsNotSilentlyConverted() {
        val e = Clinical.create("p", ClinicalInput(Category.LAB, "Analyse", "2026-11-17", value = "2", unit = "unité laboratoire"))
        val quantity = e.resource["contained"]!!.jsonArray[0].jsonObject["valueQuantity"]!!.jsonObject
        assertEquals("unité laboratoire", quantity["unit"]!!.jsonPrimitive.content)
        assertNull(quantity["system"])
    }
    @Test fun filterCombinesCategoryPeriodDossierAndSource() {
        val first = Clinical.create("p", ClinicalInput(Category.CONDITION, "Genou", "2026-11-17"))
        val second = Clinical.create("p", ClinicalInput(Category.CONDITION, "Autre", "2026-11-18"))
        val state = Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(first, second), dossiers = listOf(Dossier("k", "p", "Genou")), links = listOf(Link("k", first.id)))
        assertEquals(listOf(first), state.select(Selection("p", from = "2026-11-01", to = "2026-11-30", dossierId = "k", source = Source.MANUAL)))
    }
    @Test fun anImportedObservationWithATextOrCodedValueIsSummarisedByIt() {
        fun observation(value: Pair<String, JsonElement>) = Entry(id = "o", profileId = "p", category = Category.MEASURE, title = "Aspect de la peau", date = "2026-11-20", source = Source.FHIR,
            resource = buildJsonObject { put("resourceType", "Observation"); put("code", buildJsonObject { put("text", "Aspect de la peau") }); put(value.first, value.second) })
        assertEquals("Sèche", Clinical.summary(observation("valueString" to JsonPrimitive(" Sèche "))))
        assertEquals("Présent", Clinical.summary(observation("valueCodeableConcept" to buildJsonObject { put("text", "Présent") })))
        assertEquals("Présent", Clinical.summary(observation("valueCodeableConcept" to buildJsonObject { putJsonArray("coding") { add(buildJsonObject { put("display", "Présent") }) } })))
    }
}
