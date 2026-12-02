package fr.carnetsante.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.*
import java.io.*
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
    fun zip(state: Snapshot, selection: Selection, documents: Map<String, ByteArray>): ByteArray {
        val selected = state.select(selection); val docIds = selected.flatMap { it.attachmentIds }.toSet()
        val files = mutableMapOf("dossier.fhir.json" to Fhir.export(state, selection, documents).toString().toByteArray())
        docIds.forEach { id -> files["documents/$id.pdf"] = documents.getValue(id) }
        csv(state, selection).forEach { (name, content) -> files["tableaux/$name"] = content.toByteArray() }
        files["manifest.json"] = buildJsonObject { put("format", "CarnetSante-exchange"); put("version", 1); put("fhirVersion", "4.0.1"); put("profileId", selection.profileId); putJsonObject("sha256") { files.forEach { (name, bytes) -> put(name, Crypto.sha256(bytes)) } } }.toString().toByteArray()
        return zipFiles(files)
    }
}
data class RestoredArchive(val snapshot: Snapshot, val documents: Map<String, ByteArray>)
object Archives {
    private val magic = "CSBK0001".toByteArray()
    const val MAX_ARCHIVE = 128 * 1024 * 1024
    fun backup(snapshot: Snapshot, documents: Map<String, ByteArray>, password: CharArray): ByteArray {
        require(password.size >= 12) { "Utilisez une phrase secrète d'au moins 12 caractères." }
        validateDocuments(snapshot, documents)
        val files = mutableMapOf("snapshot.json" to json.encodeToString(snapshot).toByteArray())
        snapshot.documents.forEach { files["documents/${it.id}.pdf"] = documents.getValue(it.id) }
        val zipped = zipFiles(files); require(zipped.size <= MAX_ARCHIVE)
        val salt = Crypto.randomBytes(16); val key = Crypto.passwordKey(password, salt)
        return try { magic + salt + Crypto.encrypt(key, zipped, "CSBK0001:${salt.joinToString("") { "%02x".format(it) }}") } finally { key.fill(0); zipped.fill(0) }
    }
    fun restore(bytes: ByteArray, password: CharArray): RestoredArchive {
        require(bytes.size in 52..(MAX_ARCHIVE + 52) && bytes.copyOfRange(0, 8).contentEquals(magic)) { "Sauvegarde invalide ou version incompatible." }
        val salt = bytes.copyOfRange(8, 24); val key = Crypto.passwordKey(password, salt)
        val plain = try { Crypto.decrypt(key, bytes.copyOfRange(24, bytes.size), "CSBK0001:${salt.joinToString("") { "%02x".format(it) }}") } finally { key.fill(0) }
        try {
            val files = unzipFiles(plain)
            val snapshot = json.decodeFromString<Snapshot>(files.remove("snapshot.json")?.decodeToString() ?: error("Manifeste manquant.")).validate()
            val documents = snapshot.documents.associate { d -> d.id to (files.remove("documents/${d.id}.pdf") ?: error("Pièce jointe manquante.")) }
            require(files.isEmpty()) { "Fichiers inattendus dans la sauvegarde." }
            validateDocuments(snapshot, documents)
            return RestoredArchive(snapshot, documents)
        } finally { plain.fill(0) }
    }
    private fun validateDocuments(snapshot: Snapshot, documents: Map<String, ByteArray>) {
        snapshot.validate()
        require(snapshot.documents.sumOf { it.size } <= 256L * 1024 * 1024) { "Sauvegarde limitée à 256 Mio décompressés." }
        snapshot.documents.forEach { d ->
            val bytes = documents[d.id] ?: throw IllegalArgumentException("Pièce jointe absente.")
            require(bytes.size.toLong() == d.size && Crypto.sha256(bytes) == d.sha256) { "Pièce jointe corrompue." }
            checkPdf(bytes)
        }
    }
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
