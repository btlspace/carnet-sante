package fr.carnetsante.core

import kotlinx.serialization.Serializable
import java.time.*

/**
 * What the appointment reminders need, written outside the vault (rule 54): the appointment's id, its date as written (a
 * day, or a date and time with offset), how many points of its « À préparer » list are left out of how many, and, only when
 * « Afficher le soignant et l'objet » is on, a label « Camille · Endocrinologie · Dr Martin ».
 */
@Serializable data class AppointmentSchedule(val id: String, val date: String, val todo: Int = 0, val total: Int = 0, val label: String = "")

/**
 * The reminders already settled for an appointment, written outside the vault: [since], the instant its date was first
 * known as it is now (a reminder whose time had already passed then is never sent), and the kinds already delivered for
 * that date ([AppointmentReminders.Kind.code]).
 */
@Serializable data class AppointmentSeen(val id: String, val date: String, val since: String, val delivered: List<String> = emptyList())

/** The settings of Réglages › Rappels › Rendez-vous; [eveSince] and [beforeSince] are when each was last switched on (ISO, or ""). */
data class AppointmentReminderSettings(val eve: Boolean = true, val before: Boolean = true, val details: Boolean = false, val eveSince: String = "", val beforeSince: String = "")

/**
 * Appointment reminders (mockup boards RappelRendezVous and ReglagesRappels, rule 54): a booked appointment whose « Me le
 * rappeler » is on is reminded the day before at [EVE_TIME], and [BEFORE_HOURS] hours before when it has a time. A reminder
 * whose time had already passed when the appointment was noted (or moved) never goes, and one more than [Reminders.LATE_HOURS]
 * late (the phone was off) is not shown. Nothing here reads the clock.
 */
object AppointmentReminders {
    val EVE_TIME: LocalTime = LocalTime.of(18, 0)
    const val BEFORE_HOURS = 2L

    enum class Kind(val code: String) { EVE("eve"), BEFORE("before");
        companion object { fun of(code: String): Kind? = entries.find { it.code == code } }
    }

    /** One reminder to set: its appointment, its kind and when it goes off. */
    data class Due(val id: String, val kind: Kind, val at: ZonedDateTime)

    /**
     * The booked appointments still to come on [today] (all of today counts), of every profile, whose reminder is on, by id.
     * With [details], each carries its label: the specialty or object and the practitioner, after the first name when the
     * carnet holds several profiles.
     */
    fun schedules(snapshot: Snapshot, today: LocalDate, zone: ZoneId, details: Boolean): List<AppointmentSchedule> =
        snapshot.entries.filter { it.active && Appointments.reminded(it) && Appointments.upcoming(it.date, today, zone) }.map { e ->
            val items = Appointments.items(e)
            AppointmentSchedule(e.id, e.date.trim(), items.count { !it.done }, items.size, if (details) label(snapshot, e) else "")
        }.sortedBy { it.id }

    /** « Camille · Endocrinologie · Dr Martin »: the first name only when the carnet has several profiles. */
    fun label(snapshot: Snapshot, entry: Entry): String {
        val name = snapshot.profiles.takeIf { it.size > 1 }?.find { it.id == entry.profileId }?.name?.trim()?.split(Regex("\\s+"))?.firstOrNull().orEmpty()
        return listOf(name, entry.title.trim(), entry.practitioner.trim()).filter { it.isNotEmpty() }.distinctBy { Vocabulary.key(it) }.joinToString(" · ")
    }

    /** When the reminder of [kind] goes off in [zone]; null when there is none (2 h before an appointment without a time) or the date is unreadable. */
    fun at(schedule: AppointmentSchedule, kind: Kind, zone: ZoneId): ZonedDateTime? {
        val day = Appointments.day(schedule.date, zone) ?: return null
        return when (kind) {
            Kind.EVE -> ZonedDateTime.of(day.minusDays(1), EVE_TIME, zone)
            Kind.BEFORE -> instant(schedule.date)?.atZone(zone)?.minusHours(BEFORE_HOURS)
        }
    }

    /**
     * The rows to store after the [schedules] are written at [now], from the [stored] ones: an appointment keeps its row while
     * its date is the same; a new one, or one moved, starts afresh from [now] (nothing delivered). Rows of appointments gone are dropped.
     */
    fun seen(schedules: List<AppointmentSchedule>, stored: List<AppointmentSeen>, now: ZonedDateTime): List<AppointmentSeen> {
        val byId = stored.associateBy { it.id }
        return schedules.map { s -> byId[s.id]?.takeIf { it.date == s.date && instant(it.since) != null } ?: AppointmentSeen(s.id, s.date, fhirDateTime(now.toOffsetDateTime())) }
    }

    /**
     * The reminders to set at [now]: those switched on in [settings], not delivered yet, whose time is after the appointment
     * was noted as it is ([AppointmentSeen.since]) and after the setting was switched on, and no more than [Reminders.LATE_HOURS]
     * ago (an earlier one is shown at once). Soonest first.
     */
    fun due(schedules: List<AppointmentSchedule>, seen: List<AppointmentSeen>, settings: AppointmentReminderSettings, now: ZonedDateTime): List<Due> {
        val rows = seen.associateBy { it.id }
        val floor = now.toInstant().minus(Duration.ofHours(Reminders.LATE_HOURS))
        return schedules.flatMap { s ->
            val row = rows[s.id]?.takeIf { it.date == s.date } ?: return@flatMap emptyList()
            val since = instant(row.since) ?: return@flatMap emptyList()
            Kind.entries.mapNotNull { kind ->
                val on = if (kind == Kind.EVE) settings.eve else settings.before
                if (!on || kind.code in row.delivered) return@mapNotNull null
                val at = at(s, kind, now.zone) ?: return@mapNotNull null
                val switched = instant(if (kind == Kind.EVE) settings.eveSince else settings.beforeSince)
                if (!at.toInstant().isAfter(since) || (switched != null && !at.toInstant().isAfter(switched)) || at.toInstant().isBefore(floor)) null
                else Due(s.id, kind, at)
            }
        }.sortedBy { it.at.toInstant() }
    }

    /** [seen] with the reminder [kind] of [id] delivered for [date]; unchanged when its date changed meanwhile. */
    fun delivered(seen: List<AppointmentSeen>, id: String, kind: Kind, date: String): List<AppointmentSeen> =
        seen.map { if (it.id == id && it.date == date && kind.code !in it.delivered) it.copy(delivered = it.delivered + kind.code) else it }

    /** The words of a notification: its title, its text (or null) and, for the lock screen, nothing more than « Rappel de rendez-vous ». */
    data class Words(val title: String, val text: String?)

    /**
     * What the reminder of [kind] says, shown at [now]: discreet, « Rendez-vous demain à 10:30 » and « 2 points à préparer
     * sur 3 », or « Rendez-vous à 10:30 » and « Dans 2 heures »; with a label, the label is the title and the rest the text.
     */
    fun words(schedule: AppointmentSchedule, kind: Kind, now: ZonedDateTime): Words {
        val zone = now.zone
        val time = Appointments.time(schedule.date, zone)?.let(::clock)
        val points = points(schedule.todo, schedule.total)
        val labelled = schedule.label.isNotBlank()
        return when (kind) {
            Kind.EVE -> {
                val day = Appointments.day(schedule.date, zone)?.let { d -> when (d) { now.toLocalDate() -> "aujourd'hui"; now.toLocalDate().plusDays(1) -> "demain"; else -> null } } ?: "demain"
                if (labelled) Words(schedule.label, listOfNotNull(cap(day) + (time?.let { " à $it" } ?: ""), points).joinToString(" · "))
                else Words("Rendez-vous $day" + (time?.let { " à $it" } ?: ""), points)
            }
            Kind.BEFORE -> {
                val left = instant(schedule.date)?.let { Duration.between(now.toInstant(), it).toMinutes() } ?: (BEFORE_HOURS * 60)
                val inWords = cap(inMinutes(left))
                if (labelled) Words(schedule.label, listOfNotNull(time?.let { "À $it" }, inWords.lowercase()).joinToString(" · ").replaceFirstChar { it.titlecase() })
                else Words("Rendez-vous" + (time?.let { " à $it" } ?: ""), inWords)
            }
        }
    }

    /** « 2 points à préparer sur 3 », « 1 point à préparer sur 2 », « Tout est préparé »; null without a list. */
    fun points(todo: Int, total: Int): String? = when {
        total <= 0 -> null
        todo <= 0 -> "Tout est préparé"
        else -> "$todo point${if (todo > 1) "s" else ""} à préparer sur $total"
    }

    /** « dans 2 heures », « dans 1 h 20 », « dans 40 min », counted from the minutes left, rounded to the nearest 5 beyond the hour. */
    fun inMinutes(minutes: Long): String {
        val m = minutes.coerceAtLeast(1)
        if (m >= BEFORE_HOURS * 60 - 5) return "dans $BEFORE_HOURS heures"
        if (m < 60) return "dans $m min"
        val rest = ((m % 60) + 2) / 5 * 5
        return if (rest == 0L) "dans ${m / 60} heure" else if (rest == 60L) "dans ${m / 60 + 1} heures" else "dans ${m / 60} h $rest"
    }

    /** What the page of an appointment says in « Rappel »: « La veille et 2 h avant », « La veille », « 2 h avant » or « Aucun ». */
    fun summary(on: Boolean, timed: Boolean, settings: AppointmentReminderSettings): String {
        val eve = on && settings.eve
        val before = on && settings.before && timed
        return when {
            eve && before -> "La veille et $BEFORE_HOURS h avant"
            eve -> "La veille"
            before -> "$BEFORE_HOURS h avant"
            else -> "Aucun"
        }
    }

    /** What the settings plan, as said under « Me le rappeler » and on the Réglages row (rule 54). */
    fun planned(settings: AppointmentReminderSettings): String = when {
        settings.eve && settings.before -> "La veille à ${clock(EVE_TIME)} et $BEFORE_HOURS h avant"
        settings.eve -> "La veille à ${clock(EVE_TIME)}"
        settings.before -> "$BEFORE_HOURS h avant"
        else -> "Aucun rappel : coupés dans les réglages"
    }

    private fun cap(text: String) = text.replaceFirstChar { it.titlecase() }
    private fun clock(time: LocalTime): String = "${time.hour}:${time.minute.toString().padStart(2, '0')}"
    private fun instant(text: String): Instant? = text.trim().takeIf { it.length > 10 }?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
}
