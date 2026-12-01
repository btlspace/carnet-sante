package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.JournalData
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class JournalDataTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun mood(at: String, value: String) = Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", at, value = value))
    private val snapshot = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(
        mood("2026-11-30T08:00:00+01:00", "2"), mood("2026-11-30T21:00:00+01:00", "4"), mood("2026-12-01T09:00:00+01:00", "5"),
        Clinical.create("p1", ClinicalInput(Category.MEASURE, "Poids", "2026-12-01T07:00:00+01:00", value = "70"))))

    @Test fun moodsAreMostRecentFirstAndOnlyMoods() {
        assertEquals(listOf(5, 4, 2), JournalData.moods(snapshot, "p1").map { Journal.level(it) })
    }
    @Test fun moodsOfOneLocalDay() {
        assertEquals(2, JournalData.moodsOn(snapshot, "p1", LocalDate.parse("2026-11-30"), paris).size)
    }
    @Test fun factorsReadInVocabularyOrder() {
        val e = Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01T09:00:00+01:00", value = "3", details = mapOf("fatigue" to "3", "stress" to "7")))
        assertEquals("Stress 7/10 · Fatigue 3/10", JournalData.factorsLine(e))
    }
    @Test fun chartHasOneDailyMean() {
        assertEquals(listOf(LocalDate.parse("2026-11-30") to listOf(3.0), LocalDate.parse("2026-12-01") to listOf(5.0)),
            JournalData.moodPoints(JournalData.moods(snapshot, "p1"), paris))
    }
    @Test fun nightLabelNamesBothDays() {
        assertEquals("Nuit du 30/11 au 01/12", JournalData.nightLabel(LocalDate.parse("2026-12-01")))
    }
}
