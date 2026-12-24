package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.*
import java.io.*
import java.nio.ByteBuffer
import java.util.zip.*

/** One CSV line: every cell quoted, quotes doubled, formula prefixes neutralised for spreadsheets. */
fun csvLine(values: List<String>): String = values.joinToString(",") { v ->
    val safe = if (v.trimStart().firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r', '\n')) "'$v" else v
    "\"${safe.replace("\"", "\"\"")}\""
}

object Exports {
    fun csv(state: Snapshot, selection: Selection): Map<String, String> = state.select(selection).groupBy { it.category }.map { (category, entries) ->
        "${category.name.lowercase()}.csv" to (listOf("id,date,titre,comparateur,valeur,unite,source,notes") + entries.flatMap { e ->
            // A report gives one line per result, so a spreadsheet can follow each analyte; a single lab observation gives
            // its one result the same way (comparator apart, number as stored).
            val report = e.resource.text("resourceType") == "DiagnosticReport"
            val results = if (report || e.category == Category.LAB) Clinical.results(e) else emptyList()
            val source = e.sourceLabel.ifBlank { e.source.label }
            // A blood pressure has no single value: its two components as « 120 / 80 », with their unit.
            val pair = if (Clinical.value(e) == null) Clinical.pairValue(e) else null
            if (results.isEmpty()) listOf(listOf(e.id, e.date, e.title, "", pair?.first ?: Clinical.value(e)?.toString() ?: Journal.level(e)?.toString() ?: (if (e.category == Category.INTAKE) Journal.summary(e) else ""), pair?.second ?: Clinical.unit(e), source, e.notes))
            // The stored value as written (never rounded for display), and its comparator ("<", "≥"…) in its own column.
            else results.map { r -> listOf(e.id, e.date, if (report) "${e.title} — ${r.name}" else e.title, r.comparator, r.value.trim(), r.unit, source, listOf(Clinical.formatRange(r).let { if (it.isEmpty()) "" else "Normes : $it" }, e.notes).filter { it.isNotEmpty() }.joinToString(" · ")) }
        }.map(::csvLine)).joinToString("\r\n")
    }.toMap()
    fun zip(state: Snapshot, selection: Selection, documents: Map<String, ByteArray>): ByteArray =
        ByteArrayOutputStream().also { out -> zipTo(state, selection, { id -> documents.getValue(id).copyOf() }, out) }.toByteArray()
    /**
     * Writes the exchange ZIP to [out] (not closed) one PDF at a time: [document] returns the clear bytes of one document, wiped
     * after use. Neither the PDFs nor the bundle are ever held whole in memory, so a carnet rich in PDFs no longer crashes the
     * app (review B11). Same files as before: `dossier.fhir.json`, `documents/<id>.pdf`, `tableaux/<table>.csv`, then `manifest.json`.
     */
    fun zipTo(state: Snapshot, selection: Selection, document: (String) -> ByteArray, out: OutputStream) {
        val docIds = state.attachmentIds(selection)
        val hashes = LinkedHashMap<String, String>()
        val zip = ZipOutputStream(NonClosing(out))
        fun entry(name: String, write: (OutputStream) -> Unit) {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            zip.putNextEntry(ZipEntry(name))
            val sink = java.security.DigestOutputStream(NonClosing(zip), digest)
            write(sink); sink.flush(); zip.closeEntry()
            hashes[name] = digest.digest().joinToString("") { "%02x".format(it) }
        }
        entry("dossier.fhir.json") { writeFhir(state, selection, document, it) }
        docIds.forEach { id -> entry("documents/$id.pdf") { sink -> val bytes = document(id); try { sink.write(bytes) } finally { bytes.fill(0) } } }
        csv(state, selection).forEach { (name, content) -> entry("tableaux/$name") { it.write(content.toByteArray()) } }
        val manifest = buildJsonObject { put("format", "CarnetSante-exchange"); put("version", 1); put("fhirVersion", "4.0.1"); put("profileId", selection.profileId); putJsonObject("sha256") { hashes.forEach { (name, hash) -> put(name, hash) } } }
        zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifest.toString().toByteArray()); zip.closeEntry()
        zip.finish(); zip.flush()
    }
    /**
     * Writes the FHIR bundle of [Fhir.export] to [out] (not closed) as UTF-8, each PDF read through [document] when its Binary is
     * reached, encoded in Base64 as it is written, then wiped: only one PDF at a time is in memory (review B11).
     */
    fun writeFhir(state: Snapshot, selection: Selection, document: (String) -> ByteArray, out: OutputStream) {
        val token = "carnet-pdf-${newId()}-"
        val text = Fhir.export(state, selection) { id -> token + id }.toString()
        val pattern = Regex(Regex.escape(token) + "([A-Za-z0-9.-]{1,64})")
        var at = 0
        pattern.findAll(text).forEach { m ->
            out.write(text.substring(at, m.range.first).toByteArray())
            val bytes = document(m.groupValues[1])
            try { val encoder = java.util.Base64.getEncoder().wrap(NonClosing(out)); encoder.write(bytes); encoder.close() } finally { bytes.fill(0) }
            at = m.range.last + 1
        }
        out.write(text.substring(at).toByteArray()); out.flush()
    }
}
/** Passes everything to [target] but never closes it (a Base64 or digest stream closed after each part). */
private class NonClosing(private val target: OutputStream) : FilterOutputStream(target) {
    override fun write(b: ByteArray, off: Int, len: Int) { target.write(b, off, len) }
    override fun close() { flush() }
}
/**
 * A backup stopped by one document whose file is missing, unreadable or damaged ([cause] null: read but not the PDF it should be).
 * [message] names it and its record, so that it can be opened, replaced or removed before trying again.
 */
class BackupDocumentError(snapshot: Snapshot, val document: Document, cause: Throwable?) : IllegalArgumentException(describe(snapshot, document), cause) {
    companion object {
        private fun describe(snapshot: Snapshot, d: Document): String =
            "Sauvegarde impossible : le PDF « ${d.name} » (${place(snapshot, d)}) est absent ou abîmé sur ce téléphone. Retirez-le ou remplacez-le, puis relancez la sauvegarde."

        /** Where [d] is: « papiers de Léo », « « Radio du genou », Léo », or the profile alone. */
        fun place(snapshot: Snapshot, d: Document): String {
            val holder = snapshot.entries.firstOrNull { d.id in it.attachmentIds }
            val profile = snapshot.profiles.find { it.id == d.profileId }?.name.orEmpty()
            return when {
                d.paper.isNotEmpty() -> "papiers de $profile"
                holder != null -> "« ${holder.title} », $profile"
                else -> profile
            }
        }
    }
}
data class RestoredArchive(val snapshot: Snapshot, val documents: Map<String, ByteArray>)
/**
 * A document left out of a backup because it could not be read (review B9, mockup board ReglagesSauvegardeDocument): its file
 * [name] and [place], where it was (« Consultation Pédiatrie, Léo », « papiers de Léo »). The backup keeps this trace in its
 * manifest, so that its restore says what is missing.
 */
@Serializable data class MissingDocument(val name: String, val place: String = "")
/**
 * The settings of the app carried by a full backup, kept outside the vault on the phone: theme, automatic lock, screenshots,
 * units, the follow-up of a dose and the appointment reminders (rule 54). A missing value (an older backup, or a value this
 * version does not know) leaves the phone's own setting as it is. Values are names, not health data.
 */
@Serializable data class AppSettings(
    val theme: String? = null, val lockDelaySeconds: Int? = null, val allowScreenshots: Boolean? = null,
    val glucoseUnit: String? = null, val pressureUnit: String? = null,
    val followUp: Boolean? = null, val appointmentEve: Boolean? = null, val appointmentBefore: Boolean? = null, val appointmentDetails: Boolean? = null,
)
/**
 * Encrypted backups (.csbk).
 *
 * CSBK0002, written and read as a stream so that neither side holds the whole archive in memory:
 * - header: the 8 ASCII bytes `CSBK0002`, then a 16-byte salt; key = [Crypto.passwordKey] (Argon2id) of the passphrase and the salt;
 * - then frames: the length of the sealed frame on 4 big-endian bytes, then `Crypto.encrypt(key, plain, "CSBK0002:<salt in hex>:<index>:<last>")`,
 *   `index` in decimal from 0, `last` = 1 for the final frame and 0 otherwise. A frame holds at most [FRAME] plaintext bytes (the final one may be empty),
 *   so a sealed frame is 28 to [FRAME] + 28 bytes long. The final frame must be followed by the end of the file: dropping, reordering or appending frames fails;
 * - the plaintext of all frames, end to end, is a ZIP: `snapshot.json` first (the snapshot, with `missingDocuments` and `appSettings`
 *   ([AppSettings]) beside its fields when there are any), then `documents/<id>.pdf` in the order of `snapshot.documents`, and nothing else.
 *
 * CSBK0001 (read only): the header, a salt, then the whole ZIP sealed in one block with the context `CSBK0001:<salt in hex>`.
 */
object Archives {
    private val magic = "CSBK0001".toByteArray()
    private val streamMagic = "CSBK0002".toByteArray()
    const val MAX_ARCHIVE = 128 * 1024 * 1024
    const val FRAME = 1 shl 20                          // plaintext bytes per frame
    const val MAX_DOCUMENTS = 4L * 1024 * 1024 * 1024    // total declared size of the documents
    const val MAX_FILE = MAX_DOCUMENTS + 256L * 1024 * 1024
    /** Largest `snapshot.json`, checked by both [backup] and [restore]. */
    internal const val MAX_SNAPSHOT = 64 * 1024 * 1024
    private const val MAX_PDF = 25 * 1024 * 1024
    /** Writes a CSBK0002 backup to [out] (not closed). [document] returns the clear bytes of one document; they are wiped after use. */
    fun backup(snapshot: Snapshot, document: (Document) -> ByteArray, password: CharArray, out: OutputStream, skip: Set<String> = emptySet(), settings: AppSettings? = null) =
        backup(snapshot, document, password, out, MAX_SNAPSHOT, skip, settings)
    /**
     * [maxManifest] is [MAX_SNAPSHOT] outside tests: a manifest the restore would refuse is refused here, before anything is written.
     * The documents of [skip] (« Sauvegarder sans ce document », review B9) are left out with the references to them, and named
     * in the manifest under `missingDocuments` ([MissingDocument]); the app's [settings] under `appSettings`. An older app ignores both keys.
     */
    internal fun backup(snapshot: Snapshot, document: (Document) -> ByteArray, password: CharArray, out: OutputStream, maxManifest: Int, skip: Set<String> = emptySet(),
                        settings: AppSettings? = null) {
        require(password.size >= 12) { "Utilisez une phrase secrète d'au moins 12 caractères." }
        snapshot.validate()
        val missing = snapshot.documents.filter { it.id in skip }.map { MissingDocument(it.name, BackupDocumentError.place(snapshot, it)) }
        @Suppress("NAME_SHADOWING") val snapshot = withoutDocuments(snapshot, skip)
        require(snapshot.documents.sumOf { it.size } <= MAX_DOCUMENTS) { "Sauvegarde limitée à 4 Gio de pièces jointes." }
        val extras = listOfNotNull(if (missing.isEmpty()) null else MISSING_KEY to json.encodeToJsonElement(missing), settings?.let { SETTINGS_KEY to json.encodeToJsonElement(it) })
        val manifest = (if (extras.isEmpty()) json.encodeToString(snapshot)
            else JsonObject(json.encodeToJsonElement(snapshot).jsonObject + extras).toString()).toByteArray()
        if (manifest.size > maxManifest) { manifest.fill(0); throw IllegalArgumentException("Sauvegarde impossible : le carnet dépasse 64 Mo hors pièces jointes.") }
        val frames = try { FrameOutputStream(out, password) } catch (e: Throwable) { manifest.fill(0); throw e }
        val zip = ZipOutputStream(frames)
        try {
            try { zip.putNextEntry(ZipEntry("snapshot.json")); zip.write(manifest); zip.closeEntry() } finally { manifest.fill(0) }
            snapshot.documents.forEach { d ->
                // A missing or damaged file is named, so that it can be replaced or removed: otherwise every backup fails the same way (review B9).
                val bytes = try { document(d) } catch (e: Exception) { throw BackupDocumentError(snapshot, d, e) }
                try {
                    if (bytes.size.toLong() != d.size || Crypto.sha256(bytes) != d.sha256 || !isPdf(bytes)) throw BackupDocumentError(snapshot, d, null)
                    zip.putNextEntry(ZipEntry("documents/${d.id}.pdf")); zip.write(bytes); zip.closeEntry()
                } finally { bytes.fill(0) }
            }
            zip.finish(); frames.finish()
        } finally {
            // Closed first: a failed backup never gets its final frame, so it cannot be restored.
            frames.close(); try { zip.close() } catch (_: IOException) { }
        }
    }
    /** The key of the manifest that names the documents a backup left out ([MissingDocument]). */
    private const val MISSING_KEY = "missingDocuments"
    /** The key of the manifest that carries the app's settings ([AppSettings]). */
    private const val SETTINGS_KEY = "appSettings"

    /**
     * [snapshot] without the documents of [ids] and every reference to them: the attachments of its records, with the content or
     * presented form that named them in their resource (a document's only PDF stays named there: it would have no content).
     */
    fun withoutDocuments(snapshot: Snapshot, ids: Set<String>): Snapshot {
        if (ids.isEmpty() || snapshot.documents.none { it.id in ids }) return snapshot
        return snapshot.copy(
            documents = snapshot.documents.filterNot { it.id in ids },
            entries = snapshot.entries.map { e ->
                if (e.attachmentIds.none { it in ids }) e
                else runCatching { e.withoutAttachments(ids).copy(version = e.version) }.getOrElse {
                    e.copy(attachmentIds = e.attachmentIds.filterNot { it in ids }, attachmentReferences = e.attachmentReferences.filterValues { it !in ids })
                }
            },
        ).validate()
    }

    /**
     * Reads CSBK0002 or CSBK0001. [onDocument] receives each verified document once; the caller owns and wipes the bytes.
     * [onMissing] receives the documents the backup left out (review B9), before any document; never called when there are none.
     * [onSettings] receives the app's settings the backup carries, before any document; never called for a backup without them.
     */
    fun restore(input: InputStream, password: CharArray, onMissing: (List<MissingDocument>) -> Unit = {}, onSettings: (AppSettings) -> Unit = {},
                onDocument: (Document, ByteArray) -> Unit): Snapshot {
        val head = ByteArray(8)
        require(readFully(input, head) == 8) { "Sauvegarde invalide ou version incompatible." }
        return when {
            head.contentEquals(streamMagic) -> restoreFrames(input, password, onMissing, onSettings, onDocument)
            head.contentEquals(magic) -> {
                val rest = readCapped(input, MAX_ARCHIVE + 44)
                require(rest != null) { "Sauvegarde invalide ou version incompatible." }
                val restored = restore(head + rest, password)
                val pending = restored.snapshot.documents.mapTo(ArrayList()) { it to restored.documents.getValue(it.id) }
                try { while (pending.isNotEmpty()) { val (d, bytes) = pending.first(); onDocument(d, bytes); pending.removeAt(0) } }
                finally { pending.forEach { it.second.fill(0) } }
                restored.snapshot
            }
            else -> throw IllegalArgumentException("Sauvegarde invalide ou version incompatible.")
        }
    }
    private fun restoreFrames(input: InputStream, password: CharArray, onMissing: (List<MissingDocument>) -> Unit, onSettings: (AppSettings) -> Unit,
                              onDocument: (Document, ByteArray) -> Unit): Snapshot {
        val salt = ByteArray(16)
        require(readFully(input, salt) == 16) { "Sauvegarde invalide ou version incompatible." }
        val key = Crypto.passwordKey(password, salt)
        val frames = FrameInputStream(input, key, salt)
        try {
            ZipInputStream(frames).use { zip ->
                val first = zip.nextEntry
                require(first != null && !first.isDirectory && first.name == "snapshot.json") { "Archive invalide." }
                val manifest = readCapped(zip, MAX_SNAPSHOT) ?: throw IllegalArgumentException("Sauvegarde invalide : manifeste trop volumineux.")
                var missing = emptyList<MissingDocument>()
                var settings: AppSettings? = null
                val snapshot = try {
                    val text = manifest.decodeToString()
                    val trace = trace(text)
                    missing = trace.missingDocuments
                    settings = trace.appSettings
                    decodeSnapshot(text).let(Prescriptions::wholeTitles).validate()
                } finally { manifest.fill(0) }
                if (missing.isNotEmpty()) onMissing(missing)
                settings?.let(onSettings)
                require(snapshot.documents.sumOf { it.size } <= MAX_DOCUMENTS) { "Sauvegarde limitée à 4 Gio de pièces jointes." }
                val pending = snapshot.documents.associateByTo(LinkedHashMap()) { "documents/${it.id}.pdf" }
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val d = pending.remove(entry.name)
                    require(d != null && !entry.isDirectory) { "Archive invalide." }
                    require(d.size in 0..MAX_PDF) { "Un PDF valide de 25 Mo maximum est attendu." }
                    // Read at most the declared size + 1 byte.
                    val bytes = ByteArray(d.size.toInt())
                    try {
                        require(readFully(zip, bytes) == bytes.size && zip.read() == -1 && Crypto.sha256(bytes) == d.sha256) { "Pièce jointe corrompue." }
                        checkPdf(bytes)
                    } catch (e: Throwable) { bytes.fill(0); throw e }
                    onDocument(d, bytes)
                }
                require(pending.isEmpty()) { "Pièce jointe manquante." }
                // The ZIP reader stops before its central directory: the rest of the frames must still end with the final frame.
                frames.drain()
                return snapshot
            }
        } finally { frames.close(); key.fill(0) }
    }
    fun restore(bytes: ByteArray, password: CharArray): RestoredArchive {
        require(bytes.size in 52..(MAX_ARCHIVE + 52) && bytes.copyOfRange(0, 8).contentEquals(magic)) { "Sauvegarde invalide ou version incompatible." }
        val salt = bytes.copyOfRange(8, 24); val key = Crypto.passwordKey(password, salt)
        val plain = try { Crypto.decrypt(key, bytes.copyOfRange(24, bytes.size), "CSBK0001:${salt.joinToString("") { "%02x".format(it) }}") } finally { key.fill(0) }
        try {
            val files = unzipFiles(plain)
            val snapshot = decodeSnapshot(files.remove("snapshot.json")?.decodeToString() ?: error("Manifeste manquant.")).let(Prescriptions::wholeTitles).validate()
            val documents = snapshot.documents.associate { d -> d.id to (files.remove("documents/${d.id}.pdf") ?: error("Pièce jointe manquante.")) }
            require(files.isEmpty()) { "Fichiers inattendus dans la sauvegarde." }
            validateDocuments(snapshot, documents)
            return RestoredArchive(snapshot, documents)
        } finally { plain.fill(0) }
    }
    private fun validateDocuments(snapshot: Snapshot, documents: Map<String, ByteArray>) {
        snapshot.validate()
        require(snapshot.documents.sumOf { it.size } <= 256L * 1024 * 1024) { "Sauvegarde limitée à 256 Mo décompressés." }
        snapshot.documents.forEach { d ->
            val bytes = documents[d.id] ?: throw IllegalArgumentException("Pièce jointe absente.")
            require(bytes.size.toLong() == d.size && Crypto.sha256(bytes) == d.sha256) { "Pièce jointe corrompue." }
            checkPdf(bytes)
        }
    }
    /** Message of a backup this version cannot read: a newer version wrote values (a new kind of record…) it does not know (review B23). */
    const val NEWER_VERSION = "Cette sauvegarde contient des données que cette version de Carnet santé ne sait pas lire. Mettez l'application à jour, puis restaurez-la."
    /** The snapshot of a backup; unknown fields are skipped ([json]), an unknown value fails with [NEWER_VERSION] instead of a technical message. */
    /** Only the trace of a manifest: decoded without building the tree of the whole snapshot (up to 64 Mo, review B11). */
    @Serializable private class Trace(val missingDocuments: List<MissingDocument> = emptyList(), val appSettings: AppSettings? = null)

    /**
     * What a manifest carries beside the snapshot, read in one pass: the documents named as left out and the app's settings.
     * Empty and null when absent or unreadable: they are only a notice and a convenience.
     */
    private fun trace(text: String): Trace {
        if (!text.contains(MISSING_KEY) && !text.contains(SETTINGS_KEY)) return Trace()
        // One part unreadable does not lose the other: read apart only then.
        return runCatching { json.decodeFromString<Trace>(text) }.getOrNull() ?: Trace(
            runCatching { json.decodeFromString<MissingOnly>(text).missingDocuments }.getOrDefault(emptyList()),
            runCatching { json.decodeFromString<SettingsOnly>(text).appSettings }.getOrNull())
    }
    @Serializable private class MissingOnly(val missingDocuments: List<MissingDocument> = emptyList())
    @Serializable private class SettingsOnly(val appSettings: AppSettings? = null)
    internal fun decodeSnapshot(text: String): Snapshot =
        try { json.decodeFromString<Snapshot>(text) } catch (e: kotlinx.serialization.SerializationException) { throw IllegalArgumentException(NEWER_VERSION, e) }
    internal fun frameContext(salt: ByteArray, index: Int, last: Boolean) = "CSBK0002:${salt.joinToString("") { "%02x".format(it) }}:$index:${if (last) 1 else 0}"
    internal fun header(): ByteArray = streamMagic.copyOf()
}
/**
 * Writes the CSBK0002 header to [sink], then seals what it receives in frames of [Archives.FRAME] bytes.
 * [finish] writes the final frame; [close] wipes the key and the buffer, and never writes the final frame, nor closes [sink].
 */
internal class FrameOutputStream(private val sink: OutputStream, password: CharArray) : OutputStream() {
    private val salt = Crypto.randomBytes(16)
    private val key: ByteArray
    private val buffer = ByteArray(Archives.FRAME)
    private var count = 0
    private var index = 0
    private var closed = false
    init { sink.write(Archives.header()); sink.write(salt); key = Crypto.passwordKey(password, salt) }
    override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (closed) throw IOException("Sauvegarde fermée.")
        var at = off; var left = len
        while (left > 0) {
            // A full frame is sealed only once more data follows: the final frame is never left empty by accident, and never marked too early.
            if (count == buffer.size) seal(false)
            val n = minOf(left, buffer.size - count)
            System.arraycopy(b, at, buffer, count, n); count += n; at += n; left -= n
        }
    }
    fun finish() { if (closed) throw IOException("Sauvegarde fermée."); seal(true); closed = true; buffer.fill(0); key.fill(0) }
    override fun close() { closed = true; buffer.fill(0); key.fill(0) }
    private fun seal(last: Boolean) {
        // A full frame is sealed straight from the buffer; only a shorter final frame needs an exact-size copy.
        val plain = if (count == buffer.size) buffer else buffer.copyOf(count)
        try {
            val sealed = Crypto.encrypt(key, plain, Archives.frameContext(salt, index, last))
            sink.write(ByteBuffer.allocate(4).putInt(sealed.size).array()); sink.write(sealed)
        } finally { if (plain !== buffer) plain.fill(0) }
        buffer.fill(0, 0, count); count = 0; index++
    }
}
/** Opens the CSBK0002 frames that follow the header. Ends (-1) only after the final frame, when the end of the file follows it immediately. */
private class FrameInputStream(source: InputStream, private val key: ByteArray, private val salt: ByteArray) : InputStream() {
    private val source = PushbackInputStream(source, 1)
    private var plain = ByteArray(0)
    private var position = 0
    private var index = 0
    private var last = false
    private val single = ByteArray(1)
    override fun read(): Int = if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 0xff
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (position == plain.size) { if (last) return -1; next() }
        val n = minOf(len, plain.size - position)
        System.arraycopy(plain, position, b, off, n); position += n; return n
    }
    /** Reads to the final frame, so that a missing, moved or added frame is detected even when the ZIP reader stopped early. */
    fun drain() { val scratch = ByteArray(8192); while (read(scratch, 0, scratch.size) >= 0) { }; scratch.fill(0) }
    private fun next() {
        require(index.toLong() * Archives.FRAME <= Archives.MAX_FILE) { "Sauvegarde trop volumineuse." }
        val header = ByteArray(4)
        require(readFully(source, header) == 4) { TRUNCATED }
        val length = ByteBuffer.wrap(header).int
        require(length in 28..(Archives.FRAME + 28)) { "Sauvegarde invalide ou altérée." }
        val sealed = ByteArray(length)
        require(readFully(source, sealed) == length) { TRUNCATED }
        // The final frame is the one the end of the file follows: its context says so, so a cut or an addition fails to decrypt.
        val following = source.read(); val end = following < 0
        if (!end) source.unread(following)
        val opened = Crypto.decrypt(key, sealed, Archives.frameContext(salt, index, end))
        plain.fill(0); plain = opened; position = 0; index++; last = end
    }
    override fun close() { plain.fill(0); plain = ByteArray(0); position = 0; single.fill(0) }
    private companion object { const val TRUNCATED = "Sauvegarde incomplète : le fichier est tronqué." }
}
/** Reads until [target] is full or the end of [input]: the number of bytes read. */
private fun readFully(input: InputStream, target: ByteArray): Int {
    var total = 0
    while (total < target.size) { val n = input.read(target, total, target.size - total); if (n < 0) break; total += n }
    return total
}
/** Everything left in [input] if it is at most [max] bytes, otherwise null. Intermediate buffers are wiped. */
private fun readCapped(input: InputStream, max: Int): ByteArray? {
    var buffer = ByteArray(minOf(max + 1, 64 * 1024)); var size = 0
    try {
        while (true) {
            if (size == buffer.size) {
                if (size > max) return null
                val grown = buffer.copyOf(minOf(max.toLong() + 1, size * 2L).toInt()); buffer.fill(0); buffer = grown
            }
            val n = input.read(buffer, size, buffer.size - size); if (n < 0) break; size += n
        }
        return if (size > max) null else buffer.copyOf(size)
    } finally { buffer.fill(0) }
}
fun zipFiles(files: Map<String, ByteArray>): ByteArray {
    val output = ByteArrayOutputStream()
    ZipOutputStream(output).use { zip -> files.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    return output.toByteArray()
}
fun unzipFiles(bytes: ByteArray): MutableMap<String, ByteArray> {
    require(bytes.size <= Archives.MAX_ARCHIVE)
    val files = linkedMapOf<String, ByteArray>(); var expanded = 0L
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val e = zip.nextEntry ?: break
            require(!e.isDirectory && e.name.matches(Regex("(snapshot\\.json|documents/[A-Za-z0-9.-]{1,64}\\.pdf)")) && e.name !in files && files.size < 20000) { "Archive invalide." }
            val data = ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) {
                val count = zip.read(buffer); if (count < 0) break
                expanded += count; require(expanded <= 256L * 1024 * 1024) { "Archive décompressée trop volumineuse." }
                data.write(buffer, 0, count)
            }
            files[e.name] = data.toByteArray(); zip.closeEntry()
        }
    }
    return files
}
