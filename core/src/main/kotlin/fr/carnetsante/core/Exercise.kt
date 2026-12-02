package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.Duration

/** Exercise sessions (Health Connect or manual): details of one session and statistics over a period. */
object Exercise {
    private const val EXTENSION = "health-connect-record"

    data class Details(val type: Int?, val title: String, val minutes: Long, val activeCalories: Double?, val totalCalories: Double?, val distanceMeters: Double?, val measured: Boolean, val origin: String = "") {
        /** Active calories, else total ones; 0 (an app that wrote none) counts as absent. */
        val calories: Double? get() = activeCalories?.takeIf { it > 0 } ?: totalCalories?.takeIf { it > 0 }
    }

    private fun payload(entry: Entry): JsonObject? = runCatching {
        val ext = entry.resource.array("extension").mapNotNull { it as? JsonObject }.first { it.text("url").endsWith(EXTENSION) }
        Json.parseToJsonElement(ext.text("valueString")).jsonObject
    }.getOrNull()

    private fun number(o: JsonObject, key: String): Double? = (o[key] as? JsonPrimitive)?.doubleOrNull

    /** From the entry's health-connect-record extension (keys exerciseType, activeCalories, totalCalories, distance, metrics, origin) and its effectivePeriod; title = entry.title. */
    fun details(entry: Entry): Details {
        val p = payload(entry) ?: buildJsonObject { }
        val minutes = Readings.period(entry)?.let { Duration.between(it.first, it.second).toMinutes() } ?: 0L
        return Details((p["exerciseType"] as? JsonPrimitive)?.intOrNull, entry.title, minutes, number(p, "activeCalories"), number(p, "totalCalories"), number(p, "distance"),
            (p["metrics"] as? JsonPrimitive)?.booleanOrNull == true, (p["origin"] as? JsonPrimitive)?.contentOrNull.orEmpty())
    }

    /**
     * [fresh] (a session read again from Health Connect) with the calories and distance of [prior] when the record did not change
     * (same "lastModified"): a re-read must not drop them and cost a new aggregate per session.
     */
    fun carryMetrics(prior: Entry?, fresh: Entry): Entry {
        if (prior == null) return fresh
        val old = details(prior)
        val before = (payload(prior)?.get("lastModified") as? JsonPrimitive)?.contentOrNull
        val now = (payload(fresh)?.get("lastModified") as? JsonPrimitive)?.contentOrNull
        if (!old.measured || before.isNullOrEmpty() || before != now || details(fresh).measured) return fresh
        return withMetrics(fresh, old.activeCalories, old.totalCalories, old.distanceMeters)
    }

    /** Copy of [entry] whose extension JSON gets activeCalories/totalCalories/distance (null ones omitted) and "metrics": true; other keys kept. */
    fun withMetrics(entry: Entry, activeCalories: Double?, totalCalories: Double?, distanceMeters: Double?): Entry {
        val extensions = entry.resource.array("extension").map { it as? JsonObject }
        val index = extensions.indexOfFirst { it?.text("url")?.endsWith(EXTENSION) == true }
        val old = extensions.getOrNull(index)
        val base = payload(entry) ?: buildJsonObject { }
        val merged = JsonObject(base.filterKeys { it !in setOf("activeCalories", "totalCalories", "distance", "metrics") } + buildMap<String, JsonElement> {
            activeCalories?.let { put("activeCalories", JsonPrimitive(it)) }; totalCalories?.let { put("totalCalories", JsonPrimitive(it)) }
            distanceMeters?.let { put("distance", JsonPrimitive(it)) }; put("metrics", JsonPrimitive(true))
        })
        val ext = JsonObject((old ?: buildJsonObject { put("url", "https://carnet.invalid/fhir/StructureDefinition/$EXTENSION") }) + ("valueString" to JsonPrimitive(merged.toString())))
        val original = entry.resource.array("extension")
        val list = if (index >= 0) original.mapIndexed { i, e -> if (i == index) ext else e } else original + ext
        return entry.copy(resource = JsonObject(entry.resource + ("extension" to JsonArray(list))))
    }

    data class TypeShare(val type: Int?, val sessions: Int, val minutes: Long)
    data class Stats(val sessions: Int, val minutes: Long, val calories: Double?, val distanceMeters: Double?, val perWeek: Double, val byType: List<TypeShare>)

    /** Over [entries] already filtered to the period of [days] days (days ≥ 1); byType sorted by minutes desc; calories/distance null when no session has one (or their sum is 0). */
    fun stats(entries: List<Entry>, days: Long): Stats {
        val all = entries.map { details(it) }
        val cal = all.mapNotNull { it.calories }; val dist = all.mapNotNull { it.distanceMeters?.takeIf { d -> d > 0 } }
        val byType = all.groupBy { it.type }.map { (t, l) -> TypeShare(t, l.size, l.sumOf { it.minutes }) }.sortedByDescending { it.minutes }
        return Stats(all.size, all.sumOf { it.minutes }, cal.sum().takeIf { it > 0 }, dist.sum().takeIf { it > 0 }, all.size * 7.0 / days.coerceAtLeast(1), byType)
    }
}
