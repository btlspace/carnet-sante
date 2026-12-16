package fr.carnetsante.core

/**
 * What a sync brought from the other phones of a share (rule 50): each row one of them added or changed, with the device whose
 * value won ([rows], row key `KIND/id` to device id), and the names the devices go by ([names]). Links (which only join two rows)
 * and deletes are not news: a row deleted on another phone is simply gone.
 */
data class ShareNews(val rows: Map<String, String> = emptyMap(), val names: Map<String, String> = emptyMap()) {
    val isEmpty: Boolean get() = rows.isEmpty()

    /** Both, the later one winning for a row received twice (the device of its latest change). */
    operator fun plus(other: ShareNews) = ShareNews(rows + other.rows, names + other.names)

    /** The name of [device] in the share, or « Un autre téléphone » when it published none. */
    fun name(device: String): String = names[device]?.takeIf { it.isNotBlank() } ?: OTHER_PHONE

    /** The entries of this news present in [state] (for the « Nouveau » tag), entry id to the name of the phone. */
    fun entries(state: Snapshot): Map<String, String> {
        val ids = state.entries.mapTo(HashSet()) { it.id }
        return rows.mapNotNull { (row, device) -> row.removePrefix(ENTRY).takeIf { row.startsWith(ENTRY) && it in ids }?.let { it to name(device) } }.toMap()
    }

    /** « 2 nouveautés reçues », counting only the rows still in [state]. */
    fun title(state: Snapshot): String = count(state).let { if (it > 1) "$it nouveautés reçues" else "1 nouveauté reçue" }

    /** How many rows of this news [state] still holds. */
    fun count(state: Snapshot): Int = rows.keys.count { noun(it, state) != null }

    /**
     * Who sent what (board AccueilPartageNouveau): « Téléphone de Lou : une prise, une température » or, for two phones,
     * « Téléphone de Lou : une prise · Téléphone de Max : 2 couches ». Only the rows still in [state].
     */
    fun detail(state: Snapshot): String = rows.entries.groupBy({ it.value }, { it.key }).mapNotNull { (device, keys) ->
        val nouns = keys.mapNotNull { noun(it, state) }.groupingBy { it }.eachCount()
        if (nouns.isEmpty()) null else "${name(device)} : " + nouns.entries.joinToString(", ") { (noun, n) -> if (n == 1) noun.first else "$n ${noun.second}" }
    }.joinToString(" · ")

    companion object {
        private const val OTHER_PHONE = "Un autre téléphone"
        private const val ENTRY = "ENTRY/"

        /**
         * The rows whose value changed between [before] and [after] (the meta of one sync, before and after its merge) through another
         * device: a field stamp that is new and was issued by another device than [ShareMeta.device]. Links are left out.
         */
        fun between(before: ShareMeta, after: ShareMeta): ShareNews {
            // Row to the stamp and device of its latest change from another device.
            val latest = LinkedHashMap<String, Pair<String, String>>()
            for ((key, stamp) in after.stamps) {
                if (before.stamps[key]?.at == stamp.at) continue
                val device = runCatching { Hlc.parse(stamp.at).device }.getOrNull() ?: continue
                if (device == after.device) continue
                val row = key.substringBefore('#')
                if (row.startsWith("${RowKind.LINK.name}/")) continue
                val seen = latest[row]
                if (seen == null || stamp.at > seen.first) latest[row] = stamp.at to device
            }
            val rows = latest.mapValuesTo(LinkedHashMap()) { it.value.second }
            return ShareNews(rows, after.devices)
        }

        /** « une prise » / « prises » for an entry of [category]. */
        fun noun(category: Category): Pair<String, String> = when (category) {
            Category.MEASURE -> "une mesure" to "mesures"
            Category.LAB -> "un bilan" to "bilans"
            Category.TREATMENT -> "un traitement" to "traitements"
            Category.PRESCRIPTION -> "une ordonnance" to "ordonnances"
            Category.ALLERGY -> "une allergie" to "allergies"
            Category.VACCINE -> "un vaccin" to "vaccins"
            Category.CONDITION -> "un antécédent" to "antécédents"
            Category.FAMILY -> "un antécédent familial" to "antécédents familiaux"
            Category.CONSULTATION -> "une consultation" to "consultations"
            Category.EXAM -> "un examen" to "examens"
            Category.DOCUMENT -> "un document" to "documents"
            Category.ACTIVITY -> "une activité" to "activités"
            Category.MOOD -> "une humeur" to "humeurs"
            Category.SLEEP -> "une note de sommeil" to "notes de sommeil"
            Category.INTAKE -> "une prise" to "prises"
            Category.FEEDING -> "un repas" to "repas"
            Category.DIAPER -> "une couche" to "couches"
            Category.OTHER -> "un élément" to "éléments"
        }

        /** The noun of the row [key] as [state] holds it, or null when the row is not there (deleted since). */
        private fun noun(key: String, state: Snapshot): Pair<String, String>? {
            val row = runCatching { RowKey.parse(key) }.getOrNull() ?: return null
            return when (row.kind) {
                RowKind.ENTRY -> state.entries.find { it.id == row.id }?.let { noun(it.category) }
                RowKind.DOCUMENT -> state.documents.find { it.id == row.id }?.let { "un document" to "documents" }
                RowKind.DOSSIER -> state.dossiers.find { it.id == row.id }?.let { "un dossier" to "dossiers" }
                RowKind.DIRECTORY -> state.directory.find { it.id == row.id }?.let { "une fiche" to "fiches" }
                RowKind.PROFILE -> state.profiles.find { it.id == row.id }?.let { "le profil" to "profils" }
                RowKind.LINK -> null
            }
        }
    }
}
