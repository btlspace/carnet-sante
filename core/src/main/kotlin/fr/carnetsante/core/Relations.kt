package fr.carnetsante.core

/**
 * Free links between two records of the same profile. A link is stored once, in [Entry.related] of one side, and read both
 * ways; [Snapshot.validate] refuses unknown ids, another profile's records, a link to itself and a link stored twice.
 */
const val INVALID_RELATION = "Lien entre éléments invalide."

/** Whether [a] and [b] are linked, whichever side holds the link. */
fun Snapshot.related(a: String, b: String): Boolean =
    entries.any { (it.id == a && b in it.related) || (it.id == b && a in it.related) }

/** Links [a] to [b], stored on [a] as a revision of it; nothing changes when they are already linked, either way. */
fun Snapshot.relate(a: String, b: String): Snapshot {
    val entry = entries.find { it.id == a } ?: throw IllegalArgumentException(INVALID_RELATION)
    if (related(a, b)) return this
    return copy(entries = entries.map { if (it.id == a) entry.copy(related = entry.related + b, version = entry.version + 1) else it }).validate()
}

/** Removes the link between [a] and [b] from whichever side holds it, as a revision of that side; no link changes nothing. */
fun Snapshot.unrelate(a: String, b: String): Snapshot {
    if (!related(a, b)) return this
    return copy(entries = entries.map { e ->
        when {
            e.id == a && b in e.related -> e.copy(related = e.related - b, version = e.version + 1)
            e.id == b && a in e.related -> e.copy(related = e.related - a, version = e.version + 1)
            else -> e
        }
    }).validate()
}

/** The active records linked to [id], both ways, most recent first. */
fun Snapshot.relatedTo(id: String): List<Entry> {
    val own = entries.find { it.id == id }?.related.orEmpty().toSet()
    return entries.filter { it.active && it.id != id && (it.id in own || id in it.related) }
        .sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
}

/** Checks the links of [Snapshot.entries]; called by [Snapshot.validate]. */
internal fun Snapshot.validateRelations() {
    val records = entries.associateBy { it.id }
    val pairs = mutableSetOf<Set<String>>()
    entries.forEach { e ->
        e.related.forEach { other ->
            require(other != e.id && records[other]?.profileId == e.profileId && pairs.add(setOf(e.id, other))) { INVALID_RELATION }
        }
    }
}

/** Entries without any link to [id], each one that named it rewritten as a revision: what [deleteEntry] keeps. */
internal fun List<Entry>.withoutRelationsTo(id: String): List<Entry> =
    map { if (id in it.related) it.copy(related = it.related - id, version = it.version + 1) else it }
