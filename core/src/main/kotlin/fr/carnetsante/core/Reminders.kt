package fr.carnetsante.core

import kotlinx.serialization.Serializable
import java.time.*

/**
 * What the reminder alarms need, written outside the vault: the treatment and profile ids, the times, the first and last
 * days (`AAAA-MM-JJ` or empty) and, in `named` mode only, a label "Prénom · médicament · dose".
 */
@Serializable data class ReminderSchedule(val id: String, val profileId: String, val times: List<String>, val start: String = "", val end: String = "", val label: String = "")
/** An answer given from a notification while the vault was locked, merged at the next unlock. */
@Serializable data class PendingIntake(val treatmentId: String, val scheduled: String, val status: String, val recordedAt: String)
/** One planned dose of a day, with the intake that answers it, if any. */
data class Dose(val treatment: Entry, val scheduled: ZonedDateTime, val intake: Entry?)

/**
 * Daily reminders of the treatments « En cours » that have a reminder mode and at least one time, from their first to
 * their last day included. Times are wall-clock times: a time skipped by a daylight saving change is shifted forward
 * and a repeated one is taken once, at its first occurrence, as [ZonedDateTime.of] does. Nothing here reads the clock.
 */
object Reminders {
    const val SNOOZE_MINUTES = 10L
    private val MODES = setOf("on", "named")

    fun schedules(snapshot: Snapshot): List<ReminderSchedule> = snapshot.entries.mapNotNull { e ->
        if (!e.active || e.category != Category.TREATMENT) return@mapNotNull null
        val d = Clinical.details(e)
        val times = d["times"].orEmpty().split(",").filter { it.isNotEmpty() }
        if (d["status"] != "active" || d["reminder"] !in MODES || times.isEmpty()) return@mapNotNull null
        val start = day(e.date, first = true) ?: return@mapNotNull null
        val end = day(d["endDate"].orEmpty(), first = false) ?: return@mapNotNull null
        val name = snapshot.profiles.find { it.id == e.profileId }?.name?.trim().orEmpty()
        val label = if (d["reminder"] == "named") listOf(name, e.title.trim(), d["dose"].orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ") else ""
        ReminderSchedule(e.id, e.profileId, times, start, end, label)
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

    /** The doses of [day] for the profile's reminded treatments, by time then title, each with its active intake. */
    fun dueOn(snapshot: Snapshot, profileId: String, day: LocalDate, zone: ZoneId): List<Dose> {
        val intakes = snapshot.entries.filter { it.active && it.category == Category.INTAKE && it.profileId == profileId }
        return schedules(snapshot).filter { it.profileId == profileId }.flatMap { s ->
            val treatment = snapshot.entries.first { it.id == s.id }
            doses(s, day, zone).map { at -> Dose(treatment, at, intakes.find { answers(snapshot, it, treatment, at.toInstant()) }) }
        }.sortedWith(compareBy<Dose> { it.scheduled.toInstant() }.thenBy { it.treatment.title }.thenBy { it.treatment.id })
    }

    /**
     * Adds the answers given while the vault was locked. An answer is dropped, never thrown, when it cannot be read, when its
     * treatment no longer has that dose (deleted, no longer « En cours », reminder off, time or days changed) or when the
     * dose already has an intake. The planned time matches a reminder time at the offset it was written with, or a dose
     * in [zone] when one is given (a time shifted by a daylight saving gap).
     */
    fun merge(snapshot: Snapshot, pending: List<PendingIntake>, zone: ZoneId? = null): Snapshot = pending.fold(snapshot) { current, p ->
        runCatching { add(current, p, zone) }.getOrNull() ?: current
    }

    private fun add(snapshot: Snapshot, p: PendingIntake, zone: ZoneId?): Snapshot? {
        if (Vocabulary.intakeStatuses.none { it.code == p.status }) return null
        val scheduled = runCatching { OffsetDateTime.parse(p.scheduled.trim()) }.getOrNull() ?: return null
        val recorded = runCatching { OffsetDateTime.parse(p.recordedAt.trim()) }.getOrNull() ?: return null
        val schedule = schedules(snapshot).find { it.id == p.treatmentId } ?: return null
        val at = scheduled.toInstant()
        val written = doses(schedule, scheduled.toLocalDate(), scheduled.offset).any { it.toInstant() == at }
        if (!written && (zone == null || doses(schedule, scheduled.atZoneSameInstant(zone).toLocalDate(), zone).none { it.toInstant() == at })) return null
        val treatment = snapshot.entries.first { it.id == schedule.id }
        if (snapshot.entries.any { it.category == Category.INTAKE && it.profileId == treatment.profileId && answers(snapshot, it, treatment, at) }) return null
        val details = mapOf("intakeStatus" to p.status, "treatment" to treatment.id, "scheduled" to fhirDateTime(scheduled),
            "dose" to Clinical.details(treatment)["dose"].orEmpty())
        // Taken: dated when answered; not taken: dated when planned.
        val date = fhirDateTime(if (p.status == "completed") recorded else scheduled)
        val intake = Clinical.create(treatment.profileId, ClinicalInput(Category.INTAKE, treatment.title, date, notes = "Réponse au rappel", details = details))
        return snapshot.copy(entries = snapshot.entries + intake).validate()
    }

    /** The schedule's doses on [day] in [zone], one per instant (two times may meet after a gap). */
    private fun doses(schedule: ReminderSchedule, day: LocalDate, zone: ZoneId): List<ZonedDateTime> {
        val times = times(schedule) ?: return emptyList()
        val start = bound(schedule.start) ?: return emptyList(); val end = bound(schedule.end) ?: return emptyList()
        if (start.value?.let { day < it } == true || end.value?.let { day > it } == true) return emptyList()
        return times.map { ZonedDateTime.of(day, it, zone) }.distinctBy { it.toInstant() }.sorted()
    }
    private fun answers(snapshot: Snapshot, intake: Entry, treatment: Entry, at: Instant) = Journal.treatment(snapshot, intake)?.id == treatment.id &&
        Journal.details(intake)["scheduled"]?.let { s -> runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull() } == at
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
