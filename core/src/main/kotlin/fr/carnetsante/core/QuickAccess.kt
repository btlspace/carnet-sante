package fr.carnetsante.core

import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * A dose of today already answered in the vault, written outside it for the « Prises du jour » widget: the treatment id,
 * the planned instant (ISO with offset) and the intake status ("completed", "not-done" or ""). Nothing else.
 */
@Serializable data class DoneDose(val id: String, val scheduled: String, val status: String = "")

/**
 * A mood noted from the widget while the vault was locked (level 1 to 5, ISO date-time with offset), merged at the next
 * unlock. [id] becomes the journal note's id, so that a merge replayed after a crash adds it once.
 */
@Serializable data class PendingMood(val level: Int, val recordedAt: String, val id: String = "")

/** [UNANSWERED]: due more than [Reminders.LATE_HOURS] ago and still unanswered (rule 54), answered as a due one. */
enum class DoseState { TAKEN, SKIPPED, ANSWERED, DUE, UNANSWERED, UPCOMING }

/** A dose as the widget shows it; [label] is empty for a discreet reminder (the widget then says « Prise de 08:00 »). */
data class WidgetDose(val id: String, val at: ZonedDateTime, val label: String, val state: DoseState) {
    val open: Boolean get() = state == DoseState.DUE || state == DoseState.UNANSWERED || state == DoseState.UPCOMING
}

/**
 * What the widgets and shortcuts show and record without opening the vault (rule 27 of the mockup). They read only what
 * already lives outside it: the reminder schedules (a label only for « Rappel avec le nom »), the answers waiting to be
 * merged, the doses answered in the app. What they record waits outside the vault and is merged at the next unlock.
 * Nothing here reads the clock.
 */
object QuickAccess {
    /** How long the mood widget shows « Bien, noté à 14:32 » after a tap. */
    val MOOD_SHOWN: Duration = Duration.ofHours(1)

    /**
     * Today's doses of every stored schedule, by time then label. A dose is taken or skipped when an answer waits for it
     * (the latest one) or when the vault said so ([done]), answered when the app recorded it without a status ([answeredInApp],
     * treatment id to instants), otherwise due once its time has come, else upcoming.
     */
    fun doses(
        schedules: List<ReminderSchedule>, done: List<DoneDose>, pending: List<PendingIntake>, answeredInApp: Map<String, List<String>>, now: ZonedDateTime,
    ): List<WidgetDose> {
        val zone = now.zone
        val waiting = HashMap<Pair<String, Instant>, PendingIntake>()
        for (p in pending) {
            val at = instant(p.scheduled) ?: continue
            val key = p.treatmentId to at
            val prior = waiting[key]
            if (prior == null || (instant(p.recordedAt) ?: Instant.MIN) >= (instant(prior.recordedAt) ?: Instant.MIN)) waiting[key] = p
        }
        val vault = done.mapNotNull { d -> instant(d.scheduled)?.let { (d.id to it) to d.status } }.toMap()
        val app = answeredInApp.flatMap { (id, list) -> list.mapNotNull { instant(it)?.let { at -> id to at } } }.toSet()
        return schedules.flatMap { s ->
            runCatching { Reminders.doses(s, now.toLocalDate(), zone) }.getOrDefault(emptyList()).map { at ->
                val key = s.id to at.toInstant()
                val state = when {
                    key in waiting -> status(waiting.getValue(key).status)
                    key in vault -> status(vault.getValue(key))
                    key in app -> DoseState.ANSWERED
                    at.toInstant().plus(Duration.ofHours(Reminders.LATE_HOURS)) < now.toInstant() -> DoseState.UNANSWERED
                    at.toInstant() <= now.toInstant() -> DoseState.DUE
                    else -> DoseState.UPCOMING
                }
                WidgetDose(s.id, at, s.label, state)
            }
        }.sortedWith(compareBy<WidgetDose> { it.at.toInstant() }.thenBy { it.label }.thenBy { it.id })
    }

    /** The first dose after [now] among the next days (up to a week), for « Prochaine prise demain à 08:00 ». */
    fun nextDose(schedules: List<ReminderSchedule>, now: ZonedDateTime): ZonedDateTime? =
        schedules.mapNotNull { s -> runCatching { Reminders.next(s, now) }.getOrNull() }
            .filter { Duration.between(now, it) <= Duration.ofDays(7) }.minByOrNull { it.toInstant() }

    /** The doses of [day] answered in the vault, every profile, as the widget stores them. */
    fun doneDoses(snapshot: Snapshot, day: LocalDate, zone: ZoneId): List<DoneDose> = snapshot.profiles.flatMap { p ->
        runCatching { Reminders.dueOn(snapshot, p.id, day, zone) }.getOrDefault(emptyList()).mapNotNull { d ->
            d.intake?.let { DoneDose(d.treatment.id, fhirDateTime(d.scheduled.toOffsetDateTime()), Journal.details(it)["intakeStatus"].orEmpty()) }
        }
    }

    /** The profile the mood widget notes for: the selected one if it is a person's, else the first person's, else "". */
    fun moodProfile(snapshot: Snapshot, selected: String): String =
        snapshot.profiles.find { it.id == selected && !it.animal }?.id ?: snapshot.profiles.firstOrNull { !it.animal }?.id.orEmpty()

    /**
     * The profile the baby widget (Tétée, Biberon, Couche) notes for: the selected one if its baby tracking is on, else the
     * first one whose tracking is on, else "". The widget knows no profile (rule 27): it is chosen once the vault is open.
     */
    fun babyProfile(snapshot: Snapshot, selected: String, today: LocalDate): String {
        val tracked = snapshot.profiles.filter { BabyLog.enabled(snapshot, it, today) }
        return tracked.find { it.id == selected }?.id ?: tracked.firstOrNull()?.id.orEmpty()
    }

    /**
     * Adds the moods noted from the widget to [profileId]'s journal, one note each, dated when noted, with the mood's id. A
     * mood already in the carnet (same id: a merge replayed after the vault was written but before the queue was emptied) is
     * not added again. A mood that cannot be read (level outside 1 to 5, unreadable date) or a profile that is gone or an
     * animal's is dropped, never thrown.
     */
    fun mergeMoods(snapshot: Snapshot, moods: List<PendingMood>, profileId: String): Snapshot = runCatching {
        if (moods.isEmpty() || snapshot.profiles.none { it.id == profileId && !it.animal }) return snapshot
        val present = snapshot.entries.mapTo(HashSet()) { it.id }
        val notes = moods.distinctBy { it.id.ifEmpty { it.toString() } }.mapNotNull { m ->
            if (m.id.isNotEmpty() && m.id in present) return@mapNotNull null
            val at = runCatching { OffsetDateTime.parse(m.recordedAt.trim()) }.getOrNull() ?: return@mapNotNull null
            if (m.level !in 1..5) return@mapNotNull null
            val input = ClinicalInput(Category.MOOD, "Humeur", fhirDateTime(at.withSecond(0).withNano(0)), value = m.level.toString())
            runCatching { Clinical.create(profileId, input, id = m.id.ifEmpty { newId() }) }.getOrNull()
        }
        if (notes.isEmpty()) return snapshot
        runCatching { snapshot.copy(entries = snapshot.entries + notes).validate() }.getOrElse {
            notes.fold(snapshot) { current, n -> runCatching { current.copy(entries = current.entries + n).validate() }.getOrDefault(current) }
        }
    }.getOrDefault(snapshot)

    private fun status(code: String) = when (code) { "completed" -> DoseState.TAKEN; "not-done" -> DoseState.SKIPPED; else -> DoseState.ANSWERED }
    private fun instant(text: String): Instant? = runCatching { OffsetDateTime.parse(text.trim()).toInstant() }.getOrNull()
}
