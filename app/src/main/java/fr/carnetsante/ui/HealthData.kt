package fr.carnetsante.ui

import fr.carnetsante.core.*
import fr.carnetsante.health.ExerciseTypes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * How the app splits one vault into separate views: the medical record (carnet), measures by type,
 * body metrics shown on the profile, and activity. Pure functions: unit tested on the JVM.
 */
object HealthData {
    val vitalTypes = listOf("BloodPressure", "HeartRate", "BloodGlucose", "OxygenSaturation", "BodyTemperature")
    val bodyTypes = listOf("Weight", "Height", "HeadCircumference")
    val activityTypes = listOf("Steps", "SleepSession", "ExerciseSession")

    /**
     * Medical record categories, in the order shown on the Carnet screen. Measures and activity live elsewhere.
     * "Profil médical" is what a doctor asks first (allergies, history, current treatments, vaccines); then what
     * happens over time (consultations and their results); then documents that fit nowhere else.
     */
    val profileCategories = listOf(Category.ALLERGY, Category.CONDITION, Category.FAMILY, Category.TREATMENT, Category.VACCINE)
    val careCategories = listOf(Category.CONSULTATION, Category.LAB, Category.EXAM, Category.PRESCRIPTION)
    val recordCategories = profileCategories + careCategories + Category.DOCUMENT + Category.OTHER
    /** "L'essentiel" at the top of the record: what a carer asks first, most critical first. */
    val essentialCategories = listOf(Category.ALLERGY, Category.TREATMENT, Category.CONDITION)
    /** Categories browsed from the grid below it. */
    val browseCategories = listOf(Category.CONSULTATION, Category.LAB, Category.EXAM, Category.VACCINE, Category.PRESCRIPTION, Category.FAMILY, Category.DOCUMENT)
    /** Categories offered in the "add" sheet (documents come from a PDF). */
    val addableCategories = profileCategories + careCategories

    fun isRecord(entry: Entry): Boolean = isRecord(entry.category)
    fun isRecord(category: Category): Boolean = category in recordCategories

    /**
     * What the « Lier des éléments » dialog of a dossier offers, most recent first: the profile's active records, and whatever
     * is already linked to it (a measure linked before measures were kept out of dossiers), so that it can be unlinked.
     */
    fun linkCandidates(snapshot: Snapshot, profileId: String, dossierId: String): List<Entry> {
        val linked = snapshot.links.filter { it.dossierId == dossierId }.map { it.entryId }.toSet()
        return snapshot.entries.filter { it.profileId == profileId && (it.id in linked || (it.active && isRecord(it))) }.sortedByDescending { it.date }
    }

    /**
     * The dossiers the « Dossiers » picker of an entry's details offers: every dossier of its profile for a record;
     * for anything else only the dossiers it is already in, to unlink it. Empty: no section.
     */
    fun dossierChoices(snapshot: Snapshot, entry: Entry): List<Dossier> {
        val mine = snapshot.dossiers.filter { it.profileId == entry.profileId }
        return if (isRecord(entry)) mine else mine.filter { Link(it.id, entry.id) in snapshot.links }
    }

    /**
     * What « Lier à un élément existant » offers in [entry]'s details: the active Carnet records of its profile (none read
     * from Health Connect, which are never linked; no result shown inside its report), except the entry itself and those
     * already linked to it either way. Those of the same day first, then the nearest in date, before or after it, then the
     * undated ones; ties most recent first.
     */
    fun relatedCandidates(snapshot: Snapshot, entry: Entry, zone: ZoneId = ZoneId.systemDefault()): List<Entry> {
        val linked = entry.related.toSet() + snapshot.entries.filter { entry.id in it.related }.map { it.id }
        val mine = snapshot.entries.filter { it.profileId == entry.profileId && it.active }
        val nested = mine.filter { it.resource.text("resourceType") == "DiagnosticReport" }.flatMap { referencedResults(snapshot, it) }.map { it.id }.toSet()
        val day = linkDay(entry, zone)
        fun distance(e: Entry): Long = day?.let { d -> linkDay(e, zone)?.let { kotlin.math.abs(ChronoUnit.DAYS.between(d, it)) } } ?: Long.MAX_VALUE
        return mine.filter { it.id != entry.id && isRecord(it) && relatable(it) && it.id !in linked && it.id !in nested }
            .sortedWith(compareBy<Entry> { distance(it) }.thenByDescending { it.date }.thenBy { it.id })
    }

    /**
     * The active Carnet records of [profileId] that an appointment may bring or link (« Apporter un élément du carnet »), except
     * [except] (the appointment itself), most recent first.
     */
    fun carnetRecords(snapshot: Snapshot, profileId: String, except: String?): List<Entry> =
        snapshot.entries.filter { it.profileId == profileId && it.active && it.id != except && isRecord(it) && relatable(it) }
            .sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })

    /** Why a record is worth linking: each reason weighs [weight]; [label] is what the picker shows. */
    data class Reason(val label: String, val weight: Int)

    /** A record « Lier à un élément existant » puts forward, with its [reasons] (strongest first) and their total [score]. */
    data class Suggestion(val entry: Entry, val reasons: List<Reason>) { val score: Int = reasons.sumOf { it.weight } }

    /**
     * What « Lier à un élément existant » suggests first in [entry]'s details, strongest first, at most [limit]: among
     * [relatedCandidates], those that share something with it. A record already linked to one of its links (« Lié à
     * Bilan ») weighs 3 for each shared one; the same day 3, plus 1 for each other record of that day (a visit, its
     * prescription and its lab results come together); within a week 1; the same practitioner 2; a shared dossier 2.
     * Nothing is linked without the user's tap: a shared link is a hint, not a rule (a bilan read by two doctors).
     */
    fun linkSuggestions(snapshot: Snapshot, entry: Entry, zone: ZoneId = ZoneId.systemDefault(), limit: Int = 5): List<Suggestion> {
        val byId = snapshot.entries.associateBy { it.id }
        // Links read both ways, indexed once: a vault can hold thousands of entries.
        val adjacency = mutableMapOf<String, MutableSet<String>>()
        snapshot.entries.forEach { e -> e.related.forEach { o -> adjacency.getOrPut(e.id) { mutableSetOf() } += o; adjacency.getOrPut(o) { mutableSetOf() } += e.id } }
        fun neighbours(id: String): Set<String> = adjacency[id].orEmpty()
        val mine = neighbours(entry.id)
        val dossiers = snapshot.links.filter { it.entryId == entry.id }.map { it.dossierId }.toSet()
        val day = linkDay(entry, zone)
        val candidates = relatedCandidates(snapshot, entry, zone)
        val sameDayCount = candidates.count { day != null && linkDay(it, zone) == day }
        return candidates.mapNotNull { e ->
            val reasons = buildList {
                val shared = if (mine.isEmpty()) emptyList() else neighbours(e.id).intersect(mine).mapNotNull { byId[it] }
                if (shared.isNotEmpty()) add(Reason("Lié à ${shared.first().title.ifBlank { shared.first().category.addLabel }}" +
                    if (shared.size > 1) " et ${shared.size - 1} autre${if (shared.size > 2) "s" else ""}" else "", 3 * shared.size))
                val other = linkDay(e, zone)
                if (day != null && other != null) {
                    val gap = kotlin.math.abs(ChronoUnit.DAYS.between(day, other))
                    if (gap == 0L) add(Reason("Même jour", 3 + (sameDayCount - 1).coerceAtLeast(0)))
                    else if (gap <= 7) add(Reason("À $gap jour${if (gap > 1) "s" else ""}", 1))
                }
                if (entry.practitioner.isNotBlank() && Vocabulary.key(e.practitioner) == Vocabulary.key(entry.practitioner)) add(Reason("Même soignant", 2))
                if (dossiers.isNotEmpty() && snapshot.links.any { it.entryId == e.id && it.dossierId in dossiers }) add(Reason("Même dossier", 2))
            }
            if (reasons.isEmpty()) null else Suggestion(e, reasons.sortedByDescending { it.weight })
        }.filter { it.score >= 3 }.sortedByDescending { it.score }.take(limit)
    }

    /** What a [DateTile] shows for [entry]: day and short month, month and year, the year alone, or « — ». */
    fun dateTile(entry: Entry, zone: ZoneId = ZoneId.systemDefault()): Pair<String, String> {
        val d = entry.date.trim()
        val months = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")
        linkDay(entry, zone)?.let { return it.dayOfMonth.toString() to months[it.monthValue - 1] }
        if (d.length >= 7) d.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 }?.let { return months[it - 1] to d.take(4) }
        if (d.length >= 4 && d.take(4).all(Char::isDigit)) return d.take(4) to ""
        return "—" to ""
    }

    /** How many records each entry is linked to, either way, for the « N liens » of the lists. */
    fun linkCounts(snapshot: Snapshot): Map<String, Int> {
        val pairs = mutableMapOf<String, MutableSet<String>>()
        snapshot.entries.forEach { e -> e.related.forEach { o -> pairs.getOrPut(e.id) { mutableSetOf() } += o; pairs.getOrPut(o) { mutableSetOf() } += e.id } }
        return pairs.mapValues { it.value.size }
    }

    /** Whether [a] and [b] are dated the same day, as read on this device: a linked row then reads « Même jour ». */
    fun sameDay(a: Entry, b: Entry, zone: ZoneId = ZoneId.systemDefault()): Boolean = linkDay(a, zone)?.let { it == linkDay(b, zone) } ?: false

    /**
     * What the form of a [category] record created from [entry]'s details starts with: its day (a month or a year when that
     * is all it has) and its practitioner.
     */
    fun linkedInput(entry: Entry, category: Category, zone: ZoneId = ZoneId.systemDefault()): ClinicalInput =
        ClinicalInput(category, "", linkDay(entry, zone)?.toString() ?: entry.date.trim(), practitioner = entry.practitioner)

    /** The local day of an entry with a full date; a month, a year or no date has none. */
    private fun linkDay(entry: Entry, zone: ZoneId): LocalDate? =
        if (entry.date.trim().length >= 10) Dates.localDateTime(entry.date.trim(), zone)?.toLocalDate() else null

    /** Health Connect type of a measure, also recognised from the LOINC code of imported FHIR observations. */
    fun measureType(entry: Entry): String? = Readings.measureType(entry)

    fun label(type: String): String = measures.firstOrNull { it.type == type }?.label ?: type

    fun instant(entry: Entry): Instant? =
        runCatching { OffsetDateTime.parse(entry.date).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(entry.date) }.getOrNull()
            ?: Dates.parseDay(entry.date)?.atStartOfDay(ZoneId.systemDefault())?.toInstant()

    /**
     * Several apps often write the same reading to Health Connect (a scale app and its companion, for example).
     * Readings of one type at the same minute with the same value are shown once: manual entry first, then FHIR, then
     * Health Connect. The vault keeps every record; this only affects what is displayed.
     */
    fun dedupe(entries: List<Entry>): List<Entry> {
        val rank = mapOf(Source.MANUAL to 0, Source.FHIR to 1, Source.HEALTH_CONNECT to 2)
        return entries.groupBy { e ->
            val minute = instant(e)?.truncatedTo(ChronoUnit.MINUTES)?.toString() ?: e.date
            // Period readings (steps, sleep) are only the same reading when they cover the same period: two step
            // intervals starting within one minute are distinct; overlapping ones are left to dedupeIntervals.
            Triple(measureType(e) ?: "${e.title}|${Clinical.unit(e)}", period(e)?.toString() ?: minute, Clinical.summary(e))
        }.values.map { group -> group.minWith(compareBy<Entry> { rank[it.source] ?: 3 }.thenBy { it.sourceLabel }.thenBy { it.id }) }
    }

    /** Whether the last Health Connect synchronisation ([lastSync], an ISO instant) happened on the current local day. */
    fun syncedToday(lastSync: String, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val at = runCatching { Instant.parse(lastSync) }.getOrNull() ?: runCatching { OffsetDateTime.parse(lastSync).toInstant() }.getOrNull() ?: return false
        return at.atZone(zone).toLocalDate() == today
    }

    /** Start and end of a reading that covers a period (steps, sleep, exercise), or null for a point reading. */
    fun period(entry: Entry): Pair<Instant, Instant>? = Readings.period(entry)

    /**
     * Two apps often record the same walk or night (a watch and the phone, for example), with different boundaries.
     * Among period readings of one type, a reading that mostly overlaps one already kept is dropped: the longer
     * reading wins, then manual entry, FHIR and Health Connect in that order. Point readings are kept as they are.
     */
    fun dedupeIntervals(entries: List<Entry>): List<Entry> = Readings.dedupeIntervals(entries)

    /** Active, deduplicated readings of one measure type for a profile, most recent first. */
    fun series(snapshot: Snapshot, profileId: String, type: String): List<Entry> {
        val readings = dedupe(snapshot.entries.filter { it.profileId == profileId && it.active && measureType(it) == type })
        // A daily summary spans its whole day and leaves out this app's own steps: it stays beside the readings entered by hand instead of hiding them.
        val (daily, others) = readings.partition { it.sourceKey.startsWith("daily:") }
        return (if (type in activityTypes) dedupeIntervals(others) + daily else readings).sortedByDescending { instant(it) ?: Instant.EPOCH }
    }

    /** Daily totals rather than daily means for these types: steps of the day, minutes of sleep or exercise. */
    fun summed(type: String?): Boolean = type in activityTypes

    /** A number written the French way with at most [decimals] decimals and no trailing zeros: 64,2 rather than 64,20. */
    fun number(value: Double, decimals: Int = 2): String =
        java.math.BigDecimal.valueOf(value).setScale(decimals, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

    /** A value written for people: "7 h 32" of sleep, "8 432 pas", otherwise the number and its unit. [bare] drops the unit. */
    fun display(type: String?, value: Double, unit: String = "", bare: Boolean = false, decimals: Int = 2): String = when (type) {
        "SleepSession", "ExerciseSession" -> Math.round(value).let { m -> if (m >= 60) "${m / 60} h ${(m % 60).toString().padStart(2, '0')}" else "$m min" }
        "Steps" -> grouped(value) + if (bare) "" else " pas"
        // Glucose and blood pressure are written in the unit chosen in Réglages; a reading in a unit that does not convert keeps its own.
        "BloodGlucose", "BloodPressure" -> {
            val base = if (unit.isBlank()) value else inAppUnit(type, value, unit)
            if (base == null) { if (bare) number(value, decimals) else "${number(value, decimals)} $unit".trim() }
            else number(MeasureUnits.shown(type, base), maxOf(MeasureUnits.decimals(type) ?: 0, if (MeasureUnits.shown(type, 1.0) == 1.0) decimals else 0)).let { if (bare) it else "$it ${MeasureUnits.unit(type)}" }
        }
        else -> if (bare) number(value, decimals) else "${number(value, decimals)} $unit".trim()
    }

    /** A whole number with French thousands grouping (non-breaking space): "8 432". */
    fun grouped(value: Double): String = "%,d".format(java.util.Locale.FRANCE, Math.round(value)).replace('\u202F', '\u00A0')

    /** Calories of a session: "1 234 kcal". */
    fun kcal(value: Double): String = "${grouped(value)} kcal"

    fun summary(entry: Entry): String {
        val type = measureType(entry)
        val value = Clinical.value(entry)
        val parts = rawValues(entry)
        if (type == "ExerciseSession") exerciseSummary(entry).takeIf { it.isNotBlank() }?.let { return it }
        return when {
            value != null -> display(type, value, Clinical.unit(entry))
            parts.size == 2 -> "${display("BloodPressure", parts[0], bare = true)} / ${display("BloodPressure", parts[1], bare = true)} ${MeasureUnits.unit("BloodPressure")}"
            else -> Clinical.summary(entry)
        }
    }

    /**
     * Minimum and maximum of a day's heart rate, from the health-connect-record extension of a daily summary
     * ({"daily":true,"min":..,"max":..}); null for any other entry or when either is missing.
     */
    fun heartRange(entry: Entry): Pair<Double, Double>? = runCatching {
        val ext = entry.resource.array("extension").mapNotNull { it as? JsonObject }.firstOrNull { it.text("url").endsWith("health-connect-record") } ?: return@runCatching null
        val payload = Json.parseToJsonElement(ext.text("valueString")).jsonObject
        if ((payload["daily"] as? JsonPrimitive)?.booleanOrNull != true) return@runCatching null
        val min = (payload["min"] as? JsonPrimitive)?.doubleOrNull ?: return@runCatching null
        val max = (payload["max"] as? JsonPrimitive)?.doubleOrNull ?: return@runCatching null
        min to max
    }.getOrNull()

    /** Row text of a daily heart-rate summary: « moy. 72 · 54–131 bpm », or « moy. 72 bpm » without its range; whole numbers. */
    fun heartDayText(entry: Entry): String {
        val avg = Clinical.value(entry)?.let { Math.round(it).toString() } ?: return summary(entry)
        val range = heartRange(entry)?.let { (min, max) -> " · ${Math.round(min)}–${Math.round(max)}" }.orEmpty()
        return "moy. $avg$range bpm"
    }

    /** Duration of an exercise session in minutes: the value entered or read, otherwise the length of its period. */
    fun exerciseMinutes(entry: Entry): Double? = Clinical.value(entry) ?: Exercise.details(entry).minutes.takeIf { it > 0 }?.toDouble()

    /** Name of a session: the source app's title, or its type in French when the title is blank or only the generic « Séance d’activité ». */
    fun exerciseName(entry: Entry): String {
        val title = entry.title.trim()
        val generic = title.isBlank() || title.replace('\'', '’').equals(ExerciseTypes.FALLBACK, ignoreCase = true)
        return if (generic) ExerciseTypes.label(Exercise.details(entry).type) else title
    }

    /** "45 min · 312 kcal · 5,2 km": duration, calories and distance of a session, missing parts left out. */
    fun exerciseSummary(entry: Entry): String {
        val d = Exercise.details(entry)
        return listOfNotNull(
            exerciseMinutes(entry)?.let { display("ExerciseSession", it) },
            d.calories?.let { kcal(it) },
            d.distanceMeters?.takeIf { it > 0 }?.let { "${number(it / 1000, 1)} km" },
        ).joinToString(" · ")
    }

    /** Numeric measures and activities that do not map to a known type (imported FHIR observations), grouped by title and unit. */
    fun otherSeries(snapshot: Snapshot, profileId: String): Map<String, List<Entry>> =
        snapshot.entries.filter { it.profileId == profileId && it.active && (it.category == Category.MEASURE || it.category == Category.ACTIVITY) && measureType(it) == null && Clinical.value(it) != null }
            .groupBy { "${it.title}|${Clinical.unit(it)}" }
            .mapValues { (_, list) -> dedupe(list).sortedByDescending { instant(it) ?: Instant.EPOCH } }

    /**
     * Imported measures and activities of no known type that cannot form a numeric series (a text or coded value; numeric
     * ones are in [otherSeries]), most recent first: listed apart in Suivi, so they can still be seen and deleted.
     */
    fun otherObservations(snapshot: Snapshot, profileId: String): List<Entry> =
        snapshot.entries.filter { it.profileId == profileId && it.active && it.category in setOf(Category.MEASURE, Category.ACTIVITY) && measureType(it) == null }
            .filterNot { Clinical.value(it) != null }
            .sortedByDescending { instant(it) ?: Instant.EPOCH }

    /** One result of one report, with the report it comes from. */
    data class LabPoint(val entry: Entry, val result: ResultInput)

    /**
     * Key of an analyte across reports: the catalogue analyte when the unit is of the same kind (so "Glycémie",
     * "glycémie à jeun" and LOINC 1558-6 in g/L are one series), otherwise the LOINC code, otherwise the name and unit.
     */
    fun analyteKey(r: ResultInput): String {
        val known = (if (r.code.isNotBlank()) Vocabulary.analyteByCode(r.code) else null) ?: Vocabulary.analyte(r.name)
        return when {
            known != null && (known.units.any { Units.sameWritten(it, r.unit) } || r.unit.isBlank()) -> "a:" + known.label
            r.code.isNotBlank() -> "loinc:${r.code}|${Units.written(r.unit)}"
            else -> "n:${Vocabulary.key(r.name)}|${Units.written(r.unit)}"
        }
    }
    fun analyteLabel(key: String, points: List<LabPoint>): String = if (key.startsWith("a:")) key.removePrefix("a:") else points.first().result.name

    /** Every result of these lab entries (report results and single observations), grouped by analyte, most recent first. */
    fun labSeries(entries: List<Entry>): Map<String, List<LabPoint>> =
        entries.flatMap { e -> Clinical.results(e).map { LabPoint(e, it) } }.groupBy { analyteKey(it.result) }
            .mapValues { (_, list) -> list.sortedByDescending { instant(it.entry) ?: Instant.EPOCH } }

    /** Results of a report: its contained observations and the separate observations an imported report references. */
    fun reportResults(snapshot: Snapshot, report: Entry): List<ResultInput> =
        Clinical.results(report) + referencedResults(snapshot, report).flatMap { Clinical.results(it) }

    /** What an analyte's chart shows: the results in the latest result's unit, and how many plottable results are in another unit. */
    data class LabPlot(val points: List<LabPoint>, val otherUnit: Int)

    /**
     * Values are never converted: 1 g/L and 100 mg/dL on one line would draw a false trend. The chart and its reference
     * band keep the results in the unit of the latest one ([points] are most recent first); the history still lists all.
     */
    fun labPlot(points: List<LabPoint>): LabPlot {
        val unit = points.firstOrNull()?.result?.unit ?: return LabPlot(emptyList(), 0)
        val (same, other) = points.partition { Units.sameWritten(it.result.unit, unit) }
        return LabPlot(same, other.count { it.result.kind == ResultKind.NUMBER && it.result.comparator.isBlank() && it.result.number() != null })
    }

    /**
     * "2 résultats dans une autre unité ne sont pas sur la courbe.", or null when there is none. Without a curve
     * ([charted] false: fewer than two days in the latest unit), says why there is none.
     */
    fun otherUnitNote(count: Int, charted: Boolean = true): String? = when {
        count <= 0 -> null
        !charted -> "Pas de courbe : ${if (count == 1) "1 résultat est" else "$count résultats sont"} dans une autre unité."
        count == 1 -> "1 résultat dans une autre unité n'est pas sur la courbe."
        else -> "$count résultats dans une autre unité ne sont pas sur la courbe."
    }

    /** One point per day for the numeric results of an analyte (comparators such as "< 0,5" are left out of the chart). */
    fun labChart(points: List<LabPoint>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<Double>>> =
        charted(points, zone).groupBy({ it.first }, { it.second.result.number()!! }).map { (day, list) -> day to listOf(list.average()) }.sortedBy { it.first }

    /**
     * Whether the chart's last point is out of range: one of the results it stands for (the latest charted day) is
     * abnormal. A latest result left out of the chart (« < 1 », no number) does not colour another point.
     */
    fun lastPlottedAlert(points: List<LabPoint>, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val charted = charted(points, zone)
        val day = charted.maxOfOrNull { it.first } ?: return false
        return charted.any { it.first == day && it.second.result.abnormal() }
    }

    /** The results a lab chart draws, with their day: plain numbers (no comparator) that have a date. */
    private fun charted(points: List<LabPoint>, zone: ZoneId): List<Pair<LocalDate, LabPoint>> =
        points.filter { it.result.kind == ResultKind.NUMBER && it.result.comparator.isBlank() && it.result.number() != null }.mapNotNull { p ->
            instant(p.entry)?.atZone(zone)?.toLocalDate()?.let { it to p }
        }

    /**
     * "+ 0,10 g/L par rapport au 5 nov. 2025": change between the two latest numeric results of an analyte, when both
     * are plain numbers in the same unit. [points] are most recent first.
     */
    fun labChange(points: List<LabPoint>): String? {
        val (last, previous) = points.take(2).takeIf { it.size == 2 } ?: return null
        if (listOf(last, previous).any { it.result.kind != ResultKind.NUMBER || it.result.comparator.isNotBlank() } || !Units.sameWritten(last.result.unit, previous.result.unit)) return null
        val delta = (last.result.number() ?: return null) - (previous.result.number() ?: return null)
        val date = Dates.display(previous.entry.date, short = true).substringBefore(" ·")
        if (number(delta, 3) == "0") return "Inchangé par rapport au $date"
        return "${if (delta > 0) "+" else "−"} ${number(kotlin.math.abs(delta), 3)} ${last.result.unit}".trim() + " par rapport au $date"
    }

    /**
     * Imported reports often reference separate observations instead of containing them. Those observations are
     * shown inside their report rather than as loose records.
     */
    fun referencedResults(snapshot: Snapshot, report: Entry): List<Entry> {
        val refs = report.resource.array("result").mapNotNull { (it as? JsonObject)?.text("reference") }.filterNot { it.startsWith("#") }.toSet()
        if (refs.isEmpty()) return emptyList()
        return snapshot.entries.filter { it.profileId == report.profileId && it.id != report.id && (it.sourceKey in refs || "${it.resource.text("resourceType")}/${it.id}" in refs) }
    }

    /**
     * Names of the measurements already entered in the profile's exams, offered when naming a new one: most used first,
     * ties most recent first. Accents and case do not make two names; the most recent spelling is kept.
     */
    fun examMeasureNames(snapshot: Snapshot, profileId: String): List<String> =
        snapshot.entries.filter { it.profileId == profileId && it.active && it.category == Category.EXAM }.sortedByDescending { it.date }
            .flatMap { e -> Clinical.results(e).map { it.name.trim() } }.filter { Vocabulary.key(it).isNotEmpty() }
            .groupBy { Vocabulary.key(it) }.values.sortedByDescending { it.size }.map { it.first() }

    fun records(snapshot: Snapshot, profileId: String, category: Category): List<Entry> {
        val list = snapshot.entries.filter { it.profileId == profileId && it.active && it.category == category }
        val nested = if (category == Category.LAB || category == Category.EXAM) list.filter { it.resource.text("resourceType") == "DiagnosticReport" }.flatMap { referencedResults(snapshot, it) }.map { it.id }.toSet() else emptySet()
        return list.filterNot { it.id in nested }.sortedByDescending { it.date }
    }

    /** Records of the first group of a category ("Actives", "En cours", "Actuels"): what a carer asks first. */
    fun current(snapshot: Snapshot, profileId: String, category: Category): List<Entry> {
        val first = groupOrder(category)?.first() ?: return emptyList()
        return records(snapshot, profileId, category).filter { group(it) == first }
    }

    /**
     * The most recent lab report with results, when some of them are out of range, and how many. An older abnormal
     * report is no longer flagged once a newer report exists. An imported report's results include its separate
     * referenced observations, as on its details screen.
     */
    fun latestAbnormalReport(snapshot: Snapshot, profileId: String): Pair<Entry, Int>? {
        val (last, found) = records(snapshot, profileId, Category.LAB).asSequence().map { it to reportResults(snapshot, it) }.firstOrNull { it.second.isNotEmpty() } ?: return null
        val abnormal = found.count { it.abnormal() }
        return if (abnormal > 0) last to abnormal else null
    }

    /**
     * The "Historique" view: every medical record of a profile (vaccines, consultations, reports, documents…), most
     * recent first, grouped by year. Records without a date come last. [category] narrows it to one kind. With [today], the
     * appointments still to come are left out: they have their own group on top (rule 49, see [upcoming]).
     */
    fun timeline(snapshot: Snapshot, profileId: String, category: Category? = null, today: LocalDate? = null, zone: ZoneId = ZoneId.systemDefault(), now: java.time.ZonedDateTime? = null): List<Pair<String, List<Entry>>> =
        recordCategories.filter { category == null || it == category }.flatMap { records(snapshot, profileId, it) }
            .filter { today == null || !Appointments.isUpcoming(it, today, zone, now) }
            .sortedWith(compareByDescending<Entry> { it.date.take(10) }.thenBy { it.title }.thenBy { it.id })
            .groupBy { it.date.take(4).ifBlank { "Sans date" } }.toList()

    /**
     * The "Historique" view in blocks: the records of one day linked to each other (either way, directly or through other
     * records of that day) make one block; a record linked to nothing that day is a block of its own. A month or a year is
     * not a day: such a record is never grouped. The block's head comes first ([headOrder]), and the block sits in the year
     * list where its head would in [timeline]. With [category], every record is shown alone.
     */
    fun timelineBlocks(snapshot: Snapshot, profileId: String, category: Category? = null, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate? = null, now: java.time.ZonedDateTime? = null): List<Pair<String, List<List<Entry>>>> {
        val years = timeline(snapshot, profileId, category, today, zone, now)
        if (category != null) return years.map { (year, list) -> year to list.map { listOf(it) } }
        val shown = years.flatMap { it.second }
        val days = shown.associate { it.id to linkDay(it, zone) }
        val links = mutableMapOf<String, MutableSet<String>>()
        shown.forEach { e ->
            e.related.filter { it != e.id && days[e.id] != null && days[it] == days[e.id] }.forEach { other ->
                links.getOrPut(e.id) { mutableSetOf() } += other
                links.getOrPut(other) { mutableSetOf() } += e.id
            }
        }
        val byId = shown.associateBy { it.id }
        val placed = mutableSetOf<String>()
        val blocks = shown.mapNotNull { start ->
            if (!placed.add(start.id)) return@mapNotNull null
            val block = mutableListOf(start)
            var i = 0
            while (i < block.size) {
                links[block[i].id].orEmpty().filter { placed.add(it) }.forEach { block += byId.getValue(it) }
                i++
            }
            block.sortedWith(headOrder(zone))
        }
        val position = shown.withIndex().associate { (i, e) -> e.id to i }
        return blocks.sortedBy { position.getValue(it.first().id) }.groupBy { it.first().date.take(4).ifBlank { "Sans date" } }.toList()
    }

    /**
     * Order within a block of one day: the consultation, else the earliest time (a record with a day only after the timed
     * ones), then the category order, then the id. Nothing stored changes it, so a block does not reorder after an edit.
     */
    private fun headOrder(zone: ZoneId): Comparator<Entry> =
        compareBy<Entry> { it.category != Category.CONSULTATION }
            .thenBy(nullsLast()) { e -> e.date.trim().takeIf { it.length > 10 }?.let { Dates.localDateTime(it, zone)?.toLocalTime() } }
            .thenBy { it.category.ordinal }.thenBy { it.id }

    /** Fractions (0 to 1) of a range bar: where the reference range starts and ends, and where the value sits. */
    data class RangePosition(val bandStart: Float, val bandEnd: Float, val value: Float)

    /**
     * Places a numeric result against its reference range, leaving room on both sides so a value outside the range
     * stays visible. With only an upper bound the scale starts at zero; with only a lower bound it extends above it.
     * Null when there is no number, no usable range or a comparator ("< 0,5" has no position).
     */
    fun rangePosition(r: ResultInput): RangePosition? {
        if (r.kind != ResultKind.NUMBER || r.comparator.isNotBlank()) return null
        val v = r.number() ?: return null
        val lo = r.low.replace(',', '.').toDoubleOrNull(); val hi = r.high.replace(',', '.').toDoubleOrNull()
        val (min, max) = when {
            lo != null && hi != null && hi > lo -> (lo - (hi - lo) * 0.6) to (hi + (hi - lo) * 0.6)
            lo == null && hi != null && hi > 0 -> 0.0 to hi * 1.5
            lo != null && hi == null && lo > 0 -> lo * 0.5 to lo * 2.0
            else -> return null
        }
        fun at(x: Double) = ((x - min) / (max - min)).coerceIn(0.0, 1.0).toFloat()
        return RangePosition(at(lo ?: min), at(hi ?: max), at(v))
    }

    /**
     * The group « À venir » of a dated list (rule 49): the appointments of [profileId] still to come on [today] at [now], soonest first,
     * when [category] is null (the whole Historique) or the consultations; none otherwise.
     */
    fun upcoming(snapshot: Snapshot, profileId: String, category: Category?, today: LocalDate, zone: ZoneId = ZoneId.systemDefault(), now: java.time.ZonedDateTime? = null): List<Entry> =
        if (category == null || category == Category.CONSULTATION) Appointments.upcoming(snapshot, profileId, today, zone, now) else emptyList()

    /** The heading of the group « À venir » in [listGroups]: always first, whatever the sort. */
    const val UPCOMING = "À venir"

    /** Heading under which a record is listed: current or past for treatments, allergies and history; the year otherwise. */
    fun group(entry: Entry): String {
        val d = Clinical.details(entry)
        return when (entry.category) {
            Category.TREATMENT -> if (d["status"] in setOf("completed", "stopped")) "Terminés ou arrêtés" else "En cours"
            Category.ALLERGY -> if (d["clinicalStatus"] in setOf("inactive", "resolved")) "Anciennes" else "Actives"
            Category.CONDITION -> if (d["clinicalStatus"] in setOf("inactive", "resolved")) "Passés" else "Actuels"
            // A family history has no date of its own: it is listed under the family member.
            Category.FAMILY -> Vocabulary.familyMembers.find { it.code == d["relationship"] }?.label ?: "Autre membre de la famille"
            // The year as read on this device, as the date tile shows it: 2026-12-31T23:30Z is 2027 in Paris.
            else -> linkDay(entry, ZoneId.systemDefault())?.year?.toString() ?: entry.date.take(4).ifBlank { "Sans date" }
        }
    }
    /** The order of a category's list (mockup « Liste d'une rubrique », rule 20). */
    enum class RecordSort(val label: String) { RECENT("Plus récentes"), OLDEST("Plus anciennes"), PRACTITIONER("Par soignant") }

    /** The practitioners named in [records], most frequent first, each once (« Dr Martin » and « docteur martin » are one). */
    fun practitioners(records: List<Entry>): List<String> = records.filter { it.practitioner.isNotBlank() }.groupBy { Vocabulary.key(it.practitioner) }
        .values.sortedWith(compareByDescending<List<Entry>> { it.size }.thenBy { Vocabulary.key(it.first().practitioner) }).map { it.first().practitioner.trim() }

    /**
     * The groups of a category's list once searched, filtered and sorted: [query] looks in the title, practitioner, details and
     * notes; [practitioner] keeps that practitioner's records; [withPdf] those with a document. By date, the groups are the
     * category's ([group]); by practitioner, one group per name, « Sans soignant » last, most recent first inside. With [today],
     * the appointments still to come once filtered make a first group [UPCOMING], soonest first whatever the sort, and the
     * other groups only count the past (rule 49).
     */
    fun listGroups(records: List<Entry>, category: Category, query: String = "", practitioner: String? = null, withPdf: Boolean = false,
                   sort: RecordSort = RecordSort.RECENT, today: LocalDate? = null, zone: ZoneId = ZoneId.systemDefault(), now: java.time.ZonedDateTime? = null): List<Pair<String, List<Entry>>> {
        val words = Vocabulary.key(query).split(" ").filter { it.isNotEmpty() }
        val kept = records.filter { e ->
            (practitioner == null || Vocabulary.key(e.practitioner) == Vocabulary.key(practitioner)) && (!withPdf || e.attachmentIds.isNotEmpty()) &&
                (words.isEmpty() || Vocabulary.key(Clinical.searchText(e) + " " + subtitle(e)).let { text -> words.all { it in text } })
        }
        val (soon, past) = if (today == null) emptyList<Entry>() to kept else Appointments.splitUpcoming(kept, today, zone, now)
        val pinned = if (soon.isEmpty()) emptyList() else listOf(UPCOMING to soon)
        val recent = past.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
        return pinned + when (sort) {
            RecordSort.PRACTITIONER -> recent.groupBy { Vocabulary.key(it.practitioner) }.entries
                .sortedWith(compareBy<Map.Entry<String, List<Entry>>> { it.key.isEmpty() }.thenBy { it.key })
                .map { (key, list) -> (if (key.isEmpty()) "Sans soignant" else list.first().practitioner.trim()) to list }
            else -> {
                val order = groupOrder(category)
                val list = if (sort == RecordSort.OLDEST) recent.reversed() else recent
                val groups = list.groupBy(::group).entries.toList()
                (if (order != null) groups.sortedBy { order.indexOf(it.key) } else groups).map { it.key to it.value }
            }
        }
    }

    fun groupOrder(category: Category): List<String>? = when (category) {
        Category.TREATMENT -> listOf("En cours", "Terminés ou arrêtés")
        Category.ALLERGY -> listOf("Actives", "Anciennes")
        Category.CONDITION -> listOf("Actuels", "Passés")
        Category.FAMILY -> Vocabulary.familyMembers.map { it.label }
        else -> null
    }

    /** "Rappel 8:00 · 20:00" for a treatment « En cours » with a reminder and times; null otherwise. */
    private fun reminderLine(d: Map<String, String>): String? {
        val times = d["times"].orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.sorted()
        return if (d["status"] == "active" && d["reminder"] in setOf("on", "named") && times.isNotEmpty()) "Rappel ${times.joinToString(" · ", transform = Hours::text)}" else null
    }

    /** The one or two details worth showing in a list, under the title. */
    fun subtitle(entry: Entry): String {
        val d = Clinical.details(entry)
        fun label(key: String) = Vocabulary.fields(entry.category).find { it.key == key }?.let { spec -> d[key]?.let(spec::display) }
        val parts = when (entry.category) {
            Category.CONSULTATION -> listOf(d["specialty"], label("setting").takeIf { d["setting"] != "AMB" }, d["reason"])
            Category.TREATMENT -> listOf(d["dose"], d["frequency"], label("status").takeIf { d["status"] != "active" }, reminderLine(d))
            // Several medications are counted (the title names them); a single one shows its dose, frequency and duration.
            Category.PRESCRIPTION -> Prescriptions.lines(entry).let { lines ->
                if (lines.size > 1) listOf("${lines.size} médicaments") else lines.flatMap { listOf(it.dose, it.frequency, it.duration) }
            }
            Category.ALLERGY -> listOf(label("allergyCategory"), d["reaction"], "Gravité élevée".takeIf { d["criticality"] == "high" })
            // A bare number reads « Dose 2 » rather than « 2 ».
            Category.VACCINE -> listOf(d["doseNumber"]?.let { n -> if (n.all(Char::isDigit)) "Dose $n" else n })
            Category.CONDITION -> listOf(label("conditionKind").takeIf { d["conditionKind"] != "disease" }, label("clinicalStatus").takeIf { d["clinicalStatus"] != "active" })
            Category.FAMILY -> listOf(label("relationship"), familyAge(d["onsetAge"].orEmpty()), "Décès lié".takeIf { d["deceased"] == "yes" })
            Category.EXAM -> listOf(d["examType"])
            Category.LAB -> Clinical.results(entry).count { it.abnormal() }.let { n -> listOf(if (n > 0) "$n hors normes" else null) }
            else -> emptyList()
        }
        // A part that only repeats the title (« Endocrinologie » for a visit named so) is left out.
        return parts.filterNotNull().filter { it.isNotBlank() && Vocabulary.key(it) != Vocabulary.key(entry.title) }.joinToString(" · ")
    }

    /** « à 52 ans » for an age typed as a number, the text as written otherwise (« vers 60 ans »); blank without one. */
    fun familyAge(age: String): String = age.trim().let { if (it.toIntOrNull() != null) "à $it ans" else it }

    /** Body mass index from the latest weight and height, or null if either is missing. */
    fun bmi(weightKg: Double?, heightCm: Double?): Double? {
        if (weightKg == null || heightCm == null || heightCm < 30) return null
        val m = heightCm / 100.0
        return weightKg / (m * m)
    }

    private fun unitKey(unit: String) = unit.filterNot { it.isWhitespace() }.lowercase()

    /** A weight in kilograms, from kg, g or pounds (lb, lbs, UCUM [lb_av]); null for any other unit. */
    fun kilograms(value: Double, unit: String): Double? = when (unitKey(unit)) {
        "kg" -> value; "g" -> value / 1000.0; "lb", "lbs", "[lb_av]" -> value * 0.45359237
        else -> null
    }

    /** A height in centimetres, from cm, m or inches (in, UCUM [in_i]); null for any other unit. */
    fun centimetres(value: Double, unit: String): Double? = when (unitKey(unit)) {
        "cm" -> value; "m" -> value * 100.0; "mm" -> value / 10.0; "in", "[in_i]" -> value * 2.54
        else -> null
    }

    /**
     * BMI from the latest weight and height readings. Imported readings keep their own unit: only units that convert
     * without doubt are used (the written unit, else the UCUM code); with any other unit there is no BMI.
     */
    fun bmiFrom(weight: Entry?, height: Entry?): Double? = bmi(weight?.let(::kilograms), height?.let(::centimetres))

    /** A weight reading in kilograms, from its written unit or else its UCUM code; null for any other unit. */
    fun kilograms(entry: Entry): Double? = Clinical.value(entry)?.let { v -> quantityUnits(entry).firstNotNullOfOrNull { kilograms(v, it) } }
    /** A height reading in centimetres, from its written unit or else its UCUM code; null for any other unit. */
    fun centimetres(entry: Entry): Double? = Clinical.value(entry)?.let { v -> quantityUnits(entry).firstNotNullOfOrNull { centimetres(v, it) } }
    private fun quantityUnits(e: Entry) = listOf(Clinical.unit(e), e.resource.obj("valueQuantity").text("code"))

    fun bmiLabel(bmi: Double): String = when {
        bmi < 18.5 -> "Insuffisance pondérale"
        bmi < 25 -> "Corpulence normale"
        bmi < 30 -> "Surpoids"
        else -> "Obésité"
    }

    /** Numeric values of a reading as recorded, in its own unit: one value, or systolic and diastolic for blood pressure. */
    private fun rawValues(entry: Entry): List<Double> = quantities(entry).mapNotNull { it.text("value").toDoubleOrNull() }
    private fun quantities(entry: Entry): List<JsonObject> = (entry.resource["valueQuantity"] as? JsonObject)?.let { listOf(it) }
        ?: Clinical.componentQuantities(entry)

    /**
     * Numeric values of a reading in the app's unit for its type (what charts and statistics use): converted when the
     * unit is unambiguous, empty when a value is in a unit that cannot be converted. Imported readings keep their own
     * unit in the vault and in their own line.
     */
    fun values(entry: Entry): List<Double> {
        val type = measureType(entry)
        val values = quantities(entry).map { q -> q.text("value").toDoubleOrNull()?.let { v -> listOf(q.text("unit"), q.text("code")).firstNotNullOfOrNull { inAppUnit(type, v, it) } } }
        return if (values.any { it == null }) emptyList() else values.filterNotNull()
    }

    /** Whether a reading is already in the app's unit for its type: its values need no conversion (and none is missing). */
    fun inAppUnitAsIs(entry: Entry): Boolean = values(entry).let { it.isNotEmpty() && it == rawValues(entry) }

    /** Readings that have a value but in a unit that cannot be converted: they are not charted nor counted in statistics. */
    fun unplotted(entries: List<Entry>): Int = entries.count { rawValues(it).isNotEmpty() && values(it).isEmpty() }

    /** "2 mesures dans une autre unité ne sont ni sur la courbe ni dans les statistiques.", or null when there is none. */
    fun unplottedNote(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> "1 mesure dans une autre unité n'est ni sur la courbe ni dans les statistiques."
        else -> "$count mesures dans une autre unité ne sont ni sur la courbe ni dans les statistiques."
    }

    /**
     * A value of a [type] of measure in the app's unit for that type (kg, cm, °C, mg/dL, bpm, %, mmHg, pas, minutes), from
     * a unit that converts without doubt (the written unit or its UCUM code); null for any other unit. Types the app does
     * not know ([type] null) keep their value: they are grouped by unit.
     */
    fun inAppUnit(type: String?, value: Double, unit: String): Double? {
        val u = unitKey(unit)
        return when (type) {
            null -> value
            "Weight" -> kilograms(value, unit)
            "Height", "HeadCircumference" -> centimetres(value, unit)
            "BodyTemperature" -> when (u) { "°c", "cel", "c", "degc" -> value; "°f", "[degf]", "f", "degf" -> (value - 32) * 5 / 9; else -> null }
            // Glucose only: mmol/L converts with its molar mass (180,16 g/mol).
            "BloodGlucose" -> when (u) { "mg/dl" -> value; "g/l" -> value * 100; "mmol/l" -> value * 18.016; else -> null }
            "HeartRate" -> value.takeIf { u in setOf("bpm", "/min", "1/min", "{beats}/min", "beats/min", "beats/minute", "battements/min") }
            "OxygenSaturation" -> value.takeIf { u == "%" }
            "BloodPressure" -> value.takeIf { u in setOf("mmhg", "mm[hg]") }
            "Steps" -> value.takeIf { u in setOf("", "pas", "{steps}", "steps", "{step}") }
            "SleepSession", "ExerciseSession" -> when (u) { "min" -> value; "h" -> value * 60; "s" -> value / 60; else -> null }
            else -> null
        }
    }

    /** The day a reading counts for in daily points and totals. A night counts for the day you wake up. */
    fun day(entry: Entry, zone: ZoneId = ZoneId.systemDefault()): LocalDate? =
        ((if (measureType(entry) == "SleepSession") period(entry)?.second else null) ?: instant(entry))?.atZone(zone)?.toLocalDate()

    /** The readings behind one daily point or total, most recent first. */
    fun dayEntries(entries: List<Entry>, day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Entry> =
        entries.filter { day(it, zone) == day }.sortedByDescending { instant(it) ?: Instant.EPOCH }

    /**
     * Days with a reading entered by hand or imported from a file (anything but Health Connect, which the carnet does not
     * own): their total opens on its readings, so that a wrong count can be corrected or removed.
     */
    fun editableDays(entries: List<Entry>, zone: ZoneId = ZoneId.systemDefault()): Set<LocalDate> =
        entries.filter { it.source != Source.HEALTH_CONNECT }.mapNotNull { day(it, zone) }.toSet()

    /** One point per day (mean of the day's readings, or their total with [sum]), so dense series such as watch heart rate stay readable. */
    fun chartPoints(entries: List<Entry>, zone: ZoneId = ZoneId.systemDefault(), sum: Boolean = false): List<Pair<LocalDate, List<Double>>> {
        val points = entries.mapNotNull { e ->
            val v = values(e).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            (day(e, zone) ?: return@mapNotNull null) to v
        }
        val width = points.minOfOrNull { it.second.size } ?: return emptyList()
        return points.groupBy { it.first }.map { (day, list) -> day to (0 until width).map { i -> list.map { it.second[i] }.let { v -> if (sum) v.sum() else v.average() } } }.sortedBy { it.first }
    }
}
