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

/**
 * True when turning [old] into this snapshot changed something no share keeps a copy of (rule 51: the backup reminder only counts
 * what no copy protects): a row of a profile outside [protectedIds], a card used by such a profile, or the settings of the vault.
 */
fun Snapshot.touchesUnprotected(old: Snapshot, protectedIds: Set<String>): Boolean {
    val c = changesFrom(old)
    if (c.settings) return true
    val open = { id: String -> id.isNotEmpty() && id !in protectedIds }
    if (c.profiles.upserts.any { open(it.id) } || c.profiles.deletes.any(open)) return true
    if (c.entries.upserts.any { open(it.profileId) } || c.documents.upserts.any { open(it.profileId) } || c.dossiers.upserts.any { open(it.profileId) }) return true
    if (c.entries.deletes.isNotEmpty()) { val ids = c.entries.deletes.toSet(); if (old.entries.any { it.id in ids && open(it.profileId) }) return true }
    if (c.documents.deletes.isNotEmpty()) { val ids = c.documents.deletes.toSet(); if (old.documents.any { it.id in ids && open(it.profileId) }) return true }
    if (c.dossiers.deletes.isNotEmpty()) { val ids = c.dossiers.deletes.toSet(); if (old.dossiers.any { it.id in ids && open(it.profileId) }) return true }
    if (c.addedLinks.isNotEmpty() || c.removedLinks.isNotEmpty()) {
        val owners = (old.dossiers + dossiers).associate { it.id to it.profileId }
        if ((c.addedLinks + c.removedLinks).any { owners[it.dossierId]?.let(open) ?: true }) return true
    }
    if (!c.directory.isEmpty) {
        // A card of every profile is protected only when every profile is.
        val anyOpen = profiles.any { open(it.id) }
        val ids = c.directory.deletes.toSet()
        if ((c.directory.upserts + old.directory.filter { it.id in ids }).any { if (it.profileId.isEmpty()) anyOpen else open(it.profileId) }) return true
    }
    return false
}
