package fr.carnetsante.core

import kotlinx.serialization.Serializable
import java.time.*

/**
 * What the reminder alarms need, written outside the vault: the treatment and profile ids, the times, the first and last
 * days (`AAAA-MM-JJ` or empty) and, in `named` mode only, a label "Prénom · médicament · dose".
 */
@Serializable data class ReminderSchedule(
    val id: String, val profileId: String, val times: List<String>, val start: String = "", val end: String = "", val label: String = "",
    /** The instant the reminder was switched on or its times changed (ISO date-time with offset): no dose is due before it. Empty on older treatments. */
    val since: String = "",
)
/** An answer given from a notification while the vault was locked, merged at the next unlock. */
@Serializable data class PendingIntake(val treatmentId: String, val scheduled: String, val status: String, val recordedAt: String)
/**
 * A treatment's alarm, written outside the vault: the dose it is set for, the last dose delivered, the schedule it was set
 * from (without its label) and [since], the instant from which doses of that schedule count (ISO date-times with offset,
 * or "").
 */
@Serializable data class ReminderAlarm(
    val id: String, val armed: String = "", val delivered: String = "", val schedule: ReminderSchedule? = null, val since: String = "",
    /** Doses answered in the app (instants only), never armed again; pruned once older than [Reminders.LATE_HOURS]. */
    val answered: List<String> = emptyList(),
    /** Older stores only, read through [Reminders.snoozes]: the dose of the single « Plus tard » a treatment used to keep. */
    val snoozed: String = "",
    /**
     * The newest "now" this row was planned or answered at: answers are pruned and late doses chosen against it, so that a
     * clock set back cannot bring back a dose whose answer was already pruned. Ignored once more than
     * [Reminders.AHEAD_HOURS] ahead of now.
     */
    val seen: String = "",
    /** Older stores only, read through [Reminders.snoozes]: when that « Plus tard » went off. */
    val snoozeUntil: String = "",
    /**
     * The pending « Plus tard », one per dose: putting off one dose never moves another dose of the same treatment. Each is
     * kept until it goes off, its dose is answered or [Reminders.snoozeStep] drops it; restored by the scheduler after a restart.
     */
    val snoozes: List<Snooze> = emptyList(),
    /** The follow-ups set for doses shown and not answered yet (rule 54), one per dose, until they go off. */
    val followUps: List<FollowUp> = emptyList(),
)
/** The follow-up of the dose [dose], due at [at] (ISO date-times with offset): one notification, once, if the dose is still unanswered. */
@Serializable data class FollowUp(val dose: String, val at: String)
/** A pending « Plus tard »: the [dose] put off and when it goes off ([until]), ISO date-times with offset. */
@Serializable data class Snooze(val dose: String, val until: String)
/** One planned dose of a day, with the intake that answers it, if any. */
data class Dose(val treatment: Entry, val scheduled: ZonedDateTime, val intake: Entry?)

/**
 * Daily reminders of the treatments « En cours » that have a reminder mode and at least one time, from their first to
 * their last day included. Times are wall-clock times: a time skipped by a daylight saving change is shifted forward
 * and a repeated one is taken once, at its first occurrence, as [ZonedDateTime.of] does. Nothing here reads the clock.
 */
object Reminders {
    const val SNOOZE_MINUTES = 10L
    /** At most this many « Plus tard » kept per treatment (the latest ones): a bound for a store that is never cleaned. */
    const val MAX_SNOOZES = 8
    /** How late a missed reminder may still be shown. */
    const val LATE_HOURS = 2L
    /**
     * How far ahead of now a stored instant ([ReminderAlarm.seen], [ReminderAlarm.since], [ReminderAlarm.delivered]) is
     * still trusted: further ahead, it was written while the clock was wrong and is ignored (the clock was set back by more
     * than a correction). Within it, a clock set back brings back no answered or delivered dose; the price is a silent
     * window: in the worst case, no reminder for [AHEAD_HOURS] (3 h) after the clock is set back by just under that much.
     * Set back by more, those instants are dropped: a dose already answered or notified under the wrong clock can then be
     * notified again.
     */
    const val AHEAD_HOURS = LATE_HOURS + 1
    /** Reminder modes that notify: discreet ("on") and with the medication's name ("named"). */
    val MODES = setOf("on", "named")

    fun schedules(snapshot: Snapshot): List<ReminderSchedule> = snapshot.entries.mapNotNull { e ->
        if (!e.active || e.category != Category.TREATMENT) return@mapNotNull null
        val d = Clinical.details(e)
        val times = d["times"].orEmpty().split(",").filter { it.isNotEmpty() }
        if (d["status"] != "active" || d["reminder"] !in MODES || times.isEmpty()) return@mapNotNull null
        val start = day(e.date, first = true) ?: return@mapNotNull null
        val end = day(d["endDate"].orEmpty(), first = false) ?: return@mapNotNull null
        val name = snapshot.profiles.find { it.id == e.profileId }?.name?.trim().orEmpty()
        val label = if (d["reminder"] == "named") listOf(name, e.title.trim(), d["dose"].orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ") else ""
        ReminderSchedule(e.id, e.profileId, times, start, end, label, d[SINCE].orEmpty())
    }.sortedBy { it.id }

    /** First reminder strictly after [after], in its zone; null once the schedule has ended or when it cannot be read. */
    fun next(schedule: ReminderSchedule, after: ZonedDateTime): ZonedDateTime? {
        val times = times(schedule) ?: return null
        val start = bound(schedule.start) ?: return null; val end = bound(schedule.end) ?: return null
        val first = listOfNotNull(after.toLocalDate(), start.value).max()
        // From the day before: a late time shifted forward by a gap may fall on the next day.
        var day = listOfNotNull(first.minusDays(1), start.value).max()
        val last = listOfNotNull(first.plusDays(2), end.value).min()
        while (day <= last) {
            times.map { ZonedDateTime.of(day, it, after.zone) }.sorted().firstOrNull { it.isAfter(after) }?.let { return it }
            day = day.plusDays(1)
        }
        return null
    }

    /**
     * What the scheduler stores after setting [schedule]'s alarm at [now], from the [stored] state (null for a treatment not in
     * the store: new, or back after its reminder was off). [ReminderAlarm.since] moves to [now], never backwards, when the
     * treatment is not known yet, the schedule's times or days changed, or the stored state has none: a dose that did not
     * exist then was not missed. The armed dose is then chosen by [toArm] ("" when there is none).
     */
    fun plan(schedule: ReminderSchedule, stored: ReminderAlarm?, now: ZonedDateTime, answered: Set<Instant> = emptySet()): ReminderAlarm {
        val seen = seen(stored?.seen.orEmpty(), now)
        val inApp = prune(stored?.answered.orEmpty(), now, seen)
        val prior = stored?.schedule
        val same = prior != null && prior.times == schedule.times && prior.start == schedule.start && prior.end == schedule.end
        val old = stored?.since?.let { trusted(it, now) }
        val since = if (same && old != null) stored.since else if (old != null && old > now.toInstant()) stored.since else fhirDateTime(now.toOffsetDateTime())
        val armed = toArm(schedule, stored?.armed.orEmpty(), stored?.delivered.orEmpty(), since, now, answered + inApp.mapNotNull(::instant), seen)
        return ReminderAlarm(schedule.id, armed?.let { fhirDateTime(it.toOffsetDateTime()) }.orEmpty(), stored?.delivered.orEmpty(), schedule.copy(label = ""), since, inApp,
            seen = seen, snoozes = stored?.let(::snoozes).orEmpty(), followUps = stored?.followUps.orEmpty())
    }

    /**
     * Records that the dose [occurrence] was answered in the app, so that [plan] never arms it again (it may not be the dose
     * armed now: a later dose answered early, or a late one). Once per instant; [stored] unchanged if unreadable.
     */
    fun answer(stored: ReminderAlarm, occurrence: String, now: ZonedDateTime): ReminderAlarm {
        val at = runCatching { OffsetDateTime.parse(occurrence.trim()) }.getOrNull() ?: return stored
        val seen = seen(stored.seen, now)
        val kept = prune(stored.answered, now, seen)
        return stored.copy(answered = if (kept.any { instant(it) == at.toInstant() }) kept else kept + fhirDateTime(at), seen = seen)
    }
    /**
     * The row kept for a treatment that has no schedule in the store (its reminder off, or not stored yet) while it still
     * holds answers given in the app: only those answers (and [ReminderAlarm.seen]), so that a reminder switched on afterwards
     * does not notify a dose already answered. No alarm, no schedule and no [ReminderAlarm.since]: [plan] then treats the
     * treatment as new and counts doses from the moment it is switched on again, so a dose that passed while it was off is
     * not notified. Null when there is nothing left to remember.
     */
    fun unscheduled(stored: ReminderAlarm, now: ZonedDateTime): ReminderAlarm? =
        prune(stored.answered, now, stored.seen).takeIf { it.isNotEmpty() }?.let { ReminderAlarm(stored.id, answered = it, seen = stored.seen) }

    /**
     * Whether the dose [occurrence] of [treatmentId] was already answered, in the app ([stored] answers) or from a
     * notification ([pending]): an alarm for it that was already on its way then shows nothing.
     */
    fun alreadyAnswered(stored: ReminderAlarm?, pending: List<PendingIntake>, treatmentId: String, occurrence: String): Boolean =
        stored?.answered.orEmpty().any { sameDose(it, occurrence) } || pending.any { it.treatmentId == treatmentId && sameDose(it.scheduled, occurrence) }

    /**
     * The pending « Plus tard » of [stored], one per dose, the oldest first: [ReminderAlarm.snoozes], plus the single one an
     * older store kept in [ReminderAlarm.snoozed] / [ReminderAlarm.snoozeUntil] while it had not gone off yet.
     */
    fun snoozes(stored: ReminderAlarm): List<Snooze> {
        val legacy = Snooze(stored.snoozed, stored.snoozeUntil).takeIf { it.dose.isNotEmpty() && it.until.isNotEmpty() && stored.snoozes.none { s -> sameDose(s.dose, it.dose) } }
        return listOfNotNull(legacy) + stored.snoozes
    }

    /**
     * Records a « Plus tard » on the dose [occurrence], asked at [now], and when it goes off, [SNOOZE_MINUTES] later: it
     * replaces an earlier one on the same dose and leaves those of the other doses of the treatment ([stored] unchanged if
     * unreadable). Written to [ReminderAlarm.snoozes] only; an older single « Plus tard » moves there.
     */
    fun snooze(stored: ReminderAlarm, occurrence: String, now: ZonedDateTime): ReminderAlarm {
        val at = runCatching { OffsetDateTime.parse(occurrence.trim()) }.getOrNull() ?: return stored
        val added = Snooze(fhirDateTime(at), fhirDateTime(now.plusMinutes(SNOOZE_MINUTES).toOffsetDateTime()))
        return withSnoozes(stored, (snoozes(stored).filterNot { sameDose(it.dose, added.dose) } + added).takeLast(MAX_SNOOZES))
    }

    /** When the « Plus tard » of the dose [occurrence] goes off, "" when that dose has none. */
    fun snoozeUntil(stored: ReminderAlarm?, occurrence: String): String =
        stored?.let(::snoozes)?.lastOrNull { sameDose(it.dose, occurrence) }?.until.orEmpty()

    /** [stored] without the « Plus tard » of the dose [occurrence] (gone off, or that dose answered); the others stay. */
    fun withoutSnooze(stored: ReminderAlarm, occurrence: String): ReminderAlarm =
        if (!cancelsSnooze(stored, occurrence)) stored else withSnoozes(stored, snoozes(stored).filterNot { sameDose(it.dose, occurrence) })

    /** [stored] with [kept] as its « Plus tard », written to [ReminderAlarm.snoozes] only. */
    fun withSnoozes(stored: ReminderAlarm, kept: List<Snooze>): ReminderAlarm = stored.copy(snoozed = "", snoozeUntil = "", snoozes = kept)

    /** What the scheduler does with a pending « Plus tard »: set its alarm again at [armAt], or [show] it now; neither: drop it. */
    data class SnoozeStep(val armAt: Instant? = null, val show: Boolean = false)

    /**
     * The « Plus tard » [snooze], still pending in [stored] when the alarms are set again (after a restart, which clears
     * them): set again while its time is ahead (no later than [SNOOZE_MINUTES] from [now], a later time was written with a
     * wrong clock); shown at once when its time passed meanwhile, as long as its dose is still a dose of [schedule]
     * ([isDose]), not answered ([alreadyAnswered]) and the « Plus tard » no more than [LATE_HOURS] late, as a delivered one
     * would be ([showsDelivered]). Otherwise dropped.
     */
    fun snoozeStep(stored: ReminderAlarm, snooze: Snooze, schedule: ReminderSchedule, pending: List<PendingIntake>, now: ZonedDateTime): SnoozeStep {
        val until = instant(snooze.until) ?: return SnoozeStep()
        instant(snooze.dose) ?: return SnoozeStep()
        if (!isDose(schedule, snooze.dose, now.zone) || alreadyAnswered(stored, pending, schedule.id, snooze.dose)) return SnoozeStep()
        val latest = now.toInstant().plus(Duration.ofMinutes(SNOOZE_MINUTES))
        if (until > now.toInstant()) return SnoozeStep(armAt = minOf(until, latest))
        return if (showsDelivered(snooze.dose, snooze.until, now)) SnoozeStep(show = true) else SnoozeStep()
    }

    /**
     * Whether the alarm of the dose [occurrence], delivered at [now], is still shown: no more than [LATE_HOURS] late, as
     * [toArm] would set it. For a « Plus tard », [snoozeUntil] (when it goes off, "" otherwise) is what the delay counts
     * from, not the dose: a « Plus tard » asked near the end of the [LATE_HOURS] still comes back. A [snoozeUntil] more
     * than [AHEAD_HOURS] ahead (written with a wrong clock) is ignored. False when [occurrence] is unreadable.
     */
    fun showsDelivered(occurrence: String, snoozeUntil: String, now: ZonedDateTime): Boolean {
        val dose = instant(occurrence) ?: return false
        val from = trusted(snoozeUntil, now)?.takeIf { it >= dose } ?: dose
        return from >= now.toInstant().minus(Duration.ofHours(LATE_HOURS))
    }

    /** How long after a reminder is shown, unanswered, its one follow-up goes off (rule 54). */
    const val FOLLOW_UP_MINUTES = 60L
    /** How many follow-ups one treatment keeps at once: more would only come from a clock gone wrong. */
    const val MAX_FOLLOW_UPS = 8

    /**
     * Records the follow-up of the dose [occurrence], shown at [now]: due [FOLLOW_UP_MINUTES] later, counted from the last time
     * the reminder was shown (a « Plus tard » moves it). One per dose; [stored] unchanged if unreadable.
     */
    fun followUp(stored: ReminderAlarm, occurrence: String, now: ZonedDateTime): ReminderAlarm {
        if (instant(occurrence) == null) return stored
        val kept = stored.followUps.filterNot { sameDose(it.dose, occurrence) }.takeLast(MAX_FOLLOW_UPS - 1)
        return stored.copy(followUps = kept + FollowUp(occurrence.trim(), fhirDateTime(now.plusMinutes(FOLLOW_UP_MINUTES).toOffsetDateTime())))
    }

    /** [stored] without the follow-up of [occurrence] (answered, put off with « Plus tard », or gone off). */
    fun withoutFollowUp(stored: ReminderAlarm, occurrence: String): ReminderAlarm =
        stored.copy(followUps = stored.followUps.filterNot { sameDose(it.dose, occurrence) })

    /** The follow-up of [occurrence] in [stored], if one is set. */
    fun followUpOf(stored: ReminderAlarm?, occurrence: String): FollowUp? = stored?.followUps?.find { sameDose(it.dose, occurrence) }

    /**
     * What to do with the follow-up [f] of [schedule] at [now]: set its alarm again while it is ahead (no later than
     * [FOLLOW_UP_MINUTES] from now: a later time was written with a wrong clock); show it now when its time passed no more
     * than [LATE_HOURS] ago, its dose being still a dose of the schedule and unanswered; otherwise drop it.
     */
    fun followUpStep(f: FollowUp, stored: ReminderAlarm?, schedule: ReminderSchedule, pending: List<PendingIntake>, now: ZonedDateTime): SnoozeStep {
        val at = instant(f.at) ?: return SnoozeStep()
        if (instant(f.dose) == null || !isDose(schedule, f.dose, now.zone) || alreadyAnswered(stored, pending, schedule.id, f.dose)) return SnoozeStep()
        if (at > now.toInstant()) return SnoozeStep(armAt = minOf(at, now.toInstant().plus(Duration.ofMinutes(FOLLOW_UP_MINUTES))))
        return if (at >= now.toInstant().minus(Duration.ofHours(LATE_HOURS))) SnoozeStep(show = true) else SnoozeStep()
    }

    /**
     * Whether [dose] is « Sans réponse » at [now] (rule 54): planned, not answered, and its time passed more than
     * [LATE_HOURS] ago. A computed state: nothing is written. Before that it is « À confirmer ».
     */
    fun unanswered(dose: Dose, now: ZonedDateTime): Boolean =
        dose.intake == null && now.toInstant().isAfter(dose.scheduled.toInstant().plus(Duration.ofHours(LATE_HOURS)))

    /**
     * When an answer given at [answeredAt] to the dose planned at [scheduled] dates an intake « taken »: when answered, or at the
     * planned time once the dose was « Sans réponse » (more than [LATE_HOURS] late), since it was then surely taken earlier.
     */
    fun takenAt(scheduled: OffsetDateTime, answeredAt: OffsetDateTime): OffsetDateTime =
        if (answeredAt.toInstant().isAfter(scheduled.toInstant().plus(Duration.ofHours(LATE_HOURS)))) scheduled else answeredAt

    /** Whether answering [occurrence] cancels a « Plus tard »: only when that very dose was put off. */
    fun cancelsSnooze(stored: ReminderAlarm?, occurrence: String): Boolean = stored != null && snoozes(stored).any { sameDose(it.dose, occurrence) }

    /**
     * Whether the alarm of the dose [delivered] is a new delivery, strictly after the [previous] one: never backwards, so a
     * late snooze or a stale intent does not bring back a dose already delivered. A [previous] more than [AHEAD_HOURS] ahead
     * of [now] (written with a wrong clock) is ignored. False when [delivered] is unreadable.
     */
    fun isNewDelivery(previous: String, delivered: String, now: ZonedDateTime): Boolean =
        instant(delivered)?.let { at -> trusted(previous, now)?.let { at > it } ?: true } == true

    /** Two dose times written the same or differently (offsets) for one instant; false when either is unreadable. */
    fun sameDose(a: String, b: String): Boolean { val x = instant(a); return x != null && x == instant(b) }

    /** The readable answers not older than [LATE_HOURS] before [now] or [seen] if later: the oldest dose [toArm] can still return. */
    private fun prune(answers: List<String>, now: ZonedDateTime, seen: String): List<String> {
        val floor = floor(now, seen)
        return answers.filter { text -> instant(text)?.let { it >= floor } == true }
    }
    /**
     * [now] or the stored [seen] instant, whichever is later, as stored text: it never moves back, except when [seen] is
     * more than [AHEAD_HOURS] ahead, where it is reset to [now].
     */
    private fun seen(seen: String, now: ZonedDateTime): String = trusted(seen, now)?.takeIf { it > now.toInstant() }?.let { seen } ?: fhirDateTime(now.toOffsetDateTime())
    private fun floor(now: ZonedDateTime, seen: String): Instant = listOfNotNull(now.toInstant(), trusted(seen, now)).max().minus(Duration.ofHours(LATE_HOURS))
    /** The stored instant [text], unless unreadable or more than [AHEAD_HOURS] ahead of [now] (written with a wrong clock). */
    private fun trusted(text: String, now: ZonedDateTime): Instant? = instant(text)?.takeIf { it <= now.toInstant().plus(Duration.ofHours(AHEAD_HOURS)) }

    /**
     * The dose whose alarm to set, in [now]'s zone: only a dose strictly after both [delivered] and [since], not in
     * [answered]. The [armed] dose, once due, is kept while it is still a dose of the schedule and at most [LATE_HOURS] old:
     * an alarm deferred by Android, or due while the phone was off, is shown late. Otherwise the latest such dose missed in
     * the last [LATE_HOURS] (one late dose, not all of them), else the next one. Two close doses may still come one after the
     * other: a kept deferred dose, then the next one if it is already due. [seen], the newest "now" already planned at,
     * moves the [LATE_HOURS] floor forward when the clock was set back. Times are ISO date-times with offset or ""
     * (unreadable counts as ""); [delivered], [since] and [seen] more than [AHEAD_HOURS] ahead of [now] count as "" too.
     */
    fun toArm(schedule: ReminderSchedule, armed: String, delivered: String, since: String, now: ZonedDateTime, answered: Set<Instant> = emptySet(), seen: String = ""): ZonedDateTime? {
        // With the clock set back, nothing older than LATE_HOURS before the newest instant seen comes back.
        val zone = now.zone; val floor = floor(now, seen)
        val after = listOfNotNull(trusted(delivered, now), trusted(since, now)).maxOrNull()
        fun open(at: Instant) = at !in answered && at >= floor && (after == null || at > after)
        instant(armed)?.let { at ->
            val inZone = at.atZone(zone)
            if (at <= now.toInstant() && open(at) && at >= floor && doses(schedule, inZone.toLocalDate(), zone).any { it.toInstant() == at }) return inZone
        }
        var day = floor.atZone(zone).toLocalDate(); var late: ZonedDateTime? = null
        while (day <= now.toLocalDate()) {
            doses(schedule, day, zone).lastOrNull { val at = it.toInstant(); at >= floor && at <= now.toInstant() && open(at) }?.let { late = it }
            day = day.plusDays(1)
        }
        late?.let { return it }
        var next = next(schedule, if (floor > now.toInstant()) floor.atZone(zone) else now)
        repeat(64) { val at = next ?: return null; if (open(at.toInstant())) return at; next = next(schedule, at) }
        return null
    }
    private fun instant(text: String): Instant? = runCatching { OffsetDateTime.parse(text.trim()).toInstant() }.getOrNull()

    /** Detail of a treatment: the instant its reminder was switched on, see [stamped]. */
    const val SINCE = "reminderSince"

    /**
     * [input] with the instant from which its reminder counts doses: [now] when the reminder is switched on or its times
     * change, the prior instant otherwise (none for a treatment saved before this existed). A dose planned earlier in the
     * day or the week is then neither « à confirmer » nor counted as missed.
     */
    fun stamped(prior: Entry?, input: ClinicalInput, now: OffsetDateTime): ClinicalInput {
        if (input.category != Category.TREATMENT) return input
        if (input.details["reminder"] !in MODES) return input.copy(details = input.details - SINCE)
        val before = prior?.takeIf { it.category == Category.TREATMENT }?.let { Clinical.details(it) }
        val same = before != null && before["reminder"] in MODES && before["times"].orEmpty() == input.details["times"].orEmpty()
        val since = if (same) before?.get(SINCE).orEmpty() else fhirDateTime(now)
        return input.copy(details = if (since.isEmpty()) input.details - SINCE else input.details + (SINCE to since))
    }

    /** The doses of [day] for the profile's reminded treatments, by time then title, each with its active intake. */
    fun dueOn(snapshot: Snapshot, profileId: String, day: LocalDate, zone: ZoneId): List<Dose> {
        val schedules = schedules(snapshot).filter { it.profileId == profileId }
        if (schedules.isEmpty()) return emptyList()
        val entries = snapshot.entries.associateBy { it.id }
        val answered = answered(snapshot) { it.active && it.profileId == profileId }
        return schedules.flatMap { s ->
            val treatment = entries.getValue(s.id)
            doses(s, day, zone).map { at -> Dose(treatment, at, answered[treatment.id to at.toInstant()]) }
        }.sortedWith(compareBy<Dose> { it.scheduled.toInstant() }.thenBy { it.treatment.title }.thenBy { it.treatment.id })
    }

    /**
     * Adds the answers given while the vault was locked. An answer is dropped, never thrown, when it cannot be read, when its
     * treatment no longer has that dose (deleted, no longer « En cours », reminder off, time or days changed) or when the
     * dose already has an intake; of several answers for one dose, the latest `recordedAt` wins. The planned time is a dose
     * in [zone], or a reminder time at the offset it was written with (the zone changed since), except the second
     * occurrence of a time repeated in [zone] by a daylight saving change.
     */
    fun merge(snapshot: Snapshot, pending: List<PendingIntake>, zone: ZoneId): Snapshot = runCatching {
        if (pending.isEmpty()) return snapshot
        val schedules = schedules(snapshot).associateBy { it.id }
        val answered = answered(snapshot) { true }.keys
        val latest = LinkedHashMap<Pair<String, Instant>, Answer>()
        for (p in pending) {
            val a = runCatching { read(p, schedules, zone) }.getOrNull() ?: continue
            val key = a.treatmentId to a.scheduled.toInstant()
            if (key in answered) continue
            if (latest[key]?.let { a.recorded.toInstant() > it.recorded.toInstant() } != false) latest[key] = a
        }
        if (latest.isEmpty()) return snapshot
        val entries = snapshot.entries.associateBy { it.id }
        val intakes = latest.values.mapNotNull { a -> runCatching { intake(entries.getValue(a.treatmentId), a) }.getOrNull() }
        // One validation for the whole merge; one per answer only if that fails, so that one bad answer cannot discard the others.
        runCatching { snapshot.copy(entries = snapshot.entries + intakes).validate() }.getOrElse {
            intakes.fold(snapshot) { current, i -> runCatching { current.copy(entries = current.entries + i).validate() }.getOrDefault(current) }
        }
    }.getOrDefault(snapshot)

    /**
     * Whether [occurrence] is still a dose of [schedule], by the rule [merge] keeps an answer with: a dose in [zone], or a
     * reminder time at the offset it was written with. An alarm for a dose that is no longer one (a « Plus tard » whose time
     * was changed meanwhile) shows nothing, since its answer would be dropped. False when unreadable.
     */
    fun isDose(schedule: ReminderSchedule, occurrence: String, zone: ZoneId): Boolean =
        runCatching { OffsetDateTime.parse(occurrence.trim()) }.getOrNull()?.let { isDose(schedule, it, zone) } == true

    /**
     * Of the doses [shown] in notifications of [schedule] (ISO date-times with offset), those it no longer has ([isDose]):
     * their notifications are removed when the schedule changes, since an answer to them would be dropped.
     */
    fun outdated(schedule: ReminderSchedule, shown: List<String>, zone: ZoneId): List<String> = shown.filterNot { isDose(schedule, it, zone) }

    private fun isDose(schedule: ReminderSchedule, scheduled: OffsetDateTime, zone: ZoneId): Boolean {
        val at = scheduled.toInstant()
        val inZone = doses(schedule, scheduled.atZoneSameInstant(zone).toLocalDate(), zone).any { it.toInstant() == at }
        val offsets = zone.rules.getValidOffsets(scheduled.toLocalDateTime())
        val written = (offsets.size != 2 || offsets[0] == scheduled.offset) && doses(schedule, scheduled.toLocalDate(), scheduled.offset).any { it.toInstant() == at }
        return inZone || written
    }

    private class Answer(val treatmentId: String, val scheduled: OffsetDateTime, val status: String, val recorded: OffsetDateTime)
    private fun read(p: PendingIntake, schedules: Map<String, ReminderSchedule>, zone: ZoneId): Answer? {
        if (Vocabulary.intakeStatuses.none { it.code == p.status }) return null
        val scheduled = runCatching { OffsetDateTime.parse(p.scheduled.trim()) }.getOrNull() ?: return null
        val recorded = runCatching { OffsetDateTime.parse(p.recordedAt.trim()) }.getOrNull() ?: return null
        val schedule = schedules[p.treatmentId] ?: return null
        return if (isDose(schedule, scheduled, zone)) Answer(schedule.id, scheduled, p.status, recorded) else null
    }
    private fun intake(treatment: Entry, a: Answer): Entry {
        val details = mapOf("intakeStatus" to a.status, "treatment" to treatment.id, "scheduled" to fhirDateTime(a.scheduled),
            "dose" to Clinical.details(treatment)["dose"].orEmpty())
        // Taken: dated when answered (when planned, once « Sans réponse »); not taken: dated when planned.
        val date = fhirDateTime(if (a.status == "completed") takenAt(a.scheduled, a.recorded) else a.scheduled)
        return Clinical.create(treatment.profileId, ClinicalInput(Category.INTAKE, treatment.title, date, notes = "Réponse au rappel", details = details))
    }
    /**
     * The [keep] intakes by the dose they answer: (treatment id, planned instant), first one kept. The treatment is found as
     * [Journal.treatment] does (same profile, by id then by source key), from one index of the snapshot.
     */
    private fun answered(snapshot: Snapshot, keep: (Entry) -> Boolean): Map<Pair<String, Instant>, Entry> {
        val treatments = snapshot.entries.filter { it.category == Category.TREATMENT }
        val byId = treatments.associateBy { it.profileId to it.id }
        val bySource = treatments.filter { it.sourceKey.isNotEmpty() }.asReversed().associateBy { it.profileId to it.sourceKey }
        val result = HashMap<Pair<String, Instant>, Entry>()
        for (intake in snapshot.entries) {
            if (intake.category != Category.INTAKE || !keep(intake)) continue
            val at = Journal.details(intake)["scheduled"]?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() } ?: continue
            val id = Journal.treatmentId(intake) ?: continue
            val treatment = byId[intake.profileId to id] ?: bySource[intake.profileId to "MedicationStatement/$id"] ?: continue
            result.putIfAbsent(treatment.id to at, intake)
        }
        return result
    }

    /** The schedule's doses on [day] in [zone], one per instant (two times may meet after a gap). */
    internal fun doses(schedule: ReminderSchedule, day: LocalDate, zone: ZoneId): List<ZonedDateTime> {
        val times = times(schedule) ?: return emptyList()
        val start = bound(schedule.start) ?: return emptyList(); val end = bound(schedule.end) ?: return emptyList()
        if (start.value?.let { day < it } == true || end.value?.let { day > it } == true) return emptyList()
        val since = schedule.since.takeIf { it.isNotEmpty() }?.let { instant(it) }
        return times.map { ZonedDateTime.of(day, it, zone) }.distinctBy { it.toInstant() }.filter { since == null || !it.toInstant().isBefore(since) }.sorted()
    }
    private fun times(schedule: ReminderSchedule): List<LocalTime>? = runCatching { schedule.times.map { LocalTime.parse(it) } }.getOrNull()?.takeIf { it.isNotEmpty() }
    /** A schedule bound: no bound when empty, null when unreadable. */
    private class Bound(val value: LocalDate?)
    private fun bound(text: String): Bound? = if (text.isEmpty()) Bound(null) else runCatching { Bound(LocalDate.parse(text)) }.getOrNull()
    /** First (or last) day of a treatment date: "" stays "", a partial date gives the first (or last) day of its month or year. */
    private fun day(text: String, first: Boolean): String? = runCatching {
        when (text.length) {
            0 -> ""
            4 -> Year.parse(text).let { if (first) it.atDay(1) else it.atMonth(12).atEndOfMonth() }.toString()
            7 -> YearMonth.parse(text).let { if (first) it.atDay(1) else it.atEndOfMonth() }.toString()
            10 -> LocalDate.parse(text).toString()
            else -> OffsetDateTime.parse(text).toLocalDate().toString()
        }
    }.getOrNull()
}
