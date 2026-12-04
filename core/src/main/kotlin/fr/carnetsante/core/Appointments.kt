package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** A point to prepare before an appointment, a question to ask or a document to bring, and whether it is done. */
data class PrepItem(val text: String, val done: Boolean = false)

/**
 * Upcoming appointments (mockup « Rendez-vous à venir », rule 22): an appointment is a consultation dated today or later,
 * nothing more. Once its day has passed, it reads as the consultation it became.
 *
 * Its « À préparer » list is written in the Encounter as one [PREPARATION_EXTENSION] per point (sub-extensions `text` and
 * `done`). In [ClinicalInput.details] it travels under the key `preparation` as text: one point per line, a done point
 * starting with « [x] ».
 */
object Appointments {
    const val PREPARATION_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/appointment-preparation"
    const val KEY = "preparation"
    /** How many appointments Accueil shows before « Voir les N autres ». */
    const val HOME_ROWS = 3
    private const val DONE = "[x] "
    private const val MAX_ITEMS = 40
    private const val MAX_LENGTH = 300

    /** The text form of [items]: one per line, blank ones dropped, a line break inside a point turned into a space. */
    fun encode(items: List<PrepItem>): String = items.map { it.copy(text = clean(it.text)) }.filter { it.text.isNotEmpty() }.take(MAX_ITEMS)
        .joinToString("\n") { (if (it.done) DONE else "") + it.text }

    /** The points of a text written by [encode]. */
    fun decode(text: String): List<PrepItem> = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        .map { if (it.startsWith(DONE.trim())) PrepItem(clean(it.removePrefix(DONE.trim())), true) else PrepItem(clean(it)) }
        .filter { it.text.isNotEmpty() }.take(MAX_ITEMS)

    private fun clean(text: String) = text.replace(Regex("\\s+"), " ").trim().take(MAX_LENGTH)

    /** Whether [entry] is a consultation kept as an Encounter, the only kind that holds a date to come and a list (a PDF filed as a consultation is a DocumentReference). */
    fun isVisit(entry: Entry): Boolean = entry.category == Category.CONSULTATION && entry.resource.text("resourceType") == "Encounter"

    /** The « À préparer » points of a consultation; none for anything else. */
    fun items(entry: Entry): List<PrepItem> = if (!isVisit(entry)) emptyList() else decode(read(entry.resource))

    /** The extensions written into an Encounter for the points of [text]. */
    internal fun extensions(text: String): List<JsonObject> = decode(text).map { item ->
        buildJsonObject {
            put("url", PREPARATION_EXTENSION)
            putJsonArray("extension") {
                add(buildJsonObject { put("url", "text"); put("valueString", item.text) })
                add(buildJsonObject { put("url", "done"); put("valueBoolean", item.done) })
            }
        }
    }

    /** The points written in an Encounter, back in their text form. */
    internal fun read(resource: JsonObject): String = encode(resource.array("extension").mapNotNull { it as? JsonObject }
        .filter { it.text("url") == PREPARATION_EXTENSION }.map { ext ->
            val parts = ext.array("extension").mapNotNull { it as? JsonObject }
            PrepItem(parts.firstOrNull { it.text("url") == "text" }?.text("valueString").orEmpty(),
                parts.firstOrNull { it.text("url") == "done" }?.get("valueBoolean")?.jsonPrimitive?.booleanOrNull == true)
        })

    /** The local day of a date, in [zone] for a date and time; null for a month, a year or nothing. */
    fun day(date: String, zone: ZoneId): LocalDate? = Periods.localDay(date.trim(), zone)

    /** The local time of a date and time; null for a day alone. */
    fun time(date: String, zone: ZoneId): LocalTime? =
        date.trim().takeIf { it.length > 10 }?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone).toLocalTime() }.getOrNull() }

    /** Whether a consultation dated [date] is still to come on [today]: its day is today or later. */
    fun upcoming(date: String, today: LocalDate, zone: ZoneId): Boolean = day(date, zone)?.let { !it.isBefore(today) } == true

    /** Whether [entry] is an appointment still to come on [today]. */
    fun isUpcoming(entry: Entry, today: LocalDate, zone: ZoneId): Boolean =
        isVisit(entry) && entry.active && upcoming(entry.date, today, zone)

    /** The FHIR status of an Encounter dated [date] and saved at [now]: `planned` when it is still to come, else `finished`. */
    fun status(date: String, now: ZonedDateTime): String {
        val zone = now.zone
        val day = day(date, zone) ?: return "finished"
        val time = time(date, zone)
        return when {
            day.isAfter(now.toLocalDate()) -> "planned"
            day.isBefore(now.toLocalDate()) -> "finished"
            time == null -> "planned"
            else -> if (time.isAfter(now.toLocalTime())) "planned" else "finished"
        }
    }

    /** The appointments of [profileId] still to come on [today], soonest first (on one day, those with a time first). */
    fun upcoming(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId): List<Entry> =
        snapshot.entries.filter { it.profileId == profileId && isUpcoming(it, today, zone) }
            .sortedWith(compareBy<Entry>({ day(it.date, zone) }, { time(it.date, zone) ?: LocalTime.MAX }, { it.title }))

    /** Days from [today] to the appointment; 0 on its day. */
    fun daysUntil(entry: Entry, today: LocalDate, zone: ZoneId): Long = day(entry.date, zone)?.let { ChronoUnit.DAYS.between(today, it) } ?: 0

    /** « aujourd'hui », « demain », « dans 6 jours ». */
    fun inDays(days: Long): String = when {
        days <= 0L -> "aujourd'hui"
        days == 1L -> "demain"
        else -> "dans $days jours"
    }

    /** The details of [entry] with its « À préparer » list replaced by [items], to save as a revision. */
    fun withItems(entry: Entry, items: List<PrepItem>): ClinicalInput = ClinicalInput(
        Category.CONSULTATION, entry.title, entry.date, entry.notes, entry.practitioner,
        details = Clinical.details(entry) - KEY + (KEY to encode(items)),
    )

    /** « Apporter : Bilan thyroïdien du 5 nov. 2026 », the point added from a suggestion. */
    fun bringText(record: Entry, day: String): String = clean("Apporter : ${record.title}${if (day.isBlank()) "" else " du $day"}")

    /**
     * What the carnet suggests bringing to [appointment] (mockup « À emporter, suggéré par le carnet »): the records linked to
     * it, then the latest prescription, lab report and exam of the same practitioner, at most [limit], each once. The page
     * leaves out those whose [bringText] is already in the list.
     */
    fun suggestions(snapshot: Snapshot, appointment: Entry, limit: Int = 3): List<Entry> {
        val kinds = setOf(Category.PRESCRIPTION, Category.LAB, Category.EXAM, Category.DOCUMENT)
        val mine = snapshot.entries.filter { it.profileId == appointment.profileId && it.active && it.id != appointment.id && it.category in kinds }
        val linked = snapshot.relatedTo(appointment.id).filter { it.category in kinds && it.active }
        val practitioner = Vocabulary.key(appointment.practitioner)
        val sameDoctor = if (practitioner.isEmpty()) emptyList() else listOf(Category.PRESCRIPTION, Category.LAB, Category.EXAM).mapNotNull { c ->
            mine.filter { it.category == c && Vocabulary.key(it.practitioner) == practitioner }.maxByOrNull { it.date.take(10) }
        }
        return (linked.sortedByDescending { it.date } + sameDoctor).distinctBy { it.id }.take(limit)
    }
}
