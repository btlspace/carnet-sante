package fr.carnetsante.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemindersTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun z(s: String) = ZonedDateTime.parse(s).withZoneSameInstant(paris)
    private fun treatment(id: String, times: String = "08:00,20:00", reminder: String = "on", status: String = "active", start: String = "2026-11-01", end: String = "") =
        Clinical.create("p2", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", start,
            details = mapOf("status" to status, "dose" to "1 comprimé", "times" to times, "reminder" to reminder, "endDate" to end)), id = id)
    private fun state(vararg e: Entry) = Snapshot(profiles = listOf(Profile("p2", "Lou")), entries = e.toList())
    private fun schedule(times: List<String>, start: String = "", end: String = "") = ReminderSchedule("t", "p2", times, start, end)

    @Test fun schedulesComeFromActiveTreatmentsOnly() {
        val s = state(treatment("a"), treatment("b", status = "on-hold"), treatment("c", reminder = "off"), treatment("d").copy(active = false))
        assertEquals(listOf("a"), Reminders.schedules(s).map { it.id })
        assertEquals(listOf("08:00", "20:00"), Reminders.schedules(s).single().times)
    }
    @Test fun discreetScheduleHasNoLabel() {
        assertEquals("", Reminders.schedules(state(treatment("a"))).single().label)
        assertEquals("Lou · Lévothyroxine 75 µg · 1 comprimé", Reminders.schedules(state(treatment("a", reminder = "named"))).single().label)
    }
    @Test fun nextIsTheFollowingTime() {
        assertEquals(z("2026-12-01T20:00:00+01:00"), Reminders.next(schedule(listOf("08:00", "20:00")), z("2026-12-01T09:00:00+01:00")))
        assertEquals(z("2026-12-02T08:00:00+01:00"), Reminders.next(schedule(listOf("08:00", "20:00")), z("2026-12-01T20:00:00+01:00")))
    }
    @Test fun respectsStartAndEnd() {
        assertEquals(z("2026-12-05T08:00:00+01:00"), Reminders.next(schedule(listOf("08:00"), start = "2026-12-05"), z("2026-12-01T09:00:00+01:00")))
        assertNull(Reminders.next(schedule(listOf("08:00"), end = "2026-12-02"), z("2026-12-02T21:00:00+01:00")))
        assertEquals("2027-01-31", Reminders.schedules(state(treatment("a", end = "2027-01"))).single().end)
    }
    @Test fun springForwardFiresAfterTheGap() {
        assertEquals(ZonedDateTime.of(2027, 3, 28, 3, 30, 0, 0, paris), Reminders.next(schedule(listOf("02:30")), ZonedDateTime.of(2027, 3, 28, 1, 0, 0, 0, paris)))
    }
    @Test fun fallBackFiresOnce() {
        val first = Reminders.next(schedule(listOf("02:30")), ZonedDateTime.of(2026, 10, 25, 1, 0, 0, 0, paris))!!
        assertEquals(ZoneOffset.ofHours(2), first.offset)
        assertEquals(LocalDate.parse("2026-10-26"), Reminders.next(schedule(listOf("02:30")), first)!!.toLocalDate())
    }
    @Test fun mergeIsIdempotentAndDropsUnknownTreatments() {
        val p = PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:07:00+01:00")
        val merged = Reminders.merge(state(treatment("a")), listOf(p, p, p.copy(treatmentId = "gone")), paris)
        val intake = merged.entries.single { it.category == Category.INTAKE }
        assertEquals("2026-12-01T08:07:00+01:00", intake.date); assertEquals("a", Clinical.details(intake)["treatment"])
        assertEquals(merged, Reminders.merge(merged, listOf(p), paris))
        val skipped = Reminders.merge(state(treatment("a")), listOf(p.copy(status = "not-done")), paris).entries.single { it.category == Category.INTAKE }
        assertEquals("2026-12-01T08:00:00+01:00", skipped.date)
    }
    @Test fun unreadableAnswersAreDroppedWithoutFailing() {
        val bad = listOf(PendingIntake("a", "demain", "completed", "2026-12-01T08:07:00+01:00"), PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", ""),
            PendingIntake("a", "2026-12-01T08:00:00+01:00", "peut-être", "2026-12-01T08:07:00+01:00"))
        assertEquals(state(treatment("a")), Reminders.merge(state(treatment("a")), bad, paris))
    }
    @Test fun sameInstantWrittenDifferentlyIsOneDose() {
        val p = PendingIntake("a", "2026-12-01T08:00+01:00", "completed", "2026-12-01T08:07:00+01:00")
        assertEquals(1, Reminders.merge(state(treatment("a")), listOf(p.copy(scheduled = "2026-12-01T07:00:00Z")), paris).entries.count { it.category == Category.INTAKE })
        val merged = Reminders.merge(state(treatment("a")), listOf(p, p.copy(scheduled = "2026-12-01T07:00:00Z")), paris)
        assertEquals(1, merged.entries.count { it.category == Category.INTAKE })
        assertNotNull(Reminders.dueOn(merged, "p2", LocalDate.parse("2026-12-01"), paris)[0].intake)
    }
    @Test fun dueOnMarksAnsweredDoses() {
        val p = PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:07:00+01:00")
        val doses = Reminders.dueOn(Reminders.merge(state(treatment("a")), listOf(p), paris), "p2", LocalDate.parse("2026-12-01"), paris)
        assertEquals(listOf("08:00", "20:00"), doses.map { it.scheduled.toLocalTime().toString() })
        assertNotNull(doses[0].intake); assertNull(doses[1].intake)
    }

    // Additional cases from plan review: DST on the day list, outdated answers, the content of a merged intake.
    @Test fun dueOnAcrossDaylightSavingChanges() {
        val s = state(treatment("a", times = "02:30,08:00", start = "2026-10-01"))
        val spring = Reminders.dueOn(s, "p2", LocalDate.parse("2027-03-28"), paris)
        assertEquals(listOf(ZonedDateTime.of(2027, 3, 28, 3, 30, 0, 0, paris), ZonedDateTime.of(2027, 3, 28, 8, 0, 0, 0, paris)), spring.map { it.scheduled })
        val fall = Reminders.dueOn(s, "p2", LocalDate.parse("2026-10-25"), paris)
        assertEquals(2, fall.size); assertEquals(ZoneOffset.ofHours(2), fall[0].scheduled.offset)
        assertEquals("08:00", fall[1].scheduled.toLocalTime().toString())
    }
    @Test fun springForwardDoesNotFireTwiceWhenTwoTimesMeet() {
        val after = Reminders.next(schedule(listOf("02:30", "03:30")), ZonedDateTime.of(2027, 3, 28, 1, 0, 0, 0, paris))!!
        assertEquals(ZonedDateTime.of(2027, 3, 28, 3, 30, 0, 0, paris), after)
        assertEquals(LocalDate.parse("2027-03-29"), Reminders.next(schedule(listOf("02:30", "03:30")), after)!!.toLocalDate())
        assertEquals(1, Reminders.dueOn(state(treatment("a", times = "02:30,03:30")), "p2", LocalDate.parse("2027-03-28"), paris).size)
    }
    @Test fun nextStopsOnAnEndedOrUnreadableSchedule() {
        val after = z("2026-12-01T09:00:00+01:00")
        assertNull(Reminders.next(schedule(listOf("08:00"), end = "2026-11-30"), after))
        assertNull(Reminders.next(schedule(emptyList()), after))
        assertNull(Reminders.next(schedule(listOf("8h")), after)); assertNull(Reminders.next(schedule(listOf("08:00"), start = "bientôt"), after))
        assertEquals(z("2026-12-01T20:00:00+01:00"), Reminders.next(schedule(listOf("08:00", "20:00"), end = "2026-12-01"), after))
        assertEquals(z("2027-03-01T08:00:00+01:00"), Reminders.next(schedule(listOf("08:00"), start = "2027-03-01"), after))
    }
    @Test fun partialStartIsTheFirstDay() {
        assertEquals("2026-11-01", Reminders.schedules(state(treatment("a", start = "2026-11"))).single().start)
        assertEquals("2026-12-31", Reminders.schedules(state(treatment("a", start = "2026", end = "2026"))).single().end)
    }
    @Test fun outdatedAnswersAreDropped() {
        val p = PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:07:00+01:00")
        fun intakes(s: Snapshot, vararg answers: PendingIntake) = Reminders.merge(s, answers.toList(), paris).entries.count { it.category == Category.INTAKE }
        assertEquals(0, intakes(state(treatment("a", status = "stopped")), p))
        assertEquals(0, intakes(state(treatment("a").copy(active = false)), p))
        assertEquals(0, intakes(state(treatment("a", reminder = "off")), p))
        assertEquals(0, intakes(state(treatment("a")), p.copy(scheduled = "2026-12-01T09:00:00+01:00")))
        assertEquals(0, intakes(state(treatment("a", start = "2026-12-02")), p))
        assertEquals(0, intakes(state(treatment("a", end = "2026-11-30")), p))
        assertEquals(1, intakes(state(treatment("a"), treatment("b")), p.copy(treatmentId = "b"), p.copy(treatmentId = "b", status = "not-done")))
    }
    @Test fun mergedIntakeCarriesTheTreatment() {
        val p = PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:07:30.25+01:00")
        val intake = Reminders.merge(state(treatment("a")), listOf(p), paris).entries.single { it.category == Category.INTAKE }
        assertEquals("p2", intake.profileId); assertEquals("Lévothyroxine 75 µg", intake.title); assertEquals("Réponse au rappel", intake.notes)
        assertEquals("2026-12-01T08:07:30+01:00", intake.date)
        assertEquals(mapOf("dose" to "1 comprimé", "intakeStatus" to "completed", "treatment" to "a", "scheduled" to "2026-12-01T08:00:00+01:00"), Clinical.details(intake))
    }
    @Test fun answerForATimeShiftedByTheGapIsADoseOfTheZone() {
        val s = state(treatment("a", times = "02:30"))
        val p = PendingIntake("a", "2027-03-28T03:30:00+02:00", "completed", "2027-03-28T03:31:00+02:00")
        assertEquals(s, Reminders.merge(s, listOf(p), ZoneOffset.UTC))
        val merged = Reminders.merge(s, listOf(p), paris)
        assertNotNull(Reminders.dueOn(merged, "p2", LocalDate.parse("2027-03-28"), paris).single().intake)
    }
    @Test fun answerForAnExistingIntakeIsNotAddedAgain() {
        val manual = Clinical.create("p2", ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-12-01T08:02:00+01:00",
            details = mapOf("treatment" to "a", "scheduled" to "2026-12-01T07:00:00Z")), id = "i")
        val s = state(treatment("a"), manual)
        assertEquals(s, Reminders.merge(s, listOf(PendingIntake("a", "2026-12-01T08:00:00+01:00", "not-done", "2026-12-01T08:07:00+01:00")), paris))
        assertEquals(manual, Reminders.dueOn(s, "p2", LocalDate.parse("2026-12-01"), paris)[0].intake)
    }

    // Fix round 1: fall-back second occurrence, answers written in another zone, latest answer wins, size.
    @Test fun fallBackAcceptsOnlyTheFirstOccurrence() {
        val s = state(treatment("a", times = "02:30", start = "2026-10-01"))
        val first = PendingIntake("a", "2026-10-25T02:30:00+02:00", "completed", "2026-10-25T02:40:00+02:00")
        assertEquals(s, Reminders.merge(s, listOf(first.copy(scheduled = "2026-10-25T02:30:00+01:00")), paris))
        assertNotNull(Reminders.dueOn(Reminders.merge(s, listOf(first), paris), "p2", LocalDate.parse("2026-10-25"), paris).single().intake)
    }
    @Test fun answerWrittenInAnotherZoneIsKept() {
        val p = PendingIntake("a", "2026-12-01T08:00:00-05:00", "completed", "2026-12-01T08:07:00-05:00")
        val intake = Reminders.merge(state(treatment("a")), listOf(p), paris).entries.single { it.category == Category.INTAKE }
        assertEquals("2026-12-01T08:00:00-05:00", Clinical.details(intake)["scheduled"])
    }
    @Test fun latestAnswerForADoseWins() {
        val taken = PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:07:00+01:00")
        val missed = taken.copy(scheduled = "2026-12-01T07:00:00Z", status = "not-done", recordedAt = "2026-12-01T08:30:00+01:00")
        for (answers in listOf(listOf(taken, missed), listOf(missed, taken))) {
            val intake = Reminders.merge(state(treatment("a")), answers, paris).entries.single { it.category == Category.INTAKE }
            assertEquals("not-done", Clinical.details(intake)["intakeStatus"])
        }
        for (answers in listOf(listOf(taken, missed.copy(recordedAt = "plus tard")), listOf(missed.copy(recordedAt = "plus tard"), taken))) {
            assertEquals("completed", Clinical.details(Reminders.merge(state(treatment("a")), answers, paris).entries.single { it.category == Category.INTAKE })["intakeStatus"])
        }
    }
    @Test fun largeVaultMergesQuickly() {
        val day = LocalDate.parse("2026-12-01")
        val treatments = (0 until 1000).map { treatment("t$it") }
        val intakes = treatments.flatMap { t -> (1..3).map { d ->
            Clinical.create("p2", ClinicalInput(Category.INTAKE, t.title, "2026-11-0${d}T08:05:00+01:00", details = mapOf("treatment" to t.id, "scheduled" to "2026-11-0${d}T08:00:00+01:00")), id = "${t.id}-$d")
        } }
        val s = state(*(treatments + intakes).toTypedArray())
        assertEquals(4000, s.entries.size)
        val pending = treatments.map { PendingIntake(it.id, "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:05:00+01:00") } +
            treatments.take(900).map { PendingIntake(it.id, "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:10:00+01:00") } +
            treatments.take(100).map { PendingIntake(it.id, "2026-11-01T08:00:00+01:00", "completed", "2026-11-01T08:10:00+01:00") }
        assertEquals(2000, pending.size)
        var merged: Snapshot? = null; var doses: List<Dose>? = null
        val started = System.nanoTime()
        val worker = Thread { merged = Reminders.merge(s, pending, paris); doses = Reminders.dueOn(merged!!, "p2", day, paris) }.apply { isDaemon = true; start() }
        worker.join(30_000)
        val seconds = (System.nanoTime() - started) / 1e9
        println("largeVaultMergesQuickly: merge + dueOn of 4000 entries and 2000 answers in %.2f s".format(seconds))
        assertTrue(!worker.isAlive && seconds < 5, "took %.2f s".format(seconds))
        val added = merged!!.entries.drop(4000)
        assertEquals(1000, added.size); assertTrue(added.all { it.category == Category.INTAKE })
        assertEquals(900, added.count { it.date == "2026-12-01T08:10:00+01:00" }); assertEquals(100, added.count { it.date == "2026-12-01T08:05:00+01:00" })
        assertEquals(2000, doses!!.size); assertEquals(1000, doses!!.count { it.intake != null })
    }

    // Alarms: what the scheduler stores after each apply (Reminders.plan), chained as on the device.
    private val day = schedule(listOf("08:00", "20:00"))
    private val eight = "2026-12-01T08:00:00+01:00"
    private val lastEvening = "2026-11-30T20:00:00+01:00"
    private val longAgo = "2026-11-01T00:00:00+01:00"
    private fun at(time: String) = z("2026-12-01T$time:00+01:00")
    private fun armedAt(a: ReminderAlarm) = a.armed.takeIf { it.isNotEmpty() }?.let { z(it) }
    private fun known(s: ReminderSchedule = day, armed: String = "", delivered: String = lastEvening) = ReminderAlarm("t", armed, delivered, s, longAgo)
    /** Applies at [first], then again 10 and 90 minutes later from what was stored each time: always [expected], never a past dose. */
    private fun chain(s: ReminderSchedule, stored: ReminderAlarm?, first: ZonedDateTime, expected: ZonedDateTime?) {
        var state = Reminders.plan(s, stored, first)
        assertEquals(expected, armedAt(state))
        for (minutes in listOf(10L, 90L)) {
            state = Reminders.plan(s, state, first.plusMinutes(minutes))
            assertEquals(expected, armedAt(state), "after $minutes minutes")
        }
    }

    @Test fun deferredAlarmIsKept() {
        val state = Reminders.plan(day, known(armed = eight), at("08:40"))
        assertEquals(at("08:00"), armedAt(state))
        assertEquals(at("08:00"), armedAt(Reminders.plan(day, state, at("08:50"))))
        assertEquals(at("08:00"), armedAt(Reminders.plan(day, known(armed = "2026-12-01T07:00:00Z"), at("08:40"))))
    }
    @Test fun rebootAfterAMissedDoseShowsItLateOnce() {
        assertEquals(at("08:00"), armedAt(Reminders.plan(day, known(), at("09:00"))))
        assertEquals(at("20:00"), armedAt(Reminders.plan(day, known(delivered = eight), at("09:00"))))
        // Several missed doses: only the latest one is shown late.
        val three = schedule(listOf("07:00", "08:00", "20:00"))
        assertEquals(at("08:00"), armedAt(Reminders.plan(three, known(three), at("08:30"))))
    }
    @Test fun doseOlderThanTwoHoursIsSkipped() {
        assertEquals(at("20:00"), armedAt(Reminders.plan(day, known(armed = eight), at("10:01"))))
        assertEquals(at("20:00"), armedAt(Reminders.plan(day, known(), at("10:01"))))
    }
    @Test fun removedTimeIsNotKept() {
        assertEquals(at("09:00"), armedAt(Reminders.plan(schedule(listOf("09:00", "20:00")), known(armed = eight), at("07:00"))))
        // 08:30 moved to 08:00 at 08:40: the 08:30 alarm goes, and 08:00, which did not exist, is not shown late.
        chain(day, known(schedule(listOf("08:30", "20:00")), armed = "2026-12-01T08:30:00+01:00"), at("08:40"), at("20:00"))
    }
    @Test fun endedTreatmentGivesNoAlarm() {
        val ended = schedule(listOf("08:00", "20:00"), end = "2026-11-30")
        assertNull(armedAt(Reminders.plan(ended, known(ended), at("09:00"))))
        assertNull(armedAt(Reminders.plan(ended, known(ended, armed = eight), at("08:10"))))
    }
    @Test fun alreadyDeliveredOrAnsweredMovesOn() {
        assertEquals(at("20:00"), armedAt(Reminders.plan(day, known(armed = eight, delivered = eight), at("08:00").plusSeconds(30))))
        assertEquals(at("20:00"), armedAt(Reminders.plan(day, known(armed = eight), at("08:40"), setOf(Instant.parse("2026-12-01T07:00:00Z")))))
        assertEquals(z("2026-12-02T08:00:00+01:00"), armedAt(Reminders.plan(day, known(delivered = eight), at("09:00"), setOf(Instant.parse("2026-12-01T19:00:00Z")))))
    }
    @Test fun unreadableStoredTimesAreIgnored() {
        assertEquals(at("08:00"), armedAt(Reminders.plan(day, known(armed = "bientôt", delivered = "hier"), at("07:00"))))
    }
    @Test fun timeAddedBeforeTheArmedDoseFiresAtItsTime() {
        chain(schedule(listOf("08:00", "12:00", "20:00")), known(armed = "2026-12-01T20:00:00+01:00", delivered = eight), at("09:00"), at("12:00"))
    }
    @Test fun timeAddedInThePastNeverFiresToday() {
        chain(schedule(listOf("08:00", "08:30", "20:00")), known(armed = "2026-12-01T20:00:00+01:00", delivered = eight), at("09:00"), at("20:00"))
        // Start moved earlier to today: today's 08:00 did not exist.
        chain(day, known(schedule(listOf("08:00", "20:00"), start = "2026-12-02"), delivered = ""), at("09:00"), at("20:00"))
    }
    @Test fun newTreatmentNeverFiresLate() {
        chain(day, null, at("09:00"), at("20:00"))
    }
    @Test fun reminderBackOnDoesNotShowADeliveredDoseAgain() {
        // 08:00 delivered and answered (merged), then suspended: its row was dropped. Back on at 09:00.
        chain(day, null, at("09:00"), at("20:00"))
        // A row from an older store, without its starting instant.
        chain(day, ReminderAlarm("t", "2026-12-01T20:00:00+01:00", "", day), at("09:00"), at("20:00"))
    }
    @Test fun startingInstantNeverMovesBack() {
        val edited = Reminders.plan(schedule(listOf("08:00", "21:00")), known(), at("09:00"))
        assertEquals("2026-12-01T09:00:00+01:00", edited.since)
        assertEquals(edited.since, Reminders.plan(schedule(listOf("08:00", "21:00")), edited, at("09:30")).since)
        // Edited again with the clock set back: the starting instant stays.
        assertEquals("2026-12-01T10:00:00+01:00", Reminders.plan(day, edited.copy(since = "2026-12-01T10:00:00+01:00"), at("09:00")).since)
    }
    @Test fun doseAnsweredInTheAppIsNeverArmed() {
        // 08:00 and 08:30; at 07:45 the 08:30 dose is marked taken in the app, while 08:00 is armed.
        val close = schedule(listOf("08:00", "08:30"))
        val answered = Reminders.answer(Reminders.plan(close, known(close), at("07:45")), "2026-12-01T07:30:00Z", at("07:45"))
        val armed = Reminders.plan(close, answered, at("07:45"))
        assertEquals(at("08:00"), armedAt(armed))
        // 08:00 goes off: the next alarm is tomorrow's 08:00, not 08:30, also on later applies (reboot, unlock, time change).
        var state = Reminders.plan(close, armed.copy(armed = "", delivered = eight), at("08:00"))
        assertEquals(z("2026-12-02T08:00:00+01:00"), armedAt(state))
        for (time in listOf("08:31", "09:00", "10:00")) { state = Reminders.plan(close, state, at(time)); assertEquals(z("2026-12-02T08:00:00+01:00"), armedAt(state), time) }
        // Only that dose: the next day's 08:30 is armed once its 08:00 has gone off.
        state = Reminders.plan(close, state.copy(armed = "", delivered = "2026-12-02T08:00:00+01:00"), z("2026-12-02T08:00:00+01:00"))
        assertEquals(z("2026-12-02T08:30:00+01:00"), armedAt(state))
        // Other treatments are not affected by construction: answers are kept in each treatment's own stored row, and
        // plan reads only the row it is given (no check here could fail).
    }
    @Test fun lateDoseAnsweredInTheAppIsNotArmedAgain() {
        val deferred = Reminders.plan(day, known(armed = eight), at("08:40"))
        assertEquals(at("08:00"), armedAt(deferred))
        var state = Reminders.plan(day, Reminders.answer(deferred, eight, at("08:41")), at("08:41"))
        assertEquals(at("20:00"), armedAt(state))
        state = Reminders.plan(day, state.copy(since = longAgo, armed = ""), at("09:00"))
        assertEquals(at("20:00"), armedAt(state))
    }
    @Test fun answeredDosesArePruned() {
        val stored = known().copy(answered = listOf("2026-12-01T06:00:00+01:00", eight, "plus tard", "2026-12-01T20:00:00+01:00"))
        assertEquals(listOf(eight, "2026-12-01T20:00:00+01:00"), Reminders.plan(day, stored, at("09:00")).answered)
        assertEquals(listOf("2026-12-01T20:00:00+01:00"), Reminders.plan(day, stored, at("10:01")).answered)
        // Written once per instant, as ISO with offset and seconds; an unreadable answer is ignored.
        assertEquals(listOf("2026-12-01T07:00:00Z"), Reminders.answer(known(), "2026-12-01T07:00Z", at("07:00")).let { Reminders.answer(it, eight, at("07:00")) }.answered)
        assertEquals(known(), Reminders.answer(known(), "demain", at("07:00")))
    }
    @Test fun aSnoozeIsCancelledOnlyByAnAnswerToItsOwnDose() {
        // « Plus tard » on 08:00, then 08:30 answered in the app: the 08:00 snooze stays.
        val snoozed = Reminders.snooze(known(), "2026-12-01T07:00:00Z", at("08:01"))
        assertEquals(listOf("2026-12-01T07:00:00Z"), Reminders.snoozes(snoozed).map { it.dose })
        assertFalse(Reminders.cancelsSnooze(snoozed, "2026-12-01T08:30:00+01:00"))
        assertTrue(Reminders.cancelsSnooze(snoozed, eight))
        assertFalse(Reminders.cancelsSnooze(known(), eight))
        assertFalse(Reminders.cancelsSnooze(null, eight))
        assertEquals(known(), Reminders.snooze(known(), "plus tard", at("08:01")))
        // Kept by the next plan, like the answers.
        assertEquals(snoozed.snoozes, Reminders.plan(day, snoozed, at("07:10")).snoozes)
    }
    @Test fun anAnswerGivenBeforeTheReminderIsOnIsKeptUntilItIs() {
        // 08:30 answered at 07:45 while the treatment has no schedule in the store yet; the reminder is switched on at 07:50.
        val close = schedule(listOf("08:00", "08:30"))
        val early = Reminders.answer(ReminderAlarm("t"), "2026-12-01T08:30:00+01:00", at("07:45"))
        val kept = Reminders.unscheduled(early, at("07:48"))
        assertEquals(listOf("2026-12-01T08:30:00+01:00"), kept?.answered)
        assertEquals("", kept?.armed)
        var state = Reminders.plan(close, kept, at("07:50"))
        assertEquals(at("08:00"), armedAt(state))
        state = Reminders.plan(close, state.copy(armed = "", delivered = eight), at("08:00"))
        assertEquals(z("2026-12-02T08:00:00+01:00"), armedAt(state))
        // Nothing left to remember: the row goes.
        assertNull(Reminders.unscheduled(early, at("10:31")))
        assertNull(Reminders.unscheduled(ReminderAlarm("t", armed = eight), at("07:00")))
    }
    @Test fun anAlarmForAnAnsweredDoseShowsNothing() {
        val inApp = Reminders.answer(known(), eight, at("07:55"))
        assertTrue(Reminders.alreadyAnswered(inApp, emptyList(), "t", "2026-12-01T07:00:00Z"))
        assertFalse(Reminders.alreadyAnswered(inApp, emptyList(), "t", "2026-12-01T20:00:00+01:00"))
        // Answered from the notification while locked (a snoozed copy then goes off).
        val fromNotification = listOf(PendingIntake("t", eight, "completed", eight), PendingIntake("u", "2026-12-01T20:00:00+01:00", "completed", eight))
        assertTrue(Reminders.alreadyAnswered(known(), fromNotification, "t", eight))
        assertFalse(Reminders.alreadyAnswered(known(), fromNotification, "t", "2026-12-01T20:00:00+01:00"))
        assertFalse(Reminders.alreadyAnswered(null, emptyList(), "t", eight))
    }
    @Test fun aClockSetBackDoesNotBringBackAPrunedAnswer() {
        // 08:00 answered in the app at 07:55; its answer is pruned at 10:01; then the clock is set back to 08:30.
        var state = Reminders.plan(day, Reminders.answer(Reminders.plan(day, known(), at("07:50")), eight, at("07:55")), at("07:55"))
        assertEquals(at("20:00"), armedAt(state))
        state = Reminders.plan(day, state, at("10:01"))
        assertEquals(emptyList(), state.answered)
        for (time in listOf("08:30", "08:05", "07:30")) assertEquals(at("20:00"), armedAt(Reminders.plan(day, state, at(time))), time)
        // The newest instant seen never moves back.
        assertEquals("2026-12-01T10:01:00+01:00", Reminders.plan(day, state, at("08:30")).seen)
    }
    @Test fun aLargeClockSetBackLetsRemindersResume() {
        // The treatment set up, 08:00 delivered and answered, with the clock a week ahead.
        val ahead = z("2026-12-08T09:00:00+01:00")
        var state = Reminders.plan(day, null, z("2026-12-08T07:00:00+01:00"))
        state = Reminders.answer(state.copy(delivered = "2026-12-08T08:00:00+01:00"), "2026-12-08T08:00:00+01:00", ahead)
        state = Reminders.plan(day, state, ahead)
        // The clock is corrected to 1 December 07:00: the next dose after the corrected now is armed.
        val back = Reminders.plan(day, state, at("07:00"))
        assertEquals(at("08:00"), armedAt(back))
        assertEquals("2026-12-01T07:00:00+01:00", back.seen)
        assertEquals("2026-12-01T07:00:00+01:00", back.since)
        // Its alarm then counts as a new delivery, so it is shown; a repeated one is not.
        assertTrue(Reminders.isNewDelivery(back.delivered, "2026-12-01T08:00:00+01:00", at("08:00")))
        assertFalse(Reminders.isNewDelivery("2026-12-01T08:00:00+01:00", "2026-12-01T08:00:00+01:00", at("08:00")))
        assertFalse(Reminders.isNewDelivery("2026-12-01T10:00:00+01:00", "2026-12-01T08:00:00+01:00", at("08:00")))
        // Set back by less than the margin (here 2 h 59), the newest instant seen is kept: nothing pruned comes back.
        assertEquals("2026-12-08T09:00:00+01:00", Reminders.plan(day, state, z("2026-12-08T06:01:00+01:00")).seen)
    }
    @Test fun aReminderSwitchedOffThenOnDoesNotNotifyADoseThatPassedMeanwhile() {
        val hourly = schedule(listOf("08:00", "09:00"))
        // 08:05: 08:00 answered in the app; 08:10: reminder off (row kept for its answer); 09:30: on again, same times.
        val answered = Reminders.plan(hourly, Reminders.answer(Reminders.plan(hourly, known(hourly), at("07:50")), eight, at("08:05")), at("08:05"))
        val off = Reminders.unscheduled(answered, at("08:10"))
        assertNotNull(off)
        assertNull(off.schedule); assertEquals("", off.since)
        assertEquals(z("2026-12-02T08:00:00+01:00"), armedAt(Reminders.plan(hourly, off, at("09:30"))))
        // An answered dose still to come is not notified after the reminder is back.
        val early = Reminders.answer(Reminders.plan(hourly, known(hourly), at("07:50")), "2026-12-01T09:00:00+01:00", at("08:05"))
        val back = Reminders.plan(hourly, Reminders.unscheduled(early, at("08:10")), at("08:20"))
        assertEquals(z("2026-12-02T08:00:00+01:00"), armedAt(back))
    }
    @Test fun aSnoozedDoseWhoseTimeChangedIsNoLongerShown() {
        // 08:00 snoozed, then the time changed to 09:00 before the snooze fires.
        val moved = Reminders.schedules(state(treatment("a", times = "09:00"))).single()
        assertFalse(Reminders.isDose(moved, "2026-12-01T08:00:00+01:00", paris))
        assertTrue(Reminders.isDose(moved, "2026-12-01T09:00:00+01:00", paris))
        assertFalse(Reminders.isDose(moved, "not a date", paris))
        // The same rule as the merge: an answer to the shown dose would have been dropped.
        val s = state(treatment("a", times = "09:00"))
        assertEquals(s, Reminders.merge(s, listOf(PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:12:00+01:00")), paris))
    }
    @Test fun shownRemindersOfAChangedTimeAreOutdated() {
        // 08:00 and 20:00 on screen, then the times changed to 09:00 and 20:00: only the 08:00 notification goes.
        val moved = Reminders.schedules(state(treatment("a", times = "09:00,20:00"))).single()
        val shown = listOf("2026-12-01T08:00:00+01:00", "2026-11-30T20:00:00+01:00")
        assertEquals(listOf("2026-12-01T08:00:00+01:00"), Reminders.outdated(moved, shown, paris))
        assertEquals(emptyList(), Reminders.outdated(moved, listOf("2026-11-30T20:00:00+01:00"), paris))
    }
    @Test fun aSnoozeSurvivesARestart() {
        // « Plus tard » on the 08:00 dose at 08:01: due at 08:11.
        val snoozed = Reminders.snooze(known(), eight, at("08:01"))
        val s = snoozed.snoozes.single()
        assertEquals(at("08:11").toInstant(), java.time.OffsetDateTime.parse(s.until).toInstant())
        // The phone restarts before 08:11: set again for 08:11.
        assertEquals(Reminders.SnoozeStep(armAt = at("08:11").toInstant()), Reminders.snoozeStep(snoozed, s, day, emptyList(), at("08:05")))
        // It restarts after 08:11: shown at once while the « Plus tard » (08:11) is within the late bound (B8).
        assertEquals(Reminders.SnoozeStep(show = true), Reminders.snoozeStep(snoozed, s, day, emptyList(), at("08:20")))
        assertEquals(Reminders.SnoozeStep(show = true), Reminders.snoozeStep(snoozed, s, day, emptyList(), at("10:05")))
        assertEquals(Reminders.SnoozeStep(), Reminders.snoozeStep(snoozed, s, day, emptyList(), at("10:12")))
        // Not when the time changed meanwhile, the dose was answered, or the snooze already went off.
        assertEquals(Reminders.SnoozeStep(), Reminders.snoozeStep(snoozed, s, schedule(listOf("09:00", "20:00")), emptyList(), at("08:20")))
        assertEquals(Reminders.SnoozeStep(), Reminders.snoozeStep(snoozed, s, day, listOf(PendingIntake("t", eight, "completed", "2026-12-01T08:03:00+01:00")), at("08:20")))
        // A deadline far ahead was written with a wrong clock: set no later than one snooze from now.
        assertEquals(Reminders.SnoozeStep(armAt = at("08:15").toInstant()), Reminders.snoozeStep(snoozed, s.copy(until = "2026-12-01T18:00:00+01:00"), day, emptyList(), at("08:05")))
    }
    @Test fun aSnoozeAskedNearTheLateBoundStillComesBack() {
        // B8: the 08:00 dose is put off at 09:55 (« Plus tard »): due at 10:05, more than 2 h after the dose, and still shown.
        val snoozed = Reminders.snooze(known(), eight, at("09:55"))
        assertTrue(Reminders.showsDelivered(eight, Reminders.snoozeUntil(snoozed, eight), at("10:05")))
        // Delivered late by Android, it still counts from 10:05: shown until 12:05, not after.
        assertTrue(Reminders.showsDelivered(eight, Reminders.snoozeUntil(snoozed, eight), at("12:05")))
        assertFalse(Reminders.showsDelivered(eight, Reminders.snoozeUntil(snoozed, eight), at("12:06")))
        // Without a « Plus tard », the bound counts from the dose, as before.
        assertTrue(Reminders.showsDelivered(eight, "", at("10:00")))
        assertFalse(Reminders.showsDelivered(eight, "", at("10:05")))
        // A « Plus tard » time written with a wrong clock (far ahead) is ignored: back to the dose.
        assertFalse(Reminders.showsDelivered(eight, "2026-12-02T08:00:00+01:00", at("10:05")))
        assertFalse(Reminders.showsDelivered("pas une date", Reminders.snoozeUntil(snoozed, eight), at("10:05")))
    }
    @Test fun eachDoseKeepsItsOwnSnooze() {
        // 08:00 and 08:05 of one treatment, both put off: the second « Plus tard » no longer moves the first one.
        val close = schedule(listOf("08:00", "08:05"))
        val five = "2026-12-01T08:05:00+01:00"
        val both = Reminders.snooze(Reminders.snooze(known(close), eight, at("08:01")), five, at("08:06"))
        assertEquals(listOf(eight, five), Reminders.snoozes(both).map { it.dose })
        assertEquals(at("08:11").toInstant(), java.time.OffsetDateTime.parse(Reminders.snoozeUntil(both, eight)).toInstant())
        assertEquals(at("08:16").toInstant(), java.time.OffsetDateTime.parse(Reminders.snoozeUntil(both, five)).toInstant())
        // Each comes back at its own time after a restart.
        assertEquals(listOf(at("08:11").toInstant(), at("08:16").toInstant()), Reminders.snoozes(both).map { Reminders.snoozeStep(both, it, close, emptyList(), at("08:07")).armAt })
        // Answering 08:05 cancels its own « Plus tard » only; 08:00 still goes off at 08:11.
        val answered = Reminders.withoutSnooze(both, "2026-12-01T07:05:00Z")
        assertEquals(listOf(eight), Reminders.snoozes(answered).map { it.dose })
        assertTrue(Reminders.cancelsSnooze(both, five)); assertFalse(Reminders.cancelsSnooze(answered, five))
        // Putting off the same dose again replaces its « Plus tard ».
        val again = Reminders.snooze(both, eight, at("08:11"))
        assertEquals(listOf(five, eight), Reminders.snoozes(again).map { it.dose })
        assertEquals(at("08:21").toInstant(), java.time.OffsetDateTime.parse(Reminders.snoozeUntil(again, eight)).toInstant())
        assertEquals("", Reminders.snoozeUntil(again, "2026-12-01T20:00:00+01:00"))
        // Bounded: only the latest ones are kept.
        val many = (1..12).fold(known()) { acc, d -> Reminders.snooze(acc, "2026-12-%02dT08:00:00+01:00".format(d), at("08:01")) }
        assertEquals(Reminders.MAX_SNOOZES, Reminders.snoozes(many).size)
        assertEquals("2026-12-12T08:00:00+01:00", Reminders.snoozes(many).last().dose)
    }
    @Test fun anOlderSingleSnoozeIsReadAndMoved() {
        // Stored by an older version: one « Plus tard » per treatment, in snoozed / snoozeUntil.
        val legacy = known().copy(snoozed = eight, snoozeUntil = "2026-12-01T08:11:00+01:00")
        assertEquals(listOf(Snooze(eight, "2026-12-01T08:11:00+01:00")), Reminders.snoozes(legacy))
        assertTrue(Reminders.cancelsSnooze(legacy, eight))
        assertEquals("2026-12-01T08:11:00+01:00", Reminders.snoozeUntil(legacy, eight))
        // Already gone off (no time left): nothing pending.
        assertEquals(emptyList(), Reminders.snoozes(legacy.copy(snoozeUntil = "")))
        // A second dose put off: both kept, written in the new list only.
        val both = Reminders.snooze(legacy, "2026-12-01T20:00:00+01:00", at("20:01"))
        assertEquals("", both.snoozed); assertEquals("", both.snoozeUntil)
        assertEquals(listOf(eight, "2026-12-01T20:00:00+01:00"), Reminders.snoozes(both).map { it.dose })
        // The next plan moves it too.
        val planned = Reminders.plan(day, legacy, at("08:05"))
        assertEquals("", planned.snoozed); assertEquals(listOf(eight), planned.snoozes.map { it.dose })
    }
}
