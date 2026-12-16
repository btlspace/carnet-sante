package fr.carnetsante.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Turns a vault write of a shared profile into stamped per-field operations. */
object ShareDiff {
    private const val DELETE = "*"

    /**
     * Diffs [old] against [next] for the shared profile of [meta] and returns [meta] with the new ops appended to `pending`, the
     * stamps, tombstones and creators updated and the clock saved. Order: rows of `ShareRows.of(next)`, fields by name, deletes last.
     * Deleting the shared profile row itself (and so everything under it) emits nothing: leaving the share is local.
     * A row recreated with the id of a deleted one is an undo: its create ops take the tombstone's `at` as `prev`, and its
     * creator stays the one recorded (the other phones keep it too). A delete carries the stamp this phone holds for each field.
     * A tombstone outlives the row's return (an undo here, an unseen edit elsewhere): the row is deleted as soon as the deletes
     * it received, together, saw every field's last edit, whatever the order they arrive in.
     * A family card that no record of the profile cites any more leaves the scope without a delete (it stays in the vault, and
     * on the other phones); when a record cites it again, its fields are sent as creates (`prev` empty) for a phone that lacks it.
     * A card the share knows (stamped) is still diffed out of the scope: its edits and its removal are sent, so it comes back
     * into the scope with the same fields on every phone.
     */
    fun record(old: Snapshot, next: Snapshot, meta: ShareMeta, clock: ShareClock): ShareMeta {
        // Only the records that changed are flattened and compared: an edit in a profile of 20 000 records encodes one, not all.
        val changed = changedEntries(old, next, meta.profileId)
        val inScopeBefore = ShareRows.of(old, meta.profileId, changed)
        val inScopeAfter = ShareRows.of(next, meta.profileId, changed)
        val profileRow = RowKey(RowKind.PROFILE, meta.profileId)
        if (profileRow in inScopeBefore && profileRow !in inScopeAfter) return meta
        // A card the share knows stays shared out of the scope: its edits and its delete are sent, or the phones would hold two versions of it.
        val before = inScopeBefore + ShareRows.knownCards(old, meta.profileId, inScopeBefore, meta.stamps)
        val after = inScopeAfter + ShareRows.knownCards(next, meta.profileId, inScopeAfter, meta.stamps)
        val cards = next.directory.mapTo(HashSet()) { it.id }
        return recordRows(before, after, meta, clock) { it.kind == RowKind.DIRECTORY && it.id in cards }
    }

    /**
     * The ids of [profileId]'s records that differ between [old] and [next] (added, removed or edited). An unchanged record is
     * usually the same instance, and a data class compares itself by identity first, so this costs no encoding.
     */
    private fun changedEntries(old: Snapshot, next: Snapshot, profileId: String): Set<String> {
        val before = old.entries.filter { it.profileId == profileId }.associateBy { it.id }
        val ids = HashSet<String>()
        val after = HashSet<String>()
        for (e in next.entries) {
            if (e.profileId != profileId) continue
            after += e.id
            if (before[e.id] != e) ids += e.id
        }
        before.keys.filterTo(ids) { it !in after }
        return ids
    }

    /**
     * [record] on rows: the ops that turn [before] into [after], appended to `pending`. A row of [before] missing from [after]
     * is deleted unless [kept] (a card still in the vault, out of the profile's scope).
     */
    internal fun recordRows(before: Map<RowKey, Fields>, after: Map<RowKey, Fields>, meta: ShareMeta, clock: ShareClock, kept: (RowKey) -> Boolean = { false }): ShareMeta {
        val stamps = HashMap(meta.stamps)
        val creators = HashMap(meta.creators)
        val tombstones = HashMap(meta.tombstones)
        val ops = ArrayList<ShareOp>()

        fun emit(row: String, field: String, value: JsonElement?, prev: String) {
            val at = clock.tick().toString()
            ops += ShareOp(row, field, value, at, prev)
            if (field != DELETE) stamps["$row#$field"] = Stamp(at, prev)
        }

        for ((key, fields) in after) {
            val row = key.toString()
            val was = before[key]
            if (was == null) {
                creators.putIfAbsent(row, meta.device)
                val undone = tombstones[row]?.at   // the tombstone stays: what the deletes saw still counts against later deletes
                fields.keys.sorted().forEach { emit(row, it, fields.getValue(it), undone ?: if (key.kind == RowKind.DIRECTORY) "" else stamps["$row#$it"]?.at.orEmpty()) }
            } else {
                (fields.keys + was.keys).sorted().forEach { f ->
                    val value = fields[f] ?: JsonNull
                    if (was[f] != value) emit(row, f, value, stamps["$row#$f"]?.at.orEmpty())
                }
            }
        }

        val removed = before.keys.filter { it !in after && !kept(it) }
        if (removed.isNotEmpty()) {
            val wanted = removed.mapTo(HashSet()) { it.toString() }
            val seen = HashMap<String, MutableMap<String, String>>()
            for ((k, s) in meta.stamps) k.substringBeforeLast('#').takeIf { it in wanted }?.let { seen.getOrPut(it) { sortedMapOf() }[k.substringAfterLast('#')] = s.at }
            for (key in removed) {
                val row = key.toString()
                val fields = seen[row].orEmpty().toMap()
                emit(row, DELETE, JsonObject(fields.mapValues { JsonPrimitive(it.value) }), "")
                tombstones[row] = Tombstone(ops.last().at, ShareMerge.union(tombstones[row]?.seen.orEmpty(), fields), before.getValue(key))
            }
        }
        return meta.copy(stamps = stamps, tombstones = tombstones, creators = creators, pending = meta.pending + ops, clock = clock.latest?.toString() ?: meta.clock)
    }
}
