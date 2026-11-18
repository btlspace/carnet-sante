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

    /** Medical record categories, in the order shown on the Carnet screen. Measures and activity live elsewhere. */
    val careCategories = listOf(Category.CONSULTATION, Category.VACCINE, Category.ALLERGY, Category.CONDITION, Category.TREATMENT, Category.PRESCRIPTION)
    val resultCategories = listOf(Category.LAB, Category.EXAM, Category.DOCUMENT)
    val recordCategories = careCategories + resultCategories + Category.OTHER

    fun isRecord(entry: Entry): Boolean = entry.category in recordCategories

    /** Health Connect type of a measure, also recognised from the LOINC code of imported FHIR observations. */
    fun measureType(entry: Entry): String? {
        if (entry.healthType.isNotBlank()) return entry.healthType
        if (entry.category != Category.MEASURE && entry.category != Category.ACTIVITY) return null
        val code = runCatching { ((entry.resource["code"] as JsonObject)["coding"] as kotlinx.serialization.json.JsonArray).firstNotNullOf { (it as JsonObject)["code"]?.jsonPrimitive?.content } }.getOrNull()
        return measures.firstOrNull { it.code == code }?.type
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
            Triple(measureType(e) ?: "${e.title}|${Clinical.unit(e)}", minute, Clinical.summary(e))
        }.values.map { group -> group.minWith(compareBy<Entry> { rank[it.source] ?: 3 }.thenBy { it.sourceLabel }.thenBy { it.id }) }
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

    /** Numeric measures that do not map to a known type (imported FHIR observations), grouped by title and unit. */
    fun otherSeries(snapshot: Snapshot, profileId: String): Map<String, List<Entry>> =
        snapshot.entries.filter { it.profileId == profileId && it.active && it.category == Category.MEASURE && measureType(it) == null && Clinical.value(it) != null }
            .groupBy { "${it.title}|${Clinical.unit(it)}" }
            .mapValues { (_, list) -> dedupe(list).sortedByDescending { instant(it) ?: Instant.EPOCH } }

    /** Lab results grouped by analyte (title and unit), to follow one analyte over time. */
    fun labSeries(entries: List<Entry>): Map<String, List<Entry>> =
        entries.filter { Clinical.value(it) != null }.groupBy { "${it.title.trim().lowercase()}|${Clinical.unit(it)}" }
            .mapValues { (_, list) -> dedupe(list).sortedByDescending { instant(it) ?: Instant.EPOCH } }

    fun records(snapshot: Snapshot, profileId: String, category: Category): List<Entry> =
        snapshot.entries.filter { it.profileId == profileId && it.active && it.category == category }.sortedByDescending { it.date }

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
