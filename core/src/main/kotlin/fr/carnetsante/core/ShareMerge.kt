package fr.carnetsante.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/** What [ShareMerge.apply] did: the new vault and metadata, the conflicts new in this call and the ops set aside. */
data class ShareResult(val state: Snapshot, val meta: ShareMeta, val conflicts: List<ShareConflict>, val quarantined: List<ShareOp>)

/** Merges received operations into the shared profile: last writer wins per field, losers kept as conflicts, an unseen edit beats a delete. */
object ShareMerge {
    private const val DELETE = "*"

    /** The merge of the ops of one row: its fields after them (null when absent), its new stamps, tombstone and creator, its conflicts. */
    private class Outcome(val row: RowKey, val ops: List<ShareOp>, val fields: Fields?, val stamps: Map<String, Stamp>, val tombstone: Tombstone?, val creator: String?, val conflicts: List<ShareConflict>)

    /**
     * Applies [ops] (any order, any repetition) to [state] and [meta], every stamp observed by [clock]. Ops are merged row by
     * row in their order; then the vault is rebuilt and validated. Rows whose result the vault refuses (or that cannot be
     * decoded) are left as they were and their ops go to quarantine; so do ops whose row or stamp is unreadable.
     * A conflict is recorded only when this phone held a value the winning (or losing) author had not seen: an op whose `prev`
     * is our stamp or newer, or a stamp whose `prev` is the op or newer, is causal. Conflicts are a per-phone record, never withdrawn.
     * A field op whose `prev` is the row's tombstone `at` is an undo by a phone that saw the delete: the row comes back without conflict.
     * Known limit: a row whose delete arrived before the row itself has an empty tombstone, so an unseen edit restores only the
     * edited fields; the vault refuses that partial row and the edit is quarantined.
     */
    fun apply(state: Snapshot, meta: ShareMeta, ops: List<ShareOp>, clock: ShareClock): ShareResult {
        val unreadable = ArrayList<ShareOp>()
        val byRow = LinkedHashMap<RowKey, MutableList<ShareOp>>()
        for (op in ops) {
            val parsed = runCatching { RowKey.parse(op.row) to Hlc.parse(op.at) }.getOrNull()
            if (parsed == null || (op.field == DELETE) != (op.value == null)) { unreadable += op; continue }
            clock.observe(parsed.second)
            byRow.getOrPut(parsed.first) { ArrayList() } += op
        }
        val rows = ShareRows.of(state, meta.profileId)
        val highest = highestStamps(meta, byRow.filter { (_, list) -> list.any { it.field == DELETE } }.keys.mapTo(HashSet()) { it.toString() })
        val outcomes = byRow.map { (row, list) -> mergeRow(row, list, rows[row], meta, highest[row.toString()].orEmpty()) }

        val accepted = ArrayList<Outcome>()
        val refused = ArrayList<Outcome>()
        var merged = state
        fun build(extra: List<Outcome>): Snapshot? {
            val next = LinkedHashMap(rows)
            for (o in accepted + extra) if (o.fields == null) next.remove(o.row) else next[o.row] = o.fields
            return try { ShareRows.into(state, meta.profileId, next).validate() } catch (e: Exception) { null }
        }
        // Halves a refused batch until the rows the vault refuses are isolated: linear when everything is valid.
        fun settle(batch: List<Outcome>) {
            if (batch.isEmpty()) return
            val next = build(batch)
            when {
                next != null -> { accepted += batch; merged = next }
                batch.size == 1 -> refused += batch
                else -> { settle(batch.subList(0, batch.size / 2)); settle(batch.subList(batch.size / 2, batch.size)) }
            }
        }
        settle(outcomes)

        val stamps = HashMap(meta.stamps)
        val tombstones = HashMap(meta.tombstones)
        val creators = HashMap(meta.creators)
        val known = meta.conflicts.mapTo(HashSet()) { Triple(it.row, it.field, it.lostAt) }
        val fresh = ArrayList<ShareConflict>()
        for (o in accepted) {
            val row = o.row.toString()
            stamps.putAll(o.stamps)
            if (o.tombstone == null) tombstones.remove(row) else tombstones[row] = o.tombstone
            o.creator?.let { creators[row] = it }
            o.conflicts.forEach { if (known.add(Triple(it.row, it.field, it.lostAt))) fresh += it }
        }
        val quarantined = unreadable + refused.flatMap { it.ops }
        val nextMeta = meta.copy(stamps = stamps, tombstones = tombstones, creators = creators, conflicts = meta.conflicts + fresh,
            quarantine = meta.quarantine + quarantined, clock = clock.latest?.toString() ?: meta.clock)
        return ShareResult(merged, nextMeta, fresh, quarantined)
    }

    /** The highest stamp of each row in [wanted], read in one pass over the stamps (only rows that receive a delete need it). */
    private fun highestStamps(meta: ShareMeta, wanted: Set<String>): Map<String, String> {
        if (wanted.isEmpty()) return emptyMap()
        val highest = HashMap<String, String>()
        for ((k, s) in meta.stamps) k.substringBeforeLast('#').takeIf { it in wanted }?.let { highest.merge(it, s.at) { a, b -> maxOf(a, b) } }
        return highest
    }

    private fun restored(row: String, deletedAt: String) = ShareConflict(row, DELETE, null, deletedAt, "", restored = true)

    private fun mergeRow(key: RowKey, ops: List<ShareOp>, start: Fields?, meta: ShareMeta, highest: String): Outcome {
        val row = key.toString()
        var fields: MutableMap<String, JsonElement>? = start?.let { LinkedHashMap(it) }
        var tombstone = meta.tombstones[row]
        var top = highest
        var creator: String? = null
        val stamps = HashMap<String, Stamp>()
        val conflicts = ArrayList<ShareConflict>()
        for (op in ops) {
            val live = fields
            if (op.field == DELETE) {
                val dead = tombstone
                when {
                    live != null && top > op.prev -> conflicts += restored(row, op.at)   // an edit the deleter never saw
                    live != null -> { fields = null; tombstone = Tombstone(op.at, op.prev, live.toMap()) }
                    dead != null -> tombstone = Tombstone(maxOf(dead.at, op.at), maxOf(dead.basis, op.prev), dead.fields)
                    else -> tombstone = Tombstone(op.at, op.prev, emptyMap())
                }
                continue
            }
            val target = live ?: run {
                val dead = tombstone
                if (dead != null) {
                    if (op.prev != dead.at) {                             // not an undo by a phone that saw the delete
                        if (op.at <= dead.basis) return@run null          // the deleter had seen this edit
                        conflicts += restored(row, dead.at)
                    }
                    tombstone = null
                    LinkedHashMap(dead.fields)
                } else {
                    creator = Hlc.parse(op.at).device
                    LinkedHashMap()
                }
            } ?: continue
            fields = target
            val value = op.value!!
            val name = "$row#${op.field}"
            val cur = stamps[name] ?: meta.stamps[name]
            val old = target[op.field] ?: JsonNull
            if (cur == null || op.at > cur.at) {
                if (cur != null && op.prev < cur.at && old != value) conflicts += ShareConflict(row, op.field, old, cur.at, op.at)
                target[op.field] = value
                stamps[name] = Stamp(op.at, op.prev)
                top = maxOf(top, op.at)
            } else if (op.at < cur.at && cur.prev < op.at && old != value) {
                conflicts += ShareConflict(row, op.field, value, op.at, cur.at)
            }
        }
        return Outcome(key, ops, fields, stamps, tombstone, creator, conflicts)
    }
}
