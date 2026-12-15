package fr.carnetsante.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/** Turns a vault write of a shared profile into stamped per-field operations. */
object ShareDiff {
    private const val DELETE = "*"

    /**
     * Diffs [old] against [next] for the shared profile of [meta] and returns [meta] with the new ops appended to `pending`, the
     * stamps, tombstones and creators updated and the clock saved. Order: rows of `ShareRows.of(next)`, fields by name, deletes last.
     * Deleting the shared profile row itself (and so everything under it) emits nothing: leaving the share is local.
     * A row recreated with the id of a deleted one is an undo: its create ops take the tombstone's `at` as `prev`.
     */
    fun record(old: Snapshot, next: Snapshot, meta: ShareMeta, clock: ShareClock): ShareMeta {
        val before = ShareRows.of(old, meta.profileId)
        val after = ShareRows.of(next, meta.profileId)
        val profileRow = RowKey(RowKind.PROFILE, meta.profileId)
        if (profileRow in before && profileRow !in after) return meta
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
                creators[row] = meta.device
                val undone = tombstones.remove(row)?.at
                fields.keys.sorted().forEach { emit(row, it, fields.getValue(it), undone ?: stamps["$row#$it"]?.at.orEmpty()) }
            } else {
                (fields.keys + was.keys).sorted().forEach { f ->
                    val value = fields[f] ?: JsonNull
                    if (was[f] != value) emit(row, f, value, stamps["$row#$f"]?.at.orEmpty())
                }
            }
        }

        val removed = before.keys.filter { it !in after }
        if (removed.isNotEmpty()) {
            val highest = HashMap<String, String>()
            for ((k, s) in meta.stamps) highest.merge(k.substringBeforeLast('#'), s.at) { a, b -> maxOf(a, b) }
            for (key in removed) {
                val row = key.toString()
                val basis = highest[row].orEmpty()
                emit(row, DELETE, null, basis)
                tombstones[row] = Tombstone(ops.last().at, basis, before.getValue(key))
            }
        }
        return meta.copy(stamps = stamps, tombstones = tombstones, creators = creators, pending = meta.pending + ops, clock = clock.latest?.toString() ?: meta.clock)
    }
}
