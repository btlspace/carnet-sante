package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.DoseState
import fr.carnetsante.ui.JournalData
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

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
    @Test fun sleepHistoryReachesOlderNotesPeriodByPeriod() {
        val today = LocalDate.parse("2026-12-01")
        fun note(daysAgo: Long) = Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", today.minusDays(daysAgo).toString(), value = "3"))
        val s = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(note(5), note(40), note(200)))
        val first = JournalData.sleepWindow(s, "p1", today.minusDays(29), today, paris)
        assertEquals(listOf(today.minusDays(5)), first.nights.map { it.wakeDate })
        // One more period back.
        assertEquals(today.minusDays(59), first.older)
        val second = JournalData.sleepWindow(s, "p1", first.older!!, today, paris)
        assertEquals(listOf(today.minusDays(5), today.minusDays(40)), second.nights.map { it.wakeDate })
        // Nothing between 60 and 199 days: the next step goes straight to the next older note.
        assertEquals(today.minusDays(200), second.older)
        val third = JournalData.sleepWindow(s, "p1", second.older!!, today, paris)
        assertEquals(3, third.nights.size)
        assertNull(third.older)
    }
    @Test fun nightLabelNamesBothDays() {
        assertEquals("Nuit du 30/11 au 01/12", JournalData.nightLabel(LocalDate.parse("2026-12-01")))
    }
    @Test fun doseStatesFollowAnswersAndTime() {
        val t = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "times" to "08:00", "reminder" to "on")))
        val at = ZonedDateTime.parse("2026-12-01T08:00:00+01:00[Europe/Paris]")
        val taken = Clinical.create("p1", JournalData.doseInput(Dose(t, at, null), "completed", "2026-12-01T08:03:00+01:00"))
        assertEquals(DoseState.UPCOMING, JournalData.doseState(Dose(t, at, null), at.minusMinutes(1)))
        assertEquals(DoseState.LATE, JournalData.doseState(Dose(t, at, null), at.plusMinutes(1)))
        // Rule 54: more than 2 h late and unanswered, it is « Sans réponse » (computed, nothing written), until answered.
        assertEquals(DoseState.LATE, JournalData.doseState(Dose(t, at, null), at.plusHours(2)))
        assertEquals(DoseState.UNANSWERED, JournalData.doseState(Dose(t, at, null), at.plusHours(2).plusMinutes(1)))
        assertEquals(DoseState.UNANSWERED, JournalData.doseState(Dose(t, at, null), at.plusDays(5)))
        assertEquals(DoseState.TAKEN, JournalData.doseState(Dose(t, at, taken), at.plusHours(1)))
        assertEquals(DoseState.TAKEN, JournalData.doseState(Dose(t, at, taken), at.plusDays(5)))
        assertEquals(t.id, Clinical.details(taken)["treatment"])
    }
    @Test fun anImportedIntakeWithAnotherStatusIsNeitherTakenNorSkipped() {
        val t = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "times" to "08:00", "reminder" to "on")))
        val at = ZonedDateTime.parse("2026-12-01T08:00:00+01:00[Europe/Paris]")
        val taken = Clinical.create("p1", JournalData.doseInput(Dose(t, at, null), "completed", "2026-12-01T08:03:00+01:00"))
        val stopped = taken.copy(resource = JsonObject(taken.resource + ("status" to JsonPrimitive("stopped"))))
        assertEquals(DoseState.UNKNOWN, JournalData.doseState(Dose(t, at, stopped), at.plusHours(1)))
    }
    @Test fun doseInputIsDatedLikeAReminderAnswer() {
        val t = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "dose" to "1 comprimé", "times" to "08:00", "reminder" to "on")))
        val at = ZonedDateTime.parse("2026-12-01T08:00:00+01:00[Europe/Paris]")
        val skipped = Clinical.create("p1", JournalData.doseInput(Dose(t, at, null), "not-done", "2026-12-01T09:30:00+01:00"))
        assertEquals("2026-12-01T08:00:00+01:00", skipped.date)
        assertEquals(mapOf("dose" to "1 comprimé", "intakeStatus" to "not-done", "treatment" to t.id, "scheduled" to "2026-12-01T08:00:00+01:00"), Clinical.details(skipped))
        assertEquals(DoseState.SKIPPED, JournalData.doseState(Dose(t, at, skipped), at.plusHours(1)))
        val taken = Clinical.create("p1", JournalData.doseInput(Dose(t, at, null), "completed", "2026-12-01T08:03:00+01:00"))
        assertEquals("2026-12-01T08:03:00+01:00", taken.date)
        // Answered « Pris » once « Sans réponse »: dated at its planned time, not at the answer (rule 54).
        val late = Clinical.create("p1", JournalData.doseInput(Dose(t, at, null), "completed", "2026-12-02T19:00:00+01:00"))
        assertEquals("2026-12-01T08:00:00+01:00", late.date)
        val withinTwoHours = Clinical.create("p1", JournalData.doseInput(Dose(t, at, null), "completed", "2026-12-01T09:50:00+01:00"))
        assertEquals("2026-12-01T09:50:00+01:00", withinTwoHours.date)
    }
    @Test fun intakesOfATreatmentAreItsOwnMostRecentFirst() {
        val t = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "times" to "08:00", "reminder" to "on")))
        val other = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Fer", "2026-11-01", details = mapOf("status" to "active")))
        fun intake(treatment: Entry?, at: String) = Clinical.create("p1", ClinicalInput(Category.INTAKE, treatment?.title ?: "Paracétamol", at,
            details = listOfNotNull("intakeStatus" to "completed", treatment?.let { "treatment" to it.id }).toMap()))
        val first = intake(t, "2026-11-30T08:02:00+01:00"); val second = intake(t, "2026-12-01T08:05:00+01:00")
        val oneOff = intake(null, "2026-12-01T12:00:00+01:00"); val iron = intake(other, "2026-12-01T13:00:00+01:00")
        val s = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(t, other, first, second, oneOff, iron, mood("2026-12-01T14:00:00+01:00", "3")))
        assertEquals(listOf(iron, oneOff, second, first).map { it.id }, JournalData.intakes(s, "p1").map { it.id })
        assertEquals(listOf(second, first).map { it.id }, JournalData.intakesOf(s, t).map { it.id })
    }
    @Test fun promptShowsTheMatchingDoseOrAllDosesOfTheTreatment() {
        val t = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "times" to "08:00,20:00", "reminder" to "on")))
        val s = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(t))
        val doses = Reminders.dueOn(s, "p1", LocalDate.parse("2026-12-01"), paris)
        assertEquals(listOf("20:00"), JournalData.promptDoses(doses, t.id, "2026-12-01T20:00:00+01:00").map { it.scheduled.toLocalTime().toString() })
        assertEquals(listOf("20:00"), JournalData.promptDoses(doses, t.id, "2026-12-01T19:00:00Z").map { it.scheduled.toLocalTime().toString() })
        assertEquals(2, JournalData.promptDoses(doses, t.id, "2026-11-30T20:00:00+01:00").size)
        assertEquals(2, JournalData.promptDoses(doses, t.id, "pas une date").size)
        assertTrue(JournalData.promptDoses(doses, "inconnu", "2026-12-01T20:00:00+01:00").isEmpty())
    }
}
