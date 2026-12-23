package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.Dates
import fr.carnetsante.ui.HealthData
import java.time.LocalDate

/**
 * The two PDFs « for a carer » (mockup, rules 36 and 37), as [PdfBlock]s:
 * - [summary], the health summary: one page with the allergies, the current treatments, the medical history, the family
 *   history and the vaccines, in this order, each as a table; an empty section stays written;
 * - [blocks], the detailed carnet: the records of the chosen categories and period, one table per category, after the
 *   out-of-range results of the latest lab report.
 * Journal notes stay out of both: they have their own export by period. Pure: unit tested on the JVM.
 */
object SummaryDoc {
    /** The sections of the health summary, in the order they are printed. */
    val sections = listOf(Category.ALLERGY, Category.TREATMENT, Category.CONDITION, Category.FAMILY, Category.VACCINE)

    /** The printed title of each section. */
    val titles = mapOf(Category.ALLERGY to "Allergies", Category.TREATMENT to "Traitements en cours", Category.CONDITION to "Antécédents médicaux",
        Category.FAMILY to "Antécédents familiaux", Category.VACCINE to "Vaccins")

    /** The sections offered for [profileId]: all of them, but the family history of an animal that has none. */
    fun offered(state: Snapshot, profileId: String): List<Category> {
        val animal = state.profiles.find { it.id == profileId }?.animal == true
        return sections.filter { it != Category.FAMILY || !animal || state.entries.any { e -> e.active && e.profileId == profileId && e.category == Category.FAMILY } }
    }

    /** What the health summary prints: its [sections], and the social security number ([nir]) when the profile has one. */
    data class Options(val sections: Set<Category> = SummaryDoc.sections.toSet(), val nir: Boolean = true)

    /**
     * The records of each section of the health summary, in the order of [sections]: active allergies, treatments in
     * progress, the whole medical history (current first), the family history and the vaccines, most recent first.
     */
    fun summaryEntries(state: Snapshot, profileId: String): Map<Category, List<Entry>> = sections.associateWith { c ->
        when (c) {
            Category.ALLERGY, Category.TREATMENT -> HealthData.current(state, profileId, c)
            Category.CONDITION -> HealthData.records(state, profileId, c).sortedBy { HealthData.group(it) != "Actuels" }
            Category.FAMILY -> HealthData.records(state, profileId, c).sortedBy { e -> Vocabulary.familyMembers.indexOfFirst { it.code == Clinical.details(e)["relationship"] } }
            else -> HealthData.records(state, profileId, c)
        }
    }

    /** « Née le 12 mars 1980 · 46 ans · Féminin », « Chat · 4 ans · Mâle »; blank when nothing is known. */
    fun identity(profile: Profile, today: LocalDate): String = listOfNotNull(
        profile.species.takeIf { profile.animal && it.isNotBlank() },
        profile.birthDate.takeIf { it.isNotBlank() }?.let { birth ->
            val born = when (profile.gender) { "female" -> "Née"; "male" -> "Né"; else -> "Né(e)" }
            "$born ${if (birth.length == 10) "le" else "en"} ${frenchDate(birth)}"
        },
        Dates.age(profile.birthDate, today).ifEmpty { null },
        when (profile.gender) { "female" -> if (profile.animal) "Femelle" else "Féminin"; "male" -> if (profile.animal) "Mâle" else "Masculin"; "other" -> "Autre"; else -> null },
    ).joinToString(" · ")

    /** The header of a document of [profile]: its name, its identity, its social security number when [nir] and it has one. */
    fun header(profile: Profile, document: String, today: LocalDate, nir: Boolean = false): PdfBlock.Header = PdfBlock.Header(
        document, profile.name,
        listOfNotNull(identity(profile, today).ifEmpty { null }, profile.nir.takeIf { nir && it.isNotEmpty() }?.let { "N° de sécurité sociale : ${Nir.format(it)}" }),
        "Édité le ${frenchDate(today.toString())}",
    )

    /** The health summary of [profileId] (see [SummaryDoc]). */
    fun summary(state: Snapshot, profileId: String, today: LocalDate, options: Options = Options()): List<PdfBlock> {
        val profile = state.profiles.single { it.id == profileId }
        val entries = summaryEntries(state, profileId)
        val out = mutableListOf<PdfBlock>(header(profile, "Résumé de santé", today, options.nir))
        val offered = offered(state, profileId)
        fun section(category: Category, none: String, table: (List<Entry>) -> PdfBlock.Table) {
            if (category !in options.sections || category !in offered) return
            out += PdfBlock.Heading(titles.getValue(category))
            val list = entries[category].orEmpty()
            // An ongoing pregnancy is said first, with its due date and how far it is (rule 38).
            if (category == Category.CONDITION) list.firstNotNullOfOrNull { Pregnancy.summaryLine(it, today) }?.let { out += PdfBlock.Text(it, bold = true) }
            out += if (list.isEmpty()) PdfBlock.Text(none, muted = true) else table(list)
        }
        section(Category.ALLERGY, "Aucune allergie connue du carnet.") { list ->
            val severe = list.mapIndexedNotNull { i, e -> i.takeIf { Clinical.details(e)["criticality"] == "high" } }
            PdfBlock.Table(columns("Allergène", "Réaction", "Gravité", "Depuis"), list.map { e ->
                val d = Clinical.details(e)
                listOf(e.title, d["reaction"].orEmpty(), when (d["criticality"]) { "high" -> "Élevée"; "low" -> "Faible"; else -> "Non précisée" }, day(e))
            }, warn = severe.flatMap { listOf(it to 0, it to 2) }.toSet())
        }
        section(Category.TREATMENT, "Aucun traitement en cours dans le carnet.") { list ->
            PdfBlock.Table(columns("Médicament", "Posologie", "Depuis", "Prescrit par"), list.map { e ->
                val d = Clinical.details(e)
                listOf(e.title, listOfNotNull(d["dose"], d["frequency"], d["times"]?.split(",")?.filter { it.isNotBlank() }?.joinToString(", ") { fr.carnetsante.core.Hours.text(it.trim()) }?.let { "à $it" })
                    .filter { it.isNotBlank() }.joinToString(", "), day(e), e.practitioner)
            })
        }
        section(Category.CONDITION, "Aucun antécédent médical dans le carnet.") { list ->
            PdfBlock.Table(columns("Antécédent", "Nature", "Depuis", "État"), list.map { e ->
                listOf(e.title, label(e, "conditionKind"), day(e), listOf(label(e, "clinicalStatus"), Clinical.details(e)["endDate"]?.let { "(${frenchDate(it)})" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" "))
            })
        }
        section(Category.FAMILY, "Aucun antécédent familial dans le carnet.") { list ->
            // One row per disease: an imported family history may name several for the same family member.
            PdfBlock.Table(columns("Maladie", "Membre de la famille", "Âge au diagnostic", ""), list.flatMap { e ->
                val conditions = Clinical.familyConditions(e)
                conditions.mapIndexed { i, c ->
                    listOf(if (i == 0 && conditions.size == 1) e.title else c.name, label(e, "relationship"), c.onsetAge.let { if (it.toIntOrNull() != null) "$it ans" else it }, if (c.deceased) "Décès lié à cette maladie" else "")
                }.ifEmpty { listOf(listOf(e.title, label(e, "relationship"), "", "")) }
            })
        }
        section(Category.VACCINE, "Aucun vaccin dans le carnet.") { list ->
            PdfBlock.Table(columns("Vaccin", "Date", "Dose", "Prochain rappel"), list.map { e ->
                val d = Clinical.details(e)
                listOf(e.title, day(e).ifBlank { "Date non renseignée" }, d["doseNumber"].orEmpty().let { if (it.isNotEmpty() && it.all(Char::isDigit)) "Dose $it" else it }, d["nextDose"]?.let(::frenchDate).orEmpty())
            })
        }
        return out
    }

    /** The four columns of a summary table: the same widths in every section, so that the page reads as one grid. */
    private fun columns(a: String, b: String, c: String, d: String) = listOf(PdfColumn(a, 28f), PdfColumn(b, 30f), PdfColumn(c, 22f), PdfColumn(d, 20f))
    private fun label(e: Entry, key: String): String = Clinical.details(e)[key]?.let { v -> Vocabulary.fields(e.category).find { it.key == key }?.display(v) }.orEmpty()

    /** The detailed carnet of [selection] (see [SummaryDoc]). A dossier's PDF holds only the entries linked to it. */
    fun blocks(state: Snapshot, selection: Selection, today: LocalDate): List<PdfBlock> {
        val profile = state.profiles.single { it.id == selection.profileId }; val id = profile.id
        val dossier = selection.dossierId?.let { folder -> state.dossiers.find { it.id == folder } }
        val out = mutableListOf<PdfBlock>(header(profile, if (dossier != null) "Dossier de suivi" else "Carnet détaillé", today))
        out += PdfBlock.Space
        dossier?.let { out += PdfBlock.Text(it.title, bold = true) }
        val period = selection.from to selection.to
        if (period != ("" to "")) out += PdfBlock.Text("Période : ${ExportChoice.periodLine(period).replaceFirstChar { it.lowercase() }}", muted = true)
        val detail = state.select(selection).filter { it.category !in Journal.categories }
        selection.categories?.let { chosen ->
            val held = detail.map { it.category }.toSet()
            out += PdfBlock.Text("Rubriques : ${ExportChoice.order.filter { it in chosen && it in held }.joinToString(", ") { it.label }.ifEmpty { "aucune" }}", muted = true)
        }
        // Restricted to the dossier before reports take in their results: a linked result stays on its own unless its report is linked too.
        val linked = selection.dossierId?.let { folder -> state.links.filter { it.dossierId == folder }.map { it.entryId }.toSet() }
        val scoped = if (linked == null) state else state.copy(entries = state.entries.filter { it.id in linked })
        fun wanted(c: Category) = (selection.category == null || selection.category == c) && selection.categories.let { it == null || c in it }
        fun inPeriod(e: Entry) = e.date.take(10).let { (period.first.isEmpty() || it >= period.first) && (period.second.isEmpty() || it <= period.second) }
        if (wanted(Category.LAB)) abnormal(state, HealthData.records(scoped, id, Category.LAB).filter(::inPeriod))?.let { (report, results) ->
            out += PdfBlock.Heading("Dernier bilan : résultats hors normes")
            out += PdfBlock.Text("${report.title} · ${day(report).ifBlank { "date non renseignée" }}", muted = true)
            out += PdfBlock.Table(listOf(PdfColumn("Analyse", 34f), PdfColumn("Résultat", 22f), PdfColumn("Normes", 24f), PdfColumn("Interprétation", 20f)), results.map { r ->
                listOf(r.name, Clinical.formatResult(r), Clinical.formatRange(r).takeIf { it.isNotEmpty() }?.let { "$it ${r.unit}".trim() }.orEmpty(),
                    Vocabulary.interpretations.find { it.code == r.flag() }?.label.orEmpty())
            }, warn = results.indices.flatMap { listOf(it to 1, it to 3) }.toSet())
        }
        if (detail.isEmpty()) out += listOf(PdfBlock.Space, PdfBlock.Text("Aucun élément sur cette sélection.", muted = true))
        ExportChoice.order.forEach { category ->
            val list = detail.filter { it.category == category }
            if (list.isEmpty()) return@forEach
            out += PdfBlock.Heading(category.label)
            // A family history is not dated: its column gives the family member instead.
            val family = category == Category.FAMILY
            out += PdfBlock.Table(listOf(PdfColumn(if (family) "Membre de la famille" else "Date", 18f), PdfColumn("Intitulé", 28f), PdfColumn("Détails", 36f), PdfColumn(if (family) "" else "Soignant", 18f)), list.map { e ->
                listOf(if (family) label(e, "relationship") else Dates.display(e.date, short = true), e.title.trim(), details(state, e), e.practitioner.trim())
            })
        }
        return out
    }

    /** Everything a record says besides its title, one item per line: value, results, prescription lines, fields, notes, source and PDFs. */
    private fun details(state: Snapshot, e: Entry): String {
        val lines = Clinical.summaryLines(e)
        // The first line is the title, followed by the value when there is one.
        val value = lines.first().removePrefix(e.title.trim()).trim()
        val fields = Clinical.detailLines(e).filterNot { e.category == Category.FAMILY && it.first == "Membre de la famille" }.map { (label, value) -> "$label : $value" }
        return (listOf(value) + lines.drop(1).map { it.trim().removePrefix("• ") } + fields + e.notes.trim() +
            (if (e.source == Source.MANUAL) "" else "Source : ${e.sourceLabel.ifBlank { e.source.label }}") +
            e.attachmentIds.mapNotNull { doc -> state.documents.find { it.id == doc }?.let { "PDF joint : ${it.name}" } }).filter { it.isNotBlank() }.joinToString("\n")
    }

    /** The most recent of [reports] with results (own and referenced) and its out-of-range results; null without any. */
    private fun abnormal(state: Snapshot, reports: List<Entry>): Pair<Entry, List<ResultInput>>? {
        val (report, results) = reports.asSequence().map { it to HealthData.reportResults(state, it) }.firstOrNull { it.second.isNotEmpty() } ?: return null
        return results.filter { it.abnormal() }.takeIf { it.isNotEmpty() }?.let { report to it }
    }

    /** « 17 nov. 2026 », « mars 2020 », « 1998 »: a record's day without its time; blank without a date. */
    private fun day(e: Entry): String = when {
        e.date.isBlank() -> ""
        e.date.trim().length <= 7 -> frenchDate(e.date.trim())
        else -> Dates.display(e.date, short = true).substringBefore(" ·")
    }
}
