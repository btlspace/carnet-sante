package fr.carnetsante.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * One line of « Modifications en conflit » (mockup board PartageConflits) and the banner of its record's page (board
 * ConsultationConflit), in French, from a [ShareConflict] of the profile's [ShareMeta].
 */
data class ShareConflictView(
    val conflict: ShareConflict,
    /** The record the conflict is about, when it is one (its category, date and title name the line). */
    val category: Category?,
    /** The record's date as stored (empty when there is none or the row is not a record). */
    val date: String,
    /** The record still on this phone, whose page shows the banner and that the line opens; null otherwise. */
    val entryId: String?,
    /** What the row is when it is not a record: « Dossier », « Fiche », « Document », « Lien », « Profil »; empty for a record. */
    val kind: String,
    val title: String,
    /** « Remplacé par la version de Téléphone de Lou, 14:02 », or for a restored element what happened to it. */
    val text: String,
    /**
     * The readable fields that differ between the kept and the replaced versions, in the order of the record's page: each one a
     * pair Gardée / Remplacée on the screen (board PartageConflitsModifie), all put back at once by « Remettre l'autre version ».
     */
    val changes: List<Change>,
    /** The sentence of the banner on the record's page. */
    val banner: String,
    /**
     * « Remettre l'autre version » can be offered: a field conflict whose row is still here and was not edited since the conflict
     * ([ShareLocal.changedSince], which [ShareLocal.restore] refuses too).
     */
    val canRestore: Boolean,
    /**
     * When the element was edited since the conflict (board PartageConflitsModifie, « Modifié depuis »): when and where, « hier à
     * 18:40 sur ce téléphone ». The screen then offers « Comparer les versions » instead of the restore; null otherwise.
     */
    val changedSince: String? = null,
    /** « Supprimer à nouveau » can be done from here ([ShareConflicts.deleteAgain]). */
    val canDeleteAgain: Boolean,
    /** Where and when the replaced version was made, « sur Téléphone de Lou, 14:02 » (« Comparer les versions »); empty for a restored element. */
    val lostFrom: String = "",
) {
    /** The first of [changes], if any (it names the field in [banner]). */
    val change: Change? get() = changes.firstOrNull()

    /** The field [label] (« Notes »): its value [kept] and the value [lost] that was replaced. */
    data class Change(val label: String, val kept: String, val lost: String)
}

/** The French wording of the conflicts of a shared profile, and « Supprimer à nouveau » for an element a conflict restored. */
object ShareConflicts {

    /** A noun with its article and whether it is feminine, for « le traitement est restauré », « Modifiée aussi sur… ». */
    private data class Noun(val text: String, val feminine: Boolean)

    private fun noun(category: Category): Noun = when (category) {
        Category.MEASURE -> Noun("la mesure", true)
        Category.LAB -> Noun("le bilan", false)
        Category.TREATMENT -> Noun("le traitement", false)
        Category.PRESCRIPTION -> Noun("l'ordonnance", true)
        Category.ALLERGY -> Noun("l'allergie", true)
        Category.VACCINE -> Noun("le vaccin", false)
        Category.CONDITION -> Noun("l'antécédent", false)
        Category.FAMILY -> Noun("l'antécédent familial", false)
        Category.CONSULTATION -> Noun("la consultation", true)
        Category.EXAM -> Noun("l'examen", false)
        Category.DOCUMENT -> Noun("le document", false)
        Category.ACTIVITY -> Noun("l'activité", true)
        Category.MOOD -> Noun("la note d'humeur", true)
        Category.SLEEP -> Noun("la note de sommeil", true)
        Category.INTAKE -> Noun("la prise", true)
        Category.FEEDING -> Noun("le repas", false)
        Category.DIAPER -> Noun("la couche", true)
        Category.OTHER -> Noun("l'élément", false)
    }

    private fun noun(kind: RowKind): Noun = when (kind) {
        RowKind.DOSSIER -> Noun("le dossier", false)
        RowKind.DIRECTORY -> Noun("la fiche", true)
        RowKind.DOCUMENT -> Noun("le document", false)
        RowKind.LINK -> Noun("le lien", false)
        RowKind.PROFILE -> Noun("le profil", false)
        RowKind.ENTRY -> Noun("l'élément", false)
    }

    private fun kindLabel(kind: RowKind): String = when (kind) {
        RowKind.DOSSIER -> "Dossier"
        RowKind.DIRECTORY -> "Fiche"
        RowKind.DOCUMENT -> "Document"
        RowKind.LINK -> "Lien"
        RowKind.PROFILE -> "Profil"
        RowKind.ENTRY -> ""
    }

    /** French labels of the plain fields of the rows that are not records; a field missing here shows no values. */
    private val FIELD_LABELS = mapOf(
        "title" to "Titre", "name" to "Nom", "notes" to "Notes", "specialty" to "Spécialité", "phone" to "Téléphone", "email" to "E-mail",
        "address" to "Adresse", "website" to "Site web", "organization" to "Établissement", "birthDate" to "Date de naissance",
        "species" to "Espèce", "form" to "Forme", "validUntil" to "Valable jusqu'au",
        "paper" to "Type de papier", "paperName" to "Nom de la carte",
    )

    /** « des notes », « du titre »: the field after « Sa version ». */
    private fun ofField(label: String): String = when (label) {
        "Notes" -> "des notes"
        "Titre" -> "du titre"
        "Date" -> "de la date"
        "Praticien" -> "du praticien"
        "Nom" -> "du nom"
        else -> "de « $label »"
    }

    /** The lines of [meta]'s conflicts, oldest first, worded against [state] as it is now. */
    fun views(state: Snapshot, meta: ShareMeta, now: Long, zone: ZoneId): List<ShareConflictView> {
        if (meta.conflicts.isEmpty()) return emptyList()
        val rows by lazy { ShareRows.of(state, meta.profileId) }
        return meta.conflicts.map { view(state, meta, it, now, zone) { key -> rows[key] ?: ShareRows.card(state, meta.profileId, key) } }
    }

    private fun view(state: Snapshot, meta: ShareMeta, c: ShareConflict, now: Long, zone: ZoneId, rowOf: (RowKey) -> Fields?): ShareConflictView {
        val key = runCatching { RowKey.parse(c.row) }.getOrNull()
        val current = if (key?.kind == RowKind.ENTRY) state.entries.find { it.id == key.id && it.profileId == meta.profileId } else null
        val lostEntry = if (key?.kind == RowKind.ENTRY && !c.restored) runCatching { json.decodeFromJsonElement<Entry>(c.lost as JsonObject) }.getOrNull() else null
        val entry = current ?: lostEntry
        val fields = if (key != null && key.kind != RowKind.ENTRY) rowOf(key) else null
        val title = entry?.title ?: fields?.let { f -> listOf("title", "name").firstNotNullOfOrNull { (f[it] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) } }
            ?: key?.let { kindLabel(it.kind) }.orEmpty().ifEmpty { "Élément" }
        val noun = entry?.let { noun(it.category) } ?: key?.let { noun(it.kind) } ?: Noun("l'élément", false)
        val present = if (key?.kind == RowKind.ENTRY) current != null else key != null && rowOf(key) != null
        val changes = when {
            c.restored -> emptyList()
            key?.kind == RowKind.ENTRY -> if (current != null && lostEntry != null) entryChanges(current, lostEntry) else emptyList()
            else -> listOfNotNull(fieldChange(c, fields))
        }
        val change = changes.firstOrNull()
        val changedSince = if (!c.restored && present && ShareLocal.changedSince(meta, c)) meta.stamps.getValue("${c.row}#${c.field}").at.let { at ->
            listOfNotNull(moment(at, now, zone), on(meta, at)).joinToString(" ")
        } else null
        val e = if (noun.feminine) "e" else ""
        val (text, banner) = if (c.restored) {
            val deleted = Stamp(c.lostAt)
            val edited = meta.stamps.filterKeys { it.startsWith(c.row + "#") }.values.maxByOrNull { it.at }
            val editedWhere = edited?.let { "${on(meta, it.at)}${moment(it.at, now, zone)?.let { m -> ", $m" }.orEmpty()}" } ?: "sur un autre téléphone"
            val attachments = if (current?.attachmentIds?.isNotEmpty() == true) ", avec ses pièces jointes" else ""
            val pronoun = if (noun.feminine) "elle" else "il"
            "Supprimé ${on(meta, deleted.at)}, modifié en même temps $editedWhere : ${noun.text} est restauré$e$attachments." to
                "Supprimé$e ${on(meta, deleted.at)}, modifié$e en même temps $editedWhere : $pronoun est restauré$e$attachments."
        } else {
            val keptMine = deviceOf(c.keptAt) == meta.device
            val keptWho = who(meta, c.keptAt)
            val replaced = "Remplacé par la version ${if (keptWho.startsWith("un ")) "d'$keptWho" else "de $keptWho"}${moment(c.keptAt, now, zone)?.let { ", $it" }.orEmpty()}"
            val field = change?.let { " " + ofField(it.label) }.orEmpty()
            val (otherAt, sentence) = if (keptMine) c.lostAt to "La version$field de ce téléphone est gardée." else c.keptAt to "Sa version$field est gardée."
            val where = if (deviceOf(otherAt) == meta.device) "sur ce téléphone" else "sur ${who(meta, otherAt)}"
            replaced to "Modifié$e aussi $where${moment(otherAt, now, zone)?.let { ", $it" }.orEmpty()}. $sentence"
        }
        return ShareConflictView(
            conflict = c, category = entry?.category, date = entry?.date.orEmpty(), entryId = current?.id, kind = if (entry != null) "" else key?.let { kindLabel(it.kind) }.orEmpty(),
            title = title, text = text, changes = changes, banner = banner, canRestore = !c.restored && present && changedSince == null, changedSince = changedSince,
            lostFrom = if (c.restored) "" else listOfNotNull(on(meta, c.lostAt), moment(c.lostAt, now, zone)).joinToString(", "),
            canDeleteAgain = c.restored && key != null && present && deletable(state, meta.profileId, key),
        )
    }

    /** The readable fields of a record, in the order of its page: title, date, practitioner, notes, then its details. */
    private fun lines(e: Entry): List<Pair<String, String>> =
        (listOf("Titre" to e.title, "Date" to day(e.date), "Praticien" to e.practitioner, "Notes" to e.notes) + Clinical.detailLines(e)).distinctBy { it.first }

    /** Every readable field that differs between [kept] and [lost], not only the first: restoring puts them all back. */
    private fun entryChanges(kept: Entry, lost: Entry): List<ShareConflictView.Change> {
        val a = lines(kept).toMap(); val b = lines(lost).toMap()
        return (a.keys + b.keys).filter { a[it].orEmpty() != b[it].orEmpty() }.map { ShareConflictView.Change(it, a[it].orEmpty(), b[it].orEmpty()) }
    }

    private fun fieldChange(c: ShareConflict, fields: Fields?): ShareConflictView.Change? {
        val label = FIELD_LABELS[c.field] ?: return null
        val lost = (c.lost as? JsonPrimitive)?.contentOrNull ?: if (c.lost == null) "" else return null
        val kept = (fields?.get(c.field) as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (kept == lost) return null
        return ShareConflictView.Change(label, if (c.field == "birthDate" || c.field == "validUntil") day(kept) else kept, if (c.field == "birthDate" || c.field == "validUntil") day(lost) else lost)
    }

    private fun day(date: String): String = runCatching { ShareLabels.day(LocalDate.parse(date.take(10))) }.getOrDefault(date)

    private fun deviceOf(stamp: String): String? = runCatching { Hlc.parse(stamp).device }.getOrNull()

    /** « ce téléphone » or the name the other phone published (« un autre téléphone » when unknown). */
    private fun who(meta: ShareMeta, stamp: String): String {
        val device = deviceOf(stamp) ?: return "un autre téléphone"
        if (device == meta.device) return "ce téléphone"
        return meta.devices[device]?.takeIf { it.isNotBlank() } ?: "un autre téléphone"
    }

    private fun on(meta: ShareMeta, stamp: String): String = "sur ${who(meta, stamp)}"

    /** « 14:02 » today, « hier à 14:02 », else « le 12 déc. 2026 à 14:02 » (rule 45); null for an unreadable stamp. */
    fun moment(stamp: String, now: Long, zone: ZoneId): String? {
        val millis = runCatching { Hlc.parse(stamp).millis }.getOrNull() ?: return null
        return moment(millis, now, zone)
    }

    /** As [moment] for a time in milliseconds. */
    fun moment(millis: Long, now: Long, zone: ZoneId): String {
        val then = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = "${then.hour}:${"%02d".format(java.util.Locale.ROOT, then.minute)}"
        return when (then.toLocalDate()) {
            today -> time
            today.minusDays(1) -> "hier à $time"
            else -> "le ${ShareLabels.day(then.toLocalDate())} à $time"
        }
    }

    private fun deletable(state: Snapshot, profileId: String, key: RowKey): Boolean = when (key.kind) {
        RowKind.ENTRY, RowKind.DOSSIER, RowKind.LINK, RowKind.DIRECTORY -> true
        RowKind.DOCUMENT -> state.documents.any { it.id == key.id && it.profileId == profileId && it.paper.isNotEmpty() }
        RowKind.PROFILE -> false
    }

    /**
     * « Supprimer à nouveau »: [state] without the element that [conflict] restored (a delete that lost to an edit made at the same
     * time on another phone). The caller writes it as an ordinary edit, so [ShareDiff.record] sends the delete. An element already
     * gone leaves [state] as it is; a profile, or a document joined to a record, cannot be deleted from here.
     */
    fun deleteAgain(state: Snapshot, profileId: String, conflict: ShareConflict): Snapshot {
        require(conflict.restored) { "Ce conflit ne concerne pas un élément restauré." }
        val key = RowKey.parse(conflict.row)
        return when (key.kind) {
            RowKind.ENTRY -> state.entries.find { it.id == key.id && it.profileId == profileId }?.let { state.deleteEntry(it.id) }
            RowKind.DOSSIER -> state.dossiers.find { it.id == key.id && it.profileId == profileId }?.let { d ->
                state.copy(dossiers = state.dossiers - d, links = state.links.filterNot { it.dossierId == d.id }).validate()
            }
            RowKind.LINK -> state.links.find { "${it.dossierId}+${it.entryId}" == key.id && state.dossiers.any { d -> d.id == it.dossierId && d.profileId == profileId } }
                ?.let { l -> state.copy(links = state.links - l).validate() }
            RowKind.DIRECTORY -> state.directory.find { it.id == key.id && (it.profileId.isEmpty() || it.profileId == profileId) }?.let { Directory.delete(state, it.id) }
            RowKind.DOCUMENT -> {
                val doc = state.documents.find { it.id == key.id && it.profileId == profileId }
                require(doc == null || doc.paper.isNotEmpty()) { "Ce document se supprime depuis l'élément auquel il est joint." }
                doc?.let { state.removePaper(it.id) }
            }
            RowKind.PROFILE -> throw IllegalArgumentException("Un profil ne se supprime pas depuis le partage.")
        } ?: state
    }
}
