package fr.carnetsante.core

/**
 * Free links between two records of the same profile. A link is stored once, in [Entry.related] of one side, and read both
 * ways; [Snapshot.validate] refuses unknown ids, another profile's records, a link to itself and a link stored twice.
 * Only the Carnet's records (entered or imported) are linked: Health Connect entries are rebuilt or removed by each sync.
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

/**
 * Removes the link between [a] and [b] from whichever side holds it, and from either side the encounter reference to the
 * other that an import made it from ([Fhir.withoutEncounterOf]), each changed side as one revision; no link changes nothing.
 */
fun Snapshot.unrelate(a: String, b: String): Snapshot {
    if (!related(a, b)) return this
    val ends = entries.filter { it.id == a || it.id == b }.associateBy { it.id }
    return copy(entries = entries.map { e ->
        val other = when (e.id) { a -> ends[b]; b -> ends[a]; else -> null } ?: return@map e
        val related = e.related - other.id
        val resource = Fhir.withoutEncounterOf(e.resource, other)
        if (related == e.related && resource == e.resource) e else e.copy(related = related, resource = resource, version = e.version + 1)
    }).validate()
}

/** The active records linked to [id], both ways, most recent first. */
fun Snapshot.relatedTo(id: String): List<Entry> {
    val own = entries.find { it.id == id }?.related.orEmpty().toSet()
    return entries.filter { it.active && it.id != id && (it.id in own || id in it.related) }
        .sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
}

/** Whether [entry] may take part in a link: a Carnet record, not a Health Connect one. */
fun relatable(entry: Entry): Boolean = entry.source != Source.HEALTH_CONNECT

/** Checks the links of [Snapshot.entries]; called by [Snapshot.validate]. */
internal fun Snapshot.validateRelations() {
    val records = entries.associateBy { it.id }
    val pairs = mutableSetOf<Set<String>>()
    entries.forEach { e ->
        e.related.forEach { other ->
            val target = records[other]
            require(target != null && other != e.id && target.profileId == e.profileId && relatable(e) && relatable(target) && pairs.add(setOf(e.id, other))) { INVALID_RELATION }
        }
    }
}

/**
 * This snapshot without the link ids naming no entry. Reading the vault applies it before validation, so a stale link can
 * never keep the vault from opening; writes stay strictly validated.
 */
fun Snapshot.withoutDanglingRelations(): Snapshot {
    val ids = entries.mapTo(HashSet(entries.size)) { it.id }
    if (entries.all { e -> e.related.all { it in ids } }) return this
    return copy(entries = entries.map { e -> if (e.related.all { it in ids }) e else e.copy(related = e.related.filter { it in ids }) })
}

/** Entries without any link to [id], each one that named it rewritten as a revision: what [deleteEntry] keeps. */
internal fun List<Entry>.withoutRelationsTo(id: String): List<Entry> =
    map { if (id in it.related) it.copy(related = it.related - id, version = it.version + 1) else it }
