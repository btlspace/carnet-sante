package fr.carnetsante.ui

import fr.carnetsante.core.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    val bodyTypes = listOf("Weight", "Height")
    val activityTypes = listOf("Steps", "SleepSession", "ExerciseSession")

    /**
     * Medical record categories, in the order shown on the Carnet screen. Measures and activity live elsewhere.
     * "Profil médical" is what a doctor asks first (allergies, history, current treatments, vaccines); then what
     * happens over time (consultations and their results); then documents that fit nowhere else.
     */
    val profileCategories = listOf(Category.ALLERGY, Category.CONDITION, Category.TREATMENT, Category.VACCINE)
    val careCategories = listOf(Category.CONSULTATION, Category.LAB, Category.EXAM, Category.PRESCRIPTION)
    val recordCategories = profileCategories + careCategories + Category.DOCUMENT + Category.OTHER
    /** "L'essentiel" at the top of the record: what a carer asks first, most critical first. */
    val essentialCategories = listOf(Category.ALLERGY, Category.TREATMENT, Category.CONDITION)
    /** Categories browsed from the grid below it. */
    val browseCategories = listOf(Category.CONSULTATION, Category.LAB, Category.EXAM, Category.VACCINE, Category.PRESCRIPTION, Category.DOCUMENT)
    /** Categories offered in the "add" sheet (documents come from a PDF). */
    val addableCategories = profileCategories + careCategories

    fun isRecord(entry: Entry): Boolean = entry.category in recordCategories

    /** Health Connect type of a measure, also recognised from the LOINC code of imported FHIR observations. */
    fun measureType(entry: Entry): String? {
        if (entry.healthType.isNotBlank()) return entry.healthType
        if (entry.category != Category.MEASURE && entry.category != Category.ACTIVITY) return null
        val code = runCatching { ((entry.resource["code"] as JsonObject)["coding"] as kotlinx.serialization.json.JsonArray).firstNotNullOf { (it as JsonObject)["code"]?.jsonPrimitive?.content } }.getOrNull()
        val measure = measures.firstOrNull { it.code == code } ?: return null
        // Values are never converted: an imported weight in pounds is not part of the kg series (it is listed with
        // the other imported measures, under its own unit).
        val unit = Clinical.unit(entry).trim()
        return measure.type.takeIf { unit.isEmpty() || unit == measure.unit || unit == measure.ucum }
    }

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
    fun period(entry: Entry): Pair<Instant, Instant>? {
        val p = entry.resource["effectivePeriod"] as? JsonObject ?: return null
        val start = p["start"]?.jsonPrimitive?.content?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() ?: runCatching { Instant.parse(it) }.getOrNull() }
        val end = p["end"]?.jsonPrimitive?.content?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() ?: runCatching { Instant.parse(it) }.getOrNull() }
        return if (start != null && end != null && end > start) start to end else null
    }

    /**
     * Two apps often record the same walk or night (a watch and the phone, for example), with different boundaries.
     * Among period readings of one type, a reading that mostly overlaps one already kept is dropped: the longer
     * reading wins, then manual entry, FHIR and Health Connect in that order. Point readings are kept as they are.
     */
    fun dedupeIntervals(entries: List<Entry>): List<Entry> {
        val rank = mapOf(Source.MANUAL to 0, Source.FHIR to 1, Source.HEALTH_CONNECT to 2)
        val spans = entries.mapNotNull { e -> period(e)?.let { (s, t) -> Triple(e, s.toEpochMilli(), t.toEpochMilli()) } }
        val points = entries.filter { period(it) == null }
        val chosen = java.util.TreeMap<Long, MutableList<Long>>()
        var longest = 0L
        val kept = spans.sortedWith(compareBy<Triple<Entry, Long, Long>> { it.second - it.third }.thenBy { rank[it.first.source] ?: 3 }.thenBy { it.first.sourceLabel }.thenBy { it.first.id })
            .filter { (_, s, t) ->
                val length = t - s
                val clash = chosen.subMap(s - longest, true, t, false).any { (a, ends) -> ends.any { b -> (minOf(t, b) - maxOf(s, a)) * 2 > length } }
                if (!clash) { chosen.getOrPut(s) { mutableListOf() } += t; longest = maxOf(longest, length) }
                !clash
            }.map { it.first }
        return kept + points
    }

    /** Active, deduplicated readings of one measure type for a profile, most recent first. */
    fun series(snapshot: Snapshot, profileId: String, type: String): List<Entry> {
        val readings = dedupe(snapshot.entries.filter { it.profileId == profileId && it.active && measureType(it) == type })
        return (if (type in activityTypes) dedupeIntervals(readings) else readings).sortedByDescending { instant(it) ?: Instant.EPOCH }
    }

    /** Daily totals rather than daily means for these types: steps of the day, minutes of sleep or exercise. */
    fun summed(type: String?): Boolean = type in activityTypes

    /** A number written the French way with at most [decimals] decimals and no trailing zeros: 64,2 rather than 64,20. */
    fun number(value: Double, decimals: Int = 2): String =
        java.math.BigDecimal.valueOf(value).setScale(decimals, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

    /** A value written for people: "7 h 32" of sleep, "8 432 pas", otherwise the number and its unit. [bare] drops the unit. */
    fun display(type: String?, value: Double, unit: String = "", bare: Boolean = false, decimals: Int = 2): String = when (type) {
        "SleepSession", "ExerciseSession" -> Math.round(value).let { m -> if (m >= 60) "${m / 60} h ${(m % 60).toString().padStart(2, '0')}" else "$m min" }
        "Steps" -> "%,d".format(java.util.Locale.FRANCE, Math.round(value)).replace('\u202F', '\u00A0') + if (bare) "" else " pas"
        else -> if (bare) number(value, decimals) else "${number(value, decimals)} $unit".trim()
    }

    fun summary(entry: Entry): String {
        val type = measureType(entry)
        val value = Clinical.value(entry)
        val parts = values(entry)
        return when {
            value != null -> display(type, value, Clinical.unit(entry))
            parts.size == 2 -> "${number(parts[0])} / ${number(parts[1])} mmHg"
            else -> Clinical.summary(entry)
        }
    }

    /**
     * Measures that do not map to a known type (imported FHIR observations), grouped by title and unit. Observations
     * without a number (a smoking status) are listed too: this is the only place where they can be opened or deleted.
     */
    fun otherSeries(snapshot: Snapshot, profileId: String): Map<String, List<Entry>> =
        snapshot.entries.filter { it.profileId == profileId && it.active && (it.category == Category.MEASURE || it.category == Category.ACTIVITY) && measureType(it) == null }
            .groupBy { "${it.title}|${Clinical.unit(it)}" }
            .mapValues { (_, list) -> dedupe(list).sortedByDescending { instant(it) ?: Instant.EPOCH } }

    /** One result of one report, with the report it comes from. */
    data class LabPoint(val entry: Entry, val result: ResultInput)

    /**
     * Key of an analyte across reports: the catalogue analyte when the unit is of the same kind (so "Glycémie",
     * "glycémie à jeun" and LOINC 1558-6 in g/L are one series), otherwise the LOINC code, otherwise the name and unit.
     */
    fun analyteKey(r: ResultInput): String {
        val known = (if (r.code.isNotBlank()) Vocabulary.analyteByCode(r.code) else null) ?: Vocabulary.analyte(r.name)
        return when {
            known != null && (r.unit.trim() in known.units || r.unit.isBlank()) -> "a:" + known.label
            r.code.isNotBlank() -> "loinc:${r.code}|${r.unit.trim()}"
            else -> "n:${Vocabulary.key(r.name)}|${r.unit.trim()}"
        }
    }
    fun analyteLabel(key: String, points: List<LabPoint>): String =
        if (!key.startsWith("a:")) points.first().result.name
        else key.removePrefix("a:").substringBefore('|') + key.substringAfter('|', "").let { if (it.isBlank()) "" else " ($it)" }

    /** Every result of these lab entries (report results and single observations), grouped by analyte, most recent first. */
    fun labSeries(entries: List<Entry>): Map<String, List<LabPoint>> =
        labSeriesOf(entries.flatMap { e -> Clinical.results(e).map { LabPoint(e, it) } })

    /**
     * Values are never converted, so an analyte reported in several units (glycémie in g/L and in mg/dL) gives one
     * series per unit, keyed "a:Glycémie à jeun|mg/dL": 1 g/L and 100 mg/dL must not share a chart or a change.
     */
    private fun labSeriesOf(points: List<LabPoint>): Map<String, List<LabPoint>> =
        points.groupBy { analyteKey(it.result) }.flatMap { (key, list) ->
            val units = list.map { it.result.unit.trim() }.filter { it.isNotEmpty() }.distinct()
            if (units.size < 2) listOf(key to list)
            else list.groupBy { it.result.unit.trim() }.map { (unit, sub) -> "$key|$unit" to sub }
        }.toMap().mapValues { (_, list) -> list.sortedByDescending { instant(it.entry) ?: Instant.EPOCH } }

    /** Results of a report: its contained observations, or the separate observations an imported report references. */
    fun reportResults(snapshot: Snapshot, report: Entry): List<ResultInput> =
        Clinical.results(report).ifEmpty { referencedResults(snapshot, report).flatMap { Clinical.results(it) } }

    /** Weight in kg and height in cm of a body measure, whatever unit an imported observation uses; null when unknown. */
    fun kilograms(entry: Entry): Double? = Clinical.value(entry)?.let { v ->
        when (Clinical.unit(entry).trim().lowercase()) { "", "kg" -> v; "g" -> v / 1000; "lb", "lbs", "[lb_av]" -> v * 0.45359237; else -> null }
    }
    fun centimetres(entry: Entry): Double? = Clinical.value(entry)?.let { v ->
        when (Clinical.unit(entry).trim().lowercase()) { "", "cm" -> v; "m" -> v * 100; "mm" -> v / 10; "in", "[in_i]" -> v * 2.54; else -> null }
    }

    /** One point per day for the numeric results of an analyte (comparators such as "< 0,5" are left out of the chart). */
    fun labChart(points: List<LabPoint>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<Double>>> =
        points.filter { it.result.kind == ResultKind.NUMBER && it.result.comparator.isBlank() }.mapNotNull { p ->
            val v = p.result.number() ?: return@mapNotNull null
            val day = instant(p.entry)?.atZone(zone)?.toLocalDate() ?: return@mapNotNull null
            day to v
        }.groupBy { it.first }.map { (day, list) -> day to listOf(list.map { it.second }.average()) }.sortedBy { it.first }

    /**
     * "+ 0,10 g/L par rapport au 5 nov. 2025": change between the two latest numeric results of an analyte, when both
     * are plain numbers in the same unit. [points] are most recent first.
     */
    fun labChange(points: List<LabPoint>): String? {
        val (last, previous) = points.take(2).takeIf { it.size == 2 } ?: return null
        if (listOf(last, previous).any { it.result.kind != ResultKind.NUMBER || it.result.comparator.isNotBlank() } || last.result.unit.trim() != previous.result.unit.trim()) return null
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
     * report is no longer flagged once a newer report exists.
     */
    fun latestAbnormalReport(snapshot: Snapshot, profileId: String): Pair<Entry, Int>? {
        val last = records(snapshot, profileId, Category.LAB).firstOrNull { reportResults(snapshot, it).isNotEmpty() } ?: return null
        val abnormal = reportResults(snapshot, last).count { it.abnormal() }
        return if (abnormal > 0) last to abnormal else null
    }

    /**
     * The "Historique" view: every medical record of a profile (vaccines, consultations, reports, documents…), most
     * recent first, grouped by year. Records without a date come last. [category] narrows it to one kind.
     */
    fun timeline(snapshot: Snapshot, profileId: String, category: Category? = null): List<Pair<String, List<Entry>>> =
        recordCategories.filter { category == null || it == category }.flatMap { records(snapshot, profileId, it) }
            .sortedWith(compareByDescending<Entry> { it.date.take(10) }.thenBy { it.title }.thenBy { it.id })
            .groupBy { it.date.take(4).ifBlank { "Sans date" } }.toList()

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

    /** Heading under which a record is listed: current or past for treatments, allergies and history; the year otherwise. */
    fun group(entry: Entry): String {
        val d = Clinical.details(entry)
        return when (entry.category) {
            Category.TREATMENT -> if (d["status"] in setOf("completed", "stopped")) "Terminés ou arrêtés" else "En cours"
            Category.ALLERGY -> if (d["clinicalStatus"] in setOf("inactive", "resolved")) "Anciennes" else "Actives"
            Category.CONDITION -> if (d["clinicalStatus"] in setOf("inactive", "resolved")) "Passés" else "Actuels"
            else -> entry.date.take(4).ifBlank { "Sans date" }
        }
    }
    fun groupOrder(category: Category): List<String>? = when (category) {
        Category.TREATMENT -> listOf("En cours", "Terminés ou arrêtés")
        Category.ALLERGY -> listOf("Actives", "Anciennes")
        Category.CONDITION -> listOf("Actuels", "Passés")
        else -> null
    }

    /** The one or two details worth showing in a list, under the title. */
    fun subtitle(entry: Entry): String {
        val d = Clinical.details(entry)
        fun label(key: String) = Vocabulary.fields(entry.category).find { it.key == key }?.let { spec -> d[key]?.let(spec::display) }
        val parts = when (entry.category) {
            Category.CONSULTATION -> listOf(d["specialty"], label("setting").takeIf { d["setting"] != "AMB" }, d["reason"])
            Category.TREATMENT -> listOf(d["dose"], d["frequency"], label("status").takeIf { d["status"] != "active" })
            Category.PRESCRIPTION -> listOf(d["posology"])
            Category.ALLERGY -> listOf(label("allergyCategory"), d["reaction"], "Gravité élevée".takeIf { d["criticality"] == "high" })
            Category.VACCINE -> listOf(d["doseNumber"])
            Category.CONDITION -> listOf(label("conditionKind").takeIf { d["conditionKind"] != "disease" }, label("clinicalStatus").takeIf { d["clinicalStatus"] != "active" })
            Category.EXAM -> listOf(d["examType"])
            Category.LAB -> Clinical.results(entry).count { it.abnormal() }.let { n -> listOf(if (n > 0) "$n hors normes" else null) }
            else -> emptyList()
        }
        return parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** Body mass index from the latest weight and height, or null if either is missing. */
    fun bmi(weightKg: Double?, heightCm: Double?): Double? {
        if (weightKg == null || heightCm == null || heightCm < 30) return null
        val m = heightCm / 100.0
        return weightKg / (m * m)
    }

    fun bmiLabel(bmi: Double): String = when {
        bmi < 18.5 -> "Insuffisance pondérale"
        bmi < 25 -> "Corpulence normale"
        bmi < 30 -> "Surpoids"
        else -> "Obésité"
    }

    /** Numeric values of a reading: one value, or systolic and diastolic for blood pressure. */
    fun values(entry: Entry): List<Double> = Clinical.value(entry)?.let { listOf(it) }
        ?: entry.resource["component"].let { it as? kotlinx.serialization.json.JsonArray }.orEmpty()
            .mapNotNull { ((it as? JsonObject)?.get("valueQuantity") as? JsonObject)?.get("value")?.jsonPrimitive?.content?.toDoubleOrNull() }

    /** One point per day (mean of the day's readings, or their total with [sum]), so dense series such as watch heart rate stay readable. */
    fun chartPoints(entries: List<Entry>, zone: ZoneId = ZoneId.systemDefault(), sum: Boolean = false): List<Pair<LocalDate, List<Double>>> {
        val points = entries.mapNotNull { e ->
            val v = values(e).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            // A night counts for the day you wake up.
            val t = (if (measureType(e) == "SleepSession") period(e)?.second else null) ?: instant(e) ?: return@mapNotNull null
            t.atZone(zone).toLocalDate() to v
        }
        val width = points.minOfOrNull { it.second.size } ?: return emptyList()
        return points.groupBy { it.first }.map { (day, list) -> day to (0 until width).map { i -> list.map { it.second[i] }.let { v -> if (sum) v.sum() else v.average() } } }.sortedBy { it.first }
    }
}
