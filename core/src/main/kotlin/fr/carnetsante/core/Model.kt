package fr.carnetsante.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.time.*
import java.util.UUID

/**
 * Fields this version does not know (written by a newer version of the app, in a backup or in the vault) are skipped on reading
 * rather than failing the whole read (review B23).
 */
val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
fun newId(): String = UUID.randomUUID().toString()
/** FHIR `dateTime` with seconds: [OffsetDateTime.toString] drops zero seconds ("08:00"), which the type does not allow. */
fun fhirDateTime(value: OffsetDateTime): String = value.truncatedTo(java.time.temporal.ChronoUnit.SECONDS).format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME)

@Serializable enum class Category(val label: String) {
    MEASURE("Mesures"), LAB("Biologie"), TREATMENT("Traitements"), PRESCRIPTION("Ordonnances"),
    ALLERGY("Allergies"), VACCINE("Vaccins"), CONDITION("Antécédents"), FAMILY("Antécédents familiaux"), CONSULTATION("Consultations"),
    EXAM("Examens"), DOCUMENT("Documents"), ACTIVITY("Activité et sommeil"), MOOD("Humeur"), SLEEP("Notes de sommeil"), INTAKE("Prises de médicaments"),
    FEEDING("Repas"), DIAPER("Couches"), OTHER("Autres ressources")
}
@Serializable enum class Source(val label: String) { MANUAL("Saisie personnelle"), FHIR("Import FHIR"), HEALTH_CONNECT("Health Connect") }
/** A person, or a pet: an animal has its own medications and its own practitioners (veterinarians), apart from the people's. */
@Serializable enum class ProfileKind(val label: String) { HUMAN("Personne"), ANIMAL("Animal") }
/**
 * A carnet. [icon] is the emoji shown in its avatar (initials when empty); [species] says what an animal is (chien, chat…).
 * [nir] is the person's French social security number (15 characters, see [Nir]), empty when not given: it stays in the
 * vault and leaves it only in the health summary PDF and the encrypted backup, never in a FHIR, CSV or ZIP export.
 */
@Serializable data class Profile(
    val id: String = newId(), val name: String, val birthDate: String = "", val gender: String = "unknown",
    val kind: ProfileKind = ProfileKind.HUMAN, val icon: String = "", val species: String = "", val nir: String = "",
    /** The « Suivi bébé » switch of the Profil page; null until it is touched (see [BabyLog.enabled]). */
    val babyTracking: Boolean? = null,
) {
    val animal: Boolean get() = kind == ProfileKind.ANIMAL
}
/** Whether [profileId] is an animal's carnet. */
fun Snapshot.isAnimal(profileId: String): Boolean = profiles.find { it.id == profileId }?.animal == true
@Serializable data class Entry(
    val id: String = newId(), val profileId: String, val category: Category, val title: String,
    val date: String = "", val notes: String = "", val practitioner: String = "",
    val source: Source = Source.MANUAL, val sourceKey: String = "", val sourceLabel: String = "",
    val resource: JsonObject, val attachmentIds: List<String> = emptyList(),
    val active: Boolean = true, val version: Long = 1, val healthType: String = "",
    val publishedId: String = "", val publishedVersion: Long = 0,
    val attachmentReferences: Map<String, String> = emptyMap(),
    /** Ids of other records of the same profile linked to this one; a link is stored on one side only (see [relatedTo]). */
    val related: List<String> = emptyList(),
)
/**
 * An encrypted PDF of the vault. Most are attachments of records. [paper], when not empty, makes it one of the profile's
 * « cartes et papiers » of that kind (carte Vitale, carte mutuelle…, see [Papers]): never a record's attachment, even
 * for the same file (then stored twice), so that no export carries it. [paperName] is its optional own name (the insurer,
 * the person covered), which tells two papers of the same kind apart. Left out of the JSON while empty, so that the
 * vault, the backups and the share rows of a document without a name stay readable by an older version of the app.
 * [added] is the day it became a paper and [validUntil] the optional last day it is valid, both ISO dates or empty.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable data class Document(
    val id: String = newId(), val profileId: String, val name: String, val sha256: String, val size: Long,
    val paper: String = "", val added: String = "", val validUntil: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val paperName: String = "",
)
@Serializable data class Dossier(val id: String = newId(), val profileId: String, val title: String, val notes: String = "")
@Serializable data class Link(val dossierId: String, val entryId: String)
@Serializable data class SyncConfig(
    val profileId: String = "", val readTypes: Set<String> = emptySet(), val writeTypes: Set<String> = emptySet(),
    val tokens: Map<String, String> = emptyMap(), val lastSync: String = "", val readHistory: Boolean = false,
    val historyStart: String = "", val aggregates: Map<String, Double> = emptyMap(),
    /** Items read per type by the last sync (records, or days for daily types); -1 when reading was not allowed. Shown as a diagnostic. */
    val lastCounts: Map<String, Int> = emptyMap()
)
@Serializable data class PendingDelete(val profileId: String, val type: String, val clientId: String)
@Serializable data class Snapshot(
    val version: Int = 1, val profiles: List<Profile> = emptyList(), val entries: List<Entry> = emptyList(),
    val documents: List<Document> = emptyList(), val dossiers: List<Dossier> = emptyList(),
    val links: List<Link> = emptyList(), val sync: SyncConfig = SyncConfig(),
    val pendingDeletes: List<PendingDelete> = emptyList(),
    /** Details added to directory cards (practitioners, facilities, medications): see [Directory]. */
    val directory: List<DirectoryItem> = emptyList(),
)
data class Selection(val profileId: String, val category: Category? = null, val from: String = "", val to: String = "", val dossierId: String? = null, val source: Source? = null, val query: String = "", val includeInactive: Boolean = false, val categories: Set<Category>? = null)

fun Snapshot.validate(): Snapshot {
    require(version == 1) { "Version de sauvegarde non prise en charge." }
    fun unique(values: List<String>) = require(values.size == values.toSet().size && values.all { it.matches(Regex("[A-Za-z0-9.-]{1,64}")) }) { "Identifiants invalides ou dupliqués." }
    unique(profiles.map { it.id }); unique(entries.map { it.id }); unique(documents.map { it.id }); unique(dossiers.map { it.id }); unique(directory.map { it.id })
    val patients = profiles.map { it.id }.toSet()
    require(profiles.all { it.name.isNotBlank() }) { "Le nom du profil est obligatoire." }
    require(profiles.all { it.icon.length <= 16 && it.species.length <= 80 }) { "Icône ou espèce invalide." }
    require(profiles.all { it.nir.isEmpty() || (!it.animal && Nir.valid(it.nir)) }) { "Numéro de sécurité sociale invalide." }
    require(entries.all { it.profileId in patients } && documents.all { it.profileId in patients } && dossiers.all { it.profileId in patients }) { "Profil introuvable." }
    val docs = documents.associateBy { it.id }; val records = entries.associateBy { it.id }; val folders = dossiers.associateBy { it.id }
    require(entries.all { e -> e.attachmentIds.all { docs[it]?.profileId == e.profileId } }) { "Pièce jointe d'un autre profil." }
    require(entries.all { e -> e.attachmentReferences.values.all { it in e.attachmentIds } }) { "Référence de pièce jointe invalide." }
    require(links.distinct().size == links.size && links.all { records[it.entryId] != null && folders[it.dossierId]?.profileId == records[it.entryId]?.profileId }) { "Lien entre profils interdit." }
    // An imported intake keeps its file's reference, which may by chance name an entry of another profile: only intakes entered here are checked.
    require(entries.all { e -> e.category != Category.INTAKE || e.source != Source.MANUAL || Journal.treatmentId(e)?.let { records[it] }?.let { it.profileId == e.profileId } ?: true }) { "Prise liée au traitement d'un autre profil." }
    Papers.validate(this)
    validateRelations()
    require(sync.profileId.isEmpty() || sync.profileId in patients)
    require(!isAnimal(sync.profileId)) { "Health Connect ne peut pas être associé au carnet d'un animal." }
    Directory.validate(this)
    Pregnancy.validate(this)
    return this
}
fun Snapshot.select(s: Selection): List<Entry> {
    val linked = s.dossierId?.let { id -> links.filter { it.dossierId == id }.map { it.entryId }.toSet() }
    // Accents, case and punctuation are ignored, and every word must be found: « levothyrox » finds « Lévothyrox 75 µg ».
    val words = Vocabulary.key(s.query).split(" ").filter { it.isNotEmpty() }
    return entries.filter { e ->
        e.profileId == s.profileId && (s.includeInactive || e.active) && (s.category == null || e.category == s.category) &&
            (s.categories == null || e.category in s.categories) &&
            (s.source == null || s.source == e.source) && (linked == null || e.id in linked) &&
            (s.from.isEmpty() || e.date.take(10) >= s.from) && (s.to.isEmpty() || e.date.take(10) <= s.to) &&
            (words.isEmpty() || Vocabulary.key(Clinical.searchText(e)).let { text -> words.all { it in text } })
    }.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
}
/**
 * The active entries of [profileId] kept by [keep], newest first as [select] sorts them, with their search text normalised
 * once: typing a letter then only compares words (B20), instead of rebuilding and normalising every entry's text.
 * [find] gives the same entries as [select] with that profile, category and query.
 */
class SearchIndex(snapshot: Snapshot, profileId: String, keep: (Entry) -> Boolean = { true }) {
    private val rows: List<Pair<Entry, String>> = snapshot.entries.filter { it.profileId == profileId && it.active && keep(it) }
        .sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
        .map { it to Vocabulary.key(Clinical.searchText(it)) }

    fun find(category: Category?, query: String): List<Entry> {
        val words = Vocabulary.key(query).split(" ").filter { it.isNotEmpty() }
        return rows.filter { (e, text) -> (category == null || e.category == category) && words.all { it in text } }.map { it.first }
    }
}
/** The PDFs of the records exported for [selection]: the same records as [Fhir.export] writes. */
fun Snapshot.attachmentIds(selection: Selection): Set<String> = Fhir.closure(this, selection).first.flatMap { it.attachmentIds }.toSet()
fun Snapshot.link(dossierId: String, entryId: String): Snapshot = copy(links = (links + Link(dossierId, entryId)).distinct()).validate()
fun Snapshot.deleteEntry(id: String, deletePublished: Boolean = false): Snapshot {
    val e = entries.single { it.id == id }
    val pending = if (deletePublished && e.source == Source.MANUAL && e.publishedVersion > 0 && e.profileId == sync.profileId) pendingDeletes + PendingDelete(e.profileId, e.healthType, e.id) else pendingDeletes
    val remaining = entries.filterNot { it.id == id }.withoutRelationsTo(id)
    val used = remaining.flatMap { it.attachmentIds }.toSet()
    return copy(entries = remaining, links = links.filterNot { it.entryId == id }, documents = documents.filter { it.id in used || it.paper.isNotEmpty() }, pendingDeletes = pending).validate()
}
/**
 * Adds or replaces [entry], with [attached] documents (new or already stored) appended to its attachments. [dossierIds],
 * when given, become the entry's dossiers (ids of another profile's or unknown dossiers are left out); null keeps its links.
 * [relatedTo], when given, links the entry to that record (see [relate]) in the same change.
 */
fun Snapshot.putEntry(entry: Entry, attached: List<Document> = emptyList(), dossierIds: Set<String>? = null, relatedTo: String? = null): Snapshot {
    val stored = entry.copy(attachmentIds = (entry.attachmentIds + attached.map { it.id }).distinct())
    val added = attached.distinctBy { it.id }.filter { d -> documents.none { it.id == d.id } }
    val kept = dossiers.filter { it.profileId == entry.profileId }.map { it.id }.toSet()
    val nextLinks = if (dossierIds == null) links else links.filterNot { it.entryId == entry.id } + dossierIds.filter { it in kept }.map { Link(it, entry.id) }
    val others = entries.filterNot { it.id == entry.id }
    // The link is written with the entry itself (no second revision), unless either side already holds it.
    val linking = relatedTo != null && relatedTo !in stored.related && others.none { it.id == relatedTo && entry.id in it.related }
    val withLink = if (linking) stored.copy(related = stored.related + relatedTo!!) else stored
    return copy(entries = others + withLink, documents = documents + added, links = nextLinks).validate()
}
/**
 * Removes [documentId] from the attachments of [entryId], and from its resource (the content or presented form that held
 * it), as a revision of the entry. The document goes when no other entry uses it (the repository then deletes its file).
 * A document (DocumentReference) keeps its last PDF: without one it would have no content.
 */
fun Snapshot.detach(entryId: String, documentId: String): Snapshot {
    val entry = entries.find { it.id == entryId } ?: throw IllegalArgumentException("Élément introuvable.")
    if (documentId !in entry.attachmentIds) return this
    val revised = entry.withoutAttachments(setOf(documentId))
    val next = entries.map { if (it.id == entryId) revised else it }
    val used = next.flatMap { it.attachmentIds }.toSet()
    return copy(entries = next, documents = documents.filter { it.id in used || it.id != documentId || it.paper.isNotEmpty() }).validate()
}
/**
 * The entry without the attachments [ids]: gone from its ids, its references and its resource (the content or presented form
 * that held them), as a new revision. A document (DocumentReference) keeps a PDF: without one it would have no content.
 */
fun Entry.withoutAttachments(ids: Set<String>): Entry {
    val remaining = attachmentIds.filterNot { it in ids }
    val type = resource.text("resourceType")
    require(type != "DocumentReference" || remaining.isNotEmpty()) { "Supprimez le document pour retirer son seul PDF." }
    val urls = attachmentReferences.filterValues { it in ids }.keys + ids.map { "Binary/$it" }
    fun without(field: String, url: (JsonObject) -> String): JsonObject {
        if (field !in resource) return resource
        val kept = resource.array(field).filterNot { (it as? JsonObject)?.let(url) in urls }
        return JsonObject(if (kept.isEmpty()) resource - field else resource + (field to JsonArray(kept)))
    }
    val stripped = when (type) {
        "DocumentReference" -> without("content") { it.obj("attachment").text("url") }
        "DiagnosticReport" -> without("presentedForm") { it.text("url") }
        else -> resource
    }
    return copy(attachmentIds = remaining, attachmentReferences = attachmentReferences.filterValues { it !in ids }, resource = stripped, version = version + 1)
}
/**
 * Adds or replaces [profile]. An animal's carnet is never linked to Health Connect: the link of a person who becomes an
 * animal is removed. When the kind changes, the stored practitioner and facility cards named only by this profile's
 * records move with it to its new side, unless that side already has a card of the same name.
 */
fun Snapshot.putProfile(profile: Profile): Snapshot {
    val prior = profiles.find { it.id == profile.id }
    val moving = if (prior == null || prior.animal == profile.animal) emptySet() else {
        val taken = directory.filter { it.kind != DirectoryKind.MEDICATION && it.animal == profile.animal }.flatMap { Directory.keys(it) }.toSet()
        listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION).flatMap { Directory.cards(this, it, prior.id) }
            .filter { c -> c.item != null && c.entries.isNotEmpty() && c.entries.all { it.profileId == prior.id } && Directory.keys(c.item).none { it in taken } }
            .map { it.item!!.id }.toSet()
    }
    return copy(
        profiles = profiles.filterNot { it.id == profile.id } + profile,
        sync = if (profile.animal && sync.profileId == profile.id) SyncConfig() else sync,
        directory = directory.map { if (it.id in moving) it.copy(animal = profile.animal) else it },
    ).validate()
}
fun Snapshot.deleteProfile(id: String): Snapshot = copy(
    profiles = profiles.filterNot { it.id == id }, entries = entries.filterNot { it.profileId == id }, documents = documents.filterNot { it.profileId == id },
    dossiers = dossiers.filterNot { it.profileId == id }, links = links.filter { l -> entries.any { it.id == l.entryId && it.profileId != id } },
    sync = if (sync.profileId == id) SyncConfig() else sync, pendingDeletes = pendingDeletes.filterNot { it.profileId == id },
    // The animals' practitioners and facilities go with the last animal: no screen would show them any more.
    directory = directory.filterNot { it.profileId == id || (it.animal && profiles.none { p -> p.animal && p.id != id }) },
).validate()
fun validDate(value: String): Boolean = runCatching {
    when (value.length) { 4 -> Year.parse(value); 7 -> YearMonth.parse(value); 10 -> LocalDate.parse(value); else -> OffsetDateTime.parse(value) }
}.isSuccess
fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: buildJsonObject { }
fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
fun coding(system: String, code: String, display: String = ""): JsonObject = buildJsonObject {
    putJsonArray("coding") { add(buildJsonObject { put("system", system); put("code", code); if (display.isNotEmpty()) put("display", display) }) }
    if (display.isNotEmpty()) put("text", display)
}

/** Future local OCR/LLM boundary. Consumers must explicitly accept each proposal. */
data class ExtractionProposal(val documentId: String, val page: Int, val quotedText: String, val resource: JsonObject)
interface LocalDocumentExtractor { suspend fun extract(pdf: ByteArray): List<ExtractionProposal> }
