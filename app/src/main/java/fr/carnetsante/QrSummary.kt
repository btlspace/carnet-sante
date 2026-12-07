package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.HealthData

/**
 * What « Résumé en QR code » holds (mockup board « Résumé en QR code »): the same sections as the first page of the
 * health summary PDF, as they stand today. Allergies and treatments: the current ones; history, family history and vaccines: all.
 * Never the social security number, never notes nor documents.
 */
object QrSummary {
    /** The rubrics offered, in the order of the screen and of the bundle. */
    val categories = listOf(Category.ALLERGY, Category.TREATMENT, Category.CONDITION, Category.FAMILY, Category.VACCINE)

    fun label(c: Category): String = when (c) {
        Category.TREATMENT -> "Traitements en cours"
        else -> c.label
    }

    fun entries(state: Snapshot, profileId: String, chosen: Set<Category>): List<Entry> = categories.filter { it in chosen }.flatMap { c ->
        when (c) {
            Category.ALLERGY, Category.TREATMENT -> HealthData.current(state, profileId, c)
            else -> HealthData.records(state, profileId, c)
        }
    }.filter { HealthCards.fits(it) }
}
