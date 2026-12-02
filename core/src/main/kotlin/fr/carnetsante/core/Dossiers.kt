package fr.carnetsante.core

/** Putting an entry in dossiers: what the picker's sheet offers, and the writes behind it. */
object Dossiers {
    /** The sheet shows a search field when the profile has more dossiers than this. */
    const val SEARCH_ABOVE = 5

    fun searchable(all: List<Dossier>): Boolean = all.size > SEARCH_ABOVE

    /**
     * What the sheet lists: the dossiers of [all] not already [selected] whose title contains [query], case and accents
     * ignored (« thyroide » finds « Thyroïde »), by title.
     */
    fun offered(all: List<Dossier>, selected: Set<String>, query: String = ""): List<Dossier> {
        val wanted = Vocabulary.key(query)
        return all.filter { it.id !in selected && (wanted.isEmpty() || wanted in Vocabulary.key(it.title)) }
            .sortedWith(compareBy<Dossier> { Vocabulary.key(it.title) }.thenBy { it.id })
    }
}

/**
 * Makes [ids] the dossiers of [entryId], as a revision of the entry (as attaching or detaching a PDF is). Ids of unknown
 * dossiers or of another profile's are left out, as [putEntry] does; the same dossiers again change nothing.
 */
fun Snapshot.setDossiers(entryId: String, ids: Set<String>): Snapshot {
    val entry = entries.find { it.id == entryId } ?: throw IllegalArgumentException("Élément introuvable.")
    val mine = dossiers.filter { it.profileId == entry.profileId }.map { it.id }.toSet()
    val wanted = ids.filter { it in mine }.toSet()
    val current = links.filter { it.entryId == entryId }.map { it.dossierId }.toSet()
    if (wanted == current) return this
    // Links kept stay where they are; only the removed ones go and the new ones are appended.
    val nextLinks = links.filterNot { it.entryId == entryId && it.dossierId !in wanted } + (wanted - current).map { Link(it, entryId) }
    return copy(entries = entries.map { if (it.id == entryId) it.copy(version = it.version + 1) else it }, links = nextLinks).validate()
}

/** Adds [dossier] (title only is enough), and puts [entryId] in it when given, in the same change. */
fun Snapshot.addDossier(dossier: Dossier, entryId: String? = null): Snapshot {
    require(dossier.title.isNotBlank()) { "Indiquez le titre du dossier." }
    require(dossiers.none { it.id == dossier.id }) { "Ce dossier existe déjà." }
    val added = copy(dossiers = dossiers + dossier.copy(title = dossier.title.trim())).validate()
    if (entryId == null) return added
    val entry = added.entries.find { it.id == entryId } ?: throw IllegalArgumentException("Élément introuvable.")
    require(entry.profileId == dossier.profileId) { "Lien entre profils interdit." }
    return added.setDossiers(entryId, added.links.filter { it.entryId == entryId }.map { it.dossierId }.toSet() + dossier.id)
}
