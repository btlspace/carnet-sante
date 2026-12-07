package fr.carnetsante.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FamilyHistoryTest {
    private fun family(title: String = "Diabète de type 2", details: Map<String, String> = mapOf("relationship" to "FTH", "onsetAge" to "52"), notes: String = "") =
        Clinical.create("p", ClinicalInput(Category.FAMILY, title, "2026-12-06", notes, details = details))

    @Test fun `a family history is a FamilyMemberHistory with a coded member`() {
        val e = family(notes = "Traité par insuline")
        val r = e.resource
        assertEquals("FamilyMemberHistory", r.text("resourceType"))
        assertEquals("Patient/p", r.obj("patient").text("reference"))
        assertEquals("completed", r.text("status"))
        val coding = r.obj("relationship").array("coding").single().jsonObject
        assertEquals(Clinical.FAMILY_ROLE to "FTH", coding.text("system") to coding.text("code"))
        assertEquals("Père", r.obj("relationship").text("text"))
        val condition = r.array("condition").single().jsonObject
        assertEquals("Diabète de type 2", condition.obj("code").text("text"))
        assertEquals("a", condition.obj("onsetAge").text("code"))
        assertEquals("Traité par insuline", r.array("note").single().jsonObject.text("text"))
        assertEquals(mapOf("relationship" to "FTH", "onsetAge" to "52", "deceased" to "no"), Clinical.details(e))
        assertEquals(listOf("Membre de la famille" to "Père", "Âge au moment du diagnostic (facultatif)" to "52", "Décédé(e) de cette maladie" to "Non"), Clinical.detailLines(e))
    }

    @Test fun `an approximate age is kept as written and a death is recorded`() {
        val e = family("Cancer du sein", mapOf("relationship" to "MGRMTH", "onsetAge" to "vers 60 ans", "deceased" to "yes"))
        val condition = e.resource.array("condition").single().jsonObject
        assertEquals("vers 60 ans", condition.text("onsetString"))
        assertTrue("onsetAge" !in condition)
        assertEquals("true", condition.text("contributedToDeath"))
        assertEquals("true", e.resource.text("deceasedBoolean"))
        assertEquals(mapOf("relationship" to "MGRMTH", "onsetAge" to "vers 60 ans", "deceased" to "yes"), Clinical.details(e))
    }

    @Test fun `the family member is required`() {
        assertFailsWith<IllegalArgumentException> { family(details = emptyMap()) }
        assertFailsWith<IllegalArgumentException> { family(details = mapOf("relationship" to "COUSIN")) }
    }

    @Test fun `a family history survives a FHIR export and import`() {
        val p = Profile("p", "Camille")
        val e = family()
        val bundle = Fhir.export(Snapshot(profiles = listOf(p), entries = listOf(e)), Selection("p"))
        val exported = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "FamilyMemberHistory" }
        assertEquals("Patient/p", exported.obj("patient").text("reference"))
        assertEquals(Category.FAMILY, Fhir.category(exported))
        assertEquals("Diabète de type 2", Fhir.title(JsonObject(exported - "id")))
        assertEquals("2026-12-06", Fhir.date(exported))
    }

    @Test fun `search finds a family history by its member`() {
        val state = Snapshot(profiles = listOf(Profile("p", "Camille")), entries = listOf(family()))
        assertEquals(1, state.select(Selection("p", query = "pere")).size)
    }

    @Test fun `an imported onset age in months keeps its unit`() {
        val e = family()
        fun withAge(age: String) = e.copy(resource = json.parseToJsonElement(e.resource.toString().replace(Regex("\"onsetAge\":\\{[^}]*}"), "\"onsetAge\":$age")).jsonObject)
        assertEquals("52", Clinical.details(e)["onsetAge"])
        assertEquals("6 mois", Clinical.details(withAge("""{"value":6,"unit":"months","system":"http://unitsofmeasure.org","code":"mo"}"""))["onsetAge"])
        assertEquals("3 semaines", Clinical.details(withAge("""{"value":3,"code":"wk"}"""))["onsetAge"])
        assertEquals("40", Clinical.details(withAge("""{"value":40,"unit":"years"}"""))["onsetAge"])
    }

    @Test fun `every disease of an imported family history is kept`() {
        val e = family()
        val second = """{"code":{"text":"Cancer colorectal"},"onsetAge":{"value":61,"code":"a"},"contributedToDeath":true}"""
        val both = e.copy(resource = json.parseToJsonElement(e.resource.toString().replace("\"condition\":[", "\"condition\":[$second,")).jsonObject)
        assertEquals(listOf(Clinical.FamilyCondition("Cancer colorectal", "61", true), Clinical.FamilyCondition("Diabète de type 2", "52", false)), Clinical.familyConditions(both))
        assertTrue(Clinical.detailLines(both).contains("Autres maladies" to "Diabète de type 2, à 52 ans"))
        assertEquals(1, Clinical.familyConditions(e).size)
        assertTrue(Clinical.detailLines(e).none { it.first == "Autres maladies" })
    }
}
