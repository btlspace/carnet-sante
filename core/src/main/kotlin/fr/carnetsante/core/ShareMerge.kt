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
     * Applies [ops] (any order, any repetition) to [state] and [meta], every stamp observed by [clock]. The ops parked and the
     * ops quarantined by earlier calls (sorted by stamp) are retried first, then [ops]; they are merged row by row in their order;
     * then the vault is rebuilt and validated. Rows whose result the vault refuses (or that cannot be decoded), once retried
     * against every row accepted, are left as they were and their ops go to quarantine; so do ops whose row or stamp is unreadable.
     * The quarantine is retried at every call (a refusal may come from a row still on its way, such as a document whose packet
     * is missing): it holds the ops still refused, and [ShareResult.quarantined] those newly set aside.
     * An edit (`prev` set) of a row this phone neither holds nor has a tombstone for waits in `parked` until the row's create
     * arrives; so does an unseen edit of a row whose delete arrived before the row's create (its tombstone holds no create yet,
     * at most some folded edits).
     * A delete saw an edit when the stamp it carries for that edit's field is the edit's or newer: causality is judged per field.
     * The deletes of a row count together, even one that lost to an unseen edit (the tombstone stays, under the live row): the row
     * is deleted when, for every field, one of them saw its last edit. Deletes and edits so give the same row in any order.
     * An edit of a deleted row that the deleter had seen is folded into the tombstone (last writer wins), so a later restore is complete.
     * A conflict is recorded only when this phone held a value the winning (or losing) author had not seen: an op whose `prev`
     * is our stamp or newer, or a stamp whose `prev` is the op or newer, is causal. Conflicts are a per-phone record, never withdrawn.
     * A field op whose `prev` is the row's tombstone `at` is an undo by a phone that saw the delete: the row comes back without conflict.
     * Quarantine and parked ops are kept once each: applying the same packet again leaves [meta] as it was.
     * A document named by a record that ends live stays: its delete loses (restored conflict) and its tombstone, if any, is restored
     * with the record (deleting a record drops its unused PDF, and an unseen edit may bring the record back).
     * A reference to a record or dossier neither here nor deleted here (its packet still missing) is never lost: a link waits in
     * `parked` whole, and the op of a record whose `related` names it is applied without it and parked, then applied again
     * (same stamp) at each call until the target arrives or is deleted.
     * A card of this phone only that a received card of the same name replaces gives it the details it lacks, as an op of this
     * phone added to `pending` (see [ShareRows.withHomonymsMerged]). A link stored on both records (two phones linked the pair
     * at once, each from its side) is kept on the smaller id, also as an op of this phone: the vault refuses a link stored twice.
     * Shared cards of the same name (two phones created the card at once) are resolved the same way on every phone that sees
     * them: the smaller id takes the others' names and details and they are deleted, as ops of this phone
     * ([ShareRows.withSharedHomonymsMerged]); a later unseen edit of a loser brings it back, and it is resolved again.
     * The caller writes [ShareResult.state] to the vault WITHOUT running [ShareDiff.record] on it, or every merge is sent again.
     */
    fun apply(state: Snapshot, meta: ShareMeta, ops: List<ShareOp>, clock: ShareClock): ShareResult {
        val unreadable = ArrayList<ShareOp>()
        val byRow = LinkedHashMap<RowKey, MutableList<ShareOp>>()
        for (op in ((meta.parked + meta.quarantine).sortedBy { it.at } + ops).distinct()) {
            val parsed = runCatching { RowKey.parse(op.row) to Hlc.parse(op.at) }.getOrNull()
            if (parsed == null || if (op.field == DELETE) seenBy(op) == null else op.value == null) { unreadable += op; continue }
            clock.observe(parsed.second)
            byRow.getOrPut(parsed.first) { ArrayList() } += op
        }
        val rows = ShareRows.of(state, meta.profileId)
        val held = fieldStamps(meta, byRow.filter { (_, list) -> list.any { it.field == DELETE } }.keys.mapTo(HashSet()) { it.toString() })
        val outcomes = keepAttachments(byRow.map { (row, list) ->
            mergeRow(row, list, rows[row] ?: ShareRows.card(state, meta.profileId, row), meta, held[row.toString()].orEmpty())
        }, rows, meta)

        val accepted = ArrayList<Outcome>()
        val refused = ArrayList<Outcome>()
        var merged = state
        fun rowsWith(extra: List<Outcome>): Map<RowKey, Fields> {
            val next = LinkedHashMap(rows)
            for (o in accepted + extra) if (o.fields == null) next.remove(o.row) else next[o.row] = o.fields
            return next
        }
        fun build(extra: List<Outcome>): Snapshot? = try { ShareRows.into(state, meta.profileId, rowsWith(extra)).validate() } catch (e: Exception) { null }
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
        val waiting = awaitTargets(accepted, meta, merged)
        if (waiting.links.isNotEmpty()) { accepted -= waiting.links.toSet(); merged = build(emptyList()) ?: merged }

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
        val quarantine = (unreadable + refused.flatMap { it.ops }).distinct()
        val wasQuarantined = meta.quarantine.toHashSet()
        val parked = (accepted.flatMap { it.parked } + waiting.links.flatMap { it.ops } + waiting.ops).distinct()
        val nextMeta = meta.copy(stamps = stamps, tombstones = tombstones, creators = creators, conflicts = meta.conflicts + fresh,
            quarantine = quarantine, parked = parked, clock = clock.latest?.toString() ?: meta.clock)
        // A link two phones stored, each on its side, is kept on one side: an edit of this phone, so the row matches its stamp everywhere.
        val twins = ShareRows.into(state, meta.profileId, rowsWith(emptyList()), keepTwinLinks = true)
        val untwinned = if (twins.entries == merged.entries) nextMeta else ShareDiff.record(twins, merged, nextMeta, clock)
        // Shared cards of the same name (created at once on two phones): the smaller id takes the others' details, they are deleted.
        val stamped = rowsWith(emptyList())
        val resolution = ShareRows.withSharedHomonymsMerged(merged, stamped)
        val resolved = resolution?.state ?: merged
        val settled = if (resolution == null) untwinned else ShareDiff.recordRows(resolution.before, resolution.after, untwinned, clock)
        // A card of this phone only, dropped for a received card of the same name, gives that card its details: an edit of this phone.
        val shared = stamped.keys.filter { it.kind == RowKind.DIRECTORY }.mapTo(HashSet()) { it.id }
        val adopted = ShareRows.withHomonymsMerged(state, resolved, meta.profileId, shared)
        val finalMeta = if (adopted === resolved) settled else ShareDiff.record(resolved, adopted, settled, clock)
        return ShareResult(adopted, finalMeta, fresh, quarantine.filter { it !in wasQuarantined })
    }

    /** The newest stamp of each field in [a] or [b]: what one delete or the other saw. */
    internal fun union(a: Map<String, String>, b: Map<String, String>): Map<String, String> =
        (a.keys + b.keys).associateWith { maxOf(a[it].orEmpty(), b[it].orEmpty()) }

    /** The field stamps a delete carries (its value), or null when it is not a JSON object of strings. */
    private fun seenBy(op: ShareOp): Map<String, String>? =
        (op.value as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null }

    /** The stamp of each field of each row in [wanted], read in one pass over the stamps (only rows that receive a delete need it). */
    private fun fieldStamps(meta: ShareMeta, wanted: Set<String>): Map<String, Map<String, String>> {
        if (wanted.isEmpty()) return emptyMap()
        val held = HashMap<String, HashMap<String, String>>()
        for ((k, s) in meta.stamps) k.substringBeforeLast('#').takeIf { it in wanted }?.let { held.getOrPut(it) { HashMap() }[k.substringAfterLast('#')] = s.at }
        return held
    }

    /** What waits for a record or dossier still on its way: whole link rows, and the ops whose record names it in `related`. */
    private class Waiting(val links: List<Outcome>, val ops: List<ShareOp>)

    private fun awaitTargets(accepted: List<Outcome>, meta: ShareMeta, merged: Snapshot): Waiting {
        val dead = HashSet(meta.tombstones.keys)
        accepted.forEach { if (it.fields != null || it.tombstone == null) dead -= it.row.toString() else dead += it.row.toString() }
        val entries = merged.entries.mapTo(HashSet()) { it.id }
        val dossiers = merged.dossiers.mapTo(HashSet()) { it.id }
        fun away(kind: RowKind, id: String, here: Set<String>) = id !in here && RowKey(kind, id).toString() !in dead
        val links = accepted.filter { o ->
            o.row.kind == RowKind.LINK && o.fields != null &&
                (away(RowKind.DOSSIER, o.row.id.substringBefore('+'), dossiers) || away(RowKind.ENTRY, o.row.id.substringAfter('+'), entries))
        }
        val ops = accepted.filter { o -> o.row.kind == RowKind.ENTRY && o.fields != null && related(o.fields).any { away(RowKind.ENTRY, it, entries) } }.flatMap { o ->
            val name = "${o.row}#${ShareRows.ENTRY_FIELD}"
            val at = (o.stamps[name] ?: meta.stamps[name])?.at
            o.ops.filter { it.field == ShareRows.ENTRY_FIELD && it.at == at }
        }
        return Waiting(links, ops)
    }

    private fun related(fields: Fields): List<String> =
        ((fields[ShareRows.ENTRY_FIELD] as? JsonObject)?.get("related") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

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
            byRow[key] = Outcome(key, o?.ops.orEmpty(), dead.fields, o?.stamps.orEmpty(), dead, o?.creator, o?.conflicts.orEmpty() + listOfNotNull(lost), o?.parked.orEmpty())
        }
        return byRow.values.toList()
    }

    private fun restored(row: String, deletedAt: String) = ShareConflict(row, DELETE, null, deletedAt, "", restored = true)

    private fun mergeRow(key: RowKey, ops: List<ShareOp>, start: Fields?, meta: ShareMeta, held: Map<String, String>): Outcome {
        val row = key.toString()
        var fields: MutableMap<String, JsonElement>? = start?.let { LinkedHashMap(it) }
        var tombstone = meta.tombstones[row]
        val local = HashMap(held)
        var creator: String? = null
        val stamps = HashMap<String, Stamp>()
        val conflicts = ArrayList<ShareConflict>()

        /** Applies [op]; false when it must wait for its row (an edit of a row neither held nor deleted here, or restoring an empty tombstone). */
        fun step(op: ShareOp): Boolean {
            val live = fields
            if (op.field == DELETE) {
                val dead = tombstone
                // Every delete of the row counts, even one that lost: an edit is seen when one of them saw it (per field).
                val seen = dead?.let { union(it.seen, seenBy(op)!!) } ?: seenBy(op)!!
                val at = maxOf(dead?.at.orEmpty(), op.at)
                when {
                    live != null && local.any { (f, s) -> s > seen[f].orEmpty() } -> {   // an edit no deleter saw: the row stays, the delete is kept
                        conflicts += restored(row, op.at)
                        tombstone = Tombstone(at, seen, dead?.fields.orEmpty())
                    }
                    live != null -> { fields = null; tombstone = Tombstone(at, seen, live.toMap()) }
                    else -> tombstone = Tombstone(at, seen, dead?.fields.orEmpty())
                }
                return true
            }
            val value = op.value!!
            val name = "$row#${op.field}"
            val cur = stamps[name] ?: meta.stamps[name]
            val dead = tombstone
            val target = when {
                live != null -> live
                dead != null && op.prev != dead.at && op.at <= dead.seen[op.field].orEmpty() -> {   // the deleter had seen this edit: keep it in the tombstone
                    if (cur == null || op.at > cur.at) { tombstone = dead.copy(fields = dead.fields + (op.field to value)); stamps[name] = Stamp(op.at, op.prev) }
                    if (op.prev.isEmpty() && meta.creators[row] == null) creator = Hlc.parse(op.at).device
                    return true
                }
                // The delete came before the create (the tombstone may hold folded edits, never the whole row): wait for the create.
                dead != null && op.prev != dead.at && creator == null && meta.creators[row] == null -> return false
                dead != null -> {
                    if (op.prev != dead.at) conflicts += restored(row, dead.at)   // not an undo by a phone that saw the delete
                    LinkedHashMap(dead.fields)                                     // the tombstone stays: a later delete adds to what it saw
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
                local[op.field] = op.at
            } else if (op.at < cur.at && cur.prev < op.at && old != value) {
                conflicts += ShareConflict(row, op.field, value, op.at, cur.at)
            } else if (op.at == cur.at && old != value) {
                target[op.field] = value   // the op of the current stamp again: a parked record whose `related` the vault had to trim
            }
            return true
        }

        val waiting = ops.filterNot(::step)
        // The rest of the batch may have brought the row (or filled its tombstone): retry the waiting edits once; the others stay parked.
        val parked = if (waiting.isNotEmpty() && (fields != null || tombstone != null)) waiting.filterNot(::step) else waiting
        return Outcome(key, ops, fields, stamps, tombstone, creator, conflicts, parked)
    }
}
