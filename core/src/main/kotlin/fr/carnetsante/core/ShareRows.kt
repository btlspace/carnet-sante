package fr.carnetsante.core

import java.time.OffsetDateTime
import kotlinx.serialization.json.*

/** The kinds of rows a shared profile is flattened into. */
enum class RowKind { PROFILE, ENTRY, DOCUMENT, DOSSIER, LINK, DIRECTORY }

/** Identity of a row: its [kind] and its [id] (a link's id is `dossierId+entryId`). Written `KIND/id`. */
data class RowKey(val kind: RowKind, val id: String) {
    override fun toString() = "${kind.name}/$id"
    companion object {
        /** The key written by [toString]; anything else is refused. */
        fun parse(text: String): RowKey {
            val kind = RowKind.entries.firstOrNull { text.startsWith(it.name + "/") }
            require(kind != null && text.length > kind.name.length + 1) { "Clé de ligne invalide : $text" }
            return RowKey(kind, text.substring(kind.name.length + 1))
        }
    }
}

/** The fields of a row, by name, as JSON. */
typealias Fields = Map<String, JsonElement>

/** A shared profile flattened into rows of fields, and back: [into] undoes [of] on the part of the vault [of] covers. */
object ShareRows {
    private const val STOCK = "stock"
    private const val STOCK_PREFIX = "stock:"
    private val LOCAL_ENTRY_FIELDS = setOf("publishedId", "publishedVersion")
    /** The single field of an ENTRY row: the whole record (a revision regenerates its FHIR resource, so it merges as one value). */
    const val ENTRY_FIELD = "entry"

    private inline fun <reified T> fieldsOf(row: T): Map<String, JsonElement> = json.encodeToJsonElement(row).jsonObject.toMap()
    private inline fun <reified T> rowOf(fields: Fields): T = json.decodeFromJsonElement<T>(JsonObject(fields))

    /**
     * The stored family practitioners and facilities that a record of [profileId] cites, by id, with their cards. [Directory.cards]
     * gives every card of the people's (or the animals') side: the cards only other profiles cite, or none, stay on this phone.
     */
    private fun sharedItems(snapshot: Snapshot, profileId: String): Map<String, DirectoryCard> =
        listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION).flatMap { Directory.cards(snapshot, it, profileId) }
            .filter { c -> c.entries.any { it.profileId == profileId } }
            .mapNotNull { c -> c.item?.takeIf { it.profileId.isEmpty() }?.let { it.id to c } }.toMap()

    /**
     * The row of a stored card of [snapshot] out of [profileId]'s scope here (no record of the profile cites it on this phone)
     * that another phone still shares: its fields, so an edit of it lands instead of waiting for a create that never comes.
     * Null for any other key, for a card of another profile and for an unknown id.
     */
    fun card(snapshot: Snapshot, profileId: String, key: RowKey): Fields? {
        if (key.kind != RowKind.DIRECTORY) return null
        val item = snapshot.directory.firstOrNull { it.id == key.id && (it.profileId.isEmpty() || it.profileId == profileId) } ?: return null
        return directoryFields(item)
    }

    /**
     * The cards of [snapshot] the share knows ([stamps] holds a field of theirs) that [rows] (of [snapshot]) leaves out: no record of
     * the profile cites them here. They stay shared: their edits are sent, a checkpoint carries them, and they count with the
     * shared cards for the one-card-per-name rule, so they come back into the scope with the same fields on every phone.
     */
    fun knownCards(snapshot: Snapshot, profileId: String, rows: Map<RowKey, Fields>, stamps: Map<String, Stamp>): Map<RowKey, Fields> {
        val prefix = "${RowKind.DIRECTORY.name}/"
        val known = stamps.keys.mapNotNullTo(HashSet()) { k -> k.substringBeforeLast('#').takeIf { it.startsWith(prefix) } }
        if (known.isEmpty()) return emptyMap()
        val out = LinkedHashMap<RowKey, Fields>()
        for (item in snapshot.directory) {
            val key = RowKey(RowKind.DIRECTORY, item.id)
            if (key !in rows && key.toString() in known) card(snapshot, profileId, key)?.let { out[key] = it }
        }
        return out
    }

    private fun directoryFields(item: DirectoryItem): Fields = fieldsOf(item) - STOCK + item.stock.associate { "$STOCK_PREFIX${it.id}" to json.encodeToJsonElement(it) }

    private fun inScope(item: DirectoryItem, profileId: String, shared: Set<String>) = item.profileId == profileId || item.id in shared
    private fun linkId(l: Link) = "${l.dossierId}+${l.entryId}"

    /**
     * The rows of [profileId]: the profile, its records, documents, dossiers, links, its medications and the family cards its records cite.
     * A record is one field, [ENTRY_FIELD], holding it whole except its local publication fields; a card's stock events are one field each.
     * With [entryIds], only the records of those ids are flattened (the other rows all are): a diff of a few edited records does not
     * encode the thousands of others ([ShareDiff.record]).
     */
    fun of(snapshot: Snapshot, profileId: String, entryIds: Set<String>? = null): Map<RowKey, Fields> {
        val rows = LinkedHashMap<RowKey, Fields>()
        snapshot.profiles.filter { it.id == profileId }.forEach { rows[RowKey(RowKind.PROFILE, it.id)] = fieldsOf(it) }
        snapshot.entries.filter { it.profileId == profileId && (entryIds == null || it.id in entryIds) }.forEach { e -> rows[RowKey(RowKind.ENTRY, e.id)] = mapOf(ENTRY_FIELD to JsonObject(fieldsOf(e) - LOCAL_ENTRY_FIELDS)) }
        snapshot.documents.filter { it.profileId == profileId }.forEach { rows[RowKey(RowKind.DOCUMENT, it.id)] = fieldsOf(it) }
        val dossiers = snapshot.dossiers.filter { it.profileId == profileId }
        dossiers.forEach { rows[RowKey(RowKind.DOSSIER, it.id)] = fieldsOf(it) }
        val own = dossiers.mapTo(HashSet()) { it.id }
        snapshot.links.filter { it.dossierId in own }.forEach { rows[RowKey(RowKind.LINK, linkId(it))] = mapOf("present" to JsonPrimitive(true)) }
        val shared = sharedItems(snapshot, profileId).keys
        snapshot.directory.filter { inScope(it, profileId, shared) }.forEach { item -> rows[RowKey(RowKind.DIRECTORY, item.id)] = directoryFields(item) }
        return rows
    }

    /**
     * The rows [keys] of [profileId] as [of] writes them, read one by one (no walk of the whole profile): the ones not in [snapshot]
     * are left out, and so are links. A card is read whatever its scope (the history of a change keeps it).
     */
    fun some(snapshot: Snapshot, profileId: String, keys: Collection<RowKey>): Map<RowKey, Fields> {
        val out = LinkedHashMap<RowKey, Fields>()
        // Each kind is indexed once, and only when asked for: a big import or a long catch-up asks for thousands of rows.
        val entries by lazy { snapshot.entries.filter { it.profileId == profileId }.associateBy { it.id } }
        val documents by lazy { snapshot.documents.filter { it.profileId == profileId }.associateBy { it.id } }
        val dossiers by lazy { snapshot.dossiers.filter { it.profileId == profileId }.associateBy { it.id } }
        val directory by lazy { snapshot.directory.filter { it.profileId.isEmpty() || it.profileId == profileId }.associateBy { it.id } }
        for (key in keys) {
            val fields = when (key.kind) {
                RowKind.PROFILE -> snapshot.profiles.firstOrNull { it.id == key.id && it.id == profileId }?.let { fieldsOf(it) }
                RowKind.ENTRY -> entries[key.id]?.let { e -> mapOf(ENTRY_FIELD to JsonObject(fieldsOf(e) - LOCAL_ENTRY_FIELDS)) }
                RowKind.DOCUMENT -> documents[key.id]?.let { fieldsOf(it) }
                RowKind.DOSSIER -> dossiers[key.id]?.let { fieldsOf(it) }
                RowKind.DIRECTORY -> directory[key.id]?.let { directoryFields(it) }
                RowKind.LINK -> null
            }
            if (fields != null) out[key] = fields
        }
        return out
    }

    /**
     * Replaces the part of [snapshot] that [of] covers for [profileId] by [rows]: rows of it missing from [rows] are removed (a
     * shared card stays while another profile's records still name it), the others are upserted, new ones appended; the fields
     * [of] leaves out are kept from the row of the same id. The shared profile row missing from [rows] leaves the profiles as
     * they are. Other profiles' rows are untouched; a family card in [rows] is upserted even when no record cites it here yet.
     * A card of this phone only that has the name of a card in [rows] is dropped ([withHomonymsMerged] keeps its details), and a
     * link between two records stored on both sides stays on the smaller id (unless [keepTwinLinks], which gives what [ShareMerge]
     * records as this phone's edit, so the stored row and its stamped value stay one): the result is the same on every phone.
     * The cards of [known] (shared once, out of the profile's scope here) count as shared cards for the one-card-per-name rule.
     * The cards of [gone] (deleted by the merge) leave the vault even when no record of the profile cites them here.
     * A relation to a record missing from [rows] is left out of the vault (the row keeps it: [ShareMerge] parks its op).
     * A record whose content changes keeps its Health Connect record id but is marked unpublished from its version on
     * (`publishedVersion` below `version`), so the next Health Connect sync sends the content that won.
     */
    fun into(snapshot: Snapshot, profileId: String, rows: Map<RowKey, Fields>, keepTwinLinks: Boolean = false, gone: Set<String> = emptySet(), known: Set<String> = emptySet()): Snapshot {
        fun ids(kind: RowKind) = rows.filterKeys { it.kind == kind }.mapKeys { it.key.id }
        val shared = sharedItems(snapshot, profileId)
        val oldEntries = snapshot.entries.associateBy { it.id }
        val ownDossiers = snapshot.dossiers.filter { it.profileId == profileId }.mapTo(HashSet()) { it.id }

        val profile = ids(RowKind.PROFILE)[profileId]?.let { rowOf<Profile>(it) }
        val profiles = if (profile == null) snapshot.profiles else upsert(snapshot.profiles, { it.id }, { it.id == profileId }, mapOf(profileId to profile))
        val decoded = ids(RowKind.ENTRY).mapValues { (_, f) -> rowOf<Entry>(f.getValue(ENTRY_FIELD).jsonObject - LOCAL_ENTRY_FIELDS) }
        val untwinned = if (keepTwinLinks) decoded else withoutTwinLinks(decoded)
        // A relation to a record not here (deleted, or on its way) stays in the stamped row, not in the vault (ShareMerge parks it).
        val present = snapshot.entries.filter { it.profileId != profileId }.mapTo(HashSet()) { it.id } + untwinned.keys
        val received = untwinned.mapValues { (_, e) -> if (e.related.all { it in present }) e else e.copy(related = e.related.filter { it in present }) }
        val entries = upsert(snapshot.entries, { it.id }, { it.profileId == profileId },
            received.mapValues { (id, e) -> oldEntries[id]?.let { published(e, it) } ?: e })
        val documents = upsert(snapshot.documents, { it.id }, { it.profileId == profileId }, ids(RowKind.DOCUMENT).mapValues { d -> rowOf<Document>(d.value.filterNot { it.key == "paperName" && it.value is JsonNull }) })
        val dossiers = upsert(snapshot.dossiers, { it.id }, { it.profileId == profileId }, ids(RowKind.DOSSIER).mapValues { rowOf<Dossier>(it.value) })
        val links = upsert(snapshot.links, ::linkId, { it.dossierId in ownDossiers },
            ids(RowKind.LINK).filterValues { it["present"].let { p -> p != null && p != JsonNull && p != JsonPrimitive(false) } }
                .mapValues { (id, _) -> Link(id.substringBefore('+'), id.substringAfter('+')) })
        val cards = ids(RowKind.DIRECTORY).keys
        // A deleted card goes even when no record of the profile cites it here (it was out of scope): unless another profile's do.
        val othersCite = if (gone.isEmpty()) emptySet() else listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION)
            .flatMap { Directory.cards(snapshot, it, profileId) }.filter { c -> c.entries.any { it.profileId != profileId } }.mapNotNullTo(HashSet()) { it.item?.id }
        val directory = withoutHomonyms(upsert(snapshot.directory, { it.id }, { inScope(it, profileId, shared.keys) || it.id in cards || it.id in gone },
            ids(RowKind.DIRECTORY).mapValues { (_, f) -> directoryItem(f) },
            removable = { !(it.id in shared && shared.getValue(it.id).entries.any { e -> e.profileId != profileId }) && !(it.id in gone && it.id in othersCite) }), cards + known)
        val entryIds = entries.mapTo(HashSet()) { it.id }
        val dossierIds = dossiers.mapTo(HashSet()) { it.id }
        val liveLinks = links.filter { it.entryId in entryIds && it.dossierId in dossierIds }
        return snapshot.copy(profiles = profiles, entries = entries, documents = documents, dossiers = dossiers, links = liveLinks, directory = directory).withoutDanglingRelations()
    }

    /**
     * [received] with the publication state of [old]: kept when the content is the same; otherwise lowered below the received
     * version (Health Connect sync publishes only `version > publishedVersion`), the record id kept for the upsert.
     */
    private fun published(received: Entry, old: Entry): Entry {
        val same = received == old.copy(publishedId = "", publishedVersion = 0)
        val version = if (same) old.publishedVersion else minOf(old.publishedVersion, received.version - 1).coerceAtLeast(0)
        return received.copy(publishedId = old.publishedId, publishedVersion = version)
    }

    /**
     * The card of [fields]. Its stock events are in one order on every phone, by instant then id: [Directory.stock] takes the
     * last count by instant, and two counts of the same second (one per phone) must give the same stock everywhere.
     */
    private fun directoryItem(fields: Fields): DirectoryItem {
        val item = rowOf<DirectoryItem>(fields.filterKeys { !it.startsWith(STOCK_PREFIX) } + (STOCK to JsonArray(emptyList())))
        val events = fields.filter { it.key.startsWith(STOCK_PREFIX) && it.value !is JsonNull }.map { json.decodeFromJsonElement<StockEvent>(it.value) }
        return item.copy(stock = events.sortedWith(compareBy<StockEvent>({ runCatching { OffsetDateTime.parse(it.date).toInstant() }.getOrNull() }, { it.id })))
    }

    /**
     * [entries] where a link stored on both sides (two phones linked the same pair at once, each from its own side) stays only
     * on the record of the smaller id, the same on every phone: [Snapshot.validate] refuses a link stored twice.
     */
    private fun withoutTwinLinks(entries: Map<String, Entry>): Map<String, Entry> = entries.mapValues { (id, e) ->
        val twins = e.related.filter { it < id && id in entries[it]?.related.orEmpty() }
        if (twins.isEmpty()) e else e.copy(related = e.related - twins.toSet())
    }

    private fun group(item: DirectoryItem) = if (item.kind == DirectoryKind.MEDICATION) item.profileId else if (item.animal) ":animal" else ""

    /**
     * [items] without the cards of this phone only (not in [shared]) that answer to a name of a shared card of their group
     * ([Directory.validate] allows one card per name): the shared card, the same on every phone, takes their place. Records
     * name cards by name, so they follow; [withHomonymsMerged] keeps the dropped card's details. Shared cards of the same name
     * (two phones created the card at once) keep only the one of the smaller id ([losers]); [withSharedHomonymsMerged] gives
     * it the others' details and deletes them.
     */
    private fun withoutHomonyms(items: List<DirectoryItem>, shared: Set<String>): List<DirectoryItem> {
        val lost = losers(items.filter { it.id in shared }).keys
        val taken = HashMap<String, HashSet<String>>()
        items.filter { it.id in shared }.forEach { taken.getOrPut(group(it)) { HashSet() } += Directory.keys(it) }
        return items.filter { it.id !in lost && (it.id in shared || Directory.keys(it).none { k -> k in taken[group(it)].orEmpty() }) }
    }

    /**
     * The shared [cards] that answer to a name of another of their group, each with the card it yields to: by id, a card that
     * shares a name with a card kept before it yields to it (the smallest id of those), and its names count as the winner's.
     * A function of the cards alone, so the same on every phone.
     */
    private fun losers(cards: Collection<DirectoryItem>): Map<String, String> {
        val owners = HashMap<String, HashMap<String, String>>()
        val lost = LinkedHashMap<String, String>()
        for (card in cards.sortedBy { it.id }) {
            val names = Directory.keys(card)
            val taken = owners.getOrPut(group(card)) { HashMap() }
            val winner = names.mapNotNull { taken[it] }.minOrNull()
            if (winner != null) lost[card.id] = winner
            names.forEach { taken.putIfAbsent(it, winner ?: card.id) }
        }
        return lost
    }

    /** What [withSharedHomonymsMerged] did: the vault, and the rows of the cards involved before (as stamped) and after (the losers gone). */
    class Resolution(val state: Snapshot, val before: Map<RowKey, Fields>, val after: Map<RowKey, Fields>)

    /**
     * Shared cards of the same name (two phones created « Dr Martin » at once, each cited by the profile): [into] keeps the one
     * of the smaller id. Here [vault], built by [into] from [rows], where the winner takes the names and details it lacks from
     * each loser ([Directory.merge]; one the vault refuses, a name held by a third card, gives nothing), with the rows to record
     * ([ShareDiff.recordRows]): the winner's new fields as edits, each loser as a delete. Every phone that sees the pair sends the
     * same ops (same rows, same rule): equal values record no conflict and deletes count together. Records name a card by name,
     * and the winner answers to the losers' names, so they need no change. Null when no shared card yields.
     */
    fun withSharedHomonymsMerged(vault: Snapshot, rows: Map<RowKey, Fields>): Resolution? {
        val cards = rows.filterKeys { it.kind == RowKind.DIRECTORY }.values.mapNotNull { runCatching { directoryItem(it) }.getOrNull() }
        val lost = losers(cards)
        if (lost.isEmpty()) return null
        val byId = cards.associateBy { it.id }
        var next = vault
        for ((id, winner) in lost) {
            val gone = byId.getValue(id)
            val into = next.directory.firstOrNull { it.id == winner } ?: continue
            next = runCatching { Directory.merge(next, DirectoryCard(gone.kind, gone.name, gone, emptyList(), gone.profileId, gone.animal), into) }.getOrDefault(next)
        }
        val winners = lost.values.toSet()
        // The stock in the order [into] gives on every phone.
        next = next.copy(directory = next.directory.map { if (it.id in winners) directoryItem(directoryFields(it)) else it })
        val keys = (lost.keys + winners).mapTo(HashSet()) { RowKey(RowKind.DIRECTORY, it) }
        val after = next.directory.filter { it.id in winners }.associate { RowKey(RowKind.DIRECTORY, it.id) to directoryFields(it) }
        return Resolution(next, rows.filterKeys { it in keys }, after)
    }

    /**
     * [after] where each card of this phone only in [before] that [into] dropped for a homonym shared with [profileId] lends its
     * details to that card ([Directory.merge]: the shared card keeps its own, takes the names and details it lacks). The caller
     * records the difference with [ShareDiff.record], so the other phones get them as an edit of this phone. A card whose merge
     * the vault refuses (one of its names taken by a third card) is dropped without it. The cards of [alsoShared] (shared cards
     * [withSharedHomonymsMerged] already merged) are not this phone's only.
     */
    fun withHomonymsMerged(before: Snapshot, after: Snapshot, profileId: String, alsoShared: Set<String> = emptySet()): Snapshot {
        val left = after.directory.mapTo(HashSet()) { it.id }
        val wasShared = of(before, profileId).keys.filter { it.kind == RowKind.DIRECTORY }.mapTo(HashSet()) { it.id } + alsoShared
        val dropped = before.directory.filter { it.id !in left && it.id !in wasShared }
        if (dropped.isEmpty()) return after
        val shared = of(after, profileId).keys.filter { it.kind == RowKind.DIRECTORY }.mapTo(HashSet()) { it.id } + alsoShared
        var next = after
        for (gone in dropped) {
            val keys = Directory.keys(gone)
            val card = next.directory.firstOrNull { it.id in shared && group(it) == group(gone) && Directory.keys(it).any { k -> k in keys } } ?: continue
            next = runCatching { Directory.merge(next, DirectoryCard(gone.kind, gone.name, gone, emptyList(), gone.profileId, gone.animal), card) }.getOrDefault(next)
        }
        return next
    }

    /**
     * [existing] with the in-[scope] rows present in [rows] replaced in place (even when not [removable]), those absent dropped
     * unless not [removable], then the rows not yet in the list appended in [rows] order. Rows out of scope keep their place;
     * a new row never replaces an out-of-scope one.
     */
    private fun <T> upsert(existing: List<T>, key: (T) -> String, scope: (T) -> Boolean, rows: Map<String, T>, removable: (T) -> Boolean = { true }): List<T> {
        val seen = existing.mapTo(HashSet()) { key(it) }
        return existing.mapNotNull { if (!scope(it)) it else rows[key(it)] ?: it.takeUnless(removable) } + rows.filterKeys { it !in seen }.values
    }
}
