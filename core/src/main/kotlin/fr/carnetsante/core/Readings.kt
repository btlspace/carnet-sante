package fr.carnetsante.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.OffsetDateTime

/** Reading helpers shared by the app screens and the journal report: type and period of a measure, and period deduplication. */
object Readings {
    /** Health Connect type of a measure, also recognised from the LOINC code of imported FHIR observations. */
    fun measureType(entry: Entry): String? {
        if (entry.healthType.isNotBlank()) return entry.healthType
        if (entry.category != Category.MEASURE && entry.category != Category.ACTIVITY) return null
        val code = runCatching { ((entry.resource["code"] as JsonObject)["coding"] as JsonArray).firstNotNullOf { (it as JsonObject)["code"]?.jsonPrimitive?.content } }.getOrNull()
        return measures.firstOrNull { it.code == code }?.type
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
}
