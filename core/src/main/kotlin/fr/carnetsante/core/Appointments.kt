package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * A point to prepare before an appointment, a question to ask or a document to bring, and whether it is done. [ref], when
 * set, names the carnet's record to bring (« Apporter un élément du carnet ») as a FHIR reference, « DiagnosticReport/id »
 * (see [Appointments.refOf]): the page opens it from the point, and an export then an import keep it (see [Appointments.resolve]).
 */
data class PrepItem(val text: String, val done: Boolean = false, val ref: String? = null)

/**
 * Upcoming appointments (mockup « Rendez-vous à venir », rule 22): an appointment is a consultation dated today or later,
 * nothing more. Once its time has passed (its day, when it has no time), it reads as the consultation it became.
 *
 * Its « À préparer » list is written in the Encounter as one [PREPARATION_EXTENSION] per point (sub-extensions `text`,
 * `done` and, for a record to bring, `entry`, a `valueReference`). In [ClinicalInput.details] it travels under the key
 * `preparation` as text: one point per line, a done point starting with « [x] », a record's reference written
 * « [ref:DiagnosticReport/id] » before the text.
 *
 * An appointment is « pris » (its date is known) or « à prendre » ([TO_BOOK]): then it has only a deadline, a day or a month,
 * optional ([DEADLINE]), and stays upcoming until its date is entered, flagged late once the deadline has passed. Both are
 * written in one [BOOKING_EXTENSION] (sub-extensions `state` and `deadline`); the entry's own date is the day it was noted.
 */
object Appointments {
    const val PREPARATION_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/appointment-preparation"
    const val KEY = "preparation"
    const val BOOKING_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/appointment-booking"
    /** The details key of the booking state: [TO_BOOK], or empty for an appointment whose date is known. */
    const val BOOKING = "booking"
    const val TO_BOOK = "to-book"
    /** The details key of the deadline of an appointment to book: « 2027-01-15 », « 2027-01 » or empty. */
    const val DEADLINE = "deadline"
    const val REMINDER_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/appointment-reminder"
    /**
     * The details key of the « Me le rappeler » switch of a booked appointment (rule 54): [REMINDER_OFF] when switched off,
     * empty otherwise, so that an appointment saved before the switch existed is reminded. Written in the Encounter as one
     * [REMINDER_EXTENSION] (`valueBoolean` false), only when off.
     */
    const val REMINDER = "appointmentReminder"
    const val REMINDER_OFF = "off"
    /** How many appointments Accueil shows before « Voir les N autres ». */
    const val HOME_ROWS = 3
    private const val DONE = "[x] "
    private val REF = Regex("^\\[ref:([A-Za-z]{1,64}/[A-Za-z0-9._-]{1,64})]\\s*(.*)$")
    private const val MAX_ITEMS = 40
    private const val MAX_LENGTH = 300

    /** The text form of [items]: one per line, blank ones dropped, a line break inside a point turned into a space. */
    fun encode(items: List<PrepItem>): String = items.map { it.copy(text = clean(it.text)) }.filter { it.text.isNotEmpty() }.take(MAX_ITEMS)
        .joinToString("\n") { (if (it.done) DONE else "") + (it.ref?.let { r -> "[ref:$r] " }.orEmpty()) + it.text }

    /** The points of a text written by [encode]. */
    fun decode(text: String): List<PrepItem> = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        .map { line ->
            val done = line.startsWith(DONE.trim())
            val rest = if (done) line.removePrefix(DONE.trim()).trim() else line
            val ref = REF.matchEntire(rest)
            PrepItem(clean(ref?.groupValues?.get(2) ?: rest), done, ref?.groupValues?.get(1))
        }.filter { it.text.isNotEmpty() }.take(MAX_ITEMS)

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
                item.ref?.let { r -> add(buildJsonObject { put("url", "entry"); putJsonObject("valueReference") { put("reference", r) } }) }
            }
        }
    }

    /** The points written in an Encounter, back in their text form. */
    internal fun read(resource: JsonObject): String = encode(resource.array("extension").mapNotNull { it as? JsonObject }
        .filter { it.text("url") == PREPARATION_EXTENSION }.map { ext ->
            val parts = ext.array("extension").mapNotNull { it as? JsonObject }
            PrepItem(parts.firstOrNull { it.text("url") == "text" }?.text("valueString").orEmpty(),
                parts.firstOrNull { it.text("url") == "done" }?.get("valueBoolean")?.jsonPrimitive?.booleanOrNull == true,
                parts.firstOrNull { it.text("url") == "entry" }?.obj("valueReference")?.text("reference")?.takeIf { it.isNotBlank() })
        })

    /** The booking extension of an appointment to book with [deadline]; null for one whose date is known. */
    internal fun bookingExtension(booking: String, deadline: String): JsonObject? {
        if (booking != TO_BOOK) return null
        require(deadline.isEmpty() || deadlineEnd(deadline) != null) { "À prendre avant : date invalide." }
        return buildJsonObject {
            put("url", BOOKING_EXTENSION)
            putJsonArray("extension") {
                add(buildJsonObject { put("url", "state"); put("valueCode", TO_BOOK) })
                if (deadline.isNotEmpty()) add(buildJsonObject { put("url", "deadline"); put("valueString", deadline) })
            }
        }
    }

    /** The booking state and deadline written in an Encounter: (« to-book », « 2027-01 »), or two empty texts. */
    internal fun booking(resource: JsonObject): Pair<String, String> {
        val ext = resource.array("extension").mapNotNull { it as? JsonObject }.firstOrNull { it.text("url") == BOOKING_EXTENSION } ?: return "" to ""
        val parts = ext.array("extension").mapNotNull { it as? JsonObject }
        val state = parts.firstOrNull { it.text("url") == "state" }?.text("valueCode").orEmpty()
        return if (state != TO_BOOK) "" to "" else state to parts.firstOrNull { it.text("url") == "deadline" }?.text("valueString").orEmpty()
    }

    /** The extension of an appointment whose reminder is switched off; null when it is on (the default). */
    internal fun reminderExtension(value: String): JsonObject? =
        if (value != REMINDER_OFF) null else buildJsonObject { put("url", REMINDER_EXTENSION); put("valueBoolean", false) }

    /** The reminder switch written in an Encounter: [REMINDER_OFF], or empty when it is on. */
    internal fun reminder(resource: JsonObject): String =
        if (resource.array("extension").mapNotNull { it as? JsonObject }.any { it.text("url") == REMINDER_EXTENSION && it["valueBoolean"]?.jsonPrimitive?.booleanOrNull == false }) REMINDER_OFF else ""

    /** Whether [entry] is a booked appointment whose « Me le rappeler » is on (rule 54): one to book is never reminded. */
    fun reminded(entry: Entry): Boolean = isVisit(entry) && !toBook(entry) && reminder(entry.resource) != REMINDER_OFF

    /** Whether [entry] is an appointment still to book: it has no date yet. */
    fun toBook(entry: Entry): Boolean = isVisit(entry) && booking(entry.resource).first == TO_BOOK

    /** The deadline of an appointment to book (« 2027-01-15 », « 2027-01 »), or empty. */
    fun deadline(entry: Entry): String = if (isVisit(entry)) booking(entry.resource).second else ""

    /** The last day of a deadline: the day itself, or the last day of the month; null when it is neither. */
    fun deadlineEnd(deadline: String): LocalDate? = deadline.trim().let { d ->
        when (d.length) {
            10 -> runCatching { LocalDate.parse(d) }.getOrNull()
            7 -> runCatching { java.time.YearMonth.parse(d).atEndOfMonth() }.getOrNull()
            else -> null
        }
    }

    /** Whether an appointment to book is late on [today]: its deadline has passed. */
    fun overdue(entry: Entry, today: LocalDate): Boolean = toBook(entry) && deadlineEnd(deadline(entry))?.isBefore(today) == true

    /** « À prendre avant le 15 janv. », « À prendre avant fin janvier », « À prendre · en retard (fin janvier) », « À prendre ». */
    fun deadlineText(deadline: String, today: LocalDate): String {
        val (end, text) = deadlineWords(deadline, today) ?: return "À prendre"
        return when {
            end.isBefore(today) -> "À prendre · en retard ($text)"
            deadline.trim().length == 7 -> "À prendre avant $text"
            else -> "À prendre avant le $text"
        }
    }

    /**
     * The tag of an appointment to book in a list (rule 49), its line already saying « Rendez-vous à prendre »: « Avant fin
     * janvier », « Avant le 15 janv. », « En retard (fin janvier) »; null without a deadline.
     */
    fun deadlineTag(deadline: String, today: LocalDate): String? {
        val (end, text) = deadlineWords(deadline, today) ?: return null
        return when {
            end.isBefore(today) -> "En retard ($text)"
            deadline.trim().length == 7 -> "Avant $text"
            else -> "Avant le $text"
        }
    }

    /** The last day of a deadline and how it reads: « fin janvier », « 15 janv. », with the year when it is far. */
    private fun deadlineWords(deadline: String, today: LocalDate): Pair<LocalDate, String>? {
        val end = deadlineEnd(deadline) ?: return null
        val far = end.isAfter(today.plusMonths(10)) || end.isBefore(today.minusMonths(10))
        val fr = java.util.Locale.FRENCH
        val text = if (deadline.trim().length == 7) "fin " + end.format(java.time.format.DateTimeFormatter.ofPattern(if (far) "MMMM yyyy" else "MMMM", fr))
            else end.format(java.time.format.DateTimeFormatter.ofPattern(if (far) "d MMM yyyy" else "d MMM", fr))
        return end to text
    }

    /** The local day of a date, in [zone] for a date and time; null for a month, a year or nothing. */
    fun day(date: String, zone: ZoneId): LocalDate? = Periods.localDay(date.trim(), zone)

    /** The local time of a date and time; null for a day alone. */
    fun time(date: String, zone: ZoneId): LocalTime? =
        date.trim().takeIf { it.length > 10 }?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone).toLocalTime() }.getOrNull() }

    /**
     * Whether a consultation dated [date] is still to come on [today] at [now]: its day is after today, or it is today and its
     * minute has not passed yet (instants compared, so the hour repeated when the clocks go back is not mistaken). One dated
     * by its day alone stays to come all of its day. With [now] null, all of today counts as to come, whatever the time.
     */
    fun upcoming(date: String, today: LocalDate, zone: ZoneId, now: ZonedDateTime? = null): Boolean {
        val day = day(date, zone) ?: return false
        return when {
            day.isAfter(today) -> true
            day.isBefore(today) -> false
            now == null -> true
            else -> instant(date)?.let { !it.isBefore(now.truncatedTo(ChronoUnit.MINUTES).toInstant()) } ?: true
        }
    }

    /** The instant of a date and time; null for a day alone. */
    private fun instant(date: String): java.time.Instant? =
        date.trim().takeIf { it.length > 10 }?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

    /** Whether [entry] is an appointment still to come on [today] at [now] (see [upcoming]); one to book always is. */
    fun isUpcoming(entry: Entry, today: LocalDate, zone: ZoneId, now: ZonedDateTime? = null): Boolean =
        isVisit(entry) && entry.active && (toBook(entry) || upcoming(entry.date, today, zone, now))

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

    /**
     * The appointments of [profileId] still to come on [today]: those booked, soonest first (on one day, those with a time
     * first), then those to book, the nearest deadline first and those without one last.
     */
    fun upcoming(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId, now: ZonedDateTime? = null): List<Entry> =
        snapshot.entries.filter { it.profileId == profileId && isUpcoming(it, today, zone, now) }.sortedWith(soonestFirst(zone))

    /** The order of [upcoming]: booked soonest first (those with a time first on one day), then to book, nearest deadline first. */
    fun soonestFirst(zone: ZoneId): Comparator<Entry> =
        compareBy<Entry>({ toBook(it) }, { if (toBook(it)) deadlineEnd(deadline(it)) ?: LocalDate.MAX else day(it.date, zone) },
            { if (toBook(it)) LocalTime.MAX else time(it.date, zone) ?: LocalTime.MAX }, { it.title }, { it.id })

    /**
     * [entries] split for a dated list (rule 49, « Passé et à venir »): the appointments still to come on [today], soonest
     * first whatever the list's order, and the rest, in its order. Once its time has passed (the day after, for one without
     * a time), an appointment is in the rest.
     */
    fun splitUpcoming(entries: List<Entry>, today: LocalDate, zone: ZoneId, now: ZonedDateTime? = null): Pair<List<Entry>, List<Entry>> {
        val (soon, rest) = entries.partition { isUpcoming(it, today, zone, now) }
        return soon.sortedWith(soonestFirst(zone)) to rest
    }

    /** The tag of an appointment in a list (rule 49): « Aujourd'hui », « Demain », « Dans 6 jours », or its deadline when to book. */
    fun soonTag(entry: Entry, today: LocalDate, zone: ZoneId): String? =
        if (toBook(entry)) deadlineTag(deadline(entry), today)
        else inDays(daysUntil(entry, today, zone)).replaceFirstChar { it.titlecase(java.util.Locale.FRENCH) }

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

    /** How a point names [record]: « DiagnosticReport/id ». */
    fun refOf(record: Entry): String = "${record.resource.text("resourceType")}/${record.id}"

    /** The ids of this vault's records named in [items] (the part after « / »): the form links them to the appointment. */
    fun refs(items: List<PrepItem>): Set<String> = items.mapNotNull { it.ref?.substringAfterLast('/') }.toSet()

    /**
     * The record of [profileId] a point names: the one with its id, or, for an appointment imported from a FHIR file, the
     * record imported from the resource it names (its source key, « DiagnosticReport/id » in that file). Null when gone.
     */
    fun resolve(snapshot: Snapshot, profileId: String, ref: String): Entry? {
        // By id alone: a PDF filed as a report becomes a DiagnosticReport once results are entered, and keeps its id.
        val id = ref.substringAfterLast('/')
        return snapshot.entries.find { it.profileId == profileId && it.id == id }
            ?: snapshot.entries.find { it.profileId == profileId && it.source == Source.FHIR && it.sourceKey == ref }
    }

    /**
     * [resource] with each point's reference naming its record's current type (« DocumentReference/id » become
     * « DiagnosticReport/id »), [byId] holding this vault's records: what an export writes. Unchanged when all are current.
     */
    internal fun withCurrentRefs(resource: JsonObject, byId: Map<String, Entry>): JsonObject {
        if (resource.text("resourceType") != "Encounter") return resource
        var changed = false
        val extensions = resource.array("extension").map { ext ->
            val o = ext as? JsonObject
            if (o == null || o.text("url") != PREPARATION_EXTENSION) return@map ext
            JsonObject(o + ("extension" to JsonArray(o.array("extension").map { part ->
                val p = part as? JsonObject
                val ref = p?.takeIf { it.text("url") == "entry" }?.obj("valueReference")?.text("reference")
                val current = ref?.let { byId[it.substringAfterLast('/')] }?.let(::refOf)
                if (p == null || ref == null || current == null || current == ref) part
                else { changed = true; JsonObject(p + ("valueReference" to buildJsonObject { put("reference", current) })) }
            })))
        }
        return if (changed) JsonObject(resource + ("extension" to JsonArray(extensions))) else resource
    }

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
