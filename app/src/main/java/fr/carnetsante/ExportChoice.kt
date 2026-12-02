package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.HealthData
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class ExportPeriod(val label: String) { ALL("Toute la période"), MONTHS_3("3 derniers mois"), MONTHS_12("12 derniers mois"), CUSTOM("Dates personnalisées") }

/** What the export dialog offers and the [Selection] it builds from the choices. Pure: unit tested on the JVM. */
object ExportChoice {
    /** The Carnet screen's order (essentials, then the category tiles), then measures, activity and the journal. */
    val order: List<Category> = (HealthData.essentialCategories + HealthData.browseCategories +
        listOf(Category.OTHER, Category.MEASURE, Category.ACTIVITY, Category.MOOD, Category.SLEEP, Category.INTAKE) + Category.entries).distinct()
    private val numeric = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    /** Categories the profile has active entries in, in the order of the Carnet screen; journal categories excluded for the PDF only. */
    fun available(state: Snapshot, profileId: String, format: String): List<Category> {
        val present = state.entries.filter { it.profileId == profileId && it.active }.map { it.category }.toSet()
        return order.filter { it in present && (format != "pdf" || it !in Journal.categories) }
    }

    /** from/to (ISO days, "" = open) of a period; CUSTOM uses [from]/[to], a missing one leaving that side open; null when CUSTOM dates are reversed. */
    fun bounds(period: ExportPeriod, today: LocalDate, from: LocalDate?, to: LocalDate?): Pair<String, String>? = when (period) {
        ExportPeriod.ALL -> "" to ""
        ExportPeriod.MONTHS_3 -> today.minusMonths(3).toString() to today.toString()
        ExportPeriod.MONTHS_12 -> today.minusMonths(12).toString() to today.toString()
        ExportPeriod.CUSTOM -> if (from != null && to != null && from.isAfter(to)) null else from?.toString().orEmpty() to to?.toString().orEmpty()
    }

    /**
     * No category filter when everything [available] is checked, so that a category added in the meantime stays included;
     * otherwise every category but the unchecked ones, so that an empty first-page section stays unless its own category is unchecked.
     */
    fun selection(profileId: String, chosen: Set<Category>, available: List<Category>, bounds: Pair<String, String>): Selection =
        Selection(profileId, from = bounds.first, to = bounds.second, categories = if (available.all { it in chosen }) null else Category.entries.toSet() - available.filterNot { it in chosen }.toSet())

    fun periodLine(bounds: Pair<String, String>): String {
        fun day(iso: String) = LocalDate.parse(iso).format(numeric)
        val (from, to) = bounds
        return when {
            from.isNotEmpty() && to.isNotEmpty() -> "Du ${day(from)} au ${day(to)}"
            from.isNotEmpty() -> "Depuis le ${day(from)}"
            to.isNotEmpty() -> "Jusqu'au ${day(to)}"
            else -> "Toute la période"
        }
    }
}
