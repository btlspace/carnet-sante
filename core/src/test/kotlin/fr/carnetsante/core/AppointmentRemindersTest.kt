package fr.carnetsante.core

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Rule 54: appointment reminders the day before at 18:00 and 2 h before; the unanswered dose and its single follow-up. */
class AppointmentRemindersTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun z(s: String) = ZonedDateTime.parse(s).withZoneSameInstant(paris)
    private fun visit(id: String, date: String, details: Map<String, String> = emptyMap(), profile: String = "a") =
        Clinical.create(profile, ClinicalInput(Category.CONSULTATION, "Endocrinologie", date, practitioner = "Dr Martin", details = details), id = id)
    private fun snap(vararg e: Entry, profiles: List<Profile> = listOf(Profile("a", "Camille Martin"))) = Snapshot(profiles = profiles, entries = e.toList())
    private val all = AppointmentReminderSettings()

    @Test fun reminderSwitchIsWrittenInTheEncounterAndReadBack() {
        val on = visit("v", "2026-12-24T10:30:00+01:00")
        val off = visit("w", "2026-12-24T10:30:00+01:00", mapOf(Appointments.REMINDER to Appointments.REMINDER_OFF))
        assertTrue(Appointments.reminded(on)); assertFalse(Appointments.reminded(off))
        assertEquals(Appointments.REMINDER_OFF, Clinical.details(off)[Appointments.REMINDER])
        // Switched on again, the extension goes: nothing is written for the default.
        val again = Clinical.revise(off, ClinicalInput(Category.CONSULTATION, "Endocrinologie", off.date, practitioner = "Dr Martin", details = mapOf(Appointments.REMINDER to "")))
        assertTrue(Appointments.reminded(again))
        assertTrue(again.resource.toString().contains(Appointments.REMINDER_EXTENSION).not())
        // An appointment to book is never reminded.
        val toBook = visit("b", "2026-12-20", mapOf(Appointments.BOOKING to Appointments.TO_BOOK))
        assertFalse(Appointments.reminded(toBook))
    }

    @Test fun schedulesKeepBookedUpcomingAppointmentsWithTheirListAndNoLabelByDefault() {
        val prep = Appointments.encode(listOf(PrepItem("Bilan", done = true), PrepItem("Question"), PrepItem("Ordonnance")))
        val s = snap(visit("v", "2026-12-24T10:30:00+01:00", mapOf(Appointments.KEY to prep)), visit("past", "2026-12-20"),
            visit("off", "2026-12-28", mapOf(Appointments.REMINDER to Appointments.REMINDER_OFF)), visit("gone", "2026-12-28").copy(active = false))
        val list = AppointmentReminders.schedules(s, LocalDate.of(2026, 12, 23), paris, details = false)
        assertEquals(listOf(AppointmentSchedule("v", "2026-12-24T10:30:00+01:00", todo = 2, total = 3, label = "")), list)
        assertEquals("Endocrinologie · Dr Martin", AppointmentReminders.schedules(s, LocalDate.of(2026, 12, 23), paris, details = true).single().label)
        val two = snap(visit("v", "2026-12-24"), profiles = listOf(Profile("a", "Camille Martin"), Profile("b", "Léo")))
        assertEquals("Camille · Endocrinologie · Dr Martin", AppointmentReminders.schedules(two, LocalDate.of(2026, 12, 23), paris, true).single().label)
    }

    @Test fun eveAt18AndTwoHoursBeforeOnlyWithATime() {
        val timed = AppointmentSchedule("v", "2026-12-24T10:30:00+01:00")
        assertEquals(z("2026-12-23T18:00:00+01:00"), AppointmentReminders.at(timed, AppointmentReminders.Kind.EVE, paris))
        assertEquals(z("2026-12-24T08:30:00+01:00"), AppointmentReminders.at(timed, AppointmentReminders.Kind.BEFORE, paris))
        val day = AppointmentSchedule("d", "2026-12-24")
        assertEquals(z("2026-12-23T18:00:00+01:00"), AppointmentReminders.at(day, AppointmentReminders.Kind.EVE, paris))
        assertNull(AppointmentReminders.at(day, AppointmentReminders.Kind.BEFORE, paris))
        // Across the change to summer time, the eve stays at 18:00 on the wall clock.
        assertEquals(z("2027-03-27T18:00:00+01:00"), AppointmentReminders.at(AppointmentSchedule("e", "2027-03-28T09:00:00+02:00"), AppointmentReminders.Kind.EVE, paris))
    }

    @Test fun aReminderWhoseTimeHadPassedWhenNotedNeverGoes() {
        val s = listOf(AppointmentSchedule("v", "2026-12-24T10:30:00+01:00"))
        // Noted on the eve at 19:00: only the 2 h before is due.
        val seen = AppointmentReminders.seen(s, emptyList(), z("2026-12-23T19:00:00+01:00"))
        val due = AppointmentReminders.due(s, seen, all, z("2026-12-23T19:00:00+01:00"))
        assertEquals(listOf(AppointmentReminders.Kind.BEFORE), due.map { it.kind })
        // Noted the week before: both, soonest first.
        val early = AppointmentReminders.seen(s, emptyList(), z("2026-12-16T12:00:00+01:00"))
        assertEquals(listOf(AppointmentReminders.Kind.EVE, AppointmentReminders.Kind.BEFORE), AppointmentReminders.due(s, early, all, z("2026-12-16T12:00:00+01:00")).map { it.kind })
    }

    @Test fun deliveredOnceAndAgainWhenMoved() {
        val s = listOf(AppointmentSchedule("v", "2026-12-24T10:30:00+01:00"))
        val noted = z("2026-12-16T12:00:00+01:00")
        var seen = AppointmentReminders.seen(s, emptyList(), noted)
        seen = AppointmentReminders.delivered(seen, "v", AppointmentReminders.Kind.EVE, s.single().date)
        // Written again later with the same date: the row is kept, the eve is not sent twice.
        seen = AppointmentReminders.seen(s, seen, z("2026-12-23T18:05:00+01:00"))
        assertEquals(listOf(AppointmentReminders.Kind.BEFORE), AppointmentReminders.due(s, seen, all, z("2026-12-23T18:05:00+01:00")).map { it.kind })
        // Moved to the 30th: a fresh row, both reminders again.
        val moved = listOf(AppointmentSchedule("v", "2026-12-30T10:30:00+01:00"))
        val again = AppointmentReminders.seen(moved, seen, z("2026-12-23T18:10:00+01:00"))
        assertEquals(emptyList(), again.single().delivered)
        assertEquals(2, AppointmentReminders.due(moved, again, all, z("2026-12-23T18:10:00+01:00")).size)
        // A delivery for the old date changes nothing of the new one.
        assertEquals(again, AppointmentReminders.delivered(again, "v", AppointmentReminders.Kind.EVE, "2026-12-24T10:30:00+01:00"))
    }

    @Test fun settingsAndLateness() {
        val s = listOf(AppointmentSchedule("v", "2026-12-24T10:30:00+01:00"))
        val seen = AppointmentReminders.seen(s, emptyList(), z("2026-12-16T12:00:00+01:00"))
        assertEquals(listOf(AppointmentReminders.Kind.BEFORE), AppointmentReminders.due(s, seen, all.copy(eve = false), z("2026-12-20T12:00:00+01:00")).map { it.kind })
        assertEquals(emptyList(), AppointmentReminders.due(s, seen, all.copy(eve = false, before = false), z("2026-12-20T12:00:00+01:00")))
        // Switched on again at 18:30 on the eve: the eve of 18:00 is not sent late.
        val switched = all.copy(eveSince = "2026-12-23T18:30:00+01:00")
        assertEquals(listOf(AppointmentReminders.Kind.BEFORE), AppointmentReminders.due(s, seen, switched, z("2026-12-23T18:30:00+01:00")).map { it.kind })
        // The phone was off: an eve less than 2 h late still goes (at once), a later one not.
        assertEquals(2, AppointmentReminders.due(s, seen, all, z("2026-12-23T19:30:00+01:00")).size)
        assertEquals(listOf(AppointmentReminders.Kind.BEFORE), AppointmentReminders.due(s, seen, all, z("2026-12-23T20:30:00+01:00")).map { it.kind })
    }

    @Test fun wordsAreDiscreetUnlessLabelled() {
        val s = AppointmentSchedule("v", "2026-12-24T10:30:00+01:00", todo = 2, total = 3)
        assertEquals(AppointmentReminders.Words("Rendez-vous demain à 10:30", "2 points à préparer sur 3"), AppointmentReminders.words(s, AppointmentReminders.Kind.EVE, z("2026-12-23T18:00:00+01:00")))
        assertEquals(AppointmentReminders.Words("Rendez-vous à 10:30", "Dans 2 heures"), AppointmentReminders.words(s, AppointmentReminders.Kind.BEFORE, z("2026-12-24T08:30:00+01:00")))
        assertEquals(AppointmentReminders.Words("Rendez-vous demain", null), AppointmentReminders.words(AppointmentSchedule("d", "2026-12-24"), AppointmentReminders.Kind.EVE, z("2026-12-23T18:00:00+01:00")))
        val named = s.copy(label = "Endocrinologie · Dr Martin")
        assertEquals(AppointmentReminders.Words("Endocrinologie · Dr Martin", "Demain à 10:30 · 2 points à préparer sur 3"), AppointmentReminders.words(named, AppointmentReminders.Kind.EVE, z("2026-12-23T18:00:00+01:00")))
        assertEquals("Tout est préparé", AppointmentReminders.points(0, 2))
        assertEquals("1 point à préparer sur 2", AppointmentReminders.points(1, 2))
    }

    @Test fun summaryAndPlanned() {
        assertEquals("La veille et 2 h avant", AppointmentReminders.summary(true, true, all))
        assertEquals("La veille", AppointmentReminders.summary(true, false, all))
        assertEquals("Aucun", AppointmentReminders.summary(false, true, all))
        assertEquals("2 h avant", AppointmentReminders.summary(true, true, all.copy(eve = false)))
        assertEquals("La veille à 18:00 et 2 h avant", AppointmentReminders.planned(all))
        assertEquals("La veille à 18:00", AppointmentReminders.planned(all.copy(before = false)))
    }

    // The unanswered dose (rule 54).
    private val day = ReminderSchedule("t", "p", listOf("08:00", "20:00"), "", "")
    private fun treatment() = Clinical.create("p", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01",
        details = mapOf("status" to "active", "times" to "08:00", "reminder" to "on")), id = "t")

    @Test fun oneFollowUpPerDoseAnHourAfterTheLastShow() {
        val dose = "2026-12-23T08:00:00+01:00"
        var alarm = Reminders.followUp(ReminderAlarm("t", schedule = day), dose, z("2026-12-23T08:00:00+01:00"))
        assertEquals(z("2026-12-23T09:00:00+01:00").toInstant(), OffsetDateTime.parse(Reminders.followUpOf(alarm, dose)!!.at).toInstant())
        // Shown again after « Plus tard »: one follow-up still, moved.
        alarm = Reminders.followUp(alarm, dose, z("2026-12-23T08:15:00+01:00"))
        assertEquals(1, alarm.followUps.size)
        assertEquals(z("2026-12-23T09:15:00+01:00").toInstant(), OffsetDateTime.parse(alarm.followUps.single().at).toInstant())
        // Another dose keeps its own.
        alarm = Reminders.followUp(alarm, "2026-12-23T20:00:00+01:00", z("2026-12-23T20:00:00+01:00"))
        assertEquals(2, alarm.followUps.size)
        assertEquals(1, Reminders.withoutFollowUp(alarm, dose).followUps.size)
        assertEquals(alarm, Reminders.followUp(alarm, "pas une date", z("2026-12-23T20:00:00+01:00")))
    }

    @Test fun followUpStepAfterARestart() {
        val dose = "2026-12-23T08:00:00+01:00"
        val alarm = Reminders.followUp(ReminderAlarm("t", schedule = day), dose, z("2026-12-23T08:00:00+01:00"))
        val f = alarm.followUps.single()
        assertEquals(z("2026-12-23T09:00:00+01:00").toInstant(), Reminders.followUpStep(f, alarm, day, emptyList(), z("2026-12-23T08:30:00+01:00")).armAt)
        assertTrue(Reminders.followUpStep(f, alarm, day, emptyList(), z("2026-12-23T09:30:00+01:00")).show)
        // Too late: dropped.
        assertEquals(Reminders.SnoozeStep(), Reminders.followUpStep(f, alarm, day, emptyList(), z("2026-12-23T12:00:00+01:00")))
        // Answered meanwhile: dropped.
        val answered = alarm.copy(answered = listOf(dose))
        assertEquals(Reminders.SnoozeStep(), Reminders.followUpStep(f, answered, day, emptyList(), z("2026-12-23T08:30:00+01:00")))
        // No longer a dose of the schedule: dropped.
        assertEquals(Reminders.SnoozeStep(), Reminders.followUpStep(f, alarm, day.copy(times = listOf("09:00")), emptyList(), z("2026-12-23T08:30:00+01:00")))
    }

    @Test fun unansweredAfterTwoHoursAndLateAnswerDatedAtThePlannedTime() {
        val dose = Dose(treatment(), z("2026-12-23T08:00:00+01:00"), null)
        assertFalse(Reminders.unanswered(dose, z("2026-12-23T09:59:00+01:00")))
        assertTrue(Reminders.unanswered(dose, z("2026-12-23T10:01:00+01:00")))
        val planned = OffsetDateTime.parse("2026-12-23T08:00:00+01:00")
        assertEquals(planned, Reminders.takenAt(planned, OffsetDateTime.parse("2026-12-23T11:00:00+01:00")))
        assertEquals(OffsetDateTime.parse("2026-12-23T09:30:00+01:00"), Reminders.takenAt(planned, OffsetDateTime.parse("2026-12-23T09:30:00+01:00")))
    }
}
