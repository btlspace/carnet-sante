package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** Regression tests of the review of 2026-12-16, lot « coffre, import, export, sauvegarde » (B2, B9, B11, B23). */
class VaultBackupReviewTest {
    private val parent = Profile("parent", "Alice Martin")
    private fun pdf(size: Int, seed: Int): ByteArray { val random = java.util.Random(seed.toLong()); return ByteArray(size).also { random.nextBytes(it); "%PDF-".toByteArray().copyInto(it) } }
    private fun document(id: String, bytes: ByteArray, name: String = "$id.pdf") = Document(id, "parent", name, Crypto.sha256(bytes), bytes.size.toLong())
    private val raw = """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Alice"}]}},{"resource":{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Poids"},"subject":{"reference":"Patient/p"},"valueQuantity":{"value":70,"unit":"kg"}}}]}"""

    // B2 — « Remplacer les versions différentes » keeps a PDF added by hand to an imported record.
    @Test fun replacingAnImportedRecordKeepsItsManualPdf() {
        val first = Fhir.apply(Snapshot(profiles = listOf(parent)), Fhir.preview(raw), mapOf("Patient/p" to "parent"))
        val manual = pdf(2_000, 1); val doc = document("manual", manual)
        val imported = first.entries.single()
        val withPdf = first.putEntry(imported, listOf(doc))
        val replaced = Fhir.apply(withPdf, Fhir.preview(raw.replace("70", "71")), mapOf("Patient/p" to "parent"), replaceConflicts = true)
        val record = replaced.entries.single()
        assertEquals(listOf("manual"), record.attachmentIds)
        // Deleting another record no longer takes the PDF with it.
        val other = Entry(id = "other", profileId = "parent", category = Category.MEASURE, title = "Taille", resource = buildJsonObject { put("resourceType", "Observation") })
        val after = replaced.putEntry(other).deleteEntry("other")
        assertEquals(listOf("manual"), after.documents.map { it.id })
    }

    // B2 — the same for a Health Connect measure updated by a sync.
    @Test fun healthConnectUpdateKeepsTheManualPdf() {
        fun hc(id: String, value: Int) = Entry(id = id, profileId = "parent", category = Category.MEASURE, title = "Poids", date = "2026-11-17", source = Source.HEALTH_CONNECT,
            sourceKey = "r1", healthType = "Weight", resource = buildJsonObject { put("resourceType", "Observation"); put("value", value) })
        val doc = document("scan", pdf(1_000, 2))
        val state = Snapshot(profiles = listOf(parent), entries = listOf(hc("e1", 70).copy(attachmentIds = listOf("scan"))), documents = listOf(doc)).validate()
        val next = SyncPolicy.upsertAll(state, "parent", listOf(hc("tmp", 71))).validate()
        val updated = next.entries.single { it.id == "e1" }
        assertEquals(71, updated.resource["value"]!!.jsonPrimitive.int)
        assertEquals(listOf("scan"), updated.attachmentIds)
    }

    // B9 — a missing or damaged file stops the backup with its name and record, and the file written stays unrestorable.
    @Test fun backupNamesTheDocumentThatFails() {
        val good = pdf(3_000, 3); val bad = pdf(3_000, 4)
        val record = Entry(id = "r", profileId = "parent", category = Category.EXAM, title = "Radio du genou", resource = buildJsonObject { put("resourceType", "Observation") }, attachmentIds = listOf("good", "bad"))
        val state = Snapshot(profiles = listOf(parent), entries = listOf(record), documents = listOf(document("good", good), document("bad", bad, "Compte rendu.pdf")))
        val out = ByteArrayOutputStream()
        val error = assertFailsWith<BackupDocumentError> {
            Archives.backup(state, { d -> if (d.id == "bad") throw java.io.FileNotFoundException("documents/bad.enc") else good.copyOf() }, "correct horse battery".toCharArray(), out)
        }
        assertEquals("bad", error.document.id)
        assertTrue(error.message!!.contains("« Compte rendu.pdf »") && error.message!!.contains("Radio du genou"), error.message)
        // Read, but not the PDF it should be (a piece received by a share that was never checked).
        val notPdf = assertFailsWith<BackupDocumentError> { Archives.backup(state, { d -> if (d.id == "bad") bad.copyOf().also { it[0] = 'x'.code.toByte() } else good.copyOf() }, "correct horse battery".toCharArray(), ByteArrayOutputStream()) }
        assertEquals("bad", notPdf.document.id)
        assertFailsWith<Exception> { Archives.restore(ByteArrayInputStream(out.toByteArray()), "correct horse battery".toCharArray()) { _, _ -> } }
    }

    // B9 (board ReglagesSauvegardeDocument) — « Sauvegarder sans ce document »: the backup leaves the unreadable PDF out, with the
    // reference to it, keeps everything else, and its restore says which document is missing.
    @Test fun backupWithoutTheUnreadableDocumentNamesItAtRestore() {
        val good = pdf(3_000, 3)
        val record = Entry(id = "r", profileId = "parent", category = Category.EXAM, title = "Radio du genou", resource = buildJsonObject { put("resourceType", "Observation") },
            attachmentIds = listOf("good", "bad"), attachmentReferences = mapOf("ref-bad" to "bad", "ref-good" to "good"))
        val state = Snapshot(profiles = listOf(parent), entries = listOf(record), documents = listOf(document("good", good), document("bad", pdf(3_000, 4), "Compte rendu.pdf"))).validate()
        val out = ByteArrayOutputStream()
        Archives.backup(state, { d -> if (d.id == "bad") throw java.io.FileNotFoundException("documents/bad.enc") else good.copyOf() }, "correct horse battery".toCharArray(), out, skip = setOf("bad"))
        var missing = emptyList<MissingDocument>()
        val restored = mutableMapOf<String, ByteArray>()
        val snapshot = Archives.restore(ByteArrayInputStream(out.toByteArray()), "correct horse battery".toCharArray(), onMissing = { missing = it }) { d, b -> restored[d.id] = b.copyOf() }
        assertEquals(listOf(MissingDocument("Compte rendu.pdf", "« Radio du genou », Alice Martin")), missing)
        assertEquals(listOf("good"), snapshot.documents.map { it.id })
        assertEquals(listOf("good"), snapshot.entries.single().attachmentIds)
        assertEquals(mapOf("ref-good" to "good"), snapshot.entries.single().attachmentReferences)
        assertContentEquals(good, restored.getValue("good"))
        // A backup that skips nothing has no trace, and an older reader (plain decode) still reads a manifest with the trace.
        val plain = ByteArrayOutputStream()
        Archives.backup(state.copy(documents = state.documents.filter { it.id == "good" }, entries = listOf(record.copy(attachmentIds = listOf("good"), attachmentReferences = emptyMap()))),
            { good.copyOf() }, "correct horse battery".toCharArray(), plain)
        var called = false
        Archives.restore(ByteArrayInputStream(plain.toByteArray()), "correct horse battery".toCharArray(), onMissing = { called = true }) { _, _ -> }
        assertFalse(called)
        val withTrace = JsonObject(json.encodeToJsonElement(state).jsonObject + ("missingDocuments" to json.encodeToJsonElement(missing))).toString()
        assertEquals(state.entries, Archives.decodeSnapshot(withTrace).entries)
    }

    // The full backup keeps the app's settings (theme, lock, units, reminders): given back at its restore, ignored by an older reader.
    @Test fun backupCarriesTheAppSettings() {
        val state = Snapshot(profiles = listOf(parent)).validate()
        val settings = AppSettings(theme = "DARK", lockDelaySeconds = 300, allowScreenshots = true, glucoseUnit = "MMOL_L", pressureUnit = "CMHG",
            followUp = false, appointmentEve = true, appointmentBefore = false, appointmentDetails = true)
        val out = ByteArrayOutputStream()
        Archives.backup(state, { ByteArray(0) }, "correct horse battery".toCharArray(), out, settings = settings)
        var read: AppSettings? = null
        var missing = false
        val snapshot = Archives.restore(ByteArrayInputStream(out.toByteArray()), "correct horse battery".toCharArray(), onMissing = { missing = true }, onSettings = { read = it }) { _, _ -> }
        assertEquals(settings, read)
        assertFalse(missing)
        assertEquals(state.profiles, snapshot.profiles)
        // A backup made without settings (an older app) gives none: the phone keeps its own.
        val plain = ByteArrayOutputStream()
        Archives.backup(state, { ByteArray(0) }, "correct horse battery".toCharArray(), plain)
        var called = false
        Archives.restore(ByteArrayInputStream(plain.toByteArray()), "correct horse battery".toCharArray(), onSettings = { called = true }) { _, _ -> }
        assertFalse(called)
        // An older reader decodes the snapshot of a manifest carrying the settings; a newer setting unknown here is skipped.
        val manifest = JsonObject(json.encodeToJsonElement(state).jsonObject + ("appSettings" to buildJsonObject { put("theme", "LIGHT"); put("future", 1) })).toString()
        assertEquals(state.profiles, Archives.decodeSnapshot(manifest).profiles)
        // Written by a newer app with a setting unknown here: the known ones still come back.
        val newer = ByteArrayOutputStream()
        val frames = FrameOutputStream(newer, "correct horse battery".toCharArray())
        java.util.zip.ZipOutputStream(frames).apply { putNextEntry(java.util.zip.ZipEntry("snapshot.json")); write(manifest.toByteArray()); closeEntry(); finish() }
        frames.finish(); frames.close()
        var fromNewer: AppSettings? = null
        Archives.restore(ByteArrayInputStream(newer.toByteArray()), "correct horse battery".toCharArray(), onSettings = { fromNewer = it }) { _, _ -> }
        assertEquals(AppSettings(theme = "LIGHT"), fromNewer)
    }

    // B11 — the exchange ZIP and the FHIR file are written one PDF at a time, with the same content as before.
    @Test fun exportsAreStreamedOnePdfAtATime() {
        val pdfs = (1..3).associate { "d$it" to pdf(300_000, it) }
        val record = Entry(id = "r", profileId = "parent", category = Category.DOCUMENT, title = "Comptes rendus", date = "2026-11-17",
            resource = buildJsonObject { put("resourceType", "DocumentReference"); put("status", "current") }, attachmentIds = pdfs.keys.toList())
        val state = Snapshot(profiles = listOf(parent), entries = listOf(record), documents = pdfs.map { (id, b) -> document(id, b) }).validate()
        // Each PDF handed out is wiped before the next one is asked for: never two in clear at once.
        val handed = mutableListOf<ByteArray>()
        val reader = { id: String -> assertTrue(handed.all { b -> b.all { it == 0.toByte() } }, "a PDF was still in clear"); pdfs.getValue(id).copyOf().also { handed += it } }
        val zipped = ByteArrayOutputStream().also { Exports.zipTo(state, Selection("parent"), reader, it) }.toByteArray()
        assertEquals(6, handed.size)                    // three in the bundle, three as files
        val files = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipped)).use { z -> while (true) { val e = z.nextEntry ?: break; files[e.name] = z.readBytes() } }
        assertEquals(listOf("dossier.fhir.json", "documents/d1.pdf", "documents/d2.pdf", "documents/d3.pdf"), files.keys.filter { !it.startsWith("tableaux/") && it != "manifest.json" })
        assertEquals("manifest.json", files.keys.last())
        pdfs.forEach { (id, b) -> assertContentEquals(b, files.getValue("documents/$id.pdf")) }
        val manifest = Json.parseToJsonElement(files.getValue("manifest.json").decodeToString()).jsonObject["sha256"]!!.jsonObject
        files.filterKeys { it != "manifest.json" }.forEach { (name, bytes) -> assertEquals(Crypto.sha256(bytes), manifest[name]!!.jsonPrimitive.content, name) }
        // The streamed bundle is the bundle of Fhir.export, Base64 PDFs included (the Provenance time apart).
        fun withoutTimes(text: String) = text.replace(Regex("\"recorded\":\"[^\"]*\""), "")
        val streamed = files.getValue("dossier.fhir.json").decodeToString()
        assertEquals(withoutTimes(Fhir.export(state, Selection("parent"), pdfs).toString()), withoutTimes(streamed))
        val json = ByteArrayOutputStream().also { Exports.writeFhir(state, Selection("parent"), { id -> pdfs.getValue(id).copyOf() }, it) }.toString(Charsets.UTF_8)
        assertEquals(withoutTimes(streamed), withoutTimes(json))
        val binaries = Fhir.preview(json).binaries.values
        pdfs.values.forEach { p -> assertTrue(binaries.any { it.contentEquals(p) }) }
    }

    // B23 — a backup written by a newer version: unknown fields are skipped, an unknown value gets a clear message.
    @Test fun backupOfANewerVersionIsReadOrExplained() {
        val bytes = pdf(1_000, 5)
        val state = Snapshot(profiles = listOf(parent), documents = listOf(document("d", bytes)))
        val text = json.encodeToString(state)
        val newer = text.replace("\"name\":\"Alice Martin\"", "\"name\":\"Alice Martin\",\"pronouns\":\"elle\"")
        assertNotEquals(text, newer)
        assertEquals(state, Archives.decodeSnapshot(newer))
        val unknownCategory = json.encodeToString(state.copy(entries = listOf(Entry(id = "e", profileId = "parent", category = Category.MEASURE, title = "x", resource = buildJsonObject { put("resourceType", "Observation") }))))
            .replace("\"MEASURE\"", "\"TELEPORTATION\"")
        assertEquals(Archives.NEWER_VERSION, assertFailsWith<IllegalArgumentException> { Archives.decodeSnapshot(unknownCategory) }.message)
    }

    // B23 — an unreadable row of the vault is set aside, with what depends on it, and its PDFs are kept for it.
    @Test fun unreadableRowsAreSetAsideNotFatal() {
        val scan = document("scan", pdf(1_000, 6)); val kept = document("kept", pdf(1_000, 7))
        val good = Entry(id = "good", profileId = "parent", category = Category.EXAM, title = "Radio", resource = buildJsonObject { put("resourceType", "Observation") }, attachmentIds = listOf("kept"))
        val other = Entry(id = "other", profileId = "parent", category = Category.EXAM, title = "Écho", resource = buildJsonObject { put("resourceType", "Observation") }, related = listOf("broken"))
        val broken = """{"id":"broken","profileId":"parent","category":"TELEPORTATION","title":"?","resource":{},"attachmentIds":["scan"]}"""
        val orphan = Entry(id = "orphan", profileId = "ghost", category = Category.EXAM, title = "Ailleurs", resource = buildJsonObject { put("resourceType", "Observation") })
        val result = VaultRead.read(VaultRead.Rows(
            profiles = listOf(json.encodeToString(parent), "{not json"),
            entries = listOf(json.encodeToString(good), json.encodeToString(other), broken, json.encodeToString(orphan)),
            documents = listOf(json.encodeToString(scan), json.encodeToString(kept)),
            links = listOf(Link("nowhere", "good")),
        ))
        assertEquals(listOf("good", "other"), result.snapshot.entries.map { it.id })
        assertEquals(emptyList(), result.snapshot.entries.single { it.id == "other" }.related)
        assertTrue(result.snapshot.links.isEmpty())
        assertEquals(3, result.setAside)                // the profile, the broken record, the record of the unknown profile
        assertEquals(setOf("scan"), result.reserved)
        // Deleting the record that uses « kept » drops it as before; « scan » stays for the record set aside.
        val next = VaultRead.keepReserved(result.snapshot, result.snapshot.deleteEntry("good"), result.reserved)
        assertEquals(listOf("scan"), next.documents.map { it.id })
        assertTrue(VaultRead.asideMessage(3).startsWith("3 éléments"))
    }

    // B23 (review of #33) — a PDF shared by a readable record and one set aside stays reserved; a document row left out is listed.
    @Test fun documentsOfRowsSetAsideAreNeverOrphans() {
        val shared = document("shared", pdf(1_000, 8))
        val readable = Entry(id = "readable", profileId = "parent", category = Category.EXAM, title = "Radio", resource = buildJsonObject { put("resourceType", "Observation") }, attachmentIds = listOf("shared"))
        val broken = """{"id":"broken","profileId":"parent","category":"TELEPORTATION","title":"?","resource":{},"attachmentIds":["shared"]}"""
        val result = VaultRead.read(VaultRead.Rows(
            profiles = listOf(json.encodeToString(parent)),
            entries = listOf(json.encodeToString(readable), broken),
            documents = listOf(json.encodeToString(shared), "{damaged"),
            documentIds = listOf("shared", "damaged-row"),
        ))
        assertEquals(setOf("shared"), result.reserved)
        assertEquals(setOf("damaged-row"), result.asideDocuments)
        val next = VaultRead.keepReserved(result.snapshot, result.snapshot.deleteEntry("readable"), result.reserved)
        assertEquals(listOf("shared"), next.documents.map { it.id })
    }

    // B23 (review of #33) — an unreadable settings part is kept as stored while the other part changes.
    @Test fun unreadableSettingsPartIsKept() {
        val result = VaultRead.read(VaultRead.Rows(profiles = listOf(json.encodeToString(parent)), sync = json.encodeToString(SyncConfig(profileId = "parent")), deletes = "[{broken"))
        assertEquals("parent", result.snapshot.sync.profileId)
        assertEquals("[{broken", result.keptDeletes); assertNull(result.keptSync); assertEquals(1, result.setAside)
        val encode = { d: List<PendingDelete> -> json.encodeToString(d) }
        assertEquals("[{broken", VaultRead.settingsPayload(result.keptDeletes, result.snapshot.pendingDeletes, emptyList(), encode))
        val queued = listOf(PendingDelete("parent", "Weight", "x"))
        assertEquals(encode(queued), VaultRead.settingsPayload(result.keptDeletes, queued, emptyList(), encode))
        assertTrue(VaultRead.backupRefused(1).startsWith("Sauvegarde impossible"))
    }
}
