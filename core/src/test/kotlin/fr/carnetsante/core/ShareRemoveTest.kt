package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

/** Rule 55: removing a phone from a share moves it to a new space and key, closes the old one, and the others join again. */
class ShareRemoveTest {
    /** One store per space, as on a real WebDAV folder or phone folder (the space is a subfolder). */
    private val stores = HashMap<String, SpaceStore>()
    private var offline = false

    class SpaceStore : HookTransport() {
        var failDelete: ((String) -> Boolean)? = null
        override fun delete(path: String) { if (failDelete?.invoke(path) == true) throw java.io.IOException("refusé"); super.delete(path) }
    }

    private fun store(space: String) = stores.getOrPut(space) { SpaceStore() }
    private fun runner(vault: ShareVault) = ShareRunner(vault, { _, space ->
        if (offline) object : ShareTransport {
            override fun put(path: String, bytes: ByteArray, overwrite: Boolean) = throw java.net.ConnectException("down")
            override fun get(path: String): ByteArray? = throw java.net.ConnectException("down")
            override fun list(prefix: String): List<String> = throw java.net.ConnectException("down")
        } else store(space)
    })

    private val ownA = ShareTarget("webdav", "https://nas.example/Carnet", "sam", "a")
    private val ownB = ShareTarget("webdav", "https://nas.example/Carnet", "lou", "b")
    private val ownC = ShareTarget("webdav", "https://nas.example/Carnet", "cam", "c")

    private val pdf1 = "%PDF-1.7 compte-rendu".toByteArray()
    private val d1 = Document("d1", "a", "compte-rendu.pdf", Crypto.sha256(pdf1), pdf1.size.toLong())
    private fun record(id: String, title: String, attachments: List<String> = emptyList()) =
        Clinical.create("a", ClinicalInput(Category.CONSULTATION, title, "2026-11-10")).copy(id = id, attachmentIds = attachments)
    private fun MemoryVault.add(id: String) = write { it.copy(entries = it.entries + record(id, "Visite $id")) }
    private fun MemoryVault.ids() = state.entries.map { it.id }.toSet()

    private class Phones(val a: MemoryVault, val b: MemoryVault, val c: MemoryVault, val ra: ShareRunner, val rb: ShareRunner, val rc: ShareRunner)

    /** A shares profile "a"; B and C join it with their own access to the same store; every phone has synced. */
    private fun three(): Phones {
        val a = MemoryVault(Snapshot(profiles = listOf(Profile("a", "Léo")), documents = listOf(d1), entries = listOf(record("e0", "Bilan", listOf("d1")))))
            .also { it.pdfs[d1.sha256] = pdf1 }
        val b = MemoryVault(Snapshot(profiles = listOf(Profile("z", "Moi"))))
        val c = MemoryVault(Snapshot(profiles = listOf(Profile("y", "Moi"))))
        val ra = runner(a); val rb = runner(b); val rc = runner(c)
        val share = ra.create("a", ownA, "Téléphone de Camille")
        val invite = ShareInvite.decode(share.invite("Léo").encode())
        rb.join(invite, "Téléphone de Lou", ownB)
        rc.join(invite, "Téléphone de Max", ownC)
        listOf(ra, rb, rc, ra).forEach { assertEquals("", it.sync("a").error) }
        return Phones(a, b, c, ra, rb, rc)
    }

    private fun MemoryVault.device() = shares.getValue("a").meta.device
    private fun MemoryVault.space() = shares.getValue("a").meta.space
    private fun inviteOf(v: MemoryVault) = ShareInvite.decode(v.shares.getValue("a").invite("Léo").encode())

    @Test fun removingMovesTheShareToANewSpaceAndClosesTheOldOne() {
        val p = three()
        val old = p.a.space()
        val lou = p.b.device()
        p.a.add("e1")
        assertTrue(p.ra.remove("a", lou, ownA, "nouvel-espace"))
        val share = p.a.shares.getValue("a")
        assertEquals("nouvel-espace", share.meta.space)
        assertFalse(lou in share.meta.devices, "the removed phone is no longer listed")
        assertEquals(setOf(p.a.device(), p.c.device()), share.meta.devices.keys)
        assertTrue(share.meta.pending.isEmpty() && share.status.closing == null)
        assertEquals(listOf(ShareEngine.NOTICE), store(old).files.keys.toList(), "only the notice stays in the old space")
        val fresh = store("nouvel-espace").files.keys
        assertTrue(ShareEngine.ARCHIVE in fresh && ShareEngine.JOURNAL + p.a.device() in fresh && fresh.any { it.startsWith(ShareEngine.DOCUMENTS) }, "$fresh")
        assertNotEquals(share.key, p.b.shares.getValue("a").key)

        // The removed phone and the phone that stays learn it at their next sync, and stop there.
        val seenB = p.rb.sync("a")
        assertEquals(ShareEnded(removed = true, by = "Téléphone de Camille", at = seenB.ended!!.at), seenB.ended)
        assertFalse(p.rc.sync("a").ended!!.removed)
        assertEquals(setOf("e0"), p.b.ids(), "nothing is erased on the removed phone")
        assertEquals(listOf(ShareEngine.NOTICE), store(old).files.keys.toList(), "a closed space gets nothing more")
        // A sync of a closed share does nothing at all.
        val reads = store(old).reads.size
        p.rb.sync("a")
        assertEquals(reads, store(old).reads.size)
    }

    @Test fun aSharePausedByARestoreThenClosedSendsOnlyWhatWasNoted() {
        // Rule 60 with rule 55: C restores an older file (its share kept paused), A removes B meanwhile.
        val p = three()
        p.a.write { s -> s.copy(entries = s.entries.map { if (it.id == "e0") it.copy(title = "Bilan corrigé") else it }) }
        listOf(p.ra, p.rc).forEach { assertEquals("", it.sync("a").error) }
        p.c.state = p.c.state.copy(entries = p.c.state.entries.map { if (it.id == "e0") it.copy(title = "Bilan du fichier") else it })
        p.c.shares["a"] = p.c.shares.getValue("a").let { it.copy(status = it.status.copy(restored = ShareRestored(1L, "Léo"))) }
        p.ra.remove("a", p.b.device(), ownA, "nouvel-espace")
        p.c.add("e7")
        // « Reprendre » finds the space closed: « Partage en attente », the pause still recorded.
        val waiting = p.rc.resume("a")
        assertNotNull(waiting.status.ended); assertNotNull(waiting.status.restored)
        assertEquals(ShareLabels.Fresh.WAITING, ShareLabels.freshness(waiting.status, false, 0L, java.time.ZoneOffset.UTC).first)
        p.rc.join(inviteOf(p.a), "ignoré", null)
        assertNull(p.c.shares.getValue("a").status.restored)
        assertEquals("", p.rc.sync("a").error); assertEquals("", p.ra.sync("a").error)
        // The file's older value never reaches A; what C noted does.
        assertEquals("Bilan corrigé", p.a.state.entries.single { it.id == "e0" }.title)
        assertEquals("Bilan corrigé", p.c.state.entries.single { it.id == "e0" }.title)
        assertTrue("e7" in p.a.ids())
    }

    @Test fun aPhoneThatStaysJoinsAgainWithItsChangesNotSent() {
        val p = three()
        p.ra.remove("a", p.b.device(), ownA, "nouvel-espace")
        p.rc.sync("a")
        p.c.add("e5")   // noted while the share waits for the new QR code
        val device = p.c.device()
        p.rc.join(inviteOf(p.a), "ignoré", null)
        val share = p.c.shares.getValue("a")
        assertNull(share.status.ended)
        assertEquals("nouvel-espace", share.meta.space)
        assertEquals(device, share.meta.device, "the phone keeps its id: authors and history stay right")
        assertEquals("Téléphone de Max", share.meta.devices[device])
        assertEquals(ownC, share.target, "its own access to the same store")
        assertEquals("", p.rc.sync("a").error)
        assertEquals("", p.ra.sync("a").error)
        assertEquals(setOf("e0", "e5"), p.a.ids())
        assertContentEquals(pdf1, p.c.pdfs.getValue(d1.sha256))
        assertEquals("Téléphone de Max", p.a.shares.getValue("a").meta.devices[device])
    }

    @Test fun aRemovedPhoneThatJoinsAgainMergesWhatItNotedMeanwhile() {
        val p = three()
        p.ra.remove("a", p.b.device(), ownA, "nouvel-espace")
        p.rb.sync("a")
        p.b.add("e9")
        p.rb.join(inviteOf(p.a), "ignoré", null)
        p.rb.sync("a"); p.ra.sync("a")
        assertEquals(setOf("e0", "e9"), p.a.ids())
        assertTrue(p.b.device() in p.a.shares.getValue("a").meta.devices)
    }

    @Test fun aSendMadeWhileTheSpaceClosesIsNotLost() {
        val p = three()
        val old = store(p.a.space())
        p.c.add("e7")
        var once = true
        // C sends e7 to the old space after A's last pull, just before A writes the notice: A never reads it there.
        old.beforePut = { path -> if (path == ShareEngine.NOTICE && once) { once = false; assertEquals("", p.rc.sync("a").error) } }
        p.ra.remove("a", p.b.device(), ownA, "nouvel-espace")
        assertFalse("e7" in p.a.ids())
        assertTrue(p.c.shares.getValue("a").meta.pending.isEmpty(), "e7 was sent")
        p.rc.sync("a")
        p.rc.join(inviteOf(p.a), "ignoré", null)
        p.rc.sync("a"); p.ra.sync("a")
        assertTrue("e7" in p.a.ids(), "the joining phone sends what the new archive lacks")
    }

    @Test fun anEditBothSidesMadeKeepsTheNewerAndTheOtherAsAConflict() {
        val p = three()
        p.ra.remove("a", p.b.device(), ownA, "nouvel-espace")
        p.rc.sync("a")
        p.c.write { s -> s.copy(entries = s.entries.map { if (it.id == "e0") Clinical.revise(it, ClinicalInput(Category.CONSULTATION, "Bilan de Max", "2026-11-10")) else it }) }
        Thread.sleep(2)
        p.a.write { s -> s.copy(entries = s.entries.map { if (it.id == "e0") Clinical.revise(it, ClinicalInput(Category.CONSULTATION, "Bilan de Camille", "2026-11-10")) else it }) }
        p.ra.sync("a")
        p.rc.join(inviteOf(p.a), "ignoré", null)
        p.rc.sync("a"); p.ra.sync("a")
        assertEquals("Bilan de Camille", p.c.state.entries.single { it.id == "e0" }.title)
        assertEquals(p.a.state.entries.single { it.id == "e0" }.title, p.c.state.entries.single { it.id == "e0" }.title)
        assertTrue(p.c.shares.getValue("a").meta.conflicts.isNotEmpty(), "the lost edit stays in « Modifications en conflit »")
    }

    @Test fun anOldInvitationSaysTheKeyChanged() {
        val p = three()
        val oldInvite = inviteOf(p.a)
        p.ra.remove("a", p.b.device(), ownA, "nouvel-espace")
        val d = MemoryVault(Snapshot(profiles = listOf(Profile("x", "Moi"))))
        val e = assertFailsWith<IllegalArgumentException> { runner(d).join(oldInvite, "Téléphone de Noé", ownA) }
        assertEquals("Ce partage a changé de clé : demandez le nouveau QR code.", e.message)
        // The closed share's own invitation is refused too: it names the closed space.
        p.rb.sync("a")
        assertFailsWith<IllegalArgumentException> { p.rb.join(oldInvite, "x", null) }
    }

    @Test fun joiningOverAProfileWhoseShareIsOpenIsStillRefused() {
        val p = three()
        assertFailsWith<IllegalArgumentException> { p.rc.join(inviteOf(p.a), "x", null) }
    }

    @Test fun removingNeedsTheStoreAndChangesNothingOffline() {
        val p = three()
        val before = p.a.shares.getValue("a")
        val files = store(before.meta.space).files.keys.toSet()
        offline = true
        assertFailsWith<java.net.ConnectException> { p.ra.remove("a", p.b.device(), ownA, "nouvel-espace") }
        offline = false
        assertEquals(before.meta.space, p.a.shares.getValue("a").meta.space)
        assertEquals(before.key, p.a.shares.getValue("a").key)
        assertEquals(files, store(before.meta.space).files.keys)
        assertNull(stores["nouvel-espace"]?.files?.takeIf { it.isNotEmpty() })
    }

    @Test fun aPhoneThatJoinedThroughALinkCannotRemove() {
        val a = MemoryVault(Snapshot(profiles = listOf(Profile("a", "Léo"))))
        val b = MemoryVault(Snapshot(profiles = listOf(Profile("z", "Moi"))))
        val owner = ShareNextcloud.ownerTarget(ShareNextcloud.LoginResult("https://nc.example", "sam", "app"), "sam",
            ShareNextcloud.LinkShare("7", "tok", 15), "Mot-de-passe-du-lien1!")
        val ra = runner(a); val rb = runner(b)
        val share = ra.create("a", owner, "Téléphone de Camille", "espace1")
        rb.join(ShareInvite.decode(share.invite("Léo").encode()), "Téléphone de Lou")
        val link = b.shares.getValue("a").target
        val e = assertFailsWith<IllegalArgumentException> { rb.remove("a", a.device(), link, "espace2") }
        assertTrue("créé le partage" in e.message.orEmpty())
        assertFailsWith<IllegalArgumentException> { ra.remove("a", a.device(), owner, "espace2") }   // not oneself
    }

    @Test fun aCloseCutHalfwayIsFinishedAtTheNextSync() {
        val p = three()
        val old = store(p.a.space())
        old.failDelete = { true }
        assertFalse(p.ra.remove("a", p.b.device(), ownA, "nouvel-espace"))
        val closing = p.a.shares.getValue("a").status.closing
        assertNotNull(closing)
        assertFalse("key=" + closing.key in closing.toString(), "the old key never reaches a log")
        assertTrue(ShareEngine.NOTICE in old.files, "the notice is written first: the others stop there already")
        old.failDelete = null
        assertEquals("", p.ra.sync("a").error)
        assertNull(p.a.shares.getValue("a").status.closing)
        assertEquals(listOf(ShareEngine.NOTICE), old.files.keys.toList())
    }

    @Test fun aRemovalStartedWhileAnotherPhoneClosedTheSpaceStopsAndLeavesNothing() {
        val p = three()
        val old = store(p.a.space())
        // C removes B first, while A's removal of B is between its sync and its commit.
        old.beforeGet = { path -> if (path == ShareEngine.NOTICE && ShareEngine.NOTICE !in old.files) { old.beforeGet = null; p.rc.remove("a", p.b.device(), ownC, "espace-de-max") } }
        val e = assertFailsWith<IllegalStateException> { p.ra.remove("a", p.b.device(), ownA, "nouvel-espace") }
        assertTrue("Un autre téléphone" in e.message.orEmpty())
        assertTrue(store("nouvel-espace").files.isEmpty(), "the space sealed with a lost key is removed again")
        assertTrue(p.rb.sync("a").ended!!.removed)
    }

    @Test fun twoClosesAtOnceKeepEveryRemovedPhone() {
        val key = Crypto.randomKey()
        val store = MemoryTransport()
        val engine = ShareEngine(store, key)
        engine.close(ShareNotice(space = "s", device = "0123456789abcdef", name = "A", at = 1, removed = setOf("1111111111111111")))
        engine.close(ShareNotice(space = "s", device = "fedcba9876543210", name = "C", at = 2, removed = setOf("2222222222222222")))
        assertEquals(setOf("1111111111111111", "2222222222222222"), engine.notice("s")!!.removed)
    }

    @Test fun leavingClosesARemovalNotYetClosed() {
        val p = three()
        val old = store(p.a.space())
        old.failDelete = { true }
        p.ra.remove("a", p.b.device(), ownA, "nouvel-espace")
        old.failDelete = null
        p.ra.leave("a")
        assertEquals(listOf(ShareEngine.NOTICE), old.files.keys.toList())
    }

    @Test fun aRecordCreatedThenEditedWhileWaitingReachesTheNewSpace() {
        val p = three()
        p.ra.remove("a", p.b.device(), ownA, "nouvel-espace")
        p.rc.sync("a")
        p.c.add("e6")
        Thread.sleep(2)
        p.c.write { s -> s.copy(entries = s.entries.map { if (it.id == "e6") Clinical.revise(it, ClinicalInput(Category.CONSULTATION, "Visite revue", "2026-11-10")) else it }) }
        p.rc.join(inviteOf(p.a), "ignoré", null)
        assertEquals("Visite revue", p.c.state.entries.single { it.id == "e6" }.title, "the record stays here")
        p.rc.sync("a"); p.ra.sync("a")
        assertEquals("Visite revue", p.a.state.entries.single { it.id == "e6" }.title)
    }

    @Test fun aRemovalWaitsUntilEverySendIsRead() {
        val p = three()
        p.c.add("e8"); p.rc.sync("a")
        p.c.add("e9"); p.rc.sync("a")
        val old = store(p.a.space())
        // The journal of C cannot be read: its sends would be lost with the old space.
        old.failGet = { path -> if (path == ShareEngine.JOURNAL + p.c.device()) null.also { old.files[path] = byteArrayOf(1, 2, 3) } else null }
        val space = p.a.space()
        val e = assertFailsWith<IllegalStateException> { p.ra.remove("a", p.b.device(), ownA, "nouvel-espace") }
        assertTrue("pas pu être lues" in e.message.orEmpty(), e.message)
        assertEquals(space, p.a.space())
    }

    @Test fun theNoticeOpensOnlyWithItsKeyAndSpace() {
        val key = Crypto.randomKey()
        val notice = ShareNotice(space = "s1", device = "0123456789abcdef", name = "Téléphone de Camille", at = 5, removed = setOf("fedcba9876543210"))
        val sealed = ShareCrypto.sealNotice(key, notice)
        assertEquals(notice, ShareCrypto.openNotice(key, "s1", sealed))
        assertFailsWith<IllegalArgumentException> { ShareCrypto.openNotice(key, "s2", sealed) }
        assertFailsWith<IllegalArgumentException> { ShareCrypto.openNotice(Crypto.randomKey(), "s1", sealed) }
    }

    @Test fun localChangesAreTheNewerFieldsAndDeletes() {
        val dev = "0123456789abcdef"
        fun at(n: Long) = Hlc(1_765_000_000_000L + n, 0, dev).toString()
        val state = Snapshot(profiles = listOf(Profile("a", "Léo")), entries = listOf(record("e1", "Visite")))
        val rows = ShareRows.of(state, "a")
        val stamps = rows.flatMap { (k, f) -> f.keys.map { "$k#$it" to Stamp(at(2)) } }.toMap()
        val local = ShareMeta("s", "a", dev, stamps = stamps, tombstones = mapOf("ENTRY/gone" to Tombstone(at(3), mapOf("title" to at(1)), emptyMap())))
        // The joined space holds the same stamps for all but one field, and an older delete.
        val oneKey = stamps.keys.first()
        val joined = ShareMeta("t", "a", dev, stamps = stamps - oneKey + (oneKey to Stamp(at(1))))
        val ops = ShareLocal.localChanges(state, local, joined)
        assertEquals(listOf(oneKey.substringBeforeLast('#') to oneKey.substringAfterLast('#'), "ENTRY/gone" to "*"), ops.map { it.row to it.field })
        assertTrue(ShareLocal.localChanges(state, local, local).isEmpty())
    }
}
