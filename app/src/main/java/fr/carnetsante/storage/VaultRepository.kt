package fr.carnetsante.storage

import android.content.Context
import fr.carnetsante.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/** [demo]: the vault of the demo carnet (mockup rule 29), never synchronised, exported or backed up. */
class VaultRepository(private val context: Context, val root: File, master: ByteArray, val demo: Boolean = false) {
    private val dbKey = Crypto.derive(master, "database")
    private val fileKey = Crypto.derive(master, "documents")
    private var database: VaultDatabase? = null
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(Snapshot())
    val state = mutableState.asStateFlow()

    suspend fun open() = withContext(Dispatchers.IO) { mutex.withLock {
        root.mkdirs(); File(root, "documents").mkdirs()
        val db = VaultDatabase.create(context, File(root, "vault.db").absolutePath, dbKey)
        try { mutableState.value = db.read(); database = db; cleanOrphans() } catch (e: Exception) { db.close(); throw e }
    } }
    suspend fun update(transform: (Snapshot) -> Snapshot) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }
        val next = transform(mutableState.value).validate()
        db.write(mutableState.value, next); mutableState.value = next; cleanOrphans()
    } }
    suspend fun import(preview: ImportPreview, mappings: Map<String, String>, replace: Boolean, newProfiles: List<Profile> = emptyList()) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database)
        val next = Fhir.apply(mutableState.value.copy(profiles = mutableState.value.profiles + newProfiles), preview, mappings, replace)
        next.documents.filter { d -> mutableState.value.documents.none { it.id == d.id } }.forEach { d ->
            val bytes = preview.binaries.values.first { Crypto.sha256(it) == d.sha256 }
            writeDocument(d.id, bytes)
        }
        db.write(mutableState.value, next); mutableState.value = next; cleanOrphans()
    } }
    suspend fun addPdf(profileId: String, input: ClinicalInput, filename: String, bytes: ByteArray) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database); checkPdf(bytes)
        val state = mutableState.value; require(state.profiles.any { it.id == profileId })
        val hash = Crypto.sha256(bytes)
        val prior = state.documents.find { it.profileId == profileId && it.sha256 == hash && it.paper.isEmpty() }
        val doc = prior ?: Document(profileId = profileId, name = filename.take(150), sha256 = hash, size = bytes.size.toLong())
        val documentEntry = Clinical.create(profileId, input.copy(category = Category.DOCUMENT))
        val entry = documentEntry.copy(category = input.category, attachmentIds = listOf(doc.id), resource = kotlinx.serialization.json.JsonObject(documentEntry.resource + ("type" to kotlinx.serialization.json.buildJsonObject { put("text", kotlinx.serialization.json.JsonPrimitive(input.category.label)) })))
        if (prior == null) writeDocument(doc.id, bytes)
        val next = state.copy(entries = state.entries + entry, documents = if (prior == null) state.documents + doc else state.documents).validate()
        db.write(state, next); mutableState.value = next
    } }
    /**
     * Stores [entry] in one transaction with the PDFs of [pdfs] (name, clear bytes) encrypted and appended to its attachments,
     * deduplicated by hash as [addPdf] does. [dossierIds], when not null, replace the entry's dossiers, and [relatedTo], when
     * not null, links it to that record (see [Snapshot.putEntry]).
     */
    suspend fun saveEntry(entry: Entry, pdfs: List<Pair<String, ByteArray>>, dossierIds: Set<String>?, relatedTo: String?) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }
        pdfs.forEach { checkPdf(it.second) }
        val state = mutableState.value; require(state.profiles.any { it.id == entry.profileId })
        try {
            val attached = mutableListOf<Document>()
            pdfs.forEach { (name, bytes) ->
                val hash = Crypto.sha256(bytes)
                attached += state.documents.find { it.profileId == entry.profileId && it.sha256 == hash && it.paper.isEmpty() } ?: attached.find { it.sha256 == hash }
                    ?: Document(profileId = entry.profileId, name = name.take(150), sha256 = hash, size = bytes.size.toLong()).also { writeDocument(it.id, bytes) }
            }
            val next = state.putEntry(entry, attached, dossierIds, relatedTo)
            db.write(state, next); mutableState.value = next
        } finally { cleanOrphans() }
    } }
    /**
     * Stores [bytes] (a PDF) as a paper of [profileId] (rule 39) under [label]. The same file already joined to a record
     * is stored again, apart: a paper never leaves in an export (see [Papers.validate]).
     */
    suspend fun savePaper(profileId: String, label: String, validUntil: String, filename: String, bytes: ByteArray, today: String) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }; checkPdf(bytes)
        val state = mutableState.value; require(state.profiles.any { it.id == profileId }) { "Profil introuvable." }
        val hash = Crypto.sha256(bytes)
        state.documents.find { it.profileId == profileId && it.sha256 == hash && it.paper.isNotEmpty() }?.let { throw IllegalArgumentException("Ce fichier est déjà dans les papiers : « ${it.paper} ».") }
        val doc = Document(profileId = profileId, name = filename.take(150), sha256 = hash, size = bytes.size.toLong())
        try {
            writeDocument(doc.id, bytes)
            val next = state.putPaper(doc, label, validUntil, today)
            db.write(state, next); mutableState.value = next
        } finally { cleanOrphans() }
    } }
    suspend fun readDocument(id: String, profileId: String): ByteArray = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database); decryptDocument(mutableState.value.documents.single { it.id == id && it.profileId == profileId })
    } }
    suspend fun documents(ids: Set<String>): Map<String, ByteArray> {
        val docs = state.value.documents.filter { it.id in ids }
        return docs.associate { it.id to readDocument(it.id, it.profileId) }
    }
    /** Writes an encrypted backup of the whole vault to [out] (not closed), one document in clear at a time. */
    suspend fun backupTo(out: OutputStream, password: CharArray) = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }
        Archives.backup(mutableState.value, { d -> decryptDocument(d) }, password, out)
    } }
    /** Fills this new vault from [load], which hands over each verified document as it is read; each one is written, then wiped. */
    suspend fun stageFrom(load: (onDocument: (Document, ByteArray) -> Unit) -> Snapshot) = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database)
        val snapshot = load { d, bytes -> try { writeDocument(d.id, bytes) } finally { bytes.fill(0) } }.validate()
        database!!.write(snapshot); mutableState.value = snapshot
    } }
    suspend fun close() = withContext(Dispatchers.IO + NonCancellable) { mutex.withLock {
        database?.close(); database = null; mutableState.value = Snapshot(); dbKey.fill(0); fileKey.fill(0)
    } }
    /** Clear bytes of [document], checked against its size and hash. The caller holds [mutex] (it is not reentrant). */
    private fun decryptDocument(document: Document): ByteArray {
        val bytes = Crypto.decrypt(fileKey, File(root, "documents/${document.id}.enc").readBytes(), "document/${document.id}")
        if (Crypto.sha256(bytes) != document.sha256 || bytes.size.toLong() != document.size) { bytes.fill(0); throw IllegalArgumentException("Pièce jointe corrompue.") }
        return bytes
    }
    private fun writeDocument(id: String, bytes: ByteArray) {
        require(id.matches(Regex("[A-Za-z0-9.-]{1,64}")))
        val file = File(root, "documents/$id.enc"); file.parentFile!!.mkdirs()
        val tmp = File(root, "documents/$id.tmp")
        FileOutputStream(tmp).use { out -> out.write(Crypto.encrypt(fileKey, bytes, "document/$id")); out.fd.sync() }
        check(tmp.renameTo(file)) { "Écriture de la pièce jointe impossible." }
    }
    private fun cleanOrphans() {
        val known = mutableState.value.documents.map { "${it.id}.enc" }.toSet()
        File(root, "documents").listFiles()?.filter { it.name !in known }?.forEach { it.delete() }
    }
}
