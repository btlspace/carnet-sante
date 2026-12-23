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
    /** « Consultation supprimée », « Traitement supprimé »… for the « Annuler » bar of a deleted entry (rule 56). */
    fun removed(category: Category, appointment: Boolean = false): String = if (appointment) "Rendez-vous supprimé" else when (category) {
        Category.MEASURE -> "Mesure supprimée"
        Category.LAB -> "Bilan supprimé"
        Category.TREATMENT -> "Traitement supprimé"
        Category.PRESCRIPTION -> "Ordonnance supprimée"
        Category.ALLERGY -> "Allergie supprimée"
        Category.VACCINE -> "Vaccin supprimé"
        Category.CONDITION -> "Antécédent supprimé"
        Category.FAMILY -> "Antécédent familial supprimé"
        Category.CONSULTATION -> "Consultation supprimée"
        Category.EXAM -> "Examen supprimé"
        Category.DOCUMENT -> "Document supprimé"
        Category.ACTIVITY -> "Activité supprimée"
        Category.MOOD -> "Humeur supprimée"
        Category.SLEEP -> "Note de sommeil supprimée"
        Category.INTAKE -> "Prise supprimée"
        Category.FEEDING -> "Repas supprimé"
        Category.DIAPER -> "Couche supprimée"
        Category.OTHER -> "Élément supprimé"
    }
}
