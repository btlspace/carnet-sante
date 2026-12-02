package fr.carnetsante.health

import fr.carnetsante.core.*
import kotlinx.serialization.json.*
import java.time.*

/** One day of a Health Connect type, as aggregated by Health Connect: [value] is the total (steps) or the average (heart rate). */
data class DailyValue(val type: String, val day: LocalDate, val value: Double, val min: Double? = null, val max: Double? = null)

/** Steps and heart rate are kept as one entry per local day instead of one entry per record with every raw sample. */
object DailySummary {
    val types = setOf("Steps", "HeartRate")
    const val MAX_HISTORY_DAYS = 3650L
    fun sourceKey(type: String, day: LocalDate) = "daily:$type:$day"

    fun entry(v: DailyValue, profileId: String, zone: ZoneId, now: Instant, id: String = newId()): Entry {
        require(v.type in types)
        val m = measures.single { it.type == v.type }
        val activity = v.type == "Steps"
        // Written with the local offset, like the other entries: a UTC instant would file the day under the day before, east of UTC.
        val start = fhirDateTime(v.day.atStartOfDay(zone).toOffsetDateTime())
        val end = fhirDateTime(minOf(v.day.plusDays(1).atStartOfDay(zone).toInstant(), now).atZone(zone).toOffsetDateTime())
        val resource = buildJsonObject {
            put("resourceType", "Observation"); put("status", "final"); put("code", coding("http://loinc.org", m.code, m.label))
            putJsonObject("subject") { put("reference", "Patient/$profileId") }
            putJsonArray("category") { add(coding("http://terminology.hl7.org/CodeSystem/observation-category", if (activity) "activity" else "vital-signs")) }
            putJsonObject("effectivePeriod") { put("start", start); put("end", end) }
            putJsonObject("valueQuantity") { put("value", v.value); put("unit", m.unit); put("system", "http://unitsofmeasure.org"); put("code", m.ucum) }
            putJsonArray("extension") {
                add(buildJsonObject {
                    put("url", "https://carnet.invalid/fhir/StructureDefinition/health-connect-record")
                    put("valueString", buildJsonObject { put("daily", true); v.min?.let { put("min", it) }; v.max?.let { put("max", it) } }.toString())
                })
            }
        }
        return Entry(id = id, profileId = profileId, category = if (activity) Category.ACTIVITY else Category.MEASURE,
            title = if (activity) m.label else "Fréquence cardiaque (moyenne)", date = start,
            source = Source.HEALTH_CONNECT, sourceKey = sourceKey(v.type, v.day), sourceLabel = "Health Connect", resource = resource, healthType = v.type)
    }

    const val REREAD_DAYS = 30L

    /**
     * First day to read again: the day before the last sync or [REREAD_DAYS] days ago, whichever is earlier, so that data a watch
     * hands over late is still read; the first allowed day on a first read. Never before the first allowed day.
     */
    fun firstDay(lastSync: String, start: Instant, now: Instant, zone: ZoneId): LocalDate {
        val last = runCatching { Instant.parse(lastSync) }.getOrNull()
        val allowed = maxOf(start, now.minus(Duration.ofDays(MAX_HISTORY_DAYS))).atZone(zone).toLocalDate()
        return last?.atZone(zone)?.toLocalDate()?.minusDays(1)?.let { maxOf(minOf(it, now.atZone(zone).toLocalDate().minusDays(REREAD_DAYS)), allowed) } ?: allowed
    }

    /**
     * Whether [type] must be read over the whole allowed history instead of from the day before the last sync: no daily summary
     * of the profile yet, or a change token left by the per-record reading of earlier versions.
     */
    fun needsFullRead(state: Snapshot, profileId: String, type: String): Boolean = type in state.sync.tokens ||
        state.entries.none { it.source == Source.HEALTH_CONNECT && it.profileId == profileId && it.healthType == type && it.sourceKey.startsWith("daily:$type:") }

    /**
     * Whether this app has steps of [profileId] in Health Connect: a published manual Steps entry, or one whose deletion is pending.
     * Published means inserted by this install ([Entry.publishedId]): a restore marks every entry up to date without inserting it.
     * Without any, nothing is subtracted: an origin filter on a package that never wrote may be ignored and return the full total.
     */
    fun hasOwnSteps(state: Snapshot, profileId: String): Boolean =
        state.entries.any { it.source == Source.MANUAL && it.profileId == profileId && it.healthType == "Steps" && it.publishedId.isNotEmpty() } ||
            state.pendingDeletes.any { it.profileId == profileId && it.type == "Steps" }

    /**
     * Steps written by this app (published manual entries) come back in the Health Connect totals: [own] (the same days read for
     * this app only) is subtracted per day, never below 0. A day left at 0 that this app's records alone made is dropped.
     */
    fun withoutOwn(values: List<DailyValue>, own: List<DailyValue>): List<DailyValue> {
        val mine = own.associate { it.day to it.value }
        return values.mapNotNull { v ->
            val ownValue = mine[v.day] ?: return@mapNotNull v
            val rest = (v.value - ownValue).coerceAtLeast(0.0)
            if (rest == 0.0 && ownValue > 0.0) null else v.copy(value = rest)
        }
    }

    /**
     * Replaces the Health Connect entries of [type] by [values] for the days of [from]..[to] that have one, and removes the summary and
     * per-record entries of that type of the [cleared] days (days [withoutOwn] dropped). A day with no value keeps its entries:
     * Health Connect may no longer hold it (a restore on a new phone), and nothing says that it changed. Dossier links of a removed
     * entry move to the summary of its day, or are dropped when that day has none.
     */
    fun merge(state: Snapshot, profileId: String, type: String, from: LocalDate, to: LocalDate, values: List<DailyValue>, cleared: Set<LocalDate>, zone: ZoneId, now: Instant): Snapshot {
        val fresh = values.filter { it.type == type && it.day in from..to }.associateBy { it.day }
        val touched = fresh.keys + cleared.filter { it in from..to }
        val done = mutableSetOf<LocalDate>()
        val entries = state.entries.mapNotNull { e ->
            if (e.source != Source.HEALTH_CONNECT || e.profileId != profileId || e.healthType != type) return@mapNotNull e
            if (!e.sourceKey.startsWith("daily:")) {
                val day = runCatching { Instant.parse(e.date).atZone(zone).toLocalDate() }.getOrNull()
                return@mapNotNull if (day != null && day in touched) null else e
            }
            val day = runCatching { LocalDate.parse(e.sourceKey.removePrefix("daily:$type:")) }.getOrNull() ?: return@mapNotNull null
            if (day !in touched) return@mapNotNull e
            val v = fresh[day] ?: return@mapNotNull null
            if (!done.add(day)) return@mapNotNull null
            // An unchanged summary keeps its instance, so that nothing is written again.
            entry(v, profileId, zone, now, e.id).copy(active = e.active).takeIf { it != e } ?: e
        }
        val added = fresh.values.filter { it.day !in done }.sortedBy { it.day }.map { entry(it, profileId, zone, now) }
        val result = entries + added
        val kept = result.map { it.id }.toSet()
        val removed = state.entries.filter { it.id !in kept }
        if (removed.isEmpty()) return state.copy(entries = result)
        // A removed entry linked to a dossier hands its link to the summary of its day, or loses it when the day has none: no link may point to a missing entry.
        val summaries = result.filter { it.source == Source.HEALTH_CONNECT && it.profileId == profileId && it.healthType == type && it.sourceKey.startsWith("daily:$type:") }.associateBy { it.sourceKey }
        fun day(e: Entry): LocalDate? = if (e.sourceKey.startsWith("daily:")) runCatching { LocalDate.parse(e.sourceKey.removePrefix("daily:$type:")) }.getOrNull()
            else runCatching { Instant.parse(e.date).atZone(zone).toLocalDate() }.getOrNull()
        val target = removed.associate { e -> e.id to day(e)?.let { summaries[sourceKey(type, it)]?.id } }
        val links = state.links.mapNotNull { l -> if (l.entryId !in target) l else target[l.entryId]?.let { l.copy(entryId = it) } }.distinct()
        return state.copy(entries = result, links = links)
    }
}
