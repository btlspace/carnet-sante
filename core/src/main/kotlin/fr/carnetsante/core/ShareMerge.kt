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
     * A deleted document (its deletes saw every field) is in the vault exactly when a record live after the merge names it: its
     * delete then loses (restored conflict) and its tombstone's fields show; when no live record names it any more, it goes
     * again (see [keepAttachments]). Deleting a record drops its unused PDF, and an unseen edit may bring the record back.
     * A reference to a record or dossier neither here nor deleted here (its packet still missing) is never lost: a link waits in
     * `parked` whole, and the op of a record whose `related` names it is applied without it and parked, then applied again
     * (same stamp) at each call until the target arrives. A relation or link whose other end is deleted here keeps its stamped
     * value the same way, out of the vault, so it shows again if an unseen edit brings the end back ([hiddenEnds]).
     * A card of this phone only that a received record now cites is sent as creates of this phone; a card the share knows that
     * no record cites here ([ShareRows.knownCards]) still counts for the one-card-per-name rule, and its delete removes it.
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
        // Cards the share knows that no record of the profile cites here: still shared for the one-card-per-name rule.
        val offScope = ShareRows.knownCards(state, meta.profileId, rows, meta.stamps)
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
        fun build(extra: List<Outcome>): Snapshot? = try {
            val gone = (accepted + extra).filter { it.row.kind == RowKind.DIRECTORY && it.fields == null }.mapTo(HashSet()) { it.row.id }
            ShareRows.into(state, meta.profileId, rowsWith(extra), gone = gone, known = offScope.keys.mapTo(HashSet()) { it.id }).validate()
        } catch (e: Exception) { null }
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
        val stamped = rowsWith(emptyList())
        val hidden = hiddenEnds(stamped, merged, stamps)
        val parked = (accepted.flatMap { it.parked } + waiting.links.flatMap { it.ops } + waiting.ops + hidden).distinct()
        val nextMeta = meta.copy(stamps = stamps, tombstones = tombstones, creators = creators, conflicts = meta.conflicts + fresh,
            quarantine = quarantine, parked = parked, clock = clock.latest?.toString() ?: meta.clock)
        // A link two phones stored, each on its side, is kept on one side: an edit of this phone, so the row matches its stamp everywhere.
        val twins = ShareRows.into(state, meta.profileId, rowsWith(emptyList()), keepTwinLinks = true)
        val untwinned = if (twins.entries == merged.entries) nextMeta else ShareDiff.record(twins, merged, nextMeta, clock)
        // Shared cards of the same name (created at once on two phones): the smaller id takes the others' details, they are deleted.
        val deletedCards = accepted.filter { it.row.kind == RowKind.DIRECTORY && it.fields == null }.mapTo(HashSet()) { it.row }
        val resolution = ShareRows.withSharedHomonymsMerged(merged, stamped + offScope.filterKeys { it !in stamped && it !in deletedCards })
        val resolved = resolution?.state ?: merged
        val settled = if (resolution == null) untwinned else ShareDiff.recordRows(resolution.before, resolution.after, untwinned, clock)
        // A card of this phone only, dropped for a received card of the same name, gives that card its details: an edit of this phone.
        val shared = (stamped.keys + offScope.keys).filter { it.kind == RowKind.DIRECTORY }.mapTo(HashSet()) { it.id }
        val adopted = ShareRows.withHomonymsMerged(state, resolved, meta.profileId, shared)
        val homonymsSent = if (adopted === resolved) settled else ShareDiff.record(resolved, adopted, settled, clock)
        // A card of this phone only that a received record now cites joins the profile: its fields go as creates of this phone.
        val withStamps = homonymsSent.stamps.keys.mapTo(HashSet()) { it.substringBeforeLast('#') }
        val cited = ShareRows.of(adopted, meta.profileId).filter { (k, _) -> k.kind == RowKind.DIRECTORY && k.toString() !in withStamps }
        val finalMeta = if (cited.isEmpty()) homonymsSent else ShareDiff.recordRows(emptyMap(), cited, homonymsSent, clock)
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

    /**
     * The ops that keep, as stamped, each relation and link of [stamped] whose other end the vault [merged] lacks (deleted here,
     * or still on its way): the vault drops them, but an unseen edit may bring the end back, and then they must show again
     * on this phone as on a phone that never saw the delete. Each is the op of the field's current stamp, with the stamped
     * value: it waits in `parked` and is applied again at every call (same stamp, so no conflict) until the end comes back,
     * or a newer edit, or a delete, of its own row makes it stale.
     */
    private fun hiddenEnds(stamped: Map<RowKey, Fields>, merged: Snapshot, stamps: Map<String, Stamp>): List<ShareOp> {
        val entries = merged.entries.mapTo(HashSet()) { it.id }
        val dossiers = merged.dossiers.mapTo(HashSet()) { it.id }
        return stamped.mapNotNull { (key, fields) ->
            val field = when (key.kind) {
                RowKind.ENTRY -> ShareRows.ENTRY_FIELD.takeIf { related(fields).any { it !in entries } }
                RowKind.LINK -> "present".takeIf {
                    fields["present"] == JsonPrimitive(true) && (key.id.substringBefore('+') !in dossiers || key.id.substringAfter('+') !in entries)
                }
                else -> null
            } ?: return@mapNotNull null
            val stamp = stamps["$key#$field"] ?: return@mapNotNull null
            ShareOp(key.toString(), field, fields.getValue(field), stamp.at, stamp.prev)
        }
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
     * [outcomes] where a deleted document follows the records: a document whose deletes, together, saw every field's last edit
     * is in the vault exactly when a record live after [outcomes] names it (deleting a record drops its unused PDF, and an unseen
     * edit may bring the record back, or another phone may attach it meanwhile). It then shows its tombstone's fields (a delete of
     * this batch so lost: restored conflict); otherwise it leaves the vault, its tombstone kept. A function of the stamped rows,
     * so the same on every phone whatever the order: a document restored for a record that later stops naming it goes again.
     * A document an unseen edit brought back is not deleted and stays.
     */
    private fun keepAttachments(outcomes: List<Outcome>, rows: Map<RowKey, Fields>, meta: ShareMeta): List<Outcome> {
        val byRow = outcomes.associateByTo(LinkedHashMap()) { it.row }
        val docs = LinkedHashSet<RowKey>()
        meta.tombstones.keys.forEach { if (it.startsWith("${RowKind.DOCUMENT.name}/")) docs += RowKey.parse(it) }
        outcomes.forEach { if (it.row.kind == RowKind.DOCUMENT && it.tombstone != null) docs += it.row }
        if (docs.isEmpty()) return outcomes
        val named = HashSet<String>()
        rows.forEach { (key, fields) -> if (key.kind == RowKind.ENTRY && key !in byRow) named += attachments(fields) }
        outcomes.forEach { if (it.row.kind == RowKind.ENTRY) named += attachments(it.fields) }
        for (key in docs) {
            val o = byRow[key]
            val dead = o?.tombstone ?: meta.tombstones[key.toString()] ?: continue
            val live = if (o != null) o.fields != null else key in rows
            val fields = o?.fields?.keys.orEmpty() + rows[key]?.keys.orEmpty() + dead.fields.keys + dead.seen.keys
            val deleted = fields.all { f -> "$key#$f".let { (o?.stamps?.get(it) ?: meta.stamps[it])?.at.orEmpty() } <= dead.seen[f].orEmpty() }
            val shown = key.id in named && dead.fields.isNotEmpty()
            if (!deleted || live == shown) continue
            val lost = if (!shown) null else o?.ops?.lastOrNull { it.field == DELETE }?.takeIf { key in rows }?.let { restored(key.toString(), it.at) }
            byRow[key] = Outcome(key, o?.ops.orEmpty(), if (shown) dead.fields else null, o?.stamps.orEmpty(), dead, o?.creator, o?.conflicts.orEmpty() + listOfNotNull(lost), o?.parked.orEmpty())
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
                cur?.at == op.at -> LinkedHashMap()                               // the held value of a row the vault left out (a link to a deleted record), applied again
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
