package fr.carnetsante.core

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

data class MoodRow(val period: Period, val count: Int, val average: Double, val min: Int, val max: Int, val factors: Map<String, Double>, val comments: List<String>)

data class JournalExportRequest(val profileId: String, val kinds: Set<Category>, val granularity: Granularity, val from: LocalDate, val to: LocalDate)

object JournalReport {
    /** Active mood notes of the profile whose local day is in [from, to], grouped by period. Empty periods are omitted; a factor is averaged over the notes that set it. */
    fun mood(snapshot: Snapshot, profileId: String, granularity: Granularity, from: LocalDate, to: LocalDate, zone: ZoneId): List<MoodRow> =
        snapshot.entries.asSequence().filter { it.active && it.profileId == profileId && it.category == Category.MOOD }
            .mapNotNull { e -> val day = Periods.localDay(e.date, zone); val level = Journal.level(e); if (day == null || level == null || day < from || day > to) null else Triple(day, e, level) }
            .sortedWith(compareBy({ it.first }, { it.second.date }))
            .groupBy { Periods.of(it.first, granularity) }.toSortedMap(compareBy { it.start })
            .map { (period, items) ->
                val levels = items.map { it.third }
                val factors = Vocabulary.moodFactors.mapNotNull { f -> items.mapNotNull { Journal.factors(it.second)[f.code] }.takeIf { it.isNotEmpty() }?.let { f.code to it.average() } }.toMap()
                MoodRow(period, levels.size, levels.average(), levels.min(), levels.max(), factors, items.map { it.second.notes.trim() }.filter { it.isNotEmpty() })
            }
}

object JournalExport {
    private val csvFactorNames = mapOf("stress" to "stress", "anxiety" to "anxiete", "fatigue" to "fatigue", "energy" to "energie", "boredom" to "ennui", "irritability" to "irritabilite")
    private fun fileName(g: Granularity) = "humeur-" + when (g) { Granularity.DAY -> "jour"; Granularity.WEEK -> "semaine"; Granularity.MONTH -> "mois" } + ".csv"
    private fun number(x: Double) = Clinical.format(Math.round(x * 10) / 10.0)
    private fun decimal(x: Double) = "%.1f".format(Locale.ROOT, x)

    fun csv(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): Map<String, String> {
        if (Category.MOOD !in request.kinds) return emptyMap()
        val header = listOf("periode", "debut", "fin", "notes", "humeur_moyenne", "humeur_min", "humeur_max") + Vocabulary.moodFactors.map { csvFactorNames.getValue(it.code) } + "commentaires"
        val rows = JournalReport.mood(snapshot, request.profileId, request.granularity, request.from, request.to, zone).map { r ->
            csvLine(listOf(r.period.label, r.period.start.toString(), r.period.end.toString(), "${r.count}", decimal(r.average), "${r.min}", "${r.max}") +
                Vocabulary.moodFactors.map { f -> r.factors[f.code]?.let(::decimal).orEmpty() } + r.comments.joinToString(" | "))
        }
        return mapOf(fileName(request.granularity) to (listOf(header.joinToString(",")) + rows).joinToString("\r\n"))
    }

    fun lines(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): List<String> {
        val name = snapshot.profiles.find { it.id == request.profileId }?.name.orEmpty()
        val out = mutableListOf("CARNET SANTÉ — JOURNAL", name, "Du ${Periods.format(request.from)} au ${Periods.format(request.to)} · par ${request.granularity.label.lowercase()}",
            "Notes personnelles : ce document n'est pas un avis médical.", "")
        if (Category.MOOD in request.kinds) {
            out += "HUMEUR"
            val rows = JournalReport.mood(snapshot, request.profileId, request.granularity, request.from, request.to, zone)
            if (rows.isEmpty()) out += "Aucune note d'humeur sur la période."
            rows.forEach { r ->
                val range = if (r.count > 1) " (de ${r.min} à ${r.max})" else ""
                out += "${r.period.label} — humeur moyenne ${number(r.average)}/5$range, ${r.count} ${if (r.count > 1) "notes" else "note"}"
                if (r.factors.isNotEmpty()) out += Vocabulary.moodFactors.mapNotNull { f -> r.factors[f.code]?.let { "${f.label} ${number(it)}/10" } }.joinToString(" · ")
                r.comments.forEach { out += "« $it »" }
            }
        }
        return out
    }
}
