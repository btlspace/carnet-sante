package fr.carnetsante.core

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Reading the vault's rows without letting one of them lock the whole carnet (review B23).
 *
 * A row that cannot be decoded (damaged, or written by a newer version in a form this one cannot read), and the rows that depend on
 * it (the records of a profile that cannot be read, a record whose PDF cannot be read, a link to a missing record or dossier), are
 * set aside: left out of the state, but never deleted, since a write only touches the rows of the state it changes. The PDFs a
 * record set aside names are [Result.reserved]: kept while it waits, never deleted as unused.
 */
object VaultRead {
    /** The raw rows of the vault, as stored (JSON payloads). [sync] and [deletes] are null when the settings row is absent. */
    data class Rows(
        val profiles: List<String> = emptyList(), val entries: List<String> = emptyList(), val documents: List<String> = emptyList(),
        val dossiers: List<String> = emptyList(), val links: List<Link> = emptyList(), val directory: List<String> = emptyList(),
        val sync: String? = null, val deletes: String? = null,
        /** The ids of all the document rows, readable or not (the row's key column). */
        val documentIds: List<String> = emptyList(),
    )
    /**
     * The [snapshot] read, the number of rows [setAside], the ids of the documents [reserved] for the records set aside (even
     * when a readable record shares them), and the [asideDocuments]: document rows left out of the snapshot, whose encrypted
     * files must not be taken for orphans.
     */
    data class Result(
        val snapshot: Snapshot, val setAside: Int, val reserved: Set<String>, val asideDocuments: Set<String> = emptySet(),
        /** The stored payloads of the settings parts that could not be used ([Rows.sync], [Rows.deletes]); null when read. */
        val keptSync: String? = null, val keptDeletes: String? = null,
    )

    /** What the user is told when [n] rows were set aside at opening. */
    fun asideMessage(n: Int): String =
        if (n == 1) "Un élément du carnet n'a pas pu être lu : il est mis de côté, sans être effacé. Une mise à jour de l'application peut le rendre lisible."
        else "$n éléments du carnet n'ont pas pu être lus : ils sont mis de côté, sans être effacés. Une mise à jour de l'application peut les rendre lisibles."

    fun read(rows: Rows): Result {
        var aside = 0
        val reserved = HashSet<String>()
        fun <T> decode(payloads: List<String>, decoder: (String) -> T, onFail: (String) -> Unit = {}): List<T> = payloads.mapNotNull { p ->
            try { decoder(p) } catch (e: IllegalArgumentException) { aside++; onFail(p); null }   // includes SerializationException
        }
        // A record that cannot be read may still name its PDFs: they are kept for it.
        fun reserve(payload: String) {
            runCatching { kotlinx.serialization.json.Json.parseToJsonElement(payload).jsonObject["attachmentIds"]?.jsonArray?.forEach { (it as? JsonPrimitive)?.content?.let(reserved::add) } }
        }
        val profiles = decode(rows.profiles, { json.decodeFromString<Profile>(it) })
        val patients = profiles.mapTo(HashSet()) { it.id }
        val documents = decode(rows.documents, { json.decodeFromString<Document>(it) }).filter { d -> (d.profileId in patients).also { if (!it) aside++ } }
        val docs = documents.associateBy { it.id }
        val entries = decode(rows.entries, { json.decodeFromString<Entry>(it) }, ::reserve).filter { e ->
            val keep = e.profileId in patients && e.attachmentIds.all { docs[it]?.profileId == e.profileId } && e.attachmentReferences.values.all { it in e.attachmentIds }
            if (!keep) { aside++; reserved += e.attachmentIds }
            keep
        }
        val dossiers = decode(rows.dossiers, { json.decodeFromString<Dossier>(it) }).filter { d -> (d.profileId in patients).also { if (!it) aside++ } }
        val records = entries.associateBy { it.id }; val folders = dossiers.associateBy { it.id }
        val links = rows.links.distinct().filter { l -> records[l.entryId] != null && folders[l.dossierId]?.profileId == records[l.entryId]?.profileId }
        val directory = decode(rows.directory, { json.decodeFromString<DirectoryItem>(it) }).filter { d -> (d.profileId.isEmpty() || d.profileId in patients).also { if (!it) aside++ } }
        val readSync = rows.sync?.let { s -> try { json.decodeFromString<SyncConfig>(s) } catch (e: IllegalArgumentException) { null } }
            ?.takeIf { it.profileId.isEmpty() || it.profileId in patients }
        val readDeletes = rows.deletes?.let { s -> try { json.decodeFromString<List<PendingDelete>>(s) } catch (e: IllegalArgumentException) { null } }
        val keptSync = rows.sync?.takeIf { readSync == null }?.also { aside++ }
        val keptDeletes = rows.deletes?.takeIf { readDeletes == null }?.also { aside++ }
        val sync = readSync ?: SyncConfig(); val deletes = readDeletes.orEmpty()
        val snapshot = Snapshot(profiles = profiles, entries = entries, documents = documents, dossiers = dossiers, links = links, sync = sync, pendingDeletes = deletes, directory = directory)
            .withoutDanglingRelations().let(Prescriptions::wholeTitles).validate()
        val held = snapshot.documents.mapTo(HashSet()) { it.id }
        return Result(snapshot, aside, reserved, rows.documentIds.filterTo(HashSet()) { it !in held }, keptSync, keptDeletes)
    }

    /**
     * The payload to store for a settings part: the [kept] payload set aside while [value] is still the [fallback] it was
     * replaced by (a write of the other part must not erase it), else [value] encoded by [encode].
     */
    fun <T> settingsPayload(kept: String?, value: T, fallback: T, encode: (T) -> String): String =
        if (kept != null && value == fallback) kept else encode(value)

    /** What a full backup says while rows are set aside: it would leave them out, and its restore would lose them. */
    fun backupRefused(n: Int): String =
        "Sauvegarde impossible pour l'instant : ${if (n == 1) "un élément du carnet est illisible et serait perdu" else "$n éléments du carnet sont illisibles et seraient perdus"} à la restauration. Mettez l'application à jour, puis relancez la sauvegarde."

    /**
     * [next] with the documents of [reserved] that [current] holds and [next] dropped (as unused) put back, while their profile
     * remains: a record set aside still needs them.
     */
    fun keepReserved(current: Snapshot, next: Snapshot, reserved: Set<String>): Snapshot {
        if (reserved.isEmpty()) return next
        val held = next.documents.mapTo(HashSet()) { it.id }
        val back = current.documents.filter { d -> d.id in reserved && d.id !in held && next.profiles.any { it.id == d.profileId } }
        return if (back.isEmpty()) next else next.copy(documents = next.documents + back)
    }
}
