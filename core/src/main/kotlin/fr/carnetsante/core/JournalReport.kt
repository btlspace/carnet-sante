package fr.carnetsante.core

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

data class MoodRow(val period: Period, val count: Int, val average: Double, val min: Int, val max: Int, val factors: Map<String, Double>, val comments: List<String>)

/** One period of sleep: [nights] and the averages count only nights with at least one session; [stages] are per-night averages over the [stagedNights] that have stages; [quality] averages the period's notes. */
data class SleepRow(val period: Period, val nights: Int, val asleepAverage: Long, val inBedAverage: Long, val asleepTotal: Long, val stagedNights: Int, val stages: SleepStages?, val quality: Double?, val comments: List<String>)

/** One period of intakes of one medication: only answers that were recorded are counted, never doses that were merely scheduled. */
data class IntakeRow(val period: Period, val medication: String, val taken: Int, val skipped: Int)

/** One period of one medication beside the mood of the same period. [moodAverage] is null when the period has no mood note. */
data class MoodIntakeRow(val period: Period, val medication: String, val taken: Int, val skipped: Int, val moodAverage: Double?, val moodCount: Int) {
    val adherence: Int get() = Math.round(100.0 * taken / (taken + skipped)).toInt()
}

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

    /** Nights (with a session and/or a quality note) whose wake-up day is in [from, to], grouped by period. Empty periods are omitted; averages are rounded to the minute. */
    fun sleep(snapshot: Snapshot, profileId: String, granularity: Granularity, from: LocalDate, to: LocalDate, zone: ZoneId): List<SleepRow> =
        Sleep.nights(snapshot, profileId, from, to, zone).groupBy { Periods.of(it.wakeDate, granularity) }.toSortedMap(compareBy { it.start })
            .map { (period, all) ->
                val slept = all.filter { it.sessions.isNotEmpty() }
                val staged = slept.mapNotNull { it.stages }
                fun perNight(minutes: (SleepStages) -> Long) = Math.round(staged.sumOf(minutes).toDouble() / staged.size)
                val stages = if (staged.isEmpty()) null else SleepStages(perNight { it.deep }, perNight { it.light }, perNight { it.rem }, perNight { it.awake }, perNight { it.other })
                fun average(total: Long) = if (slept.isEmpty()) 0L else Math.round(total.toDouble() / slept.size)
                val asleepTotal = slept.sumOf { it.asleepMinutes }
                val levels = all.mapNotNull { n -> n.note?.let { Journal.level(it) } }
                SleepRow(period, slept.size, average(asleepTotal), average(slept.sumOf { it.inBedMinutes }), asleepTotal, staged.size, stages,
                    if (levels.isEmpty()) null else levels.average(), all.mapNotNull { it.note?.notes?.trim() }.filter { it.isNotEmpty() })
            }

    /** Recorded intakes whose local day is in [from, to], per period and medication (the linked treatment's current title, else the intake's own, trimmed, grouped without case). Empty periods are omitted. */
    fun intakes(snapshot: Snapshot, profileId: String, granularity: Granularity, from: LocalDate, to: LocalDate, zone: ZoneId): List<IntakeRow> =
        snapshot.entries.asSequence().filter { it.active && it.profileId == profileId && it.category == Category.INTAKE }
            .mapNotNull { e ->
                val day = Periods.localDay(e.date, zone); val status = Journal.details(e)["intakeStatus"]
                val name = (Journal.treatment(snapshot, e)?.title ?: e.title).trim()
                if (day == null || day < from || day > to || status == null) null else Triple(Periods.of(day, granularity), name, status == "completed")
            }
            .sortedBy { it.first.start }.groupBy { it.first to it.second.lowercase() }
            .map { (key, items) -> IntakeRow(key.first, items.first().second, items.count { it.third }, items.count { !it.third }) }
            .sortedWith(compareBy({ it.period.start }, { it.medication.lowercase() }, { it.medication }))

    /** The rows of [intakes], each completed with the mood average and note count of its period; a period with mood but no intake has no row. */
    fun moodAndIntakes(snapshot: Snapshot, profileId: String, granularity: Granularity, from: LocalDate, to: LocalDate, zone: ZoneId): List<MoodIntakeRow> {
        val moods = mood(snapshot, profileId, granularity, from, to, zone).associateBy { it.period }
        return intakes(snapshot, profileId, granularity, from, to, zone).map { r -> val m = moods[r.period]; MoodIntakeRow(r.period, r.medication, r.taken, r.skipped, m?.average, m?.count ?: 0) }
    }
}

object JournalExport {
    private val csvFactorNames = mapOf("stress" to "stress", "anxiety" to "anxiete", "fatigue" to "fatigue", "energy" to "energie", "boredom" to "ennui", "irritability" to "irritabilite")
    private fun fileName(kind: String, g: Granularity) = "$kind-" + when (g) { Granularity.DAY -> "jour"; Granularity.WEEK -> "semaine"; Granularity.MONTH -> "mois" } + ".csv"
    private fun number(x: Double) = Clinical.format(Math.round(x * 10) / 10.0)
    private fun decimal(x: Double) = "%.1f".format(Locale.ROOT, x)

    fun csv(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): Map<String, String> {
        val out = linkedMapOf<String, String>()
        if (Category.MOOD in request.kinds) out += mood(snapshot, request, zone)
        if (Category.SLEEP in request.kinds) out += sleep(snapshot, request, zone)
        if (Category.INTAKE in request.kinds) out += intakes(snapshot, request, zone)
        if (Category.MOOD in request.kinds && Category.INTAKE in request.kinds) out += moodAndIntakes(snapshot, request, zone)
        return out
    }

    private fun moodAndIntakes(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): Map<String, String> {
        val rows = JournalReport.moodAndIntakes(snapshot, request.profileId, request.granularity, request.from, request.to, zone).map { r ->
            csvLine(listOf(r.period.label, r.period.start.toString(), r.period.end.toString(), r.medication, "${r.taken}", "${r.skipped}", "${r.adherence}", r.moodAverage?.let(::decimal).orEmpty(), "${r.moodCount}"))
        }
        return if (rows.isEmpty()) emptyMap() else mapOf(fileName("humeur-prises", request.granularity) to (listOf("periode,debut,fin,medicament,prises,non_prises,observance_pct,humeur_moyenne,notes_humeur") + rows).joinToString("\r\n"))
    }

    private fun intakes(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): Map<String, String> {
        val rows = JournalReport.intakes(snapshot, request.profileId, request.granularity, request.from, request.to, zone).map { r ->
            csvLine(listOf(r.period.label, r.period.start.toString(), r.period.end.toString(), r.medication, "${r.taken}", "${r.skipped}"))
        }
        return mapOf(fileName("prises", request.granularity) to (listOf("periode,debut,fin,medicament,prises,non_prises") + rows).joinToString("\r\n"))
    }

    private fun mood(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): Map<String, String> {
        val header = listOf("periode", "debut", "fin", "notes", "humeur_moyenne", "humeur_min", "humeur_max") + Vocabulary.moodFactors.map { csvFactorNames.getValue(it.code) } + "commentaires"
        val rows = JournalReport.mood(snapshot, request.profileId, request.granularity, request.from, request.to, zone).map { r ->
            csvLine(listOf(r.period.label, r.period.start.toString(), r.period.end.toString(), "${r.count}", decimal(r.average), "${r.min}", "${r.max}") +
                Vocabulary.moodFactors.map { f -> r.factors[f.code]?.let(::decimal).orEmpty() } + r.comments.joinToString(" | "))
        }
        return mapOf(fileName("humeur", request.granularity) to (listOf(header.joinToString(",")) + rows).joinToString("\r\n"))
    }

    private fun sleep(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): Map<String, String> {
        val header = "periode,debut,fin,nuits,sommeil_moyen_min,au_lit_moyen_min,sommeil_total_min,nuits_avec_phases,profond_moyen_min,leger_moyen_min,paradoxal_moyen_min,eveil_moyen_min,qualite_moyenne,commentaires"
        val rows = JournalReport.sleep(snapshot, request.profileId, request.granularity, request.from, request.to, zone).map { r ->
            val timed = r.nights > 0
            fun minutes(x: Long?) = if (timed && x != null) "$x" else ""
            csvLine(listOf(r.period.label, r.period.start.toString(), r.period.end.toString(), "${r.nights}", minutes(r.asleepAverage), minutes(r.inBedAverage), minutes(r.asleepTotal), if (timed) "${r.stagedNights}" else "",
                minutes(r.stages?.deep), minutes(r.stages?.light), minutes(r.stages?.rem), minutes(r.stages?.awake), r.quality?.let(::decimal).orEmpty(), r.comments.joinToString(" | ")))
        }
        return mapOf(fileName("sommeil", request.granularity) to (listOf(header) + rows).joinToString("\r\n"))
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
                val range = if (r.min != r.max) " (de ${r.min} à ${r.max})" else ""
                out += "${r.period.label} — humeur moyenne ${number(r.average)}/5$range, ${r.count} ${if (r.count > 1) "notes" else "note"}"
                if (r.factors.isNotEmpty()) out += Vocabulary.moodFactors.mapNotNull { f -> r.factors[f.code]?.let { "${f.label} ${number(it)}/10" } }.joinToString(" · ")
                r.comments.forEach { out += "« $it »" }
            }
        }
        if (Category.SLEEP in request.kinds) {
            if (out.last().isNotEmpty()) out += ""
            out += "SOMMEIL"
            val rows = JournalReport.sleep(snapshot, request.profileId, request.granularity, request.from, request.to, zone)
            if (rows.isEmpty()) out += "Aucune nuit sur la période."
            rows.forEach { r ->
                val quality = r.quality?.let { " · qualité ${number(it)}/5" }.orEmpty()
                if (r.nights == 0) { out += "${r.period.label} — pas de donnée de sommeil$quality" } else {
                    val bed = if (r.inBedAverage != r.asleepAverage) " (au lit ${Sleep.duration(r.inBedAverage)})" else ""
                    out += "${r.period.label} — ${Sleep.duration(r.asleepAverage)} de sommeil en moyenne sur ${r.nights} ${if (r.nights > 1) "nuits" else "nuit"}$bed$quality"
                    r.stages?.let { out += "Phases en moyenne sur ${r.stagedNights} ${if (r.stagedNights > 1) "nuits" else "nuit"} : Profond ${Sleep.duration(it.deep)} · Léger ${Sleep.duration(it.light)} · Paradoxal ${Sleep.duration(it.rem)} · Éveil ${Sleep.duration(it.awake)}" }
                }
                r.comments.forEach { out += "« $it »" }
            }
        }
        if (Category.INTAKE in request.kinds) {
            if (out.last().isNotEmpty()) out += ""
            out += "PRISES DE MÉDICAMENTS"
            val rows = JournalReport.intakes(snapshot, request.profileId, request.granularity, request.from, request.to, zone)
            if (rows.isEmpty()) out += "Aucune prise sur la période."
            rows.forEach { r -> out += "${r.period.label} — ${r.medication} : ${r.taken} ${if (r.taken > 1) "prises" else "prise"}, ${r.skipped} ${if (r.skipped > 1) "non prises" else "non prise"}" }
        }
        if (Category.MOOD in request.kinds && Category.INTAKE in request.kinds) {
            val rows = JournalReport.moodAndIntakes(snapshot, request.profileId, request.granularity, request.from, request.to, zone)
            if (rows.isNotEmpty()) {
                if (out.last().isNotEmpty()) out += ""
                out += "HUMEUR ET MÉDICAMENTS"
                rows.forEach { r ->
                    val mood = r.moodAverage?.let { "humeur moyenne ${number(it)}/5 (${r.moodCount} ${if (r.moodCount > 1) "notes" else "note"})" } ?: "pas de note d'humeur"
                    val total = r.taken + r.skipped
                    out += "${r.period.label} — ${r.medication} : ${r.taken} ${if (r.taken > 1) "prises" else "prise"} sur $total (${r.adherence} %) · $mood"
                }
                out += "Lecture côte à côte : ce tableau ne prouve aucun lien de cause à effet."
            }
        }
        return out
    }
}
