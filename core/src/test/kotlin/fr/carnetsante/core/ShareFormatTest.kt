package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

/** Format 2 of the share storage: the move from format 1, the trimming of the journals, the documents files, the archive. */
class ShareFormatTest {
    private var time = 1_765_000_000_000L
    private val key = Crypto.randomKey()
    private val store = MemoryTransport()
    private val base = Snapshot(profiles = listOf(Profile("a", "Sam")))
    private val pdfs = HashMap<String, ByteArray>()

    private fun pdf(id: String, text: String, size: Int = 0, compressible: Boolean = false): Document {
        val bytes = text.toByteArray() + ByteArray(size).also { if (!compressible) java.util.Random(text.hashCode().toLong()).nextBytes(it) }
        pdfs[Crypto.sha256(bytes)] = bytes
        return Document(id, "a", "$id.pdf", Crypto.sha256(bytes), bytes.size.toLong())
    }

    private fun record(id: String, title: String, attachments: List<String> = emptyList()) =
        Clinical.create("a", ClinicalInput(Category.CONSULTATION, title, "2026-11-10")).copy(id = id, attachmentIds = attachments)

    /** One phone, in format 1 ([legacy]) or 2; [upgrade] moves it to format 2 with its state and meta, as an app update does. */
    private inner class Phone(device: String, var state: Snapshot, var legacy: Boolean = false) {
        val clock = ShareClock(device, now = { time++ })
        var engine = ShareEngine(store, key, now = { time })
        val old = LegacyShareEngine(store, key)
        val held = HashMap<String, ByteArray>()
        lateinit var meta: ShareMeta
        private fun read(d: Document) = held[d.sha256] ?: pdfs.getValue(d.sha256)
        fun start() { meta = if (legacy) old.start(state, "a", clock.device, clock) { read(it) } else engine.start(state, "a", clock.device, clock) { read(it) } }
        fun join(space: String) {
            keep(if (legacy) old.join(state, space, "a", clock.device, clock) else engine.join(state, space, "a", clock.device, clock))
            if (!legacy) engine.publish(meta)
        }
        fun edit(change: (Snapshot) -> Snapshot) { val next = change(state).validate(); meta = ShareDiff.record(state, next, meta, clock); state = next }
        fun push() { meta = if (legacy) old.push(meta, state) { read(it) } else engine.push(meta, state) { read(it) } }
        fun pull() = keep(if (legacy) old.pull(state, meta, clock) { it in held } else engine.pull(state, meta, clock) { it in held })
        fun checkpoint() { if (legacy) old.checkpoint(state, meta) { read(it) } else engine.checkpoint(state, meta) { read(it) } }
        /** One sync as the runner does it: push, pull, push again, then the checkpoint (here every time). */
        fun sync() { push(); pull(); push(); checkpoint() }
        fun upgrade() { legacy = false; engine = ShareEngine(store, key, now = { time }) }
        private fun keep(p: Pulled) {
            state = p.result.state; meta = p.result.meta
            p.pieces.forEach { (id, bytes) -> held[state.documents.single { d -> d.id == id }.sha256] = bytes }
            state.documents.forEach { d -> pdfs[d.sha256]?.let { held.putIfAbsent(d.sha256, it) } }
        }
        fun rows() = ShareRows.of(state, "a")
    }

    private fun legacyFiles() = store.files.keys.filter { it.startsWith("paquets/") || it.startsWith("pieces/") || it.startsWith("appareils/") || it == "instantane" }

    @Test fun formatOneMovesToFormatTwoWithoutLosingAnything() {
        val d1 = pdf("d1", "%PDF compte-rendu"); val d2 = pdf("d2", "%PDF radio"); val d3 = pdf("d3", "%PDF ordonnance")
        val a = Phone("aaaaaaaaaaaaaaaa", base.copy(documents = listOf(d1), entries = listOf(record("e0", "Bilan", listOf("d1")))), legacy = true)
        a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot(), legacy = true); b.join(a.meta.space)
        a.edit { it.copy(entries = it.entries + record("e1", "Visite")) }; a.push()
        b.edit { it.copy(documents = it.documents + d2, entries = it.entries + record("e2", "Radio", listOf("d2"))) }; b.push()
        val space = a.meta.space

        // A gets the update: it reads B's format 1 sends, writes its journal, then the archive with every PDF packed.
        a.upgrade(); a.sync()
        assertEquals(setOf("e0", "e1", "e2"), a.state.entries.map { it.id }.toSet())
        assertTrue("archive" in store.files && "journal-aaaaaaaaaaaaaaaa" in store.files)
        assertTrue(legacyFiles().isNotEmpty())   // B has no journal yet: format 1 stays
        a.edit { it.copy(entries = it.entries.map { e -> if (e.id == "e2") e.copy(notes = "RAS") else e }) }; a.push()

        // B, not updated yet, keeps writing format 1; A still reads it.
        b.edit { it.copy(documents = it.documents + d3, entries = it.entries + record("e3", "Ordonnance", listOf("d3"))) }; b.push()
        a.pull()
        assertTrue(a.state.entries.any { it.id == "e3" })

        // A new phone joins from the archive and reads both formats.
        val c = Phone("cccccccccccccccc", Snapshot()); c.join(space); c.pull()
        assertEquals(a.rows(), c.rows())
        assertEquals(setOf(d1.sha256, d2.sha256, d3.sha256), c.held.keys)

        // B gets the update: it catches up with everything written in format 2.
        b.upgrade(); b.sync()
        assertEquals("RAS", b.state.entries.single { it.id == "e2" }.notes)
        assertEquals(a.rows().filterKeys { it.kind != RowKind.ENTRY || it.id != "e3" }.keys, b.rows().filterKeys { it.kind != RowKind.ENTRY || it.id != "e3" }.keys)

        // Once every phone has a journal and has merged every format 1 send of the others, format 1 is deleted.
        a.sync(); c.sync(); b.sync()
        assertEquals(emptyList(), legacyFiles())
        assertTrue(store.list("").none { it.endsWith("/") })
        assertEquals(a.rows(), b.rows()); assertEquals(a.rows(), c.rows())

        val d = Phone("dddddddddddddddd", Snapshot()); d.join(space)
        assertEquals(a.rows(), d.rows())
        assertEquals(setOf(d1.sha256, d2.sha256, d3.sha256), d.held.keys)
    }

    @Test fun journalIsTrimmedOnceEveryPhoneHasItsSends() {
        val a = Phone("aaaaaaaaaaaaaaaa", base); a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        listOf("e1", "e2", "e3").forEach { id -> a.edit { it.copy(entries = it.entries + record(id, "Visite $id")) }; a.push() }
        val journal = { ShareCrypto.openJournal(key, a.meta.space, "aaaaaaaaaaaaaaaa", store.files.getValue("journal-aaaaaaaaaaaaaaaa")) }
        assertEquals(listOf(1L, 2L, 3L), journal().packets.map { it.number })

        // B has not merged them yet: the checkpoint keeps them.
        a.pull(); a.checkpoint()
        assertEquals(listOf(1L, 2L, 3L), journal().packets.map { it.number })

        // B merges them and says so in its journal: A's next checkpoint drops them.
        b.pull(); b.engine.publish(b.meta)
        a.pull(); a.checkpoint()
        assertEquals(emptyList(), journal().packets)
        assertEquals(4L, journal().next)

        // A phone that joins now starts from the archive, and the next sends still reach everyone.
        val c = Phone("cccccccccccccccc", Snapshot()); c.join(a.meta.space)
        assertEquals(a.rows(), c.rows())
        a.edit { it.copy(entries = it.entries + record("e4", "Bilan")) }; a.push()
        b.pull(); c.pull()
        assertEquals(a.rows(), b.rows()); assertEquals(a.rows(), c.rows())

        // A phone silent for more than 180 days no longer holds the trimming back.
        a.pull(); b.pull(); b.engine.publish(b.meta)
        time += ShareEngine.STALE_MS + 1
        a.edit { it.copy(entries = it.entries + record("e5", "Bilan")) }; a.push()
        b.pull(); b.engine.publish(b.meta)
        a.pull(); a.checkpoint()
        // The previous archive bounds the trimming too (a phone may be joining from it): the next checkpoint finishes it.
        a.checkpoint()
        assertEquals(emptyList(), journal().packets)   // C (silent) held 4 and 5 back before; B has both
    }

    @Test fun bigPdfsAreSplitIntoDocumentsFilesOfFourMegabytes() {
        val mb = 1024 * 1024
        val docs = listOf(pdf("d1", "%PDF un", 3 * mb), pdf("d2", "%PDF deux", 3 * mb), pdf("d3", "%PDF trois", 5 * mb), pdf("d4", "%PDF quatre", 10))
        val a = Phone("aaaaaaaaaaaaaaaa", base.copy(documents = docs)); a.start()
        // 3 MB, then 3 MB (over 4 MB together), then 5 MB on its own, then a small one that no longer fits beside it.
        val packs = (1..4).map { "documents-aaaaaaaaaaaaaaaa-$it" }
        assertEquals(packs, store.files.keys.filter { it.startsWith("documents-") }.sorted())
        val content = packs.map { ShareCrypto.openDocuments(key, a.meta.space, it, store.files.getValue(it)).keys }
        assertEquals(docs.map { setOf(it.sha256) }, content)
        // The next small PDF goes beside the small one, in the last documents file.
        a.edit { it.copy(documents = it.documents + pdf("d5", "%PDF cinq", 10)) }; a.push()
        assertEquals(2, ShareCrypto.openDocuments(key, a.meta.space, packs[3], store.files.getValue(packs[3])).size)
        assertEquals(packs, store.files.keys.filter { it.startsWith("documents-") }.sorted())
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        assertEquals(a.state.documents.map { it.sha256 }.toSet(), b.held.keys)
        docs.forEach { assertContentEquals(pdfs.getValue(it.sha256), b.held.getValue(it.sha256)) }
    }

    @Test fun anArchiveThatMergedMoreIsNotReplaced() {
        val a = Phone("aaaaaaaaaaaaaaaa", base); a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        listOf("e1", "e2").forEach { id -> a.edit { it.copy(entries = it.entries + record(id, "Visite $id")) }; a.push() }
        a.checkpoint()
        val archive = store.files.getValue("archive")
        b.checkpoint()   // B has not merged A's two sends: it keeps A's archive
        assertContentEquals(archive, store.files.getValue("archive"))
        b.pull(); b.checkpoint()
        assertFalse(archive.contentEquals(store.files.getValue("archive")))
    }

    @Test fun theJournalCarriesThePhoneName() {
        val a = Phone("aaaaaaaaaaaaaaaa", base)
        a.meta = a.engine.start(a.state, "a", "aaaaaaaaaaaaaaaa", a.clock, name = "Téléphone de Léa") { pdfs.getValue(it.sha256) }
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        b.pull()
        assertEquals(mapOf("aaaaaaaaaaaaaaaa" to "Téléphone de Léa"), b.engine.names)
    }

    @Test fun formatOneStaysUntilTheArchiveHoldsIt() {
        val a = Phone("aaaaaaaaaaaaaaaa", base, legacy = true); a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot(), legacy = true); b.join(a.meta.space)
        a.upgrade(); a.sync()   // archive and journal of A, nothing from B yet
        listOf("e1", "e2").forEach { id -> b.edit { it.copy(entries = it.entries + record(id, "Visite $id")) }; b.push() }
        a.pull(); a.push(); a.engine.publish(a.meta)
        b.upgrade(); b.edit { it.copy(entries = it.entries + record("e3", "Radio")) }; b.push(); b.pull(); b.engine.publish(b.meta)
        // Every journal has B's format 1 sends, but the archive does not: format 1 stays, and a checkpoint is asked for.
        a.pull()
        assertTrue(a.engine.tidy(a.state, a.meta))
        assertTrue(legacyFiles().isNotEmpty())
        a.checkpoint()
        assertEquals(emptyList(), legacyFiles())
        val c = Phone("cccccccccccccccc", Snapshot()); c.join(a.meta.space)
        assertEquals(setOf("e1", "e2", "e3"), c.state.entries.map { it.id }.toSet())
        assertEquals(a.rows(), c.rows())
    }

    @Test fun aPdfWhoseDocumentsFileIsGoneIsPackedAgainByAnotherPhone() {
        val d1 = pdf("d1", "%PDF compte-rendu")
        val a = Phone("aaaaaaaaaaaaaaaa", base); a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        b.edit { it.copy(documents = it.documents + d1, entries = it.entries + record("e1", "Visite", listOf("d1"))) }; b.push()
        a.pull(); a.checkpoint()
        store.files.keys.removeAll { it.startsWith("documents-bbbbbbbbbbbbbbbb-") }   // someone cleaned the folder
        a.pull(); a.checkpoint()
        val c = Phone("cccccccccccccccc", Snapshot()); c.join(a.meta.space)
        assertContentEquals(pdfs.getValue(d1.sha256), c.held.getValue(d1.sha256))
    }

    @Test fun aLostFormatOneReplyIsNotSentAgainUnderTheSameNumber() {
        val a = Phone("aaaaaaaaaaaaaaaa", base, legacy = true); a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot(), legacy = true); b.join(a.meta.space)
        a.edit { it.copy(entries = it.entries + record("e1", "Visite")) }
        val lost = a.meta
        a.push()
        b.pull()   // B already has send 1 of A
        a.meta = lost   // the reply was lost, then the app is updated and the user adds another entry
        a.upgrade()
        a.edit { it.copy(entries = it.entries + record("e2", "Bilan")) }
        a.push()
        assertEquals(3, a.meta.nextPacket)
        val journal = ShareCrypto.openJournal(key, a.meta.space, "aaaaaaaaaaaaaaaa", store.files.getValue("journal-aaaaaaaaaaaaaaaa"))
        assertEquals(2L, journal.since); assertEquals(listOf(2L), journal.packets.map { it.number })
        assertTrue(journal.packets.single().ops.all { it.row == "ENTRY/e2" })
        b.upgrade(); b.pull()
        assertEquals(setOf("e1", "e2"), b.state.entries.map { it.id }.toSet())
    }

    @Test fun compressiblePdfsAddedOneByOneStillFillDocumentsFilesOfFourMegabytes() {
        val a = Phone("aaaaaaaaaaaaaaaa", base); a.start()
        repeat(3) { n -> a.edit { it.copy(documents = it.documents + pdf("c$n", "%PDF $n", 3 * 1024 * 1024, compressible = true)) }; a.push() }
        assertEquals(3, store.files.keys.count { it.startsWith("documents-") })
    }

    @Test fun aPhoneThatOnlyReceivesSaysWhatItMerged() {
        val a = Phone("aaaaaaaaaaaaaaaa", base); a.start()
        val b = Phone("bbbbbbbbbbbbbbbb", Snapshot()); b.join(a.meta.space)
        a.edit { it.copy(entries = it.entries + record("e1", "Visite")) }; a.push()
        b.pull(); b.engine.acknowledge(b.meta)
        val journal = { ShareCrypto.openJournal(key, a.meta.space, "bbbbbbbbbbbbbbbb", store.files.getValue("journal-bbbbbbbbbbbbbbbb")) }
        assertEquals(1L, journal().applied["aaaaaaaaaaaaaaaa"])
        val bytes = store.files.getValue("journal-bbbbbbbbbbbbbbbb")
        b.engine.acknowledge(b.meta)   // nothing new: not written again
        assertContentEquals(bytes, store.files.getValue("journal-bbbbbbbbbbbbbbbb"))
        time += ShareEngine.ACK_MS + 1
        b.engine.acknowledge(b.meta)   // a month later: written again, to stay counted as active
        assertFalse(bytes.contentEquals(store.files.getValue("journal-bbbbbbbbbbbbbbbb")))
    }
}
