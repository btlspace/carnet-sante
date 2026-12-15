package fr.carnetsante.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** What [ShareMerge.apply] did: the new vault and metadata, the conflicts new in this call and the ops set aside. */
data class ShareResult(val state: Snapshot, val meta: ShareMeta, val conflicts: List<ShareConflict>, val quarantined: List<ShareOp>)

/** Merges received operations into the shared profile: last writer wins per field, losers kept as conflicts, an unseen edit beats a delete. */
object ShareMerge {
    private const val DELETE = "*"

    /** The merge of the ops of one row: its fields after them (null when absent), its new stamps, tombstone and creator, its conflicts, the ops still waiting for the row. */
    private class Outcome(val row: RowKey, val ops: List<ShareOp>, val fields: Fields?, val stamps: Map<String, Stamp>, val tombstone: Tombstone?, val creator: String?, val conflicts: List<ShareConflict>, val parked: List<ShareOp>)

    /**
     * Applies [ops] (any order, any repetition) to [state] and [meta], every stamp observed by [clock]. The ops parked by earlier
     * calls (sorted by stamp) are retried first, then [ops]; they are merged row by row in their order; then the vault is rebuilt
     * and validated. Rows whose result the vault refuses (or that cannot be decoded), once retried against every row accepted,
     * are left as they were and their ops go to quarantine; so do ops whose row or stamp is unreadable.
     * An edit (`prev` set) of a row this phone neither holds nor has a tombstone for waits in `parked` until the row's create
     * arrives; so does an unseen edit of a row whose delete arrived before the row's create (its tombstone holds no create yet,
     * at most some folded edits).
     * An edit of a deleted row that the deleter had seen is folded into the tombstone (last writer wins), so a later restore is complete.
     * A conflict is recorded only when this phone held a value the winning (or losing) author had not seen: an op whose `prev`
     * is our stamp or newer, or a stamp whose `prev` is the op or newer, is causal. Conflicts are a per-phone record, never withdrawn.
     * A field op whose `prev` is the row's tombstone `at` is an undo by a phone that saw the delete: the row comes back without conflict.
     * Quarantine and parked ops are kept once each: applying the same packet again leaves [meta] as it was.
     * A document named by a record that ends live stays: its delete loses (restored conflict) and its tombstone, if any, is restored
     * with the record (deleting a record drops its unused PDF, and an unseen edit may bring the record back).
     * The caller writes [ShareResult.state] to the vault WITHOUT running [ShareDiff.record] on it, or every merge is sent again.
     */
    fun apply(state: Snapshot, meta: ShareMeta, ops: List<ShareOp>, clock: ShareClock): ShareResult {
        val unreadable = ArrayList<ShareOp>()
        val byRow = LinkedHashMap<RowKey, MutableList<ShareOp>>()
        for (op in (meta.parked.sortedBy { it.at } + ops).distinct()) {
            val parsed = runCatching { RowKey.parse(op.row) to Hlc.parse(op.at) }.getOrNull()
            if (parsed == null || (op.field == DELETE) != (op.value == null)) { unreadable += op; continue }
            clock.observe(parsed.second)
            byRow.getOrPut(parsed.first) { ArrayList() } += op
        }
        val rows = ShareRows.of(state, meta.profileId)
        val highest = highestStamps(meta, byRow.filter { (_, list) -> list.any { it.field == DELETE } }.keys.mapTo(HashSet()) { it.toString() })
        val outcomes = keepAttachments(byRow.map { (row, list) -> mergeRow(row, list, rows[row], meta, highest[row.toString()].orEmpty()) }, rows, meta)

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
        // A row refused only because a row it names was in the other half is accepted on a retry against the final set.
        do {
            val before = refused.size
            refused.toList().forEach { o -> build(listOf(o))?.let { accepted += o; merged = it; refused -= o } }
        } while (refused.size < before)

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
            quarantine = (meta.quarantine + quarantined).distinct(), parked = accepted.flatMap { it.parked },
            clock = clock.latest?.toString() ?: meta.clock)
        return ShareResult(merged, nextMeta, fresh, quarantined)
    }

    /** The highest stamp of each row in [wanted], read in one pass over the stamps (only rows that receive a delete need it). */
    private fun highestStamps(meta: ShareMeta, wanted: Set<String>): Map<String, String> {
        if (wanted.isEmpty()) return emptyMap()
        val highest = HashMap<String, String>()
        for ((k, s) in meta.stamps) k.substringBeforeLast('#').takeIf { it in wanted }?.let { highest.merge(it, s.at) { a, b -> maxOf(a, b) } }
        return highest
    }

    private fun attachments(fields: Fields?): List<String> =
        ((fields?.get(ShareRows.ENTRY_FIELD) as? JsonObject)?.get("attachmentIds") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    /**
     * [outcomes] where every document named by a record live after them is live too: a document deleted by this batch (its delete
     * loses, restored conflict) or tombstoned earlier (it comes back with the record an unseen edit restored) gets its tombstone's fields.
     */
    private fun keepAttachments(outcomes: List<Outcome>, rows: Map<RowKey, Fields>, meta: ShareMeta): List<Outcome> {
        val byRow = outcomes.associateByTo(LinkedHashMap()) { it.row }
        val named = LinkedHashSet<String>()
        outcomes.forEach { if (it.row.kind == RowKind.ENTRY) named += attachments(it.fields) }
        // Records this batch does not touch only matter when it deletes a document.
        if (outcomes.any { it.row.kind == RowKind.DOCUMENT && it.fields == null })
            rows.forEach { (key, fields) -> if (key.kind == RowKind.ENTRY && key !in byRow) named += attachments(fields) }
        for (id in named) {
            val key = RowKey(RowKind.DOCUMENT, id)
            val o = byRow[key]
            if (o?.fields != null || (o == null && key in rows)) continue
            val dead = o?.tombstone ?: meta.tombstones[key.toString()]
            if (dead == null || dead.fields.isEmpty()) continue
            val lost = o?.ops?.lastOrNull { it.field == DELETE }?.takeIf { key in rows }?.let { restored(key.toString(), it.at) }
            byRow[key] = Outcome(key, o?.ops.orEmpty(), dead.fields, o?.stamps.orEmpty(), null, o?.creator, o?.conflicts.orEmpty() + listOfNotNull(lost), o?.parked.orEmpty())
        }
        return byRow.values.toList()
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

        /** Applies [op]; false when it must wait for its row (an edit of a row neither held nor deleted here, or restoring an empty tombstone). */
        fun step(op: ShareOp): Boolean {
            val live = fields
            if (op.field == DELETE) {
                val dead = tombstone
                when {
                    live != null && top > op.prev -> conflicts += restored(row, op.at)   // an edit the deleter never saw
                    live != null -> { fields = null; tombstone = Tombstone(op.at, op.prev, live.toMap()) }
                    dead != null -> tombstone = Tombstone(maxOf(dead.at, op.at), maxOf(dead.basis, op.prev), dead.fields)
                    else -> tombstone = Tombstone(op.at, op.prev, emptyMap())
                }
                return true
            }
            val value = op.value!!
            val name = "$row#${op.field}"
            val cur = stamps[name] ?: meta.stamps[name]
            val dead = tombstone
            val target = when {
                live != null -> live
                dead != null && op.prev != dead.at && op.at <= dead.basis -> {   // the deleter had seen this edit: keep it in the tombstone
                    if (cur == null || op.at > cur.at) { tombstone = dead.copy(fields = dead.fields + (op.field to value)); stamps[name] = Stamp(op.at, op.prev) }
                    if (op.prev.isEmpty() && meta.creators[row] == null) creator = Hlc.parse(op.at).device
                    return true
                }
                // The delete came before the create (the tombstone may hold folded edits, never the whole row): wait for the create.
                dead != null && op.prev != dead.at && creator == null && meta.creators[row] == null -> return false
                dead != null -> {
                    if (op.prev != dead.at) conflicts += restored(row, dead.at)   // not an undo by a phone that saw the delete
                    tombstone = null
                    LinkedHashMap(dead.fields)
                }
                op.prev.isNotEmpty() -> return false                              // its create has not arrived yet
                else -> { creator = Hlc.parse(op.at).device; LinkedHashMap() }
            }
            fields = target
            val old = target[op.field] ?: JsonNull
            if (cur == null || op.at > cur.at) {
                if (cur != null && op.prev < cur.at && old != value) conflicts += ShareConflict(row, op.field, old, cur.at, op.at)
                target[op.field] = value
                stamps[name] = Stamp(op.at, op.prev)
                top = maxOf(top, op.at)
            } else if (op.at < cur.at && cur.prev < op.at && old != value) {
                conflicts += ShareConflict(row, op.field, value, op.at, cur.at)
            }
            return true
        }

        val waiting = ops.filterNot(::step)
        // The rest of the batch may have brought the row (or filled its tombstone): retry the waiting edits once; the others stay parked.
        val parked = if (waiting.isNotEmpty() && (fields != null || tombstone != null)) waiting.filterNot(::step) else waiting
        return Outcome(key, ops, fields, stamps, tombstone, creator, conflicts, parked)
    }
}
