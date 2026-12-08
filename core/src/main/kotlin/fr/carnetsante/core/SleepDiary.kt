package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/** A stretch of time; [end] is null for an awakening whose end was not noted. */
data class Span(val start: Instant, val end: Instant?) {
    val minutes: Long get() = end?.let { Duration.between(start, it).toMinutes() } ?: 0
}

/** The hours of a night as typed in the form, by the clock, before they are placed on a date. */
data class DiaryClocks(
    val bed: LocalTime? = null, val lightsOff: LocalTime? = null, val onset: LocalTime? = null,
    val awakenings: List<Pair<LocalTime, LocalTime?>> = emptyList(), val wake: LocalTime? = null, val rise: LocalTime? = null,
    /** Sleepiness during the day that follows the night: start, end, and whether it was a nap. */
    val daytime: List<Triple<LocalTime, LocalTime, Boolean>> = emptyList(),
) {
    val isEmpty: Boolean get() = bed == null && lightsOff == null && onset == null && awakenings.isEmpty() && wake == null && rise == null && daytime.isEmpty()
}

/**
 * The sleep diary of one night, kept in its sleep note: when the person went to bed, switched the lights off, fell asleep,
 * woke during the night, woke for good and got up, then the sleepiness and naps of the day that follows. Every hour is optional.
 */
data class SleepDiary(
    val bed: Instant? = null, val lightsOff: Instant? = null, val onset: Instant? = null, val awakenings: List<Span> = emptyList(),
    val wake: Instant? = null, val rise: Instant? = null, val sleepiness: List<Span> = emptyList(), val naps: List<Span> = emptyList(),
) {
    val isEmpty: Boolean get() = bed == null && lightsOff == null && onset == null && awakenings.isEmpty() && wake == null && rise == null && sleepiness.isEmpty() && naps.isEmpty()
    private fun between(a: Instant?, b: Instant?): Long? = if (a != null && b != null && b >= a) Duration.between(a, b).toMinutes() else null
    /** From going to bed (else lights off) to getting up (else waking). */
    val inBedMinutes: Long? get() = between(bed ?: lightsOff, rise ?: wake)
    /** From lights off (else going to bed) to falling asleep. */
    val latencyMinutes: Long? get() = between(lightsOff ?: bed, onset)
    /** Time awake during the night, over the awakenings whose end is noted. */
    val awakeMinutes: Long get() = awakenings.sumOf { it.minutes }
    /** From falling asleep to waking, less the awakenings. */
    val asleepMinutes: Long? get() = between(onset, wake)?.let { (it - awakeMinutes).coerceAtLeast(0) }
    /** Time asleep as a share of the time in bed, in percent; null when either is unknown. */
    val efficiency: Int? get() { val bed = inBedMinutes; val asleep = asleepMinutes; return if (bed != null && asleep != null && bed > 0) (asleep * 100.0 / bed).roundToInt().coerceAtMost(100) else null }
}

/** Places the hours of a night on dates, writes them into a sleep note and reads them back. */
object SleepDiaries {
    val keys = listOf("bed", "lightsOff", "onset", "wake", "rise", "awakenings", "sleepiness", "naps")
    private val points = listOf("bed" to "bedtime", "lightsOff" to "lights-off", "onset" to "sleep-onset", "wake" to "wake-time", "rise" to "rise-time")
    private val labels = mapOf("bedtime" to "Coucher", "lights-off" to "Extinction des lumières", "sleep-onset" to "Endormissement", "wake-time" to "Réveil",
        "rise-time" to "Lever", "awakening" to "Réveil nocturne", "daytime-sleepiness" to "Somnolence en journée", "nap" to "Sieste")

    /**
     * The clock hours of the night that ends on [wakeDate], placed on dates. The final wake-up is on [wakeDate]; each earlier
     * hour is the last time the clock showed it before the hour that follows (so 23:10 is the evening before and 00:30 the
     * same night). Without a wake-up, the night is taken to end by noon. Sleepiness and naps are on [wakeDate] itself.
     * Throws [IllegalArgumentException] with a message for the form when the hours cannot make one night.
     */
    fun resolve(wakeDate: LocalDate, clocks: DiaryClocks, zone: ZoneId): SleepDiary {
        fun at(day: LocalDate, time: LocalTime): LocalDateTime = day.atTime(time)
        fun lastBefore(time: LocalTime, limit: LocalDateTime, strict: Boolean): LocalDateTime {
            val same = at(limit.toLocalDate(), time)
            return if (same < limit || (!strict && same == limit)) same else same.minusDays(1)
        }
        fun firstAfter(time: LocalTime, from: LocalDateTime): LocalDateTime { val same = at(from.toLocalDate(), time); return if (same >= from) same else same.plusDays(1) }
        val wake = clocks.wake?.let { at(wakeDate, it) }
        val end = wake ?: at(wakeDate, LocalTime.NOON)
        val onset = clocks.onset?.let { lastBefore(it, end, strict = true) }
        val lights = clocks.lightsOff?.let { lastBefore(it, onset ?: end, strict = onset == null) }
        val bed = clocks.bed?.let { lastBefore(it, lights ?: onset ?: end, strict = lights == null && onset == null) }
        val first = bed ?: lights ?: onset
        require(first == null || Duration.between(first, end).toHours() < 24) { "Vérifiez l'ordre des heures : coucher, extinction des lumières, endormissement, puis réveil, en moins de 24 heures." }
        val awakenings = clocks.awakenings.map { (a, b) ->
            val start = lastBefore(a, end, strict = true)
            require(onset == null || start > onset) { "Un réveil dans la nuit se place entre l'endormissement et le réveil." }
            require(first == null || start > first) { "Un réveil dans la nuit se place après le coucher." }
            val stop = b?.let { firstAfter(it, start) }
            require(stop == null || (stop > start && stop <= end)) { "La fin d'un réveil dans la nuit se place avant le réveil du matin." }
            start to stop
        }.sortedBy { it.first }
        awakenings.zipWithNext().forEach { (x, y) -> require((x.second ?: x.first) <= y.first) { "Deux réveils dans la nuit se chevauchent." } }
        val rise = clocks.rise?.let { firstAfter(it, wake ?: at(wakeDate, LocalTime.MIDNIGHT)) }
        require(rise == null || wake == null || Duration.between(wake, rise).toHours() < 12) { "Vérifiez l'heure du lever." }
        val daytime = clocks.daytime.map { (a, b, nap) ->
            require(b > a) { "Une somnolence ou une sieste se termine après son début." }
            Triple(at(wakeDate, a), at(wakeDate, b), nap)
        }.sortedBy { it.first }
        fun instant(t: LocalDateTime): Instant = t.atZone(zone).toInstant()
        fun spans(nap: Boolean) = daytime.filter { it.third == nap }.map { Span(instant(it.first), instant(it.second)) }
        return SleepDiary(bed?.let(::instant), lights?.let(::instant), onset?.let(::instant), awakenings.map { (a, b) -> Span(instant(a), b?.let(::instant)) },
            wake?.let(::instant), rise?.let(::instant), spans(false), spans(true))
    }

    /** The clock hours of a diary, to fill the form again. */
    fun clocks(diary: SleepDiary, zone: ZoneId): DiaryClocks {
        fun time(i: Instant): LocalTime = i.atZone(zone).toLocalTime().withSecond(0).withNano(0)
        val daytime = (diary.sleepiness.map { it to false } + diary.naps.map { it to true }).filter { it.first.end != null }.sortedBy { it.first.start }
            .map { (s, nap) -> Triple(time(s.start), time(s.end!!), nap) }
        return DiaryClocks(diary.bed?.let(::time), diary.lightsOff?.let(::time), diary.onset?.let(::time), diary.awakenings.map { time(it.start) to it.end?.let(::time) },
            diary.wake?.let(::time), diary.rise?.let(::time), daytime)
    }

    private fun text(i: Instant, zone: ZoneId): String = fhirDateTime(i.atZone(zone).toOffsetDateTime())
    private fun parse(s: String): Instant? = runCatching { OffsetDateTime.parse(s.trim()).toInstant() }.getOrNull()
    private fun spansText(spans: List<Span>, zone: ZoneId) = spans.joinToString(";") { text(it.start, zone) + "/" + it.end?.let { e -> text(e, zone) }.orEmpty() }

    /** The diary as [ClinicalInput.details] of a sleep note: dates with their offset in [zone], periods as "start/end" joined by ";". */
    fun details(diary: SleepDiary, zone: ZoneId): Map<String, String> = mapOf(
        "bed" to diary.bed?.let { text(it, zone) }.orEmpty(), "lightsOff" to diary.lightsOff?.let { text(it, zone) }.orEmpty(), "onset" to diary.onset?.let { text(it, zone) }.orEmpty(),
        "wake" to diary.wake?.let { text(it, zone) }.orEmpty(), "rise" to diary.rise?.let { text(it, zone) }.orEmpty(),
        "awakenings" to spansText(diary.awakenings, zone), "sleepiness" to spansText(diary.sleepiness, zone), "naps" to spansText(diary.naps, zone),
    ).filterValues { it.isNotEmpty() }

    /** FHIR components of a sleep note for the diary in [details]; every hour must fall within two days of the wake-up [day]. */
    internal fun components(details: Map<String, String>, day: LocalDate): List<JsonObject> {
        val low = day.minusDays(2).atStartOfDay().toInstant(java.time.ZoneOffset.UTC); val high = day.plusDays(3).atStartOfDay().toInstant(java.time.ZoneOffset.UTC)
        fun checked(raw: String): String {
            val at = parse(raw)
            require(at != null && at > low && at < high) { "Heure du carnet du sommeil invalide." }
            return fhirDateTime(OffsetDateTime.parse(raw.trim()))
        }
        fun component(code: String, value: JsonObjectBuilder.() -> Unit) = buildJsonObject { put("code", coding(Journal.SYSTEM, code, labels.getValue(code))); value() }
        val out = mutableListOf<JsonObject>()
        points.forEach { (key, code) -> details[key]?.trim()?.takeIf { it.isNotEmpty() }?.let { raw -> out += component(code) { put("valueDateTime", checked(raw)) } } }
        fun periods(key: String, code: String, needsEnd: Boolean) = details[key].orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { item ->
            val start = checked(item.substringBefore('/')); val end = item.substringAfter('/', "").trim().takeIf { it.isNotEmpty() }?.let(::checked)
            require(end != null || !needsEnd) { "Heure du carnet du sommeil invalide." }
            require(end == null || parse(end)!! > parse(start)!!) { "Heure du carnet du sommeil invalide." }
            out += component(code) { putJsonObject("valuePeriod") { put("start", start); if (end != null) put("end", end) } }
        }
        periods("awakenings", "awakening", needsEnd = false); periods("sleepiness", "daytime-sleepiness", needsEnd = true); periods("naps", "nap", needsEnd = true)
        return out
    }

    /** The diary kept in a sleep note; null for any other entry and for a note without any hour. */
    fun of(entry: Entry?): SleepDiary? {
        if (entry == null || entry.category != Category.SLEEP) return null
        val byCode = entry.resource.array("component").mapNotNull { c ->
            val o = c as? JsonObject ?: return@mapNotNull null
            val code = o.obj("code").array("coding").mapNotNull { it as? JsonObject }.firstOrNull { it.text("system") == Journal.SYSTEM }?.text("code") ?: return@mapNotNull null
            code to o
        }
        fun point(code: String) = byCode.firstOrNull { it.first == code }?.second?.text("valueDateTime")?.let(::parse)
        fun spans(code: String) = byCode.filter { it.first == code }.mapNotNull { (_, o) ->
            val p = o.obj("valuePeriod"); val start = parse(p.text("start")) ?: return@mapNotNull null
            Span(start, parse(p.text("end"))?.takeIf { it > start })
        }.sortedBy { it.start }
        val diary = SleepDiary(point("bedtime"), point("lights-off"), point("sleep-onset"), spans("awakening"), point("wake-time"), point("rise-time"),
            spans("daytime-sleepiness").filter { it.end != null }, spans("nap").filter { it.end != null })
        return diary.takeUnless { it.isEmpty }
    }

    /** The diary of a sleep note as [ClinicalInput.details], to save the note again with its hours unchanged. */
    fun details(entry: Entry): Map<String, String> {
        val diary = of(entry) ?: return emptyMap()
        // The stored offsets are kept: each hour is written back in the offset it was saved with.
        val stored = entry.resource.array("component").mapNotNull { it as? JsonObject }
        fun offset(i: Instant): ZoneId = stored.firstNotNullOfOrNull { o ->
            listOf(o.text("valueDateTime"), o.obj("valuePeriod").text("start"), o.obj("valuePeriod").text("end")).firstNotNullOfOrNull { s ->
                runCatching { OffsetDateTime.parse(s) }.getOrNull()?.takeIf { it.toInstant() == i }?.offset
            }
        } ?: java.time.ZoneOffset.UTC
        fun own(i: Instant) = text(i, offset(i))
        fun spans(list: List<Span>) = list.joinToString(";") { own(it.start) + "/" + it.end?.let(::own).orEmpty() }
        return mapOf("bed" to diary.bed?.let(::own).orEmpty(), "lightsOff" to diary.lightsOff?.let(::own).orEmpty(), "onset" to diary.onset?.let(::own).orEmpty(),
            "wake" to diary.wake?.let(::own).orEmpty(), "rise" to diary.rise?.let(::own).orEmpty(), "awakenings" to spans(diary.awakenings),
            "sleepiness" to spans(diary.sleepiness), "naps" to spans(diary.naps)).filterValues { it.isNotEmpty() }
    }
}

/** What the phone or the watch measured for a night: first sleep to last wake (naps left out), time asleep and awake, and the stretches asleep. */
data class MeasuredNight(val start: Instant, val end: Instant, val asleepMinutes: Long, val awakeMinutes: Long?, val asleep: List<Span>, val sources: List<String>)

/** One night of the sleep diary export: what was noted, what was measured, or neither. */
data class DiaryNight(val wakeDate: LocalDate, val diary: SleepDiary?, val quality: Int?, val notes: String, val measured: MeasuredNight?)

/**
 * Averages over the nights of a period. Clock hours are minutes after local midnight; durations are minutes; the noted
 * values only count the nights where the hours they need were noted, the measured ones the nights with a recording.
 */
data class DiaryAverages(
    val nights: Int, val noted: Int, val measured: Int,
    val bed: Int?, val lightsOff: Int?, val onset: Int?, val wake: Int?, val rise: Int?,
    val latency: Long?, val inBed: Long?, val asleep: Long?, val efficiency: Int?, val awakenings: Double?, val awake: Long?,
    val quality: Double?, val sleepyDays: Int, val napDays: Int,
    val measuredOnset: Int?, val measuredWake: Int?, val measuredAsleep: Long?, val measuredAwake: Long?,
)

/** The sleep diary of a period, night by night, beside the nights measured through Health Connect. */
object SleepDiaryReport {
    /** Every night whose wake-up date is in [from, to], oldest first, including the nights with nothing noted or measured. */
    fun nights(snapshot: Snapshot, profileId: String, from: LocalDate, to: LocalDate, zone: ZoneId): List<DiaryNight> {
        val known = Sleep.nights(snapshot, profileId, from, to, zone).associateBy { it.wakeDate }
        return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map { day ->
            val night = known[day]
            DiaryNight(day, SleepDiaries.of(night?.note), night?.note?.let(Journal::level), night?.note?.notes?.trim().orEmpty(), night?.let { measured(it, zone) })
        }.toList()
    }

    private fun measured(night: Night, zone: ZoneId): MeasuredNight? {
        val bounds = Sleep.bounds(night, zone) ?: return null
        val asleep = mutableListOf<Span>()
        Sleep.hypnogram(night).filter { it.level != SleepLevel.AWAKE }.forEach { s ->
            val last = asleep.lastOrNull()
            if (last != null && last.end != null && s.start <= last.end) asleep[asleep.lastIndex] = Span(last.start, maxOf(last.end, s.end)) else asleep += Span(s.start, s.end)
        }
        // A nap recorded after the night is drawn in the agenda but left out of the night's totals, which are counted
        // as [Sleep] counts them: the length of each session of the night, less its stages awake.
        val main = night.sessions.filter { s -> Readings.period(s)?.let { it.first < bounds.second } == true }
        var asleepMinutes = night.asleepMinutes; var awakeMinutes = night.stages?.awake
        if (main.size < night.sessions.size) {
            var seconds = 0L; var awake = 0L
            main.forEach { s ->
                val (start, end) = Readings.period(s)!!
                val here = Sleep.stages(s).filter { it.third == 1 || it.third == 3 || it.third == 7 }.sumOf { (a, b, _) -> Duration.between(maxOf(a, start), minOf(b, end)).seconds.coerceAtLeast(0) }
                seconds += Duration.between(start, end).seconds - here; awake += here
            }
            asleepMinutes = seconds / 60; awakeMinutes = if (main.any { Sleep.stages(it).isNotEmpty() }) awake / 60 else null
        }
        return MeasuredNight(bounds.first, bounds.second, asleepMinutes, awakeMinutes, asleep,
            night.sessions.map { it.sourceLabel.ifBlank { it.source.label } }.distinct())
    }

    /** Circular mean of clock hours, so that 23:30 and 00:30 give 00:00 and 11:30 and 12:30 give 12:00; null when they cancel out. */
    private fun clock(instants: List<Instant>, zone: ZoneId): Int? {
        if (instants.isEmpty()) return null
        val angles = instants.map { val t = it.atZone(zone); (t.hour * 60 + t.minute) * 2 * Math.PI / 1440 }
        val x = angles.sumOf { kotlin.math.cos(it) }; val y = angles.sumOf { kotlin.math.sin(it) }
        if (kotlin.math.hypot(x, y) < 1e-6 * angles.size) return null
        return Math.floorMod((kotlin.math.atan2(y, x) * 1440 / (2 * Math.PI)).roundToInt(), 1440)
    }
    private fun mean(values: List<Long>): Long? = if (values.isEmpty()) null else values.average().roundToInt().toLong()

    fun averages(nights: List<DiaryNight>, zone: ZoneId): DiaryAverages {
        val diaries = nights.mapNotNull { it.diary }
        val measured = nights.mapNotNull { it.measured }
        val both = diaries.filter { it.inBedMinutes != null && it.asleepMinutes != null }
        // A night counts for the awakenings when it notes some, or when its sleep is bounded and it notes none.
        val counted = diaries.filter { it.awakenings.isNotEmpty() || (it.onset != null && it.wake != null) }
        val qualities = nights.mapNotNull { it.quality }
        return DiaryAverages(
            nights.size, diaries.size, measured.size,
            clock(diaries.mapNotNull { it.bed }, zone), clock(diaries.mapNotNull { it.lightsOff }, zone), clock(diaries.mapNotNull { it.onset }, zone),
            clock(diaries.mapNotNull { it.wake }, zone), clock(diaries.mapNotNull { it.rise }, zone),
            mean(diaries.mapNotNull { it.latencyMinutes }), mean(diaries.mapNotNull { it.inBedMinutes }), mean(diaries.mapNotNull { it.asleepMinutes }),
            both.sumOf { it.inBedMinutes!! }.takeIf { it > 0 }?.let { bed -> (both.sumOf { it.asleepMinutes!! } * 100.0 / bed).roundToInt().coerceAtMost(100) },
            if (counted.isEmpty()) null else counted.sumOf { it.awakenings.size }.toDouble() / counted.size, mean(counted.map { it.awakeMinutes }),
            if (qualities.isEmpty()) null else qualities.average(), diaries.count { it.sleepiness.isNotEmpty() }, diaries.count { it.naps.isNotEmpty() },
            clock(measured.map { it.start }, zone), clock(measured.map { it.end }, zone), mean(measured.map { it.asleepMinutes }), mean(measured.mapNotNull { it.awakeMinutes }),
        )
    }
}
