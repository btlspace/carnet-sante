package fr.carnetsante.core

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class QuickAccessTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val now = ZonedDateTime.of(2026, 12, 4, 14, 30, 0, 0, paris)
    private fun s(id: String, times: List<String>, label: String = "", start: String = "", end: String = "") = ReminderSchedule(id, "", times, start, end, label)
    private fun treatment(id: String, profile: String = "p1", times: String = "08:00,20:00", reminder: String = "on") =
        Clinical.create(profile, ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01",
            details = mapOf("status" to "active", "dose" to "1 comprimé", "times" to times, "reminder" to reminder)), id = id)

    @Test fun dosesOfTodayGetTheirState() {
        val doses = QuickAccess.doses(
            listOf(s("a", listOf("08:00", "13:00", "20:00")), s("b", listOf("09:00", "14:00"), "Vitamine D")),
            done = listOf(DoneDose("b", "2026-12-04T09:00:00+01:00", "not-done")),
            pending = listOf(PendingIntake("a", "2026-12-04T08:00:00+01:00", "completed", "2026-12-04T08:05:00+01:00")),
            answeredInApp = mapOf("b" to listOf("2026-12-04T14:00:00+01:00")),
            now = now,
        )
        assertEquals(listOf("08:00", "09:00", "13:00", "14:00", "20:00"), doses.map { "%02d:%02d".format(it.at.hour, it.at.minute) })
        assertEquals(listOf(DoseState.TAKEN, DoseState.SKIPPED, DoseState.DUE, DoseState.ANSWERED, DoseState.UPCOMING), doses.map { it.state })
        assertEquals(listOf("", "Vitamine D", "", "Vitamine D", ""), doses.map { it.label })
    }

    @Test fun latestWaitingAnswerWinsAndOtherDaysAreIgnored() {
        val doses = QuickAccess.doses(
            listOf(s("a", listOf("08:00"))), emptyList(),
            pending = listOf(
                PendingIntake("a", "2026-12-04T08:00:00+01:00", "completed", "2026-12-04T08:05:00+01:00"),
                PendingIntake("a", "2026-12-04T08:00:00+01:00", "not-done", "2026-12-04T08:10:00+01:00"),
                PendingIntake("a", "2026-12-03T08:00:00+01:00", "completed", "2026-12-03T08:05:00+01:00"),
            ),
            answeredInApp = emptyMap(), now = now,
        )
        assertEquals(listOf(DoseState.SKIPPED), doses.map { it.state })
    }

    @Test fun scheduleOutsideItsDatesShowsNothing() {
        assertEquals(emptyList(), QuickAccess.doses(listOf(s("a", listOf("08:00"), end = "2026-12-03")), emptyList(), emptyList(), emptyMap(), now))
        assertEquals(emptyList(), QuickAccess.doses(listOf(s("a", listOf("bad"))), emptyList(), emptyList(), emptyMap(), now))
    }

    @Test fun nextDoseIsTheFirstOneAfterNow() {
        val next = QuickAccess.nextDose(listOf(s("a", listOf("08:00")), s("b", listOf("20:00"))), now)
        assertEquals(ZonedDateTime.of(2026, 12, 4, 20, 0, 0, 0, paris), next)
    }

    @Test fun doneDosesComeFromIntakesOfTheDay() {
        val t = treatment("t1")
        val intake = Clinical.create("p1", ClinicalInput(Category.INTAKE, t.title, "2026-12-04T08:02:00+01:00",
            details = mapOf("intakeStatus" to "completed", "treatment" to "t1", "scheduled" to "2026-12-04T08:00:00+01:00", "dose" to "1 comprimé")))
        val snapshot = Snapshot(profiles = listOf(Profile("p1", "Lou")), entries = listOf(t, intake))
        assertEquals(listOf(DoneDose("t1", "2026-12-04T08:00:00+01:00", "completed")), QuickAccess.doneDoses(snapshot, LocalDate.of(2026, 12, 4), paris))
    }

    @Test fun moodProfileIsAPerson() {
        val snapshot = Snapshot(profiles = listOf(Profile("dog", "Rex", kind = ProfileKind.ANIMAL), Profile("p1", "Lou"), Profile("p2", "Sam")))
        assertEquals("p2", QuickAccess.moodProfile(snapshot, "p2"))
        assertEquals("p1", QuickAccess.moodProfile(snapshot, "dog"))
        assertEquals("", QuickAccess.moodProfile(Snapshot(profiles = listOf(Profile("dog", "Rex", kind = ProfileKind.ANIMAL))), "dog"))
    }

    @Test fun babyProfileIsOneWithBabyTracking() {
        val today = LocalDate.of(2026, 12, 17)
        val zoe = Profile("z", "Zoé", birthDate = "2026-08-15")
        val leo = Profile("l", "Léo", birthDate = "2018-03-02")
        val tom = Profile("t", "Tom", birthDate = "2026-10-01")
        val snapshot = Snapshot(profiles = listOf(leo, zoe, tom))
        assertEquals("t", QuickAccess.babyProfile(snapshot, "t", today))
        assertEquals("z", QuickAccess.babyProfile(snapshot, "l", today))
        assertEquals("", QuickAccess.babyProfile(Snapshot(profiles = listOf(leo, zoe.copy(babyTracking = false))), "z", today))
    }

    @Test fun moodsMergeIntoTheJournal() {
        val snapshot = Snapshot(profiles = listOf(Profile("p1", "Lou")))
        val merged = QuickAccess.mergeMoods(snapshot, listOf(PendingMood(4, "2026-12-04T14:32:17+01:00"), PendingMood(9, "2026-12-04T15:00:00+01:00"), PendingMood(2, "nope")), "p1")
        val mood = merged.entries.single()
        assertEquals(Category.MOOD, mood.category)
        assertEquals("p1", mood.profileId)
        assertEquals(4, Journal.level(mood))
        assertEquals("2026-12-04T14:32:00+01:00", mood.date)
    }

    @Test fun aReplayedMergeAddsTheMoodOnce() {
        val snapshot = Snapshot(profiles = listOf(Profile("p1", "Lou")))
        val moods = listOf(PendingMood(4, "2026-12-04T14:32:00+01:00", "m1"))
        val once = QuickAccess.mergeMoods(snapshot, moods, "p1")
        val twice = QuickAccess.mergeMoods(once, moods, "p1")
        assertEquals(listOf("m1"), twice.entries.map { it.id })
    }

    @Test fun moodsForAnAnimalOrAMissingProfileAreDropped() {
        val snapshot = Snapshot(profiles = listOf(Profile("dog", "Rex", kind = ProfileKind.ANIMAL)))
        assertSame(snapshot, QuickAccess.mergeMoods(snapshot, listOf(PendingMood(4, "2026-12-04T14:32:00+01:00")), "dog"))
        assertSame(snapshot, QuickAccess.mergeMoods(snapshot, listOf(PendingMood(4, "2026-12-04T14:32:00+01:00")), "gone"))
    }
}
