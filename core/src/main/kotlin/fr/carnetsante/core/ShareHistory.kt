package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What a change did to a row: created it, changed some of its fields, or deleted it. */
@Serializable enum class ChangeKind { CREATE, EDIT, DELETE }

/**
 * One version of a row of a shared profile (rule 52): who made it ([device], an id of the share's devices), when ([at], ms since
 * the epoch, from the change's clock), the row as it left it ([fields], empty for a delete) and the values it replaced ([before]:
 * the fields it changed, all of them for a delete, empty for a creation). Kept on this phone only, never sent nor backed up.
 */
@Serializable
data class ShareVersion(
    val profileId: String, val row: String, val at: Long, val device: String, val kind: ChangeKind,
    val fields: Map<String, JsonElement> = emptyMap(), val before: Map<String, JsonElement> = emptyMap(),
)

/** A changed field of a version, as shown on « Modifications »: its label, its value, and the value it replaced (null: none). */
data class FieldChange(val label: String, val value: String, val before: String?)

/**
 * The history of a shared profile (rule 52, boards ConsultationAuteur, ElementModifs, PartageActivite): the share's op journal kept
 * as versions of rows instead of dropped after the merge. A version comes from the field stamps: those a write or a merge changed
 * name the device and the time of each change, so local writes and received ones are recorded alike ([between]).
 */
object ShareHistory {
    private const val ENTRY = ShareRows.ENTRY_FIELD

    /**
     * The versions [next] made over [old] for the share whose meta went from [before] to [after] (a local write recorded by
     * [ShareLocal.recordAll], or a merge of a sync): one per row whose stamps or tombstone changed, attributed to the device and the
     * time of its latest change. Links (which only join two rows) are left out, and so is a row that did not actually change.
     */
    fun between(old: Snapshot, next: Snapshot, before: ShareMeta, after: ShareMeta): List<ShareVersion> {
        val profileId = after.profileId
        // Row to its latest new stamp.
        val latest = LinkedHashMap<String, String>()
        for ((key, stamp) in after.stamps) {
            if (before.stamps[key]?.at == stamp.at) continue
            val row = key.substringBeforeLast('#')
            if (row.startsWith("${RowKind.LINK.name}/")) continue
            if ((latest[row] ?: "") < stamp.at) latest[row] = stamp.at
        }
        for ((row, tomb) in after.tombstones) {
            if (before.tombstones[row]?.at == tomb.at || row.startsWith("${RowKind.LINK.name}/")) continue
            if ((latest[row] ?: "") < tomb.at) latest[row] = tomb.at
        }
        if (latest.isEmpty()) return emptyList()
        val keys = latest.keys.mapNotNull { runCatching { RowKey.parse(it) }.getOrNull() }
        val was = ShareRows.some(old, profileId, keys)
        val now = ShareRows.some(next, profileId, keys)
        return keys.mapNotNull { key ->
            val clock = runCatching { Hlc.parse(latest.getValue(key.toString())) }.getOrNull() ?: return@mapNotNull null
            val a = was[key]; val b = now[key]
            when {
                a == null && b == null -> null
                a == null -> ShareVersion(profileId, key.toString(), clock.millis, clock.device, ChangeKind.CREATE, b!!)
                b == null -> ShareVersion(profileId, key.toString(), clock.millis, clock.device, ChangeKind.DELETE, before = a)
                a == b -> null
                else -> ShareVersion(profileId, key.toString(), clock.millis, clock.device, ChangeKind.EDIT, b,
                    a.filter { (f, v) -> b[f] != v } + (b.keys - a.keys).associateWith { JsonNull })
            }
        }
    }

    /**
     * [state] with the row of [version] put back as that version left it, as an ordinary edit (rule 52: « Revenir à cette version »
     * adds a version, nothing is erased). A record gets a version number above its current one, so Health Connect publishes it.
     * Throws on a delete: there is nothing to go back to.
     */
    fun revert(state: Snapshot, version: ShareVersion): Snapshot {
        require(version.kind != ChangeKind.DELETE && version.fields.isNotEmpty()) { "Cette version ne peut pas être rétablie." }
        val key = RowKey.parse(version.row)
        val current = ShareRows.of(state, version.profileId).let { rows ->
            // A card no record cites any more is still there, outside the rows of the profile.
            if (key in rows) rows else ShareRows.card(state, version.profileId, key)?.let { rows + (key to it) } ?: rows
        }
        // A deleted element does not come back from here: a document's file is gone with it, a record's PDFs may be too.
        require(key in current) { "Cet élément a été supprimé : sa version ne peut pas être rétablie." }
        var fields = version.fields
        if (key.kind == RowKind.ENTRY) {
            val now = state.entries.firstOrNull { it.id == key.id }?.version ?: 0
            val entry = fields.getValue(ENTRY).jsonObject
            val old = (entry["version"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 1
            fields = mapOf(ENTRY to JsonObject(entry + ("version" to JsonPrimitive(maxOf(now, old) + 1))))
        }
        val merged = ShareRows.into(state, version.profileId, current + (key to fields))
        // A document deleted since is not kept by the history: the version comes back without it, in its ids and its resource.
        val docs = merged.documents.mapTo(HashSet()) { it.id }
        return merged.copy(entries = merged.entries.map { e ->
            if (e.id != key.id || e.attachmentIds.all { it in docs }) e
            else try { e.withoutAttachments(e.attachmentIds.filterNot { it in docs }.toSet()) }
            catch (x: IllegalArgumentException) { throw IllegalArgumentException("Les PDF de cette version ont été supprimés : elle ne peut pas être rétablie.") }
        }).validate()
    }

    // ---- Words of the screens ----

    /** The fields of a row as one map: a record's single field opened. */
    private fun flat(row: String, fields: Map<String, JsonElement>): Map<String, JsonElement> =
        if (row.startsWith("${RowKind.ENTRY.name}/")) (fields[ENTRY] as? JsonObject)?.toMap().orEmpty() else fields

    /** The label of each field shown on « Modifications », with the past participle of « … modifié » (gender and number). */
    private val LABELS = linkedMapOf(
        "title" to ("Titre" to "titre modifié"), "name" to ("Nom" to "nom modifié"), "date" to ("Date" to "date modifiée"),
        "practitioner" to ("Soignant" to "soignant modifié"), "specialty" to ("Spécialité" to "spécialité modifiée"),
        "phone" to ("Téléphone" to "téléphone modifié"), "address" to ("Adresse" to "adresse modifiée"),
        "birthDate" to ("Date de naissance" to "date de naissance modifiée"), "validUntil" to ("Valable jusqu'au" to "validité modifiée"),
        "notes" to ("Notes" to "notes modifiées"), "attachmentIds" to ("Documents" to "documents modifiés"),
        "related" to ("Liens" to "liens modifiés"), "active" to ("État" to "état modifié"), "resource" to ("Détails" to "détails modifiés"),
    )

    /**
     * What [version] shows (board ElementModifs): for a creation, its filled fields; for an edit, each changed field with its value
     * and the one it replaced (« Détails » when only the record's inner content changed, without values); nothing for a delete.
     */
    fun changes(version: ShareVersion, zone: ZoneId = ZoneId.systemDefault()): List<FieldChange> {
        val now = flat(version.row, version.fields)
        val was = flat(version.row, version.before)
        return when (version.kind) {
            ChangeKind.DELETE -> emptyList()
            ChangeKind.CREATE -> LABELS.mapNotNull { (f, l) -> if (f == "resource" || f == "active") null else text(f, now[f], zone)?.let { FieldChange(l.first, it, null) } }
            ChangeKind.EDIT -> {
                changed(version).map { f ->
                    val label = LABELS.getValue(f).first
                    if (f == "resource") FieldChange(label, "Modifiés", null)
                    else FieldChange(label, text(f, now[f], zone) ?: "Vide", text(f, was[f], zone) ?: "Vide")
                }
            }
        }
    }

    /**
     * The labelled fields [version] (an edit) changed: a record's before holds the whole record, compared field by field; any other
     * row's before holds only the fields that changed.
     */
    private fun changed(version: ShareVersion): List<String> {
        val now = flat(version.row, version.fields); val was = flat(version.row, version.before)
        return if (version.row.startsWith("${RowKind.ENTRY.name}/")) LABELS.keys.filter { now[it] != was[it] } else LABELS.keys.filter { it in was }
    }

    /** A field's value in words, or null when empty. */
    private fun text(field: String, value: JsonElement?, zone: ZoneId): String? = when {
        value == null || value is JsonNull -> null
        field == "attachmentIds" -> (value as? JsonArray)?.size?.takeIf { it > 0 }?.let { if (it > 1) "$it PDF" else "1 PDF" }
        field == "related" -> (value as? JsonArray)?.size?.takeIf { it > 0 }?.let { if (it > 1) "$it liens" else "1 lien" }
        field == "active" -> if ((value as? JsonPrimitive)?.contentOrNull == "false") "Supprimé à la source" else null
        value is JsonPrimitive -> value.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { if (field == "date" || field == "birthDate" || field == "validUntil") date(it) else it }
        else -> null
    }

    /** « 2026-12-12 » → « 12 déc. 2026 », « 2026-12-12T11:40 » → « 12 déc. 2026 à 11:40 »; anything else as it is. */
    private fun date(text: String): String {
        val day = runCatching { LocalDate.parse(text.take(10)) }.getOrNull() ?: return text
        val time = text.drop(11).take(5)
        val hour = time.take(2).toIntOrNull()
        return if (hour != null && time.length == 5 && time[2] == ':') "${ShareLabels.day(day)} à $hour:${time.drop(3)}" else ShareLabels.day(day)
    }

    /** The category of a record row, or null. */
    private fun category(version: ShareVersion): Category? {
        val f = flat(version.row, version.fields.ifEmpty { version.before })
        return (f["category"] as? JsonPrimitive)?.contentOrNull?.let { c -> Category.entries.firstOrNull { it.name == c } }
    }

    /** True when the element of [version] is named by a feminine noun (« une prise »), for « ajoutée », « supprimée ». */
    private fun feminine(version: ShareVersion): Boolean = when (RowKey.parse(version.row).kind) {
        RowKind.ENTRY -> category(version)?.let { ShareNews.noun(it).first.startsWith("une ") } ?: false
        RowKind.DIRECTORY -> true
        else -> false
    }

    /**
     * The element of [version] in a list (board PartageActivite): « Pédiatrie, consultation », « Amoxicilline 250 mg, prise »,
     * « courrier.pdf », « Thyroïde, dossier », « Profil de Léo », « Dr Bernard, fiche ».
     */
    fun element(version: ShareVersion): String {
        val f = flat(version.row, version.fields.ifEmpty { version.before })
        fun s(name: String) = (f[name] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        return when (RowKey.parse(version.row).kind) {
            RowKind.ENTRY -> {
                val noun = category(version)?.let { ShareNews.noun(it).first.substringAfter(' ') } ?: "élément"
                s("title").let { if (it.isEmpty()) noun.replaceFirstChar(Char::uppercase) else "$it, $noun" }
            }
            RowKind.DOCUMENT -> s("name").ifEmpty { "Document" }
            RowKind.DOSSIER -> s("title").let { if (it.isEmpty()) "Dossier" else "$it, dossier" }
            RowKind.PROFILE -> s("name").let { if (it.isEmpty()) "Profil" else "Profil de $it" }
            RowKind.DIRECTORY -> s("name").let { if (it.isEmpty()) "Fiche" else "$it, fiche" }
            RowKind.LINK -> "Lien"
        }
    }

    /** What [version] did, in a few words (board PartageActivite): « ajoutée », « notes modifiées », « PDF ajouté », « supprimé ». */
    fun verb(version: ShareVersion): String {
        val e = if (feminine(version)) "e" else ""
        return when (version.kind) {
            ChangeKind.CREATE -> "ajouté$e"
            ChangeKind.DELETE -> "supprimé$e"
            ChangeKind.EDIT -> {
                val now = flat(version.row, version.fields); val was = flat(version.row, version.before)
                val changed = changed(version)
                val pdfs = { f: Map<String, JsonElement> -> (f["attachmentIds"] as? JsonArray)?.size ?: 0 }
                when {
                    changed == listOf("attachmentIds") && pdfs(now) > pdfs(was) -> "PDF ajouté"
                    changed.size == 1 -> LABELS.getValue(changed.single()).second
                    else -> "modifié$e"
                }
            }
        }
    }

    /** « Vous » for this phone's [own] device, else the name the device goes by in the share ([names]), else « Un autre téléphone ». */
    fun who(device: String, own: String, names: Map<String, String>): String =
        if (device == own) "Vous" else names[device]?.takeIf { it.isNotBlank() } ?: "Un autre téléphone"

    /** [who] after « Noté par »: « vous » in lower case. */
    private fun by(device: String, own: String, names: Map<String, String>): String = if (device == own) "vous" else who(device, own, names)

    /** « 8:04 » (rule 45). */
    fun clock(at: Long, zone: ZoneId): String = Instant.ofEpochMilli(at).atZone(zone).let { "${it.hour}:${"%02d".format(java.util.Locale.ROOT, it.minute)}" }

    /** The heading of the day of [at] seen at [now]: « Aujourd'hui », « Hier », « 12 déc. », « 12 déc. 2025 » another year. */
    fun dayHeading(at: Long, now: Long, zone: ZoneId): String {
        val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when (day) {
            today -> "Aujourd'hui"
            today.minusDays(1) -> "Hier"
            else -> ShareLabels.day(day).let { if (day.year == today.year) it.substringBeforeLast(' ') else it }
        }
    }

    /** « Hier à 14:10 », « 12 déc. à 11:40 » (board ElementModifs). */
    fun moment(at: Long, now: Long, zone: ZoneId): String = "${dayHeading(at, now, zone)} à ${clock(at, zone)}"

    /**
     * The author line of an element under its band (board ConsultationAuteur) from its [versions] (any order): « Noté par Téléphone
     * de Lou » and « 12 déc. à 11:40 · modifié 2 fois depuis ». Without its creation in the history (made before it was kept), the
     * creator the share recorded ([creator], a device id) and no time. Null when nothing is known.
     */
    fun author(versions: List<ShareVersion>, creator: String?, own: String, names: Map<String, String>, now: Long, zone: ZoneId): Pair<String, String>? {
        val sorted = versions.sortedBy { it.at }
        val created = sorted.firstOrNull { it.kind == ChangeKind.CREATE }
        val edits = sorted.count { it.kind == ChangeKind.EDIT && (created == null || it.at >= created.at) }
        val since = when (edits) { 0 -> ""; 1 -> "modifié 1 fois depuis"; else -> "modifié $edits fois depuis" }
        return when {
            created != null -> "Noté par ${by(created.device, own, names)}" to listOf(moment(created.at, now, zone), since).filter { it.isNotEmpty() }.joinToString(" · ")
            creator != null -> "Noté par ${by(creator, own, names)}" to (if (edits > 0) "Modifié $edits fois" else "")
            else -> null
        }
    }
}
