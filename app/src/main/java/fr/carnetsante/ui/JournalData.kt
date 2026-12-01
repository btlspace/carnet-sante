package fr.carnetsante.ui

import fr.carnetsante.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What the Journal tab shows, computed from the vault. Pure java.time: unit tested on the JVM. */
object JournalData {
    /** Active mood notes of a profile, most recent first. */
    fun moods(snapshot: Snapshot, profileId: String): List<Entry> =
        snapshot.entries.filter { it.profileId == profileId && it.active && it.category == Category.MOOD }
            .sortedByDescending { HealthData.instant(it) ?: Instant.EPOCH }

    /** Mood notes written on one local day of the phone. */
    fun moodsOn(snapshot: Snapshot, profileId: String, day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Entry> =
        moods(snapshot, profileId).filter { Periods.localDay(it.date, zone) == day }

    /** One mean level per local day, days ascending, in the format of [Sparkline]. */
    fun moodPoints(entries: List<Entry>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<Double>>> =
        entries.mapNotNull { e -> val day = Periods.localDay(e.date, zone); val level = Journal.level(e); if (day == null || level == null) null else day to level }
            .groupBy({ it.first }, { it.second }).toSortedMap().map { (day, levels) -> day to listOf(levels.average()) }

    /** "Stress 7/10 · Fatigue 3/10": the factors that were set, in the order of the vocabulary; empty without any. */
    fun factorsLine(entry: Entry): String {
        val factors = Journal.factors(entry)
        return Vocabulary.moodFactors.mapNotNull { f -> factors[f.code]?.let { "${f.label} $it/10" } }.joinToString(" · ")
    }

    /** Label of a mood level ("Content"), or empty for an unknown level. */
    fun levelLabel(level: Int?): String = Vocabulary.moodLevels.find { it.code == level?.toString() }?.label.orEmpty()

    private val dayMonth = DateTimeFormatter.ofPattern("dd/MM")

    /** "Nuit du 30/11 au 01/12": a night is named by the evening before and the wake-up day. */
    fun nightLabel(wakeDate: LocalDate): String = "Nuit du ${wakeDate.minusDays(1).format(dayMonth)} au ${wakeDate.format(dayMonth)}"
}
