package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*
import kotlinx.serialization.json.JsonPrimitive

/** The file store in memory, with the contract of [ShareTransport] (a depth-1 listing, like WebDAV); counts the reads and listings. */
open class MemoryTransport : ShareTransport {
    val files = HashMap<String, ByteArray>()
    val reads = ArrayList<String>()
    val listings = ArrayList<String>()

    override fun put(path: String, bytes: ByteArray, overwrite: Boolean) {
        val old = files[path]
        if (old != null && !overwrite) { check(old.contentEquals(bytes)) { "Ce paquet existe déjà sur le stockage." }; return }
        files[path] = bytes.copyOf()
    }

    override fun get(path: String): ByteArray? { reads += path; return files[path]?.copyOf() }
    override fun list(prefix: String): List<String> {
        listings += prefix
        return files.keys.filter { it.startsWith(prefix) }.map { path ->
            val rest = path.removePrefix(prefix)
            if ('/' in rest) prefix + rest.substringBefore('/') + "/" else path
        }.distinct().sorted()
    }
    override fun delete(path: String) {
        if (path.endsWith('/')) files.keys.removeAll { it.startsWith(path) } else files.remove(path)
    }
}

class ShareEngineTest {
    private var time = 1_765_000_000_000L
    private val key = Crypto.randomKey()
    private val store = MemoryTransport()
    private val pdf1 = "%PDF-1.7 compte-rendu".toByteArray()
    private val pdf2 = "%PDF-1.7 radio du genou".toByteArray()
    private val d1 = Document("d1", "a", "compte-rendu.pdf", Crypto.sha256(pdf1), pdf1.size.toLong())
    private val d2 = Document("d2", "a", "radio.pdf", Crypto.sha256(pdf2), pdf2.size.toLong())
    private val base = Snapshot(profiles = listOf(Profile("a", "Sam"), Profile("o", "Autre")))

    private fun record(id: String, title: String, attachments: List<String> = emptyList()) =
        Clinical.create("a", ClinicalInput(Category.CONSULTATION, title, "2026-11-10")).copy(id = id, attachmentIds = attachments)

    /** One phone of the space: its vault, its PDFs by hash, its metadata and clock. */
    private inner class Phone(device: String, var state: Snapshot, transport: ShareTransport = store) {
        val clock = ShareClock(device, now = { time++ })
        val engine = ShareEngine(transport, key)
        val pdfs = HashMap<String, ByteArray>()
        lateinit var meta: ShareMeta
        fun start() { meta = engine.start(state, "a", clock.device, clock) { pdfs.getValue(it.sha256) } }
        // As the runner does: the joined phone writes its journal at once.
        fun join(space: String) = keep(engine.join(state, space, "a", clock.device, clock)).also { engine.publish(meta) }
        fun edit(change: (Snapshot) -> Snapshot) { val next = change(state).validate(); meta = ShareDiff.record(state, next, meta, clock); state = next }
        fun push() { meta = engine.push(meta, state) { pdfs.getValue(it.sha256) } }
        fun pull() = keep(engine.pull(state, meta, clock) { it in pdfs })
        fun keep(p: Pulled) = p.also { state = it.result.state; meta = it.result.meta; it.pieces.forEach { (id, bytes) -> pdfs[state.documents.single { d -> d.id == id }.sha256] = bytes } }
        fun rows() = ShareRows.of(state, "a")
    }

    private fun phoneA(state: Snapshot = base) = Phone("aaaaaaaaaaaaaaaa", state).also { it.pdfs[d1.sha256] = pdf1; it.pdfs[d2.sha256] = pdf2 }
    private fun packet(device: String, n: Long) = "paquets/$device/" + n.toString().padStart(12, '0')
    private fun journal(device: String, space: String) = ShareCrypto.openJournal(key, space, device, store.files.getValue("journal-$device"))
    private fun rewriteJournal(device: String, space: String, change: (ShareJournal) -> ShareJournal) {
        store.files["journal-$device"] = ShareCrypto.sealJournal(key, change(journal(device, space)))
    }

    @Test fun twoPhonesExchangeAnEntryAndItsPdf() {
        val a = phoneA(base.copy(documents = listOf(d1)))
        a.start()
        a.edit { it.copy(documents = it.documents + d2, entries = it.entries + record("e1", "Radio", listOf("d2"))) }
        a.push()
        assertTrue(a.meta.pending.isEmpty()); assertEquals(2, a.meta.nextPacket)
        assertEquals(listOf(1L), journal("aaaaaaaaaaaaaaaa", a.meta.space).packets.map { it.number })

        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot(profiles = listOf(Profile("z", "Moi"))))
        val joined = b.join(a.meta.space)
        assertEquals(a.rows(), b.rows())
        assertEquals("Sam", b.state.profiles.single { it.id == "a" }.name)
        assertEquals(listOf("d2"), b.state.entries.single { it.id == "e1" }.attachmentIds)
        assertContentEquals(pdf1, joined.pieces.getValue("d1")); assertContentEquals(pdf2, joined.pieces.getValue("d2"))
        assertEquals(Triple(a.meta.space, "a", "bbbbbbbbbbbbbbbb"), Triple(b.meta.space, b.meta.profileId, b.meta.device))
        assertEquals(mapOf("aaaaaaaaaaaaaaaa" to 1L), b.meta.applied)
        assertEquals(a.meta.stamps, b.meta.stamps)
        assertEquals("Moi", b.state.profiles.single { it.id == "z" }.name)
    }

    @Test fun startStampsEveryFieldAndWritesTheCheckpoint() {
        val a = phoneA(base.copy(documents = listOf(d1), entries = listOf(record("e1", "Visite", listOf("d1")))))
        a.start()
        val rows = ShareRows.of(a.state, "a")
        assertEquals(rows.flatMap { (k, f) -> f.keys.map { "$k#$it" } }.toSet(), a.meta.stamps.keys)
        assertTrue(a.meta.stamps.values.all { it.prev.isEmpty() })
        assertEquals(a.meta.stamps.size, a.meta.stamps.values.map { it.at }.toSet().size)
        assertEquals(rows.keys.map { it.toString() }.associateWith { "aaaaaaaaaaaaaaaa" }, a.meta.creators)
        assertTrue(a.meta.pending.isEmpty()); assertEquals(1, a.meta.nextPacket)
        assertEquals(a.clock.latest.toString(), a.meta.clock)
        assertEquals(setOf("archive", "journal-aaaaaaaaaaaaaaaa", "documents-aaaaaaaaaaaaaaaa-1"), store.files.keys)
        val checkpoint = ShareCrypto.openArchive(key, a.meta.space, store.files.getValue("archive"))
        assertEquals("a", checkpoint.profileId); assertEquals(a.meta.stamps, checkpoint.stamps)
        assertEquals(setOf(d1.sha256), ShareCrypto.openDocuments(key, a.meta.space, "documents-aaaaaaaaaaaaaaaa-1", store.files.getValue("documents-aaaaaaaaaaaaaaaa-1")).keys)
    }

    @Test fun joinWithoutCheckpointStartsEmpty() {
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot())
        val pulled = b.join("space")
        assertEquals(ShareMeta("space", "a", "bbbbbbbbbbbbbbbb"), pulled.result.meta)
        assertTrue(pulled.pieces.isEmpty()); assertTrue(b.rows().isEmpty())
    }

    @Test fun pullIsIdempotentAndStopsAtGap() {
        val a = phoneA()
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot())
        b.join(a.meta.space)
        listOf("e1", "e2", "e3").forEach { id -> a.edit { it.copy(entries = it.entries + record(id, "Visite $id")) }; a.push() }
        val whole = store.files.getValue("journal-aaaaaaaaaaaaaaaa")
        rewriteJournal("aaaaaaaaaaaaaaaa", a.meta.space) { j -> j.copy(packets = j.packets.filter { it.number != 2L }) }

        assertEquals(listOf("journal-aaaaaaaaaaaaaaaa"), b.pull().unreadable)
        assertEquals(listOf("e1"), b.state.entries.map { it.id })
        assertEquals(1L, b.meta.applied["aaaaaaaaaaaaaaaa"])
        val (state, meta) = b.state to b.meta
        b.pull()
        assertEquals(state, b.state); assertEquals(meta, b.meta)

        store.files["journal-aaaaaaaaaaaaaaaa"] = whole
        assertTrue(b.pull().unreadable.isEmpty())
        assertEquals(listOf("e1", "e2", "e3"), b.state.entries.map { it.id })
        assertEquals(3L, b.meta.applied["aaaaaaaaaaaaaaaa"])
        assertEquals(a.rows(), b.rows())
    }

    @Test fun pullIgnoresItsOwnPacketsAndForeignPaths() {
        val a = phoneA()
        a.start()
        a.edit { it.copy(entries = it.entries + record("e1", "Visite")) }
        a.push()
        store.files["paquets/aaaaaaaaaaaaaaaa/notes.txt"] = byteArrayOf(1)
        store.files["paquets/AAAA/000000000001"] = byteArrayOf(1)
        val (state, meta) = a.state to a.meta
        a.pull()
        assertEquals(state, a.state); assertEquals(meta.applied, a.meta.applied)
        assertTrue(a.meta.quarantine.isEmpty())
    }

    @Test fun pullMergesEveryDeviceInStampOrder() {
        val a = phoneA()
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        val c = Phone("cccccccccccccccc", Snapshot()); c.join(a.meta.space)
        // C creates e1, B (having received it) edits it: B's packet is listed first but must be merged after C's.
        c.edit { it.copy(entries = it.entries + record("e1", "Visite")) }; c.push()
        b.pull()
        b.edit { s -> s.copy(entries = s.entries.map { it.copy(notes = "RAS") }) }; b.push()
        a.pull()
        assertEquals("RAS", a.state.entries.single().notes)
        assertTrue(a.meta.parked.isEmpty())
        assertEquals(mapOf("bbbbbbbbbbbbbbbb" to 1L, "cccccccccccccccc" to 1L), a.meta.applied)
    }

    // Found by ShareConvergenceTest: the checkpoint left out the shared cards no record cited, so a phone joining later never had them.
    @Test fun checkpointCarriesTheSharedCardsNoRecordCites() {
        val card = DirectoryItem("m2", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405")
        val a = phoneA(base.copy(entries = listOf(record("e1", "Visite").copy(practitioner = "Dr Martin")), directory = listOf(card)))
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        a.edit { s -> s.copy(entries = s.entries.map { it.copy(practitioner = "") }) }; a.push()   // no record cites the card now
        b.pull()
        a.engine.checkpoint(a.state, a.meta) { a.pdfs.getValue(it.sha256) }
        val c = Phone("cccccccccccccccc", Snapshot()); c.join(a.meta.space)
        b.edit { s -> s.copy(entries = s.entries.map { it.copy(practitioner = "Dr Martin") }) }; b.push()   // cited again
        a.pull(); c.pull()
        assertEquals(a.rows(), b.rows()); assertEquals(a.rows(), c.rows())
        assertEquals("0102030405", c.state.directory.single { it.id == "m2" }.phone)
    }

    @Test fun piecesAreUploadedBeforeThePacket() {
        var down = false
        val failing = object : MemoryTransport() {
            override fun put(path: String, bytes: ByteArray, overwrite: Boolean) {
                check(!(down && path.startsWith("journal-"))) { "Réseau indisponible." }
                super.put(path, bytes, overwrite)
            }
        }
        val a = Phone("aaaaaaaaaaaaaaaa", base, failing).also { it.pdfs[d2.sha256] = pdf2 }
        a.start()
        val before = failing.files.getValue("journal-aaaaaaaaaaaaaaaa")
        down = true
        a.edit { it.copy(documents = it.documents + d2) }
        val pending = a.meta
        assertFailsWith<IllegalStateException> { a.push() }
        assertEquals(pending, a.meta)
        assertNotNull(failing.files["documents-aaaaaaaaaaaaaaaa-1"])
        assertContentEquals(before, failing.files.getValue("journal-aaaaaaaaaaaaaaaa"))
    }

    @Test fun pushWithNothingPendingChangesNothing() {
        val a = phoneA()
        a.start()
        val before = a.meta to store.files.keys.toSet()
        a.push()
        assertEquals(before, a.meta to store.files.keys.toSet())
    }

    @Test fun pullDownloadsEveryMissingPiece() {
        val a = phoneA()
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        a.edit { it.copy(documents = it.documents + d1 + d2) }; a.push()
        b.pdfs[d1.sha256] = pdf1
        store.reads.clear()
        val pulled = b.pull()
        // Both PDFs sit in one documents file, read once.
        assertEquals(listOf("documents-aaaaaaaaaaaaaaaa-1"), store.reads.filter { it.startsWith("documents-") || it.startsWith("pieces/") })
        assertEquals(setOf("d2"), pulled.pieces.keys); assertContentEquals(pdf2, pulled.pieces.getValue("d2"))
    }

    @Test fun restoredDocumentSendsItsPiece() {
        val a = phoneA()
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        a.edit { it.copy(documents = it.documents + d2) }
        a.edit { s -> s.copy(documents = s.documents.filter { it.id != "d2" }) }; a.push()
        b.pull()
        a.edit { it.copy(documents = it.documents + d2) }; a.push()   // the undo: create ops whose prev is the tombstone's at
        val pulled = b.pull()
        assertContentEquals(pdf2, pulled.pieces.getValue("d2"))
        assertEquals(a.rows(), b.rows())
    }

    @Test fun missingPieceFailsThePull() {
        val a = phoneA()
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        a.edit { it.copy(documents = it.documents + d2) }; a.push()
        store.files.remove("documents-aaaaaaaaaaaaaaaa-1")
        val (state, meta) = b.state to b.meta
        assertEquals("Pièce jointe absente du stockage.", assertFailsWith<IllegalStateException> { b.pull() }.message)
        assertEquals(state, b.state); assertEquals(meta, b.meta)
    }

    @Test fun checkpointKeepsQuarantineForJoiners() {
        val a = phoneA(); a.start()
        val refused = ShareOp("ENTRY/q", ShareRows.ENTRY_FIELD, JsonPrimitive("pas une fiche"), Hlc(1, 0, "cccccccccccccccc").toString())
        a.meta = a.meta.copy(quarantine = listOf(refused))
        a.engine.checkpoint(a.state, a.meta) { a.pdfs.getValue(it.sha256) }
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        assertEquals(listOf(refused), b.meta.quarantine)
    }

    @Test fun checkpointThenJoinEqualsReplay() {
        val a = phoneA(base.copy(documents = listOf(d1)))
        a.start()
        val replay = Phone("cccccccccccccccc", Snapshot()); replay.join(a.meta.space)
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        a.edit { it.copy(entries = it.entries + record("e1", "Visite") + record("e2", "Bilan")) }; a.push()
        b.pull()
        b.edit { s -> s.copy(entries = s.entries.map { if (it.id == "e1") it.copy(notes = "RAS") else it }) }; b.push()
        a.edit { s -> s.copy(entries = s.entries.filter { it.id != "e2" }) }; a.push()
        a.pull()
        a.engine.checkpoint(a.state, a.meta) { a.pdfs.getValue(it.sha256) }
        a.edit { it.copy(documents = it.documents + d2, entries = it.entries + record("e3", "Radio", listOf("d2"))) }; a.push()

        val late = Phone("dddddddddddddddd", Snapshot()); late.join(a.meta.space)
        replay.pull()
        assertEquals(replay.rows(), late.rows())
        assertEquals(replay.meta.stamps, late.meta.stamps)
        assertEquals(replay.meta.tombstones, late.meta.tombstones)
        assertEquals(replay.meta.applied, late.meta.applied)
        assertEquals(a.rows(), late.rows())
        assertEquals(setOf(d1.sha256, d2.sha256), late.pdfs.keys)
    }

    @Test fun existingPacketWithOtherBytesIsRefused() {
        store.put("paquets/x", byteArrayOf(1, 2), overwrite = false)
        store.put("paquets/x", byteArrayOf(1, 2), overwrite = false)
        assertEquals("Ce paquet existe déjà sur le stockage.", assertFailsWith<IllegalStateException> { store.put("paquets/x", byteArrayOf(3), overwrite = false) }.message)

        val a = phoneA()
        a.start()
        rewriteJournal("aaaaaaaaaaaaaaaa", a.meta.space) { it.copy(packets = listOf(JournalPacket(1, emptyList())), next = 2) }
        val again = Phone("aaaaaaaaaaaaaaaa", a.state).also { it.pdfs.putAll(a.pdfs); it.meta = a.meta }
        again.edit { it.copy(entries = it.entries + record("e1", "Visite")) }
        val pending = again.meta
        assertEquals("Ce paquet existe déjà sur le stockage.", assertFailsWith<IllegalStateException> { again.push() }.message)
        assertEquals(pending, again.meta)
    }

    @Test fun retryAfterALostReplyIsAccepted() {
        val a = phoneA()
        a.start()
        a.edit { it.copy(entries = it.entries + record("e1", "Visite")) }
        val pending = a.meta
        a.push()
        val sent = journal("aaaaaaaaaaaaaaaa", a.meta.space).packets
        // The reply was lost: the app, started again, still holds the pending ops and pushes them again.
        val again = Phone("aaaaaaaaaaaaaaaa", a.state).also { it.pdfs.putAll(a.pdfs); it.meta = pending }
        again.push()
        assertEquals(2, again.meta.nextPacket)
        assertEquals(sent, journal("aaaaaaaaaaaaaaaa", a.meta.space).packets)
    }

    @Test fun retryAfterALostReplyAndANewEditIsAccepted() {
        val a = phoneA()
        a.start()
        a.edit { it.copy(entries = it.entries + record("e1", "Visite")) }
        val lost = a.meta
        a.push()
        val first = journal("aaaaaaaaaaaaaaaa", a.meta.space).packets.single()
        a.meta = lost   // the reply was lost, then the user edits again before the next push
        a.edit { it.copy(entries = it.entries + record("e2", "Bilan")) }
        a.push()
        assertTrue(a.meta.pending.isEmpty()); assertEquals(3, a.meta.nextPacket)
        val sent = journal("aaaaaaaaaaaaaaaa", a.meta.space).packets
        assertEquals(first, sent[0])
        assertEquals(2L, sent[1].number); assertTrue(sent[1].ops.all { it.row == "ENTRY/e2" })
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        assertEquals(listOf("e1", "e2"), b.state.entries.map { it.id })
        assertEquals(a.rows(), b.rows())
    }

    @Test fun brokenDocumentsFileIsPackedAgain() {
        val a = phoneA(base.copy(documents = listOf(d1), entries = listOf(record("e1", "Visite", listOf("d1")))))
        a.start()
        val path = "documents-aaaaaaaaaaaaaaaa-1"
        store.files[path] = store.files.getValue(path).copyOf(10)                 // a cut copy
        // The next PDF added rewrites the last documents file: a broken one is written again with what it listed.
        val again = Phone("aaaaaaaaaaaaaaaa", a.state).also { it.pdfs.putAll(a.pdfs); it.meta = a.meta }
        again.edit { it.copy(documents = it.documents + d2) }
        again.push()
        val packed = ShareCrypto.openDocuments(key, a.meta.space, path, store.files.getValue(path))
        assertContentEquals(pdf1, packed.getValue(d1.sha256)); assertContentEquals(pdf2, packed.getValue(d2.sha256))
        // A documents file gone from the store is packed again at the next checkpoint.
        store.files.remove(path)
        Phone("aaaaaaaaaaaaaaaa", again.state).also { it.pdfs.putAll(a.pdfs); it.meta = again.meta }.let { it.engine.checkpoint(it.state, it.meta) { d -> a.pdfs.getValue(d.sha256) } }
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot())
        val joined = b.join(a.meta.space)
        assertContentEquals(pdf1, joined.pieces.getValue("d1")); assertContentEquals(pdf2, joined.pieces.getValue("d2"))
    }

    @Test fun checkpointUploadsMissingPieces() {
        val a = phoneA(base.copy(documents = listOf(d1)))
        a.start()
        a.edit { it.copy(documents = it.documents + d2) }   // not pushed yet
        a.engine.checkpoint(a.state, a.meta) { a.pdfs.getValue(it.sha256) }
        val packed = ShareCrypto.openDocuments(key, a.meta.space, "documents-aaaaaaaaaaaaaaaa-1", store.files.getValue("documents-aaaaaaaaaaaaaaaa-1"))
        assertEquals(setOf(d1.sha256, d2.sha256), packed.keys)
        val joined = Phone("bbbbbbbbbbbbbbbb", Snapshot()).join(a.meta.space)
        assertContentEquals(pdf2, joined.pieces.getValue("d2"))
    }

    @Test fun pullListsTheRootOnceAndReadsEachJournalOnce() {
        val a = phoneA()
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        listOf("e1", "e2").forEach { id -> a.edit { it.copy(entries = it.entries + record(id, "Visite $id")) }; a.push() }
        assertTrue(store.list("").none { it.endsWith("/") })   // no folder in format 2
        store.reads.clear(); store.listings.clear()
        b.pull()
        assertEquals(listOf(""), store.listings)
        assertEquals(listOf("journal-aaaaaaaaaaaaaaaa"), store.reads)
        assertEquals(listOf("e1", "e2"), b.state.entries.map { it.id })
    }

    @Test fun deletingARecordWithItsPdfWhileTheOtherEditsItConverges() {
        val a = phoneA(base.copy(documents = listOf(d1), entries = listOf(record("e1", "Visite", listOf("d1")))))
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        a.edit { it.deleteEntry("e1") }; a.pdfs.remove(d1.sha256)                  // the app also deletes the unused PDF's file
        assertTrue(a.state.documents.isEmpty())
        b.edit { it.putEntry(Clinical.revise(it.entries.single(), ClinicalInput(Category.CONSULTATION, "Visite", "2026-11-10", notes = "Revoir le compte-rendu"))) }
        a.push(); b.push()
        a.pull(); b.pull()
        assertEquals(a.rows(), b.rows())
        for (p in listOf(a, b)) {
            val e = p.state.entries.single { it.id == "e1" }
            assertEquals("Revoir le compte-rendu", e.notes); assertEquals(listOf("d1"), e.attachmentIds)
            assertEquals(listOf(d1), p.state.documents)
            assertTrue(p.meta.quarantine.isEmpty()); assertTrue(p.meta.parked.isEmpty())
        }
        assertContentEquals(pdf1, a.pdfs[d1.sha256])                               // downloaded again
    }

    @Test fun unreadableJournalIsAGapForThatDeviceOnly() {
        val a = phoneA()
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        val c = Phone("cccccccccccccccc", Snapshot()); c.join(a.meta.space)
        listOf("e1", "e2").forEach { id -> a.edit { it.copy(entries = it.entries + record(id, "Visite $id")) }; a.push() }
        c.edit { it.copy(entries = it.entries + record("e3", "Radio")) }; c.push()
        val good = store.files.getValue("journal-aaaaaaaaaaaaaaaa")
        store.files["journal-aaaaaaaaaaaaaaaa"] = good.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() }
        val pulled = b.pull()
        assertEquals(listOf("journal-aaaaaaaaaaaaaaaa"), pulled.unreadable)
        assertEquals(listOf("e3"), b.state.entries.map { it.id })
        assertEquals(mapOf("cccccccccccccccc" to 1L), b.meta.applied)
        assertTrue(b.meta.quarantine.isEmpty())
        store.files["journal-aaaaaaaaaaaaaaaa"] = good
        assertTrue(b.pull().unreadable.isEmpty())
        assertEquals(setOf("e1", "e2", "e3"), b.state.entries.map { it.id }.toSet())
        assertEquals(2L, b.meta.applied["aaaaaaaaaaaaaaaa"])
    }

    @Test fun pushNeverReplacesItsOwnUnreadableJournal() {
        val a = phoneA()
        a.start()
        a.edit { it.copy(entries = it.entries + record("e1", "Visite")) }; a.push()
        // A broken copy (a sync app still copying it): rewriting it would lose the sends the others have not read yet.
        store.files["journal-aaaaaaaaaaaaaaaa"] = byteArrayOf(9, 9, 9)
        val again = Phone("aaaaaaaaaaaaaaaa", a.state).also { it.pdfs.putAll(a.pdfs); it.meta = a.meta }
        again.edit { it.copy(entries = it.entries + record("e2", "Bilan")) }
        val pending = again.meta
        assertEquals(ShareEngine.OWN_JOURNAL, assertFailsWith<java.io.IOException> { again.push() }.message)
        assertEquals(pending, again.meta)
        assertContentEquals(byteArrayOf(9, 9, 9), store.files.getValue("journal-aaaaaaaaaaaaaaaa"))
        // Gone, or an old copy that misses a send this phone made: refused too.
        store.files.remove("journal-aaaaaaaaaaaaaaaa")
        assertFailsWith<java.io.IOException> { Phone("aaaaaaaaaaaaaaaa", again.state).also { it.pdfs.putAll(a.pdfs); it.meta = pending }.push() }
        assertFalse("journal-aaaaaaaaaaaaaaaa" in store.files)
    }

    @Test fun joinRefusesACheckpointTheVaultRefuses() {
        val a = phoneA()
        a.start()
        val rows = ShareRows.of(base.copy(entries = listOf(record("e1", "Visite", listOf("absent")))), "a").entries.associate { (k, v) -> k.toString() to v }
        store.files["archive"] = ShareCrypto.sealArchive(key, ShareCheckpoint(space = a.meta.space, profileId = "a", rows = rows, stamps = emptyMap(),
            tombstones = emptyMap(), applied = emptyMap(), creators = emptyMap(), devices = emptyMap()))
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot())
        assertEquals("Paquet de synchronisation illisible.", assertFailsWith<IllegalArgumentException> { b.join(a.meta.space) }.message)
    }

    @Test fun joinWithAHomonymCardMergesItIntoTheSharedOne() {
        val a = phoneA(base.copy(entries = listOf(record("e1", "Visite").copy(practitioner = "Dr Martin")),
            directory = listOf(DirectoryItem("doc", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405"))))
        a.start()
        val other = Clinical.create("z", ClinicalInput(Category.CONSULTATION, "Visite", "2026-11-11")).copy(id = "z1", practitioner = "Dr Martin")
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot(profiles = listOf(Profile("z", "Moi")), entries = listOf(other),
            directory = listOf(DirectoryItem("mine", DirectoryKind.PRACTITIONER, "Dr Martin", address = "1 rue de la Paix"))))
        b.join(a.meta.space)
        val card = b.state.directory.single()
        assertEquals("doc", card.id); assertEquals("0102030405", card.phone); assertEquals("1 rue de la Paix", card.address)
        b.push(); a.pull()
        assertEquals(a.rows(), b.rows())
        assertEquals("1 rue de la Paix", a.state.directory.single().address)
    }

    @Test fun homonymCardsCreatedOfflineOnTwoPhonesConvergeInBothOrders() {
        for (together in listOf(true, false)) {
            val a = phoneA()
            a.start()
            val b = Phone("bbbbbbbbbbbbbbbb", Snapshot(profiles = listOf(Profile("z", "Moi"))))
            b.join(a.meta.space)
            // Offline, each phone creates a card « Dr Martin » and cites it in the shared profile.
            a.edit { Directory.save(it.putEntry(Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Visite A", "2026-11-12", practitioner = "Dr Martin"), id = "e1")),
                DirectoryItem("m2", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405")) }
            b.edit { Directory.save(it.putEntry(Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Visite B", "2026-11-13", practitioner = "Dr Martin"), id = "e2")),
                DirectoryItem("m1", DirectoryKind.PRACTITIONER, "Dr Martin", address = "1 rue de la Paix")) }
            if (together) {   // both push, then both pull and resolve the pair at once
                a.push(); b.push(); a.pull(); b.pull(); a.push(); b.push(); a.pull(); b.pull()
            } else {          // A pushes, B resolves, then A receives everything at once
                a.push(); b.pull(); b.push(); a.pull(); a.push(); b.pull()
            }
            for (p in listOf(a, b)) {
                assertTrue(p.meta.quarantine.isEmpty(), "together=$together"); assertTrue(p.meta.pending.isEmpty())
                val card = p.state.directory.single()
                assertEquals("m1", card.id); assertEquals("0102030405", card.phone); assertEquals("1 rue de la Paix", card.address)
            }
            assertEquals(a.rows(), b.rows()); assertEquals(a.meta.tombstones.keys, b.meta.tombstones.keys)
            store.files.clear()
        }
    }

    @Test fun joinRefusesAnotherProfilesCheckpoint() {
        val a = phoneA()
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot())
        val e = assertFailsWith<IllegalArgumentException> { b.engine.join(b.state, a.meta.space, "o", b.clock.device, b.clock) }
        assertEquals("Paquet de synchronisation illisible.", e.message)
    }
}
