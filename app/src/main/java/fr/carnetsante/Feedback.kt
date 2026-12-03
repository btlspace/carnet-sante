package fr.carnetsante

import fr.carnetsante.core.Category

/** The short confirmations shown once a task has succeeded: what was saved, in the words of the screens. */
object Feedback {
    /** « Mesure enregistrée », « Prise notée »… for a new entry of [category]; « Modifications enregistrées » for an [edit]. */
    fun saved(category: Category, edit: Boolean): String = if (edit) "Modifications enregistrées" else when (category) {
        Category.MEASURE -> "Mesure enregistrée"
        Category.LAB -> "Bilan enregistré"
        Category.TREATMENT -> "Traitement enregistré"
        Category.PRESCRIPTION -> "Ordonnance enregistrée"
        Category.ALLERGY -> "Allergie enregistrée"
        Category.VACCINE -> "Vaccin enregistré"
        Category.CONDITION -> "Antécédent enregistré"
        Category.CONSULTATION -> "Consultation enregistrée"
        Category.EXAM -> "Examen enregistré"
        Category.DOCUMENT -> "Document enregistré"
        Category.ACTIVITY -> "Activité enregistrée"
        Category.MOOD -> "Humeur enregistrée"
        Category.SLEEP -> "Note de sommeil enregistrée"
        Category.INTAKE -> "Prise notée"
        Category.OTHER -> "Élément enregistré"
    }
}
