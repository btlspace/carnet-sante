package fr.carnetsante.core

/**
 * What goes with an entry when it is deleted (rule 56), as the « Annuler » bar names it: its PDFs that no other entry uses
 * (a profile paper stays) and the records linked to it, both ways.
 */
data class RemovalReach(val documents: Int, val links: Int)

object Removal {
    /** How long « Annuler » stays after a deletion. */
    const val MILLIS = 10_000L

    fun reach(snapshot: Snapshot, id: String): RemovalReach {
        val entry = snapshot.entries.find { it.id == id } ?: return RemovalReach(0, 0)
        val others = snapshot.entries.filter { it.id != id }
        val used = others.flatMapTo(HashSet()) { it.attachmentIds }
        val papers = snapshot.documents.filter { it.paper.isNotEmpty() }.mapTo(HashSet()) { it.id }
        val documents = entry.attachmentIds.distinct().count { it !in used && it !in papers && snapshot.documents.any { d -> d.id == it } }
        val ids = others.mapTo(HashSet()) { it.id }
        val links = (entry.related.filter { it in ids } + others.filter { id in it.related }.map { it.id }).distinct().size
        return RemovalReach(documents, links)
    }

    /** « Avec son PDF et ses 3 liens »; null when nothing goes with the entry. */
    fun detail(reach: RemovalReach): String? {
        val parts = listOfNotNull(
            reach.documents.takeIf { it > 0 }?.let { if (it == 1) "son PDF" else "ses $it PDF" },
            reach.links.takeIf { it > 0 }?.let { if (it == 1) "son lien" else "ses $it liens" },
        )
        return if (parts.isEmpty()) null else "Avec " + parts.joinToString(" et ")
    }

    /**
     * [snapshot] without [id], as the screens show it while its deletion can still be undone; unchanged once it is gone. Only
     * the entry, its dossier links and its own PDFs leave: the other entries stay exactly as stored (their links to it too,
     * left dangling and skipped by the screens), so that a form opened meanwhile never saves one without its link after « Annuler ».
     */
    fun hide(snapshot: Snapshot, id: String): Snapshot {
        if (snapshot.entries.none { it.id == id }) return snapshot
        val remaining = snapshot.entries.filterNot { it.id == id }
        val used = remaining.flatMapTo(HashSet()) { it.attachmentIds }
        return snapshot.copy(entries = remaining, links = snapshot.links.filterNot { it.entryId == id },
            documents = snapshot.documents.filter { it.id in used || it.paper.isNotEmpty() })
    }

    /** The deletion written to the vault: tolerant of an entry already gone meanwhile (a share removed it). */
    fun apply(snapshot: Snapshot, id: String, deletePublished: Boolean): Snapshot =
        if (snapshot.entries.none { it.id == id }) snapshot else snapshot.deleteEntry(id, deletePublished)
}
