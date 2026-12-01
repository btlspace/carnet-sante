package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class JournalSleepNoteTest {
    private fun note(date: String = "2026-12-01", value: String = "4", notes: String = "Réveillé à 4 h") =
        Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", date, notes, value = value))

    @Test fun sleepNoteIsAQualityObservationDatedOnWakeDay() {
        val e = note()
        assertEquals("sleep-quality", Journal.code(e.resource))
        assertEquals("2026-12-01", e.resource.text("effectiveDateTime"))
        assertEquals(4, Journal.level(e)); assertEquals("Bonne", Clinical.summary(e))
        assertEquals("Réveillé à 4 h", e.resource.array("note")[0].jsonObject.text("text"))
    }
    @Test fun sleepNoteNeedsADayAndAQuality() {
        assertFailsWith<IllegalArgumentException> { note(date = "2026-12-01T07:00:00+01:00") }
        assertFailsWith<IllegalArgumentException> { note(date = "2026-12") }
        assertFailsWith<IllegalArgumentException> { note(value = "0") }
    }
    @Test fun importedSleepNoteStaysASleepNote() {
        val r = note().resource
        assertEquals(Category.SLEEP, Fhir.category(r))
    }
}
