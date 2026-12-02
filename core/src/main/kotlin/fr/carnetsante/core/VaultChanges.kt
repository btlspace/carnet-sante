package fr.carnetsante.core

/** Rows of one table to insert or replace, and ids of rows to delete. */
data class RowChanges<T>(val upserts: List<T>, val deletes: List<String>) { val isEmpty get() = upserts.isEmpty() && deletes.isEmpty() }
data class SnapshotChanges(
    val profiles: RowChanges<Profile>, val entries: RowChanges<Entry>, val documents: RowChanges<Document>, val dossiers: RowChanges<Dossier>,
    val addedLinks: List<Link>, val removedLinks: List<Link>, val settings: Boolean,
    val directory: RowChanges<DirectoryItem>,
) {
    val isEmpty: Boolean get() = profiles.isEmpty && entries.isEmpty && documents.isEmpty && dossiers.isEmpty && directory.isEmpty &&
        addedLinks.isEmpty() && removedLinks.isEmpty() && !settings
}

/** What must be written to turn the stored [old] into this snapshot. */
fun Snapshot.changesFrom(old: Snapshot): SnapshotChanges {
    val oldLinks = old.links.toSet(); val newLinks = links.toSet()
    return SnapshotChanges(
        rows(old.profiles, profiles) { it.id }, rows(old.entries, entries) { it.id },
        rows(old.documents, documents) { it.id }, rows(old.dossiers, dossiers) { it.id },
        addedLinks = links.filter { it !in oldLinks }, removedLinks = old.links.filter { it !in newLinks },
        settings = sync != old.sync || pendingDeletes != old.pendingDeletes,
        directory = rows(old.directory, directory) { it.id },
    )
}

/** A row is written when its id is new or its value differs; the identity check first spares a deep comparison of rows both lists share. */
private fun <T> rows(old: List<T>, next: List<T>, id: (T) -> String): RowChanges<T> {
    val before = old.associateBy(id); val after = next.mapTo(HashSet(next.size)) { id(it) }
    return RowChanges(next.filter { val prior = before[id(it)]; prior !== it && prior != it }, old.map(id).filter { it !in after })
}
