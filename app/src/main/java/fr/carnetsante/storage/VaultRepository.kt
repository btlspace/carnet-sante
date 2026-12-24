package fr.carnetsante.storage

import android.content.Context
import fr.carnetsante.DemoLimits
import fr.carnetsante.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * [demo]: the vault of the demo carnet (mockup rule 29), never synchronised, exported or backed up: it refuses any share.
 *
 * Every write goes through [commit], which records the ops of each shared profile it touches ([ShareLocal.recordAll]) and
 * stores them with the rows in one transaction, so no screen knows about sync.
 */
class VaultRepository(private val context: Context, val root: File, master: ByteArray, val demo: Boolean = false) {
    companion object {
        /** Folder of the vault where a sync sets aside the pieces it downloaded until their commit ([stagePiece]). */
        private const val STAGING = "partage-pieces"
        private const val STAGING_DAYS = 7
        /** The error of a shared profile whose `share` row cannot be read on this phone. */
        const val UNREADABLE_SHARE = "Le partage de ce profil est illisible sur ce téléphone : quittez-le, supprimez la copie du profil sur ce téléphone, puis rejoignez le partage avec une nouvelle invitation."
    }
    private val dbKey = Crypto.derive(master, "database")
    private val fileKey = Crypto.derive(master, "documents")
    private var database: VaultDatabase? = null
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(Snapshot())
    val state = mutableState.asStateFlow()
    /** The shares of the vault by profile id; read and replaced under [mutex] only. */
    private var shares: Map<String, ShareState> = emptyMap()
    /**
     * The profiles whose `share` row could not be read at [open]: the vault opens anyway, the other shares sync, and this one shows
     * [UNREADABLE_SHARE] as its error until it is left ([removeShare]) or shared again. Under [mutex] only.
     */
    private var unreadableShares: Set<String> = emptySet()
    /** Rows of the vault that could not be read at [open] and wait aside, untouched (see [VaultRead]); 0 when all were read. */
    @Volatile var setAside: Int = 0
        private set
    /** Documents kept for the records set aside: never dropped as unused. Under [mutex] only. */
    private var reserved: Set<String> = emptySet()
    /** Document rows set aside at [open]: their encrypted files are never taken for orphans. Under [mutex] only. */
    private var asideFiles: Set<String> = emptySet()
    private val mutableShareWrites = MutableSharedFlow<String>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** The id of each shared profile whose share gained pending ops by a local write (the sync pushes them soon after). */
    val shareWrites: SharedFlow<String> = mutableShareWrites.asSharedFlow()

    suspend fun open() = withContext(Dispatchers.IO) { mutex.withLock {
        root.mkdirs(); File(root, "documents").mkdirs()
        val db = VaultDatabase.create(context, File(root, "vault.db").absolutePath, dbKey)
        try {
            val read = db.readTolerant()
            mutableState.value = read.snapshot; setAside = read.setAside; reserved = read.reserved; asideFiles = read.asideDocuments
            val stored = if (demo) StoredShares(emptyMap(), emptySet()) else db.shares()
            // A share a write could not record in stays out of sync until it is left (see ShareStatus.damaged).
            val damaged = stored.readable.filterValues { it.status.damaged }.keys
            shares = stored.readable - damaged; unreadableShares = stored.unreadable + damaged
            database = db; cleanOrphans()
        } catch (e: Exception) { db.close(); throw e }
    } }
    suspend fun update(transform: (Snapshot) -> Snapshot) = update(null) { state, _ -> transform(state) }
    /**
     * [update] whose [transform] also gets the share meta of [profileId] read under the same lock (null when it is not shared): a
     * sync cannot commit between the two reads (« Remettre l'autre version » checks the meta against the state it changes).
     */
    suspend fun update(profileId: String?, transform: (Snapshot, ShareMeta?) -> Snapshot) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }
        val current = mutableState.value
        val next = transform(current, profileId?.let { shares[it]?.meta }).validate()
        // A write that changes nothing keeps the current instance: a sync's compare-and-set (same instance) must not fail for it.
        if (next != current) commit(db, current, next) else lastWriteUnprotected = false
        cleanOrphans()
    } }
    suspend fun import(preview: ImportPreview, mappings: Map<String, String>, replace: Boolean, newProfiles: List<Profile> = emptyList()) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database)
        val next = Fhir.apply(mutableState.value.copy(profiles = mutableState.value.profiles + newProfiles), preview, mappings, replace)
        val added = next.documents.filter { d -> mutableState.value.documents.none { it.id == d.id } }
        // Each PDF of the file is hashed once, not once per document stored (review B32); aliases share one array.
        val byHash = if (added.isEmpty()) emptyMap() else preview.binaries.values.distinct().associateBy { Crypto.sha256(it) }
        added.forEach { d -> writeDocument(d.id, byHash.getValue(d.sha256)) }
        commit(db, mutableState.value, next); cleanOrphans()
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
        commit(db, state, next)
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
            commit(db, state, next)
        } finally { cleanOrphans() }
    } }
    /**
     * Stores [bytes] (a PDF) as a paper of [profileId] (rule 39) of kind [label], named [paperName] (empty: none). The same file already joined to a record
     * is stored again, apart: a paper never leaves in an export (see [Papers.validate]).
     */
    suspend fun savePaper(profileId: String, label: String, paperName: String, validUntil: String, filename: String, bytes: ByteArray, today: String) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }; checkPdf(bytes)
        val state = mutableState.value; require(state.profiles.any { it.id == profileId }) { "Profil introuvable." }
        val hash = Crypto.sha256(bytes)
        state.documents.find { it.profileId == profileId && it.sha256 == hash && it.paper.isNotEmpty() }?.let { throw IllegalArgumentException("Ce fichier est déjà dans les papiers : « ${Papers.title(state, it)} ».") }
        val doc = Document(profileId = profileId, name = filename.take(150), sha256 = hash, size = bytes.size.toLong())
        try {
            writeDocument(doc.id, bytes)
            val next = state.putPaper(doc, label, validUntil, today, paperName)
            commit(db, state, next)
        } finally { cleanOrphans() }
    } }
    suspend fun readDocument(id: String, profileId: String): ByteArray = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database); decryptDocument(mutableState.value.documents.single { it.id == id && it.profileId == profileId })
    } }
    suspend fun documents(ids: Set<String>): Map<String, ByteArray> {
        val docs = state.value.documents.filter { it.id in ids }
        return docs.associate { it.id to readDocument(it.id, it.profileId) }
    }
    /** Writes the exchange ZIP of [selection] to [out] (not closed), one document in clear at a time (review B11). */
    suspend fun exportZipTo(selection: Selection, out: OutputStream) = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }
        val state = mutableState.value
        Exports.zipTo(state, selection, { id -> decryptDocument(state.documents.single { it.id == id }) }, out)
    } }
    /** Writes the FHIR bundle of [selection] to [out] (not closed), one document in clear at a time (review B11). */
    suspend fun exportFhirTo(selection: Selection, out: OutputStream) = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }
        val state = mutableState.value
        Exports.writeFhir(state, selection, { id -> decryptDocument(state.documents.single { it.id == id }) }, out)
    } }
    /** Writes an encrypted backup of the whole vault to [out] (not closed), one document in clear at a time. */
    /** [skip]: documents left out and named in the backup (« Sauvegarder sans ce document », review B9). */
    /** [settings]: the app's settings, carried beside the carnet and given back at its restore. */
    suspend fun backupTo(out: OutputStream, password: CharArray, skip: Set<String> = emptySet(), settings: AppSettings? = null) = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }
        // A backup without the rows set aside would look complete, and its restore would lose them.
        require(setAside == 0) { VaultRead.backupRefused(setAside) }
        Archives.backup(mutableState.value, { d -> decryptDocument(d) }, password, out, skip, settings)
    } }
    /**
     * Fills this new vault from [load], which hands over each verified document as it is read; each one is written, then wiped. Its
     * Health Connect records are taken as imported by this phone ([VaultDatabase.writeRestored]).
     */
    suspend fun stageFrom(shared: Set<String> = emptySet(), load: (onDocument: (Document, ByteArray) -> Unit) -> Snapshot) = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database)
        val snapshot = load { d, bytes -> try { writeDocument(d.id, bytes) } finally { bytes.fill(0) } }.validate()
        database!!.writeRestored(snapshot, shared); mutableState.value = snapshot
    } }
    /**
     * The source keys of the Health Connect records of [profileId] that this phone imported itself ([HealthImportedRow]): local to
     * this phone, never in a share, a backup or an export.
     */
    suspend fun healthImported(profileId: String): Set<String> = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }
        db.dao().healthImported(profileId).toHashSet()
    } }
    /** Marks [sourceKeys] as Health Connect records of [profileId] that this phone imported itself (see [healthImported]). */
    suspend fun markHealthImported(profileId: String, sourceKeys: Collection<String>) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }
        if (sourceKeys.isNotEmpty()) db.dao().addHealthImported(sourceKeys.distinct().map { HealthImportedRow(profileId, it) })
    } }
    /**
     * The vault and the share of [profileId], or null when that profile is not shared. A share whose row could not be read throws
     * [IllegalStateException] with [UNREADABLE_SHARE], which the runner stores as that profile's error.
     */
    suspend fun shareView(profileId: String): ShareView? = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }
        if (profileId in unreadableShares) throw IllegalStateException(UNREADABLE_SHARE)
        shares[profileId]?.let { ShareView(mutableState.value, it) }
    } }
    /** The ids of the shared profiles, those whose share is unreadable included (none in the demo). */
    suspend fun sharedProfiles(): List<String> = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }
        shares.keys.toList() + unreadableShares.filter { it !in shares }
    } }
    /** True when this phone holds the encrypted file of a document of hash [sha256], or a piece of it set aside ([stagePiece]). */
    suspend fun hasPiece(sha256: String): Boolean = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }
        mutableState.value.documents.any { it.sha256 == sha256 && documentFile(it.id).exists() } || stagedFile(sha256).exists()
    } }
    /**
     * Sets aside, encrypted, the clear bytes of a piece of hash [sha256] that a sync downloaded ([ShareVault.stagePiece]):
     * [commitShare] takes it from there for the documents it brings. Checked against its hash; refused in the demo.
     */
    suspend fun stagePiece(sha256: String, bytes: ByteArray) = withContext(Dispatchers.IO) { mutex.withLock {
        if (demo) throw IllegalStateException(DemoLimits.SHARE)
        checkNotNull(database) { "Coffre verrouillé." }
        require(Crypto.sha256(bytes) == sha256) { "Pièce jointe corrompue." }
        val file = stagedFile(sha256); file.parentFile!!.mkdirs()
        val tmp = File(file.parentFile, "$sha256.tmp")
        FileOutputStream(tmp).use { out -> out.write(Crypto.encrypt(fileKey, bytes, stagedContext(sha256))); out.fd.sync() }
        check(tmp.renameTo(file)) { "Écriture de la pièce jointe impossible." }
    } }
    /**
     * The clear bytes of a piece of hash [sha256]: the file of a document of that hash here, else a piece set aside ([stagePiece]),
     * else null. Checked against the hash.
     */
    suspend fun readPiece(sha256: String): ByteArray? = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }
        mutableState.value.documents.filter { it.sha256 == sha256 && documentFile(it.id).exists() }
            .firstNotNullOfOrNull { runCatching { decryptDocument(it) }.getOrNull() } ?: readStaged(sha256)
    } }
    /** The clear bytes of [doc]'s PDF, checked against its size and hash. */
    suspend fun readDocument(doc: Document): ByteArray = withContext(Dispatchers.IO) { mutex.withLock {
        checkNotNull(database) { "Coffre verrouillé." }; decryptDocument(doc)
    } }
    /**
     * Compare-and-set of a sync ([ShareVault.commit]): only when the vault state is still [baseState] (the same instance) and the
     * stored meta of the profile of [share] is still [baseMeta] (null: no share yet), writes the files of [pieces] (clear bytes, by
     * document id or by hash), [state] and [share] in one transaction, and returns true; otherwise writes nothing and returns false.
     * The ops of [state] are not recorded in [share] (they come from the store, or are already in its meta); the other shares record
     * what [state] changes in their scope (a family card both profiles cite), as for a local write. A new document with no piece
     * gets a copy of the file of a document of the same hash already here. Refused in the demo.
     */
    suspend fun commitShare(baseState: Snapshot, baseMeta: ShareMeta?, state: Snapshot, pieces: Map<String, ByteArray>, share: ShareState): Boolean =
        withContext(Dispatchers.IO) { mutex.withLock {
            if (demo) throw IllegalStateException(DemoLimits.SHARE)
            val db = checkNotNull(database) { "Coffre verrouillé." }
            val profileId = share.meta.profileId
            if (mutableState.value !== baseState || shares[profileId]?.meta != baseMeta) return@withLock false
            val next = VaultRead.keepReserved(baseState, state, reserved).validate()
            require(next.profiles.any { it.id == profileId }) { "Profil introuvable." }
            try {
                writePieces(baseState, next, pieces)
                val others = shares - profileId
                val failed = HashSet<String>()
                val recorded = if (baseState === next) others else ShareLocal.recordAll(baseState, next, others, failed)
                val changed = recorded.values.filter { it !== others[it.meta.profileId] }
                val damaged = failed.map { others.getValue(it).let { s -> s.copy(status = s.status.copy(damaged = true)) } }
                // Rule 52: what the merge changed (not a join, whose rows all arrive at once) and what other shares recorded.
                val history = (if (baseMeta == null) emptyList() else versions(baseState, next, baseMeta, share.meta)) +
                    changed.flatMap { s -> others[s.meta.profileId]?.let { versions(baseState, next, it.meta, s.meta) }.orEmpty() }
                db.write(baseState, next, changed + damaged + share, others.keys.filter { it !in recorded && it !in failed } + goneUnreadable(next), history)
                mutableState.value = next; shares = recorded + (profileId to share)
                unreadableShares = unreadableShares - profileId - goneUnreadable(next).toSet() + failed
                changed.forEach { mutableShareWrites.tryEmit(it.meta.profileId) }
                // Rule 51: what a merge brings into a shared profile is protected by that share.
                lastWriteUnprotected = baseState !== next && try { next.touchesUnprotected(baseState, (protecting(recorded) + profileId) - failed) } catch (e: Exception) { true }
            } finally { cleanOrphans() }
            true
        } }
    /**
     * « Vérifier le coffre » (rule 58): reads every row of the vault again, and decrypts every document in full against its
     * hash, one at a time. Changes nothing and sends nothing; a document that does not open is listed, not repaired.
     */
    suspend fun check(now: Long = System.currentTimeMillis()): VaultCheck.Result = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }
        val start = android.os.SystemClock.elapsedRealtime()
        val read = db.readTolerant()
        val state = mutableState.value
        val unreadable = ArrayList<String>()
        var bytes = 0L
        for (doc in state.documents) {
            // A lock cancels the check between two documents: the keys are not held until the end.
            currentCoroutineContext().ensureActive()
            try { val clear = decryptDocument(doc); bytes += clear.size; clear.fill(0) }
            catch (e: Exception) { unreadable += doc.id }   // missing file, failed decryption, wrong size or hash
            catch (e: OutOfMemoryError) { unreadable += doc.id }   // too large to open on this phone: listed, the others still read
        }
        VaultCheck.Result(
            at = now, millis = android.os.SystemClock.elapsedRealtime() - start, profiles = state.profiles.size, entries = read.snapshot.entries.size,
            aside = read.setAside, documents = state.documents.size, bytes = bytes, unreadable = unreadable,
            orphans = VaultCheck.orphans(state, reserved).map { it.id },
        )
    } }
    /** Deletes the documents of [ids] that no record or paper uses (« Supprimer ces fichiers », rule 58); others are left. */
    suspend fun dropOrphans(ids: Set<String>) = update { VaultCheck.dropOrphans(it, ids, reserved) }
    /** Keeps the unused document [id] as a « Document » record of its profile (« Garder », rule 58). */
    suspend fun keepOrphan(id: String, today: String) = update { VaultCheck.keepOrphan(it, id, today, reserved) }
    /**
     * Rule 60: the shares of the vault a restore replaces, kept « en pause » in this staged vault (before it is activated): stored as
     * they are, nothing recorded, the restored state untouched. Refused in the demo.
     */
    suspend fun keepShares(kept: List<ShareState>) = withContext(Dispatchers.IO) { mutex.withLock {
        if (demo) throw IllegalStateException(DemoLimits.SHARE)
        val db = checkNotNull(database) { "Coffre verrouillé." }
        if (kept.isEmpty()) return@withLock
        db.write(mutableState.value, mutableState.value, kept, emptyList()); shares = shares + kept.associateBy { it.meta.profileId }
    } }
    /** Replaces the share of [profileId] by [update] of it, if there is one. */
    suspend fun updateShare(profileId: String, update: (ShareState) -> ShareState) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }
        val current = shares[profileId] ?: return@withLock
        val next = update(current)
        require(next.meta.profileId == profileId)
        db.write(mutableState.value, mutableState.value, listOf(next), emptyList()); shares = shares + (profileId to next)
    } }
    /** Forgets the share of [profileId], even an unreadable one: the profile stays and nothing is written to the store. */
    suspend fun removeShare(profileId: String) = withContext(Dispatchers.IO) { mutex.withLock {
        val db = checkNotNull(database) { "Coffre verrouillé." }
        if (profileId !in shares && profileId !in unreadableShares) return@withLock
        db.write(mutableState.value, mutableState.value, emptyList(), listOf(profileId))
        shares = shares - profileId; unreadableShares = unreadableShares - profileId
    } }
    suspend fun close() = withContext(Dispatchers.IO + NonCancellable) { mutex.withLock {
        database?.close(); database = null; mutableState.value = Snapshot(); setAside = 0; reserved = emptySet(); asideFiles = emptySet(); shares = emptyMap(); unreadableShares = emptySet(); dbKey.fill(0); fileKey.fill(0)
    } }
    /** The versions a change from [old] to [next] made in a share whose meta went from [before] to [after]; none when they cannot be told. */
    private fun versions(old: Snapshot, next: Snapshot, before: ShareMeta, after: ShareMeta): List<ShareVersion> =
        try { ShareHistory.between(old, next, before, after) } catch (e: Exception) { emptyList() }
    /** The latest [limit] versions of the shared profile [profileId], newest first (rule 52: « Activité du profil »). */
    suspend fun history(profileId: String, limit: Int = 1000): List<ShareVersion> = withContext(Dispatchers.IO) { mutex.withLock {
        val db = database ?: return@withLock emptyList()
        db.dao().history(profileId, limit).mapNotNull { runCatching { json.decodeFromString(ShareVersion.serializer(), it.payload) }.getOrNull() }
    } }
    /** Every version of the row [row] (`ENTRY/id`…) of [profileId], newest first (rule 52: « Modifications »). */
    suspend fun rowHistory(profileId: String, row: String): List<ShareVersion> = withContext(Dispatchers.IO) { mutex.withLock {
        val db = database ?: return@withLock emptyList()
        db.dao().rowHistory(profileId, row).mapNotNull { runCatching { json.decodeFromString(ShareVersion.serializer(), it.payload) }.getOrNull() }
    } }
    /** The unreadable shares whose profile is no longer in [next]: their rows go with the profile. The caller holds [mutex]. */
    private fun goneUnreadable(next: Snapshot): List<String> =
        if (unreadableShares.isEmpty()) emptyList() else unreadableShares.filter { id -> next.profiles.none { it.id == id } }
    /**
     * Writes [next] over [old] (the current state) and, in the same transaction, the ops it makes in each share (never in the demo);
     * a share whose profile is gone is removed, and a share that cannot record its ops is stored [ShareStatus.damaged] and treated
     * as unreadable from then on (the write goes through). The caller holds [mutex].
     */
    private suspend fun commit(db: VaultDatabase, old: Snapshot, proposed: Snapshot) {
        // The PDFs of the records set aside at opening stay, even when no record of the state uses them any more.
        val next = VaultRead.keepReserved(old, proposed, reserved)
        // A share that cannot record its ops does not fail the write: it is marked damaged and reads as unreadable until left.
        val failed = HashSet<String>()
        val recorded = if (demo || old === next) shares else ShareLocal.recordAll(old, next, shares, failed)
        val changed = recorded.values.filter { it !== shares[it.meta.profileId] }
        val damaged = failed.map { shares.getValue(it).let { s -> s.copy(status = s.status.copy(damaged = true)) } }
        val gone = goneUnreadable(next)
        // Rule 52: each shared profile keeps the versions of its rows this write made.
        val history = changed.flatMap { s -> shares[s.meta.profileId]?.let { versions(old, next, it.meta, s.meta) }.orEmpty() }
        db.write(old, next, changed + damaged, shares.keys.filter { it !in recorded && it !in failed } + gone, history)
        mutableState.value = next; shares = recorded; unreadableShares = unreadableShares - gone.toSet() + failed
        changed.forEach { mutableShareWrites.tryEmit(it.meta.profileId) }
        // Rule 51: what a share keeps a copy of is not counted by the backup reminder.
        lastWriteUnprotected = old !== next && try { next.touchesUnprotected(old, protecting(recorded) - failed) } catch (e: Exception) { true }
    }
    /** Rule 60: a share paused by a restore sends nothing, so it protects nothing until it is resumed. */
    private fun protecting(shares: Map<String, ShareState>): Set<String> = shares.filterValues { it.status.restored == null }.keys
    /** True when the last local write changed something no share keeps (rule 51: the backup reminder counts only that). */
    @Volatile var lastWriteUnprotected: Boolean = true
        private set
    /**
     * Writes the file of each document of [next] that needs one: its piece in [pieces] (by document id, or by hash), else, for a
     * document without its file, the bytes of a document of the same hash already here, else the piece a sync set aside
     * ([stagePiece]); a document of [old] without any is left as it is. The caller holds [mutex] and cleans orphans.
     */
    private fun writePieces(old: Snapshot, next: Snapshot, pieces: Map<String, ByteArray>) {
        val known = old.documents.mapTo(HashSet()) { it.id }
        val written = ArrayList<Document>()
        for (doc in next.documents) {
            val given = pieces[doc.id] ?: pieces[doc.sha256]
            if (given == null && documentFile(doc.id).exists()) continue
            val twin = if (given == null) (old.documents + written).firstOrNull { it.sha256 == doc.sha256 && it.size == doc.size && documentFile(it.id).exists() } else null
            // A document already here whose file is missing takes its piece too (a sync downloaded it to repair it); without one it stays as it was.
            val bytes = given ?: twin?.let(::decryptDocument) ?: readStaged(doc.sha256)
                ?: if (doc.id in known) continue else throw IllegalStateException("Pièce jointe absente du stockage.")
            try {
                if (Crypto.sha256(bytes) != doc.sha256 || bytes.size.toLong() != doc.size) throw IllegalArgumentException("Pièce jointe corrompue.")
                // Checked as every other way in (import, form, paper): a piece that is not a PDF would later fail every backup (review B9).
                checkPdf(bytes)
                writeDocument(doc.id, bytes); written += doc
            } finally { if (given == null) bytes.fill(0) }
        }
    }
    private fun documentFile(id: String) = File(root, "documents/$id.enc")
    private fun stagedFile(sha256: String): File {
        require(sha256.matches(Regex("[0-9a-f]{64}"))) { "Pièce jointe corrompue." }
        return File(root, "$STAGING/$sha256.enc")
    }
    private fun stagedContext(sha256: String) = "share-piece/$sha256"
    /**
     * The clear bytes of the piece of hash [sha256] set aside by [stagePiece], or null when there is none. A copy that does not open
     * or does not match its hash is deleted (null too): the next sync downloads the piece again. The caller holds [mutex].
     */
    private fun readStaged(sha256: String): ByteArray? {
        val file = stagedFile(sha256).takeIf { it.exists() } ?: return null
        val bytes = runCatching { Crypto.decrypt(fileKey, file.readBytes(), stagedContext(sha256)) }.getOrNull()
        if (bytes == null || Crypto.sha256(bytes) != sha256) { bytes?.fill(0); file.delete(); return null }
        return bytes
    }
    /** Clear bytes of [document], checked against its size and hash. The caller holds [mutex] (it is not reentrant). */
    private fun decryptDocument(document: Document): ByteArray {
        require(document.id.matches(Regex("[A-Za-z0-9.-]{1,64}")))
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
        val known = (mutableState.value.documents.map { it.id } + asideFiles + reserved).map { "$it.enc" }.toSet()
        File(root, "documents").listFiles()?.filter { it.name !in known }?.forEach { it.delete() }
        // A piece set aside goes once a document of its hash has its file, or after a week (a document deleted before it arrived).
        val stored = mutableState.value.documents.filter { documentFile(it.id).exists() }.mapTo(HashSet()) { "${it.sha256}.enc" }
        // Rule 60: the PDFs a paused share has still to send stay as long as the pause, however long.
        val waiting = shares.values.filter { it.status.restored != null }.flatMapTo(HashSet()) { s -> ShareLocal.pendingHashes(s.meta).map { "$it.enc" } }
        val stale = System.currentTimeMillis() - STAGING_DAYS * 86_400_000L
        File(root, STAGING).listFiles()?.filter { it.name !in waiting && (it.name in stored || !it.name.endsWith(".enc") || it.lastModified() < stale) }?.forEach { it.delete() }
    }
}
