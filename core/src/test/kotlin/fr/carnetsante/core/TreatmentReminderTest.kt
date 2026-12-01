package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class TreatmentReminderTest {
    private fun treatment(details: Map<String, String>) = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01",
        details = mapOf("status" to "active", "dose" to "1 comprimé") + details))

    @Test fun timesAreStoredAsTimeOfDay() {
        val e = treatment(mapOf("times" to "20:00, 08:00,08:00", "reminder" to "on"))
        val repeat = e.resource.array("dosage")[0].jsonObject.obj("timing").obj("repeat")
        assertEquals(listOf("08:00:00", "20:00:00"), repeat.array("timeOfDay").map { it.jsonPrimitive.content })
        assertEquals("08:00,20:00", Clinical.details(e)["times"]); assertEquals("on", Clinical.details(e)["reminder"])
        assertTrue(Clinical.detailLines(e).contains("Heures de prise" to "08:00 · 20:00"))
        assertEquals("1 comprimé", e.resource.array("dosage")[0].jsonObject.text("text"))
    }
    @Test fun noReminderByDefault() {
        val e = treatment(mapOf("times" to "08:00"))
        assertNull(Clinical.details(e)["reminder"]); assertFalse(e.resource.containsKey("extension"))
    }
    @Test fun timesKeepFrequencyTextAndRoundTrip() {
        val e = treatment(mapOf("times" to "08:00", "frequency" to "Le matin", "reminder" to "named"))
        assertEquals("Le matin", Clinical.details(e)["frequency"]); assertEquals("named", Clinical.details(e)["reminder"])
        val again = Clinical.create("p1", ClinicalInput(Category.TREATMENT, e.title, e.date, details = Clinical.details(e)), e.id)
        assertEquals(e.resource, again.resource)
    }
    @Test fun treatmentWithoutTimesIsUnchanged() {
        val e = treatment(mapOf("frequency" to "Le matin"))
        assertFalse(e.resource.array("dosage")[0].jsonObject.obj("timing").containsKey("repeat")); assertNull(Clinical.details(e)["times"])
    }
    @Test fun invalidTimesAndReminderWithoutTimesAreRejected() {
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("times" to "8h")) }
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("times" to "25:00")) }
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("times" to (0..8).joinToString(",") { "0$it:00" })) }
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("reminder" to "named")) }
    }
}
