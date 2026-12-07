package fr.carnetsante

import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId

/**
 * The PDF of the journal (mood, sleep, intakes) over a period, as [PdfBlock]s in the style every PDF shares (mockup,
 * rule 36): one table per kind of note, one row per period, then the comments. The figures are those of [JournalReport],
 * the same as the CSV export. Pure: unit tested on the JVM.
 */
object JournalDoc {
    fun blocks(state: Snapshot, request: JournalExportRequest, zone: ZoneId, today: LocalDate): List<PdfBlock> {
        val profile = state.profiles.single { it.id == request.profileId }
        val out = mutableListOf<PdfBlock>(SummaryDoc.header(profile, "Humeur, sommeil et prises", today))
        out += PdfBlock.Space
        out += PdfBlock.Text("Du ${Periods.format(request.from)} au ${Periods.format(request.to)}, par ${request.granularity.label.lowercase()}", muted = true)
        val (g, from, to) = Triple(request.granularity, request.from, request.to)
        if (Category.MOOD in request.kinds) {
            out += PdfBlock.Heading("Humeur")
            val rows = JournalReport.mood(state, profile.id, g, from, to, zone)
            if (rows.isEmpty()) out += PdfBlock.Text("Aucune note d'humeur sur la période.", muted = true) else {
                out += PdfBlock.Table(listOf(PdfColumn("Période", 24f), PdfColumn("Humeur moyenne", 16f), PdfColumn("Étendue", 12f), PdfColumn("Notes", 8f), PdfColumn("Facteurs, sur 10", 40f)), rows.map { r ->
                    listOf(r.period.label, "${number(r.average)}/5", if (r.min != r.max) "${r.min} à ${r.max}" else "${r.min}", "${r.count}",
                        Vocabulary.moodFactors.mapNotNull { f -> r.factors[f.code]?.let { "${f.label} ${number(it)}" } }.joinToString(" · "))
                })
                comments(out, rows.map { it.period to it.comments })
            }
        }
        if (Category.SLEEP in request.kinds) {
            out += PdfBlock.Heading("Sommeil")
            val rows = JournalReport.sleep(state, profile.id, g, from, to, zone)
            if (rows.isEmpty()) out += PdfBlock.Text("Aucune nuit sur la période.", muted = true) else {
                out += PdfBlock.Table(listOf(PdfColumn("Période", 24f), PdfColumn("Nuits", 8f), PdfColumn("Sommeil moyen", 14f), PdfColumn("Au lit", 10f), PdfColumn("Qualité", 10f), PdfColumn("Phases, en moyenne", 34f)), rows.map { r ->
                    val timed = r.nights > 0
                    listOf(r.period.label, "${r.nights}", if (timed) Sleep.duration(r.asleepAverage) else "", if (timed && r.inBedAverage != r.asleepAverage) Sleep.duration(r.inBedAverage) else "",
                        r.quality?.let { "${number(it)}/5" }.orEmpty(),
                        // The stages are averaged over the nights that have some: said when they are not all the nights.
                        r.stages?.let { "Profond ${Sleep.duration(it.deep)} · Léger ${Sleep.duration(it.light)} · Paradoxal ${Sleep.duration(it.rem)} · Éveil ${Sleep.duration(it.awake)}" +
                            if (r.stagedNights != r.nights) " (sur ${r.stagedNights} ${if (r.stagedNights > 1) "nuits" else "nuit"})" else "" }.orEmpty())
                })
                comments(out, rows.map { it.period to it.comments })
            }
        }
        if (Category.INTAKE in request.kinds) {
            out += PdfBlock.Heading("Prises de médicaments")
            val rows = JournalReport.intakes(state, profile.id, g, from, to, zone)
            if (rows.isEmpty()) out += PdfBlock.Text("Aucune prise sur la période.", muted = true)
            else out += PdfBlock.Table(listOf(PdfColumn("Période", 28f), PdfColumn("Médicament", 40f), PdfColumn("Prises", 16f), PdfColumn("Non prises", 16f)), rows.map { r ->
                listOf(r.period.label, r.medication, "${r.taken}", "${r.skipped}")
            }, warn = rows.indices.filter { rows[it].skipped > 0 }.map { it to 3 }.toSet())
        }
        if (Category.MOOD in request.kinds && Category.INTAKE in request.kinds) {
            val rows = JournalReport.moodAndIntakes(state, profile.id, g, from, to, zone)
            if (rows.isNotEmpty()) {
                out += PdfBlock.Heading("Humeur et médicaments")
                out += PdfBlock.Table(listOf(PdfColumn("Période", 24f), PdfColumn("Médicament", 28f), PdfColumn("Prises", 14f), PdfColumn("Observance", 12f), PdfColumn("Humeur moyenne", 22f)), rows.map { r ->
                    listOf(r.period.label, r.medication, "${r.taken} sur ${r.taken + r.skipped}", "${r.adherence} %",
                        r.moodAverage?.let { "${number(it)}/5 (${r.moodCount} ${if (r.moodCount > 1) "notes" else "note"})" } ?: "Pas de note")
                })
                out += PdfBlock.Note("Lecture côte à côte : ce tableau ne prouve aucun lien de cause à effet.")
            }
        }
        return out
    }

    /** The comments written in each period, under its table: the period in bold, then each comment in quotes. */
    private fun comments(out: MutableList<PdfBlock>, periods: List<Pair<Period, List<String>>>) {
        val written = periods.filter { it.second.isNotEmpty() }
        if (written.isEmpty()) return
        out += PdfBlock.Space
        written.forEach { (period, list) ->
            out += PdfBlock.Text(period.label, bold = true)
            list.forEach { out += PdfBlock.Text("« $it »") }
        }
    }

    private fun number(x: Double) = Clinical.format(Math.round(x * 10) / 10.0)
}
