package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.Dates
import fr.carnetsante.ui.HealthData
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** One element of a laid-out PDF; [fr.carnetsante.storage.Documents.blocksPdf] draws them. */
sealed interface PdfBlock {
    data class Title(val text: String) : PdfBlock
    data class Heading(val text: String) : PdfBlock
    data class Text(val text: String, val bold: Boolean = false, val muted: Boolean = false) : PdfBlock
    data class Row(val label: String, val value: String, val bold: Boolean = false) : PdfBlock
    data object Space : PdfBlock
}

/**
 * The summary PDF "for the doctor": identity, then fixed sections (allergies, current treatments, history, latest lab
 * report with its out-of-range results, vaccinations) taken from the profile's active records, then the detail of the
 * selection. A section appears only when its category is exported; its content is the current state, except the lab
 * report, taken in the period. The detail follows categories and period. Journal notes stay out: they have their own
 * export by period. Pure: unit tested on the JVM.
 */
object SummaryDoc {
    private val numeric = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    fun blocks(state: Snapshot, selection: Selection, today: LocalDate): List<PdfBlock> {
        val profile = state.profiles.single { it.id == selection.profileId }; val id = profile.id
        val out = mutableListOf<PdfBlock>(PdfBlock.Title("CARNET SANTÉ — SYNTHÈSE"), PdfBlock.Text(profile.name, bold = true))
        Dates.parseDay(profile.birthDate)?.let { birth -> out += PdfBlock.Text(listOf("Né(e) le ${birth.format(numeric)}", Dates.age(profile.birthDate, today)).filter { it.isNotBlank() }.joinToString(" · ")) }
        out += PdfBlock.Text("Synthèse du ${today.format(numeric)}. Informations saisies par le patient ou importées ; ce document n'est pas un avis médical.", muted = true)
        val period = selection.from to selection.to
        if (period != ("" to "")) out += PdfBlock.Text("Détail : ${ExportChoice.periodLine(period)}", muted = true)
        // A dossier's PDF holds only the entries linked to it, first-page sections included (the link rule of Snapshot.select).
        val linked = selection.dossierId?.let { folder -> state.links.filter { it.dossierId == folder }.map { it.entryId }.toSet() }
        // Restricted before reports take in their results: a linked result stays on its own unless its report is linked too.
        val linkedState = if (linked == null) state else state.copy(entries = state.entries.filter { it.id in linked })
        fun records(c: Category) = HealthData.records(linkedState, id, c)
        fun current(c: Category) = HealthData.current(state, id, c).filter { linked == null || it.id in linked }
        // Listed: the chosen categories the PDF can hold (a section, or entries of the profile), journal notes excepted.
        val held = state.entries.filter { it.profileId == id && it.active }.map { it.category }.toSet() + listOf(Category.ALLERGY, Category.TREATMENT, Category.CONDITION, Category.LAB, Category.VACCINE)
        selection.categories?.let { chosen -> out += PdfBlock.Text("Rubriques : ${ExportChoice.order.filter { it in chosen && it in held && it !in Journal.categories }.joinToString(", ") { it.label }}", muted = true) }
        fun wanted(c: Category) = (selection.category == null || selection.category == c) && selection.categories.let { it == null || c in it }
        fun section(category: Category, heading: String, rows: () -> List<PdfBlock>, none: String) {
            if (!wanted(category)) return
            out += PdfBlock.Heading(heading); out += rows().ifEmpty { listOf(PdfBlock.Text(none, muted = true)) }
        }
        val allLabs = records(Category.LAB)
        val labs = allLabs.filter { e -> e.date.take(10).let { (period.first.isEmpty() || it >= period.first) && (period.second.isEmpty() || it <= period.second) } }
        // A report exists, but none with results in the period: say so rather than "none recorded".
        val noLab = if (labs.size < allLabs.size && labBlocks(linkedState, labs).isEmpty() && labBlocks(linkedState, allLabs).isNotEmpty()) "Aucun bilan sur la période." else "Aucun bilan renseigné."
        section(Category.ALLERGY, "ALLERGIES", { current(Category.ALLERGY).map { PdfBlock.Row(it.title, HealthData.subtitle(it), bold = true) } }, "Aucune allergie renseignée.")
        section(Category.TREATMENT, "TRAITEMENTS EN COURS", { current(Category.TREATMENT).map { PdfBlock.Row(it.title, HealthData.subtitle(it)) } }, "Aucun traitement en cours renseigné.")
        section(Category.CONDITION, "ANTÉCÉDENTS", { records(Category.CONDITION).map { e -> PdfBlock.Row(e.title, listOf(day(e), HealthData.subtitle(e)).filter { it.isNotBlank() }.joinToString(" · ")) } }, "Aucun antécédent renseigné.")
        section(Category.LAB, "DERNIER BILAN BIOLOGIQUE", { labBlocks(linkedState, labs) }, noLab)
        section(Category.VACCINE, "VACCINATIONS", { records(Category.VACCINE).map { PdfBlock.Row(it.title, day(it).ifBlank { "Date non renseignée" }) } }, "Aucune vaccination renseignée.")
        out += PdfBlock.Heading("DÉTAIL")
        val detail = state.select(selection).filter { it.category !in Journal.categories }
        if (detail.isEmpty()) out += PdfBlock.Text("Aucun élément sélectionné.", muted = true)
        detail.forEachIndexed { index, e ->
            if (index > 0) out += PdfBlock.Space
            out += PdfBlock.Text("${Dates.display(e.date, short = true)} · ${e.category.label}", bold = true)
            Clinical.summaryLines(e).forEach { out += PdfBlock.Text(it) }
            // Category fields such as an exam's conclusion (a lab report's conclusion is already its notes).
            Clinical.detailLines(e).forEach { (label, value) -> out += PdfBlock.Text("$label : $value") }
            if (e.notes.isNotBlank()) out += PdfBlock.Text(e.notes)
            if (e.practitioner.isNotBlank()) out += PdfBlock.Text("Professionnel : ${e.practitioner}")
            out += PdfBlock.Text("Source : ${e.sourceLabel.ifBlank { e.source.label }}", muted = true)
            e.attachmentIds.forEach { doc -> out += PdfBlock.Text("Pièce jointe : ${state.documents.single { it.id == doc }.name} (original dans l'export ZIP)", muted = true) }
        }
        return out
    }

    /** The most recent of [reports] with results (own and referenced, as [HealthData.latestAbnormalReport]) and its out-of-range results; empty without one. */
    private fun labBlocks(state: Snapshot, reports: List<Entry>): List<PdfBlock> {
        val (report, results) = reports.asSequence().map { it to HealthData.reportResults(state, it) }.firstOrNull { it.second.isNotEmpty() } ?: return emptyList()
        val abnormal = results.filter { it.abnormal() }.map { r ->
            val range = Clinical.formatRange(r).takeIf { it.isNotEmpty() }?.let { " (normes : ${"$it ${r.unit}".trim()})" }.orEmpty()
            // The flag's wording, so that a critical result (HH, LL, AA) or a flagged qualitative value reads as such.
            val flag = Vocabulary.interpretations.find { it.code == r.flag() }?.label?.let { " · $it" }.orEmpty()
            PdfBlock.Row(r.name, "${Clinical.formatResult(r)}$range$flag", bold = true)
        }
        return listOf(PdfBlock.Text("${report.title} · ${day(report).ifBlank { "Date non renseignée" }}")) + abnormal.ifEmpty { listOf(PdfBlock.Text("Aucun résultat hors normes.", muted = true)) }
    }

    /** "17 nov. 2026", without the time of a dated measure; blank without a date. */
    private fun day(e: Entry): String = if (e.date.isBlank()) "" else Dates.display(e.date, short = true).substringBefore(" ·")
}
