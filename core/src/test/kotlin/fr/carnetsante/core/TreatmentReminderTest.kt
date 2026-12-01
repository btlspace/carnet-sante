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
    @Test fun aCourseCanEndInTheFutureButNotBeforeItStarts() {
        // A 7-day course: its end is in the future and stops its reminders.
        val course = treatment(mapOf("endDate" to "2099-01-07", "times" to "08:00", "reminder" to "on"))
        assertEquals("2099-01-07", Clinical.details(course)["endDate"])
        assertEquals("2099-01-07", Reminders.schedules(Snapshot(entries = listOf(course))).single().end)
        val e = assertFailsWith<IllegalArgumentException> { treatment(mapOf("endDate" to "2026-10-31")) }
        assertEquals("La date de fin précède le début du traitement.", e.message)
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
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("reminder" to "on")) }
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("reminder" to "on", "times" to " ")) }
    }

    private fun foreign(timeOfDay: String, reminder: String? = null): Entry {
        val base = treatment(emptyMap()).resource
        val dosage = buildJsonObject { put("text", "1 comprimé"); putJsonObject("timing") { putJsonObject("repeat") { put("timeOfDay", Json.parseToJsonElement(timeOfDay)) } } }
        val resource = JsonObject(base + ("dosage" to JsonArray(listOf(dosage))) +
            (if (reminder == null) emptyMap() else mapOf("extension" to Json.parseToJsonElement("""[{"url":"${Clinical.REMINDER_EXTENSION}","valueCode":"$reminder"}]"""))))
        return Entry("f", "p1", Category.TREATMENT, "Foreign", "2026-11-01", resource = resource)
    }
    private fun assertSavable(e: Entry) = Clinical.revise(e, ClinicalInput(Category.TREATMENT, e.title, e.date, details = Clinical.details(e)))

    @Test fun foreignTimesAreReadBackTolerantly() {
        val e = foreign("""["20:00:00", "8:00:00", "08:00:00.5", "08:30:00", 5, {"a":1}, "x", "25:00:00", null, "08:00:00"]""")
        assertEquals("08:00,08:30,20:00", Clinical.details(e)["times"]); assertSavable(e)
    }
    @Test fun foreignResourceWithTooManyTimesIsCapped() {
        val e = foreign((0..11).joinToString(",", "[", "]") { "\"%02d:00:00\"".format(it) })
        assertEquals(8, Clinical.details(e)["times"]!!.split(",").size); assertSavable(e)
    }
    @Test fun foreignTimeOfDayThatIsNotAnArrayDoesNotThrow() {
        val e = foreign("\"08:00:00\""); assertNull(Clinical.details(e)["times"]); assertSavable(e)
    }
    @Test fun unknownReminderCodeReadsAsNoReminder() {
        val e = foreign("""["08:00:00"]""", "yes")
        assertNull(Clinical.details(e)["reminder"]); assertSavable(e)
        assertEquals("on", Clinical.details(foreign("""["08:00:00"]""", "on"))["reminder"])
    }
}
