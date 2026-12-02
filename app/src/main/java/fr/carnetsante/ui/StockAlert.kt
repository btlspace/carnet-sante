package fr.carnetsante.ui

import fr.carnetsante.core.*
import java.time.LocalDate

/**
 * The medications of a profile whose stock runs out soon, for the alert of the home page: the empty ones first, then the
 * fewest days left. Kept apart from the screens so that the alert can move with the home page.
 */
object StockAlert {
    fun of(snapshot: Snapshot, profileId: String, today: LocalDate = LocalDate.now()): List<Pair<DirectoryCard, StockStatus>> =
        lowStocks(snapshot, profileId, today).sortedWith(
            compareBy<Pair<DirectoryCard, StockStatus>>({ it.second.remaining > 0.0 }, { it.second.daysLeft ?: Int.MAX_VALUE }, { Vocabulary.key(it.first.name) }))

    /** « 1 traitement bientôt épuisé », « 2 traitements épuisés »… */
    fun title(low: List<Pair<DirectoryCard, StockStatus>>): String {
        val n = low.size
        val empty = low.all { it.second.remaining <= 0.0 }
        return "$n traitement${if (n > 1) "s" else ""} ${if (empty) "épuisé" else "bientôt épuisé"}${if (n > 1) "s" else ""}"
    }

    const val ADVICE = "Pensez à renouveler l'ordonnance, puis ajoutez la boîte depuis la fiche."
}
