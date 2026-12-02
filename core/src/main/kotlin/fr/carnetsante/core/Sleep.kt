package fr.carnetsante.core

import kotlinx.serialization.json.*
import kotlin.math.roundToInt
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Minutes spent in each sleep stage of a night. */
data class SleepStages(val deep: Long, val light: Long, val rem: Long, val awake: Long, val other: Long)

/** One night, attached to its wake-up date: the deduplicated sleep sessions that end that day and the sleep quality note, if any. */
data class Night(val wakeDate: LocalDate, val sessions: List<Entry>, val inBedMinutes: Long, val asleepMinutes: Long, val stages: SleepStages?, val note: Entry?)

/** Stage of a hypnogram segment. */
enum class SleepLevel { AWAKE, REM, LIGHT, DEEP, UNKNOWN }

/** One stretch of a night spent in a single [SleepLevel]. */
data class SleepSegment(val start: Instant, val end: Instant, val level: SleepLevel)

/** Averages over several nights; bedtime and wake time are minutes after local midnight, percents are shares of sleep time. */
data class SleepStats(val nights: Int, val asleepMinutes: Long, val bedtimeMinute: Int?, val wakeMinute: Int?, val deepPercent: Int?, val remPercent: Int?)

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

    private fun level(kind: Int) = when (kind) { 1, 3, 7 -> SleepLevel.AWAKE; 6 -> SleepLevel.REM; 4 -> SleepLevel.LIGHT; 5 -> SleepLevel.DEEP; else -> SleepLevel.UNKNOWN }

    /** Stage segments of a night, clipped to their session and sorted by start; a session without stages is one UNKNOWN segment. */
    fun hypnogram(night: Night): List<SleepSegment> = night.sessions.flatMap { s ->
        val (start, end) = Readings.period(s) ?: return@flatMap emptyList<SleepSegment>()
        val own = stages(s)
        if (own.isEmpty()) listOf(SleepSegment(start, end, SleepLevel.UNKNOWN))
        else own.mapNotNull { (a, b, kind) -> val x = maxOf(a, start); val y = minOf(b, end); if (y > x) SleepSegment(x, y, level(kind)) else null }
    }.sortedBy { it.start }

    /** Averages over [nights]; clock times are averaged on a clock shifted by 12 h so that 22:30 and 00:30 give 23:30. */
    fun stats(nights: List<Night>, zone: ZoneId): SleepStats {
        val withSessions = nights.filter { it.sessions.isNotEmpty() }
        fun clock(pick: (Pair<Instant, Instant>) -> Instant, first: Boolean): Int? {
            val minutes = withSessions.mapNotNull { n ->
                val periods = mainPeriods(n, zone)
                val p = (if (first) periods.minByOrNull { it.first } else periods.maxByOrNull { it.second }) ?: return@mapNotNull null
                val t = pick(p).atZone(zone); (t.hour * 60 + t.minute + 720) % 1440
            }
            return if (minutes.isEmpty()) null else (minutes.average().roundToInt() - 720 + 1440) % 1440
        }
        val staged = nights.mapNotNull { it.stages }
        val sleep = staged.sumOf { it.deep + it.light + it.rem }
        fun percent(part: Long) = if (sleep > 0) Math.round(part * 100.0 / sleep).toInt() else null
        return SleepStats(withSessions.size, if (withSessions.isEmpty()) 0 else withSessions.sumOf { it.asleepMinutes } / withSessions.size,
            clock({ it.first }, true), clock({ it.second }, false), percent(staged.sumOf { it.deep }), percent(staged.sumOf { it.rem }))
    }

    /** What the screens say about where sleep data comes from for a profile. */
    fun source(snapshot: Snapshot, profileId: String): SleepSource = when {
        snapshot.sync.profileId.isBlank() -> SleepSource.NOT_LINKED
        snapshot.sync.profileId != profileId -> SleepSource.OTHER_PROFILE
        TYPE in snapshot.sync.readTypes -> SleepSource.HEALTH_CONNECT
        else -> SleepSource.NOT_READ
    }

    /**
     * Sessions that give a night its bedtime and wake time: a nap, starting at or after 12:00 local on the wake date, is left out
     * when the night has another session starting before.
     */
    private fun mainPeriods(night: Night, zone: ZoneId): List<Pair<Instant, Instant>> {
        val periods = night.sessions.mapNotNull { Readings.period(it) }
        val noon = night.wakeDate.atTime(12, 0).atZone(zone).toInstant()
        val main = periods.filter { it.first < noon }
        return if (main.isNotEmpty()) main else periods
    }

    /** Bedtime and wake time of a night: start of its first session, end of its last, naps left out; null without any session. */
    fun bounds(night: Night, zone: ZoneId): Pair<Instant, Instant>? {
        val periods = mainPeriods(night, zone)
        if (periods.isEmpty()) return null
        return periods.minOf { it.first } to periods.maxOf { it.second }
    }

    /** "23:10" from minutes after midnight (1390), as [SleepStats.bedtimeMinute] and [SleepStats.wakeMinute] give them. */
    fun clock(minute: Int): String = String.format(Locale.ROOT, "%02d:%02d", Math.floorMod(minute, 1440) / 60, Math.floorMod(minute, 1440) % 60)

    /** "23:10" for an instant, in [zone]. */
    fun clock(instant: Instant, zone: ZoneId): String = instant.atZone(zone).let { clock(it.hour * 60 + it.minute) }

    /**
     * Round local hours strictly between [start] and [end] to label a night's time axis, at most [max] of them, evenly
     * thinned; hours closer than [margin] to either end are left out so that they do not run into the start and end labels.
     */
    fun hourTicks(start: Instant, end: Instant, zone: ZoneId, max: Int = 3, margin: Duration = Duration.ofMinutes(40)): List<Instant> {
        if (max <= 0 || end <= start) return emptyList()
        val hours = mutableListOf<Instant>()
        var t = start.atZone(zone).truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant()
        while (t < end) {
            if (Duration.between(start, t) >= margin && Duration.between(t, end) >= margin) hours += t
            t = t.plus(Duration.ofHours(1))
        }
        if (hours.size <= max) return hours
        val step = (hours.size + max - 1) / max
        // Centred so that the kept hours sit evenly inside the night rather than crowd its start.
        val offset = (hours.size - 1 - (max - 1) * step).coerceAtLeast(0) / 2
        return (0 until max).map { offset + it * step }.filter { it < hours.size }.map { hours[it] }
    }

    /** "7 h 12" from 432 minutes, "45 min" under an hour. */
    fun duration(minutes: Long): String = if (minutes >= 60) "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}" else "$minutes min"
}
