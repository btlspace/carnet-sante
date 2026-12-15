package fr.carnetsante

import fr.carnetsante.core.Category

/** The short confirmations shown once a task has succeeded: what was saved, in the words of the screens. */
object Feedback {
    /**
     * « Mesure enregistrée », « Prise notée »… for a new entry of [category]; « Modifications enregistrées » for an [edit].
     * A new consultation still to come ([appointment]) is a « Rendez-vous ».
     */
    fun saved(category: Category, edit: Boolean, appointment: Boolean = false): String = if (edit) "Modifications enregistrées" else if (appointment) "Rendez-vous enregistré" else when (category) {
        Category.MEASURE -> "Mesure enregistrée"
        Category.LAB -> "Bilan enregistré"
        Category.TREATMENT -> "Traitement enregistré"
        Category.PRESCRIPTION -> "Ordonnance enregistrée"
        Category.ALLERGY -> "Allergie enregistrée"
        Category.VACCINE -> "Vaccin enregistré"
        Category.CONDITION -> "Antécédent enregistré"
        Category.FAMILY -> "Antécédent familial enregistré"
        Category.CONSULTATION -> "Consultation enregistrée"
        Category.EXAM -> "Examen enregistré"
        Category.DOCUMENT -> "Document enregistré"
        Category.ACTIVITY -> "Activité enregistrée"
        Category.MOOD -> "Humeur enregistrée"
        Category.SLEEP -> "Note de sommeil enregistrée"
        Category.INTAKE -> "Prise notée"
        Category.FEEDING -> "Repas noté"
        Category.DIAPER -> "Couche notée"
        Category.OTHER -> "Élément enregistré"
    }
}
