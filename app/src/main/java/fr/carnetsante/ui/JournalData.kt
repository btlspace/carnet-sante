package fr.carnetsante.ui

import fr.carnetsante.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Where a planned dose stands: answered (taken or not, or [UNKNOWN] for an imported intake with another status), or unanswered
 * and its time passed more than [Reminders.LATE_HOURS] ago ([UNANSWERED], « Sans réponse », rule 54), passed lately
 * ([LATE], « À confirmer ») or not yet ([UPCOMING]).
 */
enum class DoseState { TAKEN, SKIPPED, UNKNOWN, UNANSWERED, LATE, UPCOMING }

/** The mood, sleep and intake notes that Accueil and Suivi show, computed from the vault. Pure java.time: unit tested on the JVM. */
object JournalData {
    /** Active mood notes of a profile, most recent first. */
    fun moods(snapshot: Snapshot, profileId: String): List<Entry> =
        snapshot.entries.filter { it.profileId == profileId && it.active && it.category == Category.MOOD }
            .sortedByDescending { HealthData.instant(it) ?: Instant.EPOCH }

    /** Mood notes written on one local day of the phone. */
    fun moodsOn(snapshot: Snapshot, profileId: String, day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Entry> =
        moods(snapshot, profileId).filter { Periods.localDay(it.date, zone) == day }

    /** One mean level per local day, days ascending, in the format of [Sparkline]. */
    fun moodPoints(entries: List<Entry>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<Double>>> =
        entries.mapNotNull { e -> val day = Periods.localDay(e.date, zone); val level = Journal.level(e); if (day == null || level == null) null else day to level }
            .groupBy({ it.first }, { it.second }).toSortedMap().map { (day, levels) -> day to listOf(levels.average()) }

    /** "Stress 7/10 · Fatigue 3/10": the factors that were set, in the order of the vocabulary; empty without any. */
    fun factorsLine(entry: Entry): String {
        val factors = Journal.factors(entry)
        return Vocabulary.moodFactors.mapNotNull { f -> factors[f.code]?.let { "${f.label} $it/10" } }.joinToString(" · ")
    }

    /** Label of a mood level ("Content"), or empty for an unknown level. */
    fun levelLabel(level: Int?): String = Vocabulary.moodLevels.find { it.code == level?.toString() }?.label.orEmpty()

    private val dayMonth = DateTimeFormatter.ofPattern("dd/MM")

    /** "Nuit du 30/11 au 01/12": a night is named by the evening before and the wake-up day. */
    fun nightLabel(wakeDate: LocalDate): String = "Nuit du ${wakeDate.minusDays(1).format(dayMonth)} au ${wakeDate.format(dayMonth)}"

    /** Nights of the sleep history from a start day to today, most recent first, and the start that shows older ones (null when none is older). */
    data class SleepWindow(val nights: List<Night>, val older: LocalDate?)

    /** Days the sleep history goes back on first opening, and each further step. */
    const val SLEEP_PERIOD = 30L

    /**
     * The sleep history from [from] to [today]. Sleep notes are not records (no search, no folder), so this is their only way
     * back: [SleepWindow.older] goes a further [SLEEP_PERIOD] days back, or straight to the next older night when that period is empty.
     */
    fun sleepWindow(snapshot: Snapshot, profileId: String, from: LocalDate, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): SleepWindow {
        val all = Sleep.nights(snapshot, profileId, LocalDate.MIN, today, zone)
        val next = all.lastOrNull { it.wakeDate < from }?.wakeDate
        return SleepWindow(all.filter { it.wakeDate >= from }.reversed(), next?.let { minOf(from.minusDays(SLEEP_PERIOD), it) })
    }

    /** Active intakes of a profile, most recent first. */
    fun intakes(snapshot: Snapshot, profileId: String): List<Entry> =
        snapshot.entries.filter { it.profileId == profileId && it.active && it.category == Category.INTAKE }
            .sortedByDescending { HealthData.instant(it) ?: Instant.EPOCH }

    /** Active intakes linked to [treatment] (same profile, by id or source key as [Journal.treatment]), most recent first. */
    fun intakesOf(snapshot: Snapshot, treatment: Entry): List<Entry> =
        intakes(snapshot, treatment.profileId).filter { Journal.treatment(snapshot, it)?.id == treatment.id }

    fun doseState(dose: Dose, now: ZonedDateTime): DoseState {
        val intake = dose.intake
        return when {
            intake != null -> when (Journal.details(intake)["intakeStatus"]) { "completed" -> DoseState.TAKEN; "not-done" -> DoseState.SKIPPED; else -> DoseState.UNKNOWN }
            Reminders.unanswered(dose, now) -> DoseState.UNANSWERED
            now.toInstant() > dose.scheduled.toInstant() -> DoseState.LATE
            else -> DoseState.UPCOMING
        }
    }

    /**
     * An answer to [dose] given in the app, with the fields of a reminder answer ([Reminders.merge]): taken is dated [at]
     * (an ISO date-time with offset), or when planned once the dose was « Sans réponse » ([Reminders.takenAt]); not taken
     * is dated when planned.
     */
    fun doseInput(dose: Dose, status: String, at: String): ClinicalInput {
        val scheduled = fhirDateTime(dose.scheduled.toOffsetDateTime())
        val details = mapOf("intakeStatus" to status, "treatment" to dose.treatment.id, "scheduled" to scheduled, "dose" to Clinical.details(dose.treatment)["dose"].orEmpty())
        val date = if (status == "completed") fhirDateTime(Reminders.takenAt(dose.scheduled.toOffsetDateTime(), OffsetDateTime.parse(at))) else scheduled
        return ClinicalInput(Category.INTAKE, dose.treatment.title, date, details = details)
    }

    /**
     * The planned doses of [profileId] still « Sans réponse » at [now] (rule 54), on each of the [days] (oldest first), each
     * day's doses by time.
     */
    fun unanswered(snapshot: Snapshot, profileId: String, days: List<LocalDate>, now: ZonedDateTime): List<Dose> =
        days.flatMap { d -> Reminders.dueOn(snapshot, profileId, d, now.zone).filter { Reminders.unanswered(it, now) } }

    /**
     * The doses a reminder prompt is about: the dose of [treatmentId] planned at [occurrence] (compared as an instant), or,
     * when the occurrence matches none of [doses] (another day, unreadable), every dose of that treatment in [doses].
     */
    fun promptDoses(doses: List<Dose>, treatmentId: String, occurrence: String): List<Dose> {
        val own = doses.filter { it.treatment.id == treatmentId }
        val at = runCatching { OffsetDateTime.parse(occurrence.trim()).toInstant() }.getOrNull()
        return own.filter { it.scheduled.toInstant() == at }.ifEmpty { own }
    }
}
