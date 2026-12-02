package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Minutes spent in each sleep stage of a night. */
data class SleepStages(val deep: Long, val light: Long, val rem: Long, val awake: Long, val other: Long)

/** One night, attached to its wake-up date: the deduplicated sleep sessions that end that day and the sleep quality note, if any. */
data class Night(val wakeDate: LocalDate, val sessions: List<Entry>, val inBedMinutes: Long, val asleepMinutes: Long, val stages: SleepStages?, val note: Entry?)

/** Why a profile has, or has no, sleep data from the phone. */
enum class SleepSource { HEALTH_CONNECT, NOT_READ, OTHER_PROFILE, NOT_LINKED }

/** Nights computed from sleep sessions (Health Connect or manual) and the sleep quality notes of the journal. */
object Sleep {
    private const val EXTENSION = "health-connect-record"
    private const val TYPE = "SleepSession"

    /** Health Connect stages (start, end, SleepSessionRecord stage type) stored by the Health Connect mapper; empty when absent or unreadable. */
    fun stages(entry: Entry): List<Triple<Instant, Instant, Int>> = runCatching {
        val ext = entry.resource.array("extension").mapNotNull { it as? JsonObject }.first { it.text("url").endsWith(EXTENSION) }
        val payload = Json.parseToJsonElement(ext.text("valueString")).jsonObject
        payload.array("stages").mapNotNull { s ->
            val o = s as? JsonObject ?: return@mapNotNull null
            val start = Instant.parse(o.text("start")); val end = Instant.parse(o.text("end"))
            val kind = (o["stage"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            if (end > start) Triple(start, end, kind) else null
        }
    }.getOrDefault(emptyList())

    /** Nights whose wake-up date is in [from, to], oldest first; a night with a note but no session is included. */
    fun nights(snapshot: Snapshot, profileId: String, from: LocalDate, to: LocalDate, zone: ZoneId): List<Night> {
        val own = snapshot.entries.filter { it.profileId == profileId && it.active }
        val sessions = Readings.dedupeIntervals(own.filter { Readings.measureType(it) == TYPE && Readings.period(it) != null })
            .groupBy { Readings.period(it)!!.second.atZone(zone).toLocalDate() }
        val notes = own.filter { it.category == Category.SLEEP }.mapNotNull { e -> runCatching { LocalDate.parse(e.date.take(10)) }.getOrNull()?.let { it to e } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, list) -> list.maxWith(compareBy<Entry> { it.version }.thenBy { it.id }) }
        return (sessions.keys + notes.keys).filter { it in from..to }.sorted().map { day -> build(day, sessions[day].orEmpty().sortedBy { Readings.period(it)!!.first }, notes[day]) }
    }

    fun night(snapshot: Snapshot, profileId: String, wakeDate: LocalDate, zone: ZoneId): Night? = nights(snapshot, profileId, wakeDate, wakeDate, zone).firstOrNull()

    private fun build(day: LocalDate, sessions: List<Entry>, note: Entry?): Night {
        // Seconds are summed over every segment and converted to minutes once, so short segments are not lost to rounding.
        var inBed = 0L; var asleep = 0L
        var deep = 0L; var light = 0L; var rem = 0L; var awake = 0L; var other = 0L
        var staged = false
        sessions.forEach { s ->
            val (start, end) = Readings.period(s)!!
            val seconds = Duration.between(start, end).seconds
            inBed += seconds
            val own = stages(s)
            if (own.isEmpty()) { asleep += seconds; other += seconds; return@forEach }
            staged = true
            var awakeHere = 0L
            own.forEach { (a, b, kind) ->
                // Stages are bounded to the session that carries them.
                val m = Duration.between(maxOf(a, start), minOf(b, end)).seconds.coerceAtLeast(0)
                when (kind) { 5 -> deep += m; 4 -> light += m; 6 -> rem += m; 1, 3, 7 -> { awake += m; awakeHere += m }; else -> other += m }
            }
            asleep += seconds - awakeHere
        }
        fun min(x: Long) = x / 60
        val stages = if (staged) SleepStages(min(deep), min(light), min(rem), min(awake), min(other)) else null
        return Night(day, sessions, min(inBed), min(asleep), stages, note)
    }

    /** What the screens say about where sleep data comes from for a profile. */
    fun source(snapshot: Snapshot, profileId: String): SleepSource = when {
        snapshot.sync.profileId.isBlank() -> SleepSource.NOT_LINKED
        snapshot.sync.profileId != profileId -> SleepSource.OTHER_PROFILE
        TYPE in snapshot.sync.readTypes -> SleepSource.HEALTH_CONNECT
        else -> SleepSource.NOT_READ
    }

    /** "7 h 12" from 432 minutes, "45 min" under an hour. */
    fun duration(minutes: Long): String = if (minutes >= 60) "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}" else "$minutes min"
}
