package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** One field change of a row, stamped by the author's clock; `field == "*"` deletes the row (then [value] is null and [prev] is the author's basis). */
@Serializable
data class ShareOp(val row: String, val field: String, val value: JsonElement?, val at: String, val prev: String = "")

/** The stamp of a field's current value and the stamp it replaced (empty for a creation). */
@Serializable
data class Stamp(val at: String, val prev: String = "")

/** A deleted row: when, the highest stamp of the row the author had seen, and the fields it had (to restore it if an unseen edit beats the delete). */
@Serializable
data class Tombstone(val at: String, val basis: String, val fields: Map<String, JsonElement>)

/** A value that lost a field conflict (or a delete that lost to an unseen edit), kept so the user can restore it. */
@Serializable
data class ShareConflict(val row: String, val field: String, val lost: JsonElement?, val lostAt: String, val keptAt: String, val restored: Boolean = false)

/** Everything the sync engine remembers about one shared profile on this phone; never stored in vault rows. */
@Serializable
data class ShareMeta(
    val space: String,
    val profileId: String,
    val device: String,
    /** Keyed `"ROW#field"`, e.g. `ENTRY/abc#notes`. */
    val stamps: Map<String, Stamp> = emptyMap(),
    /** Keyed by row, e.g. `ENTRY/abc`. */
    val tombstones: Map<String, Tombstone> = emptyMap(),
    val pending: List<ShareOp> = emptyList(),
    val nextPacket: Long = 1,
    val applied: Map<String, Long> = emptyMap(),
    val conflicts: List<ShareConflict> = emptyList(),
    val quarantine: List<ShareOp> = emptyList(),
    /** Edits received before the row they change (its create still on the way): retried at every merge. */
    val parked: List<ShareOp> = emptyList(),
    /** Row to the device that created it. */
    val creators: Map<String, String> = emptyMap(),
    /** Device to display name. */
    val devices: Map<String, String> = emptyMap(),
    /** Text of the last stamp issued or observed, empty before the first. */
    val clock: String = "",
)
