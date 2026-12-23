package fr.carnetsante.core

import org.junit.Test
import java.io.IOException
import kotlin.test.*

/** The vault in memory, with the contract of [ShareVault] (compare-and-set commits; local writes record their ops like the app). */
class MemoryVault(var state: Snapshot) : ShareVault {
    val shares = LinkedHashMap<String, ShareState>()
    /** Clear PDFs by hash. */
    val pdfs = HashMap<String, ByteArray>()
    /** Profiles whose stored share cannot be read (an unreadable row). */
    val broken = HashSet<String>()
    /** Pieces set aside by a sync ([stagePiece]), by hash, until a commit names them. */
    val staged = HashMap<String, ByteArray>()

    override fun snapshot(): Snapshot = state
    override fun view(profileId: String): ShareView? {
        if (profileId in broken) throw IllegalStateException("Partage illisible.")
        return shares[profileId]?.let { ShareView(state, it) }
    }
    override fun shared(): List<String> = shares.keys.toList()
    override fun hasPiece(sha256: String): Boolean = sha256 in pdfs || sha256 in staged
    override fun stagePiece(sha256: String, bytes: ByteArray) { assertEquals(sha256, Crypto.sha256(bytes)); staged[sha256] = bytes.copyOf() }
    override fun readDocument(doc: Document): ByteArray = pdfs.getValue(doc.sha256)
    override fun commit(baseState: Snapshot, baseMeta: ShareMeta?, state: Snapshot, pieces: Map<String, ByteArray>, share: ShareState): Boolean {
        val id = share.meta.profileId
        if (this.state !== baseState || shares[id]?.meta != baseMeta) return false
        val next = state.validate()
        pieces.forEach { (docId, bytes) -> pdfs[next.documents.single { it.id == docId }.sha256] = bytes }
        next.documents.filter { it.sha256 !in pdfs }.forEach { d -> staged.remove(d.sha256)?.let { pdfs[d.sha256] = it } }
        val others = ShareLocal.recordAll(baseState, next, shares - id)
        this.state = next
        shares.clear(); shares.putAll(others + (id to share))
        return true
    }
    override fun updateShare(profileId: String, update: (ShareState) -> ShareState) { shares[profileId]?.let { shares[profileId] = update(it) } }
    override fun removeShare(profileId: String) { shares.remove(profileId) }

    /** A local write of the user: every share records its ops in the same step. */
    fun write(change: (Snapshot) -> Snapshot) {
        val next = change(state).validate()
        val recorded = ShareLocal.recordAll(state, next, shares)
        state = next
        shares.clear(); shares.putAll(recorded)
    }
}

/** A [MemoryTransport] with hooks: called before a put or a listing, and a failure for reads. */
open class HookTransport : MemoryTransport() {
    var beforePut: ((String) -> Unit)? = null
    var beforeList: ((String) -> Unit)? = null
    var failGet: ((String) -> Exception?)? = null
    var beforeGet: ((String) -> Unit)? = null

    override fun put(path: String, bytes: ByteArray, overwrite: Boolean) { beforePut?.invoke(path); super.put(path, bytes, overwrite) }
    override fun list(prefix: String): List<String> { beforeList?.invoke(prefix); return super.list(prefix) }
    override fun get(path: String): ByteArray? { failGet?.invoke(path)?.let { throw it }; beforeGet?.invoke(path); return super.get(path) }
}

class ShareRunnerTest {
    private val store = HookTransport()
    private val targets = ArrayList<Pair<ShareTarget, String>>()
    private fun runner(vault: ShareVault, now: () -> Long = System::currentTimeMillis, changed: (String) -> Unit = {}) =
        ShareRunner(vault, { target, space -> targets += target to space; store }, now, changed)

    private val own = ShareTarget("webdav", "https://nc.example/remote.php/dav/files/sam/Carnet", "sam", "mot-de-passe")
    private val ownB = ShareTarget("webdav", "https://nc.example/remote.php/dav/files/lea/Carnet", "lea", "autre-mot")
    private val owner = ShareNextcloud.ownerTarget(
        ShareNextcloud.LoginResult("https://nc.example", "sam", "app-password"), "sam", ShareNextcloud.LinkShare("7", "tok", 15), "Mot-de-passe-du-lien1!")

    private val pdf1 = "%PDF-1.7 compte-rendu".toByteArray()
    private val d1 = Document("d1", "a", "compte-rendu.pdf", Crypto.sha256(pdf1), pdf1.size.toLong())
    private fun record(id: String, title: String, attachments: List<String> = emptyList()) =
        Clinical.create("a", ClinicalInput(Category.CONSULTATION, title, "2026-11-10")).copy(id = id, attachmentIds = attachments)
    private fun MemoryVault.add(id: String) = write { it.copy(entries = it.entries + record(id, "Visite $id")) }

    private fun vaultA() = MemoryVault(Snapshot(profiles = listOf(Profile("a", "Sam")), documents = listOf(d1), entries = listOf(record("e0", "Bilan", listOf("d1")))))
        .also { it.pdfs[d1.sha256] = pdf1 }
    private fun vaultB() = MemoryVault(Snapshot(profiles = listOf(Profile("z", "Moi"))))

    /** A shares profile "a" in advanced mode, B joins it with its own access. */
    private fun pair(): Triple<MemoryVault, MemoryVault, Pair<ShareRunner, ShareRunner>> {
        val a = vaultA(); val b = vaultB()
        val ra = runner(a); val rb = runner(b)
        val shareA = ra.create("a", own, "Téléphone de Léa")
        rb.join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB)
        return Triple(a, b, ra to rb)
    }

    @Test fun createThenJoinBringsTheProfileAndNames() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        assertEquals(listOf("e0"), b.state.entries.map { it.id })
        assertEquals("Sam", b.state.profiles.single { it.id == "a" }.name)
        assertContentEquals(pdf1, b.pdfs.getValue(d1.sha256))
        assertEquals(ownB, b.shares.getValue("a").target)

        assertEquals("", ra.sync("a").error)
        assertEquals("", rb.sync("a").error)
        val devA = a.shares.getValue("a").meta.device; val devB = b.shares.getValue("a").meta.device
        assertNotEquals(devA, devB)
        val names = mapOf(devA to "Téléphone de Léa", devB to "Téléphone de Sam")
        assertEquals(names, a.shares.getValue("a").meta.devices)
        assertEquals(names, b.shares.getValue("a").meta.devices)
        assertTrue(a.shares.getValue("a").status.namePublished && b.shares.getValue("a").status.namePublished)
    }

    @Test fun aDeletedShareFolderIsAnErrorAndNothingIsSent() {
        val (a, _, runners) = pair()
        store.files.clear()
        a.add("e1")
        val status = runners.first.sync("a")
        assertTrue("introuvable" in status.error, status.error)
        assertTrue(store.files.isEmpty(), "the space is not started again with this phone's data only")
        assertEquals(1, a.shares.getValue("a").meta.pending.map { it.row }.distinct().size.coerceAtMost(1), "the edit stays to send")
    }

    @Test fun unsentNamesTheProfilesWithAWriteNotSentYet() {
        val (a, _, runners) = pair()
        val ra = runners.first
        ra.sync("a")
        assertEquals(emptyList(), ra.unsent())
        a.add("e1")
        // B26: what the lock must send before the vault closes.
        assertEquals(listOf("a"), ra.unsent())
        ra.sync("a")
        assertEquals(emptyList(), ra.unsent())
        // An ended share (rule 55) sends nothing any more: it is not waited for.
        a.add("e2")
        a.updateShare("a") { it.copy(status = it.status.copy(ended = ShareEnded(removed = true, by = "Sam", at = 1L))) }
        assertEquals(emptyList(), ra.unsent())
    }

    @Test fun aStoppedRunnerSendsNothingAndKeepsTheWrite() {
        val (a, _, runners) = pair()
        val ra = runners.first
        ra.sync("a")
        val before = a.shares.getValue("a").status
        a.add("e1")
        val files = store.files.keys.toSet()
        ra.stop()
        val status = ra.sync("a")
        assertEquals(before.error, status.error, "a stop is not a failure")
        assertEquals(files, store.files.keys.toSet())
        assertEquals(listOf("a"), ra.unsent(), "the write is sent at the next unlock")
    }

    @Test fun stopCutsTheSyncInProgressBeforeItsNextRequest() {
        val (a, _, runners) = pair()
        val ra = runners.first
        ra.sync("a")
        a.add("e1")
        var puts = 0
        store.beforeList = { ra.stop() }
        store.beforePut = { puts++ }
        ra.sync("a")
        store.beforeList = null; store.beforePut = null
        assertEquals(0, puts)
        assertEquals(listOf("a"), ra.unsent())
    }

    @Test fun syncExchangesWritesBothWays() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        a.add("e1"); b.add("e2")
        ra.sync("a"); rb.sync("a"); ra.sync("a")
        assertEquals(setOf("e0", "e1", "e2"), a.state.entries.map { it.id }.toSet())
        assertEquals(ShareRows.of(a.state, "a"), ShareRows.of(b.state, "a"))
        assertTrue(a.shares.getValue("a").meta.pending.isEmpty() && b.shares.getValue("a").meta.pending.isEmpty())
        assertTrue(a.shares.getValue("a").status.lastSync > 0)
    }

    @Test fun syncReportsWhatTheOtherPhoneSent() {
        val a = vaultA(); val b = vaultB()
        val news = ArrayList<Pair<String, ShareNews>>()
        val ra = runner(a); val rb = ShareRunner(b, { target, space -> targets += target to space; store }, received = { id, n -> news += id to n })
        val shareA = ra.create("a", own, "Téléphone de Léa")
        rb.join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB)
        ra.sync("a"); rb.sync("a")
        news.clear()
        a.add("e1")
        ra.sync("a")
        // Its own write sent back is no news for B's side; A's entry is.
        b.add("e2")
        rb.sync("a")
        val (id, got) = news.single()
        assertEquals("a", id)
        val devA = a.shares.getValue("a").meta.device
        assertEquals(mapOf("ENTRY/e1" to devA), got.rows)
        assertEquals("Téléphone de Léa", got.name(devA))
        assertEquals(mapOf("e1" to "Téléphone de Léa"), got.entries(b.state))
        assertEquals("1 nouveauté reçue", got.title(b.state))
        assertEquals("Téléphone de Léa : une consultation", got.detail(b.state))
        // Nothing new: no call.
        rb.sync("a")
        assertEquals(1, news.size)
    }

    @Test fun aPhoneSetToTheWrongTimeStampsOnTheStoreTime() {
        // B's phone runs a day behind: its edit made after A's would otherwise lose to it (the latest stamp wins).
        val day = 86_400_000L
        val a = vaultA(); val b = vaultB()
        var behind = false
        val clocked = object : ShareTransport by store {
            // The store's time against this phone's clock (the system clock here): a day ahead of it once the phone runs behind.
            override fun serverClock(): ServerClock? = System.currentTimeMillis().let { ServerClock(if (behind) it + day else it, it) }
        }
        val ra = ShareRunner(a, { _, _ -> clocked }); val rb = ShareRunner(b, { _, _ -> clocked })
        val shareA = ra.create("a", own, "Téléphone de Léa")
        rb.join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB)
        fun offset() = ShareLocal.clockOffset(b.shares.getValue("a").status, System.currentTimeMillis())
        assertEquals(0, offset())
        behind = true
        rb.sync("a")
        assertTrue(kotlin.math.abs(offset() - day) < 5_000, "${offset()}")
        // Its own error is not blamed on the other phone.
        assertFalse(b.shares.getValue("a").status.clockAhead)
        // A phone folder gives no reading: the offset learnt stays.
        val folder = ShareRunner(b, { _, _ -> store })
        folder.sync("a")
        assertTrue(kotlin.math.abs(offset() - day) < 5_000, "${offset()}")
        // B's next edit is stamped on the store's time, not a day behind.
        val before = System.currentTimeMillis()
        b.add("e9")
        assertTrue(b.shares.getValue("a").meta.pending.all { Hlc.parse(it.at).millis >= before + day - 1_000 })
    }

    @Test fun networkFailuresAreOffline() {
        val (_, b, runners) = pair()
        val (_, rb) = runners
        store.failGet = { java.net.UnknownHostException("nc.example") }
        val failed = rb.sync("a")
        assertTrue(failed.offline)
        assertEquals("Serveur introuvable. Vérifiez l'adresse et la connexion.", failed.error)
        store.failGet = { IllegalStateException("Paquet de synchronisation illisible.") }
        assertFalse(rb.sync("a").offline)
        store.failGet = null
        val ok = rb.sync("a")
        assertFalse(ok.offline)
        assertEquals("", ok.error)
        assertFalse(b.shares.getValue("a").status.offline)
    }

    @Test fun joinAndPullsThatChangeTheVaultAreCounted() {
        val a = vaultA(); val b = vaultB()
        val countA = ArrayList<String>(); val countB = ArrayList<String>()
        val ra = runner(a, changed = { countA += it }); val rb = runner(b, changed = { countB += it })
        val shareA = ra.create("a", own, "Téléphone de Léa")
        rb.join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB)
        assertEquals(emptyList(), countA)      // creating a share brings nothing
        assertEquals(listOf("a"), countB)      // joining brings the profile
        ra.sync("a"); rb.sync("a")
        assertEquals(emptyList(), countA)      // nothing new on either side
        assertEquals(listOf("a"), countB)
        a.add("e1"); ra.sync("a")
        assertEquals(emptyList(), countA)      // its own write sent: the local write already counted it
        rb.sync("a")
        assertEquals(listOf("a", "a"), countB) // the received write
    }

    @Test fun writeDuringPushIsNotLost() {
        val a = vaultA()
        val ra = runner(a)
        ra.create("a", own, "Téléphone de Léa")
        a.add("e1")
        var once = true
        store.beforePut = { path -> if (path.startsWith("journal-") && once) { once = false; a.add("e2") } }
        assertEquals("", ra.sync("a").error)
        val meta = a.shares.getValue("a").meta
        assertTrue(meta.pending.isNotEmpty())
        assertTrue(meta.pending.all { it.row == "${RowKind.ENTRY.name}/e2" })
        assertEquals(2, meta.nextPacket)
        assertEquals(setOf("e0", "e1", "e2"), a.state.entries.map { it.id }.toSet())
    }

    @Test fun writeDuringPullIsNotLost() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        b.add("e1"); rb.sync("a")
        var once = true
        val journalB = "journal-" + b.shares.getValue("a").meta.device
        store.beforeGet = { path -> if (path == journalB && once) { once = false; a.add("e2") } }
        assertEquals("", ra.sync("a").error)
        assertEquals(setOf("e0", "e1", "e2"), a.state.entries.map { it.id }.toSet())
        val pending = a.shares.getValue("a").meta.pending
        assertTrue(pending.isNotEmpty())
        assertTrue(pending.all { it.row == "${RowKind.ENTRY.name}/e2" })
    }

    @Test fun commitGivesUpAfterThreeChanges() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        b.add("e1"); rb.sync("a")
        var n = 0
        val journalB = "journal-" + b.shares.getValue("a").meta.device
        store.beforeGet = { path -> if (path == journalB) a.add("x${n++}") }
        val status = ra.sync("a")
        assertEquals("Le carnet a changé pendant la synchronisation, nouvel essai plus tard.", status.error)
        assertEquals(3, n)
        assertEquals(status, a.shares.getValue("a").status)
        assertFalse(a.state.entries.any { it.id == "e1" })
        store.beforeGet = null
        assertEquals("", ra.sync("a").error)
        assertTrue(a.state.entries.any { it.id == "e1" })
    }

    @Test fun failedPullKeepsVaultAndRecordsError() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        ra.sync("a")
        b.add("e1"); rb.sync("a")
        val state = a.state
        val before = a.shares.getValue("a")
        val journalB = "journal-" + b.shares.getValue("a").meta.device
        store.failGet = { path -> if (path == journalB) IOException("Réseau indisponible.") else null }
        val status = ra.sync("a")
        assertEquals("Réseau indisponible.", status.error)
        assertSame(state, a.state)
        val after = a.shares.getValue("a")
        assertEquals(before.meta, after.meta)
        assertEquals(before.status.copy(error = "Réseau indisponible."), after.status)

        store.failGet = null
        val ok = ra.sync("a")
        assertEquals("", ok.error)
        assertTrue(ok.lastSync >= before.status.lastSync)
        assertTrue(a.state.entries.any { it.id == "e1" })
    }

    @Test fun networkErrorsAreReportedInFrench() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        ra.sync("a")
        b.add("e1"); rb.sync("a")
        val journalB = "journal-" + b.shares.getValue("a").meta.device
        val cases = mapOf<Exception, String>(
            java.net.UnknownHostException("Unable to resolve host \"nc.example\"") to "Serveur introuvable. Vérifiez l'adresse et la connexion.",
            java.net.ConnectException("Failed to connect to nc.example") to "Connexion impossible au stockage.",
            java.net.NoRouteToHostException("No route") to "Connexion impossible au stockage.",
            java.net.SocketTimeoutException("timeout") to "Le stockage ne répond pas.",
            java.io.InterruptedIOException("timeout") to "Le stockage ne répond pas.",
            javax.net.ssl.SSLHandshakeException("Chain validation failed") to "Connexion sécurisée impossible avec le stockage.",
            IOException("unexpected end of stream") to "La synchronisation a échoué.",
            IllegalStateException("List contains more than one matching element.") to "La synchronisation a échoué.",
            IllegalArgumentException("Illegal base64 character 3f") to "La synchronisation a échoué.",
        )
        for ((thrown, french) in cases) {
            store.failGet = { path -> if (path == journalB) thrown else null }
            assertEquals(french, ra.sync("a").error, thrown.toString())
            assertEquals(french, a.shares.getValue("a").status.error)
        }
        store.failGet = { path -> if (path == journalB) IllegalStateException("Le dossier du partage est introuvable.") else null }
        assertEquals("Le dossier du partage est introuvable.", ra.sync("a").error)
        for (own in listOf("Partage illisible.", "Réponse du stockage illisible.", "Horloge invalide.", "Profil introuvable.", "Nextcloud a répondu 500.")) {
            store.failGet = { path -> if (path == journalB) IOException(own) else null }
            assertEquals(own, ra.sync("a").error)
        }
        store.failGet = null
        assertEquals("", ra.sync("a").error)
    }

    @Test fun unreadableShareIsReportedAndTheOthersStillSync() {
        val a = vaultA().also { it.write { s -> s.copy(profiles = s.profiles + Profile("o", "Autre")) } }
        val ra = runner(a)
        ra.create("a", own, "Téléphone de Léa")
        ra.create("o", own, "Téléphone de Léa", space = "esp-o")
        a.broken += "a"
        val all = ra.syncAll()
        assertEquals(setOf("a", "o"), all.keys)
        assertEquals("Partage illisible.", all.getValue("a").error)
        assertEquals("", all.getValue("o").error)
        assertTrue(a.shares.getValue("o").status.lastSync > 0)
    }

    @Test fun leaveSendsNothing() {
        val (a, _, runners) = pair()
        val (ra, _) = runners
        ra.sync("a")
        a.add("e1")
        val files = store.files.mapValues { it.value.toList() }
        store.beforePut = { fail("leave wrote $it") }
        ra.leave("a")
        assertEquals(files, store.files.mapValues { it.value.toList() })
        assertTrue(a.shares.isEmpty())
        assertTrue(a.state.profiles.any { it.id == "a" } && a.state.entries.any { it.id == "e1" })
    }

    @Test fun renamePublishesTheNewNameAtTheNextSync() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        val devA = a.shares.getValue("a").meta.device
        rb.sync("a")
        assertEquals("Téléphone de Léa", b.shares.getValue("a").meta.devices[devA])
        ra.rename("a", "Téléphone de Sam")
        assertEquals("Téléphone de Sam", a.shares.getValue("a").meta.devices[devA])
        assertFalse(a.shares.getValue("a").status.namePublished)
        ra.sync("a")
        assertTrue(a.shares.getValue("a").status.namePublished)
        assertEquals("Téléphone de Sam", ShareCrypto.openJournal(a.shares.getValue("a").keyBytes(), a.shares.getValue("a").meta.space, devA, store.files.getValue("journal-$devA")).name)
        // Phone B already knew A under its old name: the new one reaches it at its next sync.
        rb.sync("a")
        assertEquals("", b.shares.getValue("a").status.error)
        assertEquals("Téléphone de Sam", b.shares.getValue("a").meta.devices[devA])
        // B's own name stays its own, whatever the store holds for it.
        val devB = b.shares.getValue("a").meta.device
        assertEquals("Téléphone de Sam", b.shares.getValue("a").meta.devices[devB])
        rb.rename("a", "Tablette")
        rb.sync("a"); ra.sync("a")
        assertEquals("Tablette", a.shares.getValue("a").meta.devices[devB])
        assertEquals("Tablette", b.shares.getValue("a").meta.devices[devB])
        assertFailsWith<IllegalArgumentException> { ra.rename("a", "x".repeat(61)) }
    }

    @Test fun joinAttachesAProfileAlreadyHere() {
        // Rule 60 (board RetrouverCarnetDejaIci) and rule 55 after « Quitter »: the copy here is attached, nothing deleted.
        val a = vaultA()
        val ra = runner(a)
        val shareA = ra.create("a", own, "Téléphone de Léa")
        val b = MemoryVault(Snapshot(profiles = listOf(Profile("a", "Sam")), entries = listOf(record("e0", "Ancien bilan"), record("e9", "Note d'ici"))))
        val rb = runner(b)
        val share = rb.join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB)
        // What the space knows takes its version; what it never saw comes along and is sent.
        assertEquals("Bilan", b.state.entries.single { it.id == "e0" }.title)
        assertEquals("Note d'ici", b.state.entries.single { it.id == "e9" }.title)
        assertTrue(share.meta.pending.any { it.row == "${RowKind.ENTRY.name}/e9" })
        assertEquals(1, b.state.profiles.size)
        rb.sync("a"); ra.sync("a")
        assertEquals("Note d'ici", a.state.entries.single { it.id == "e9" }.title)
        assertEquals("Bilan", a.state.entries.single { it.id == "e0" }.title)
        // A second join of the same profile is refused.
        assertFailsWith<IllegalArgumentException> { rb.join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB) }
    }

    @Test fun joinAttachesTheLocalRecordsWithTheirDocumentsWhenAnotherIsRefused() {
        val a = vaultA()
        val shareA = runner(a).create("a", own, "Téléphone de Léa")
        val pdf9 = "%PDF-9".toByteArray()
        val d9 = Document("d9", "a", "ordonnance.pdf", Crypto.sha256(pdf9), pdf9.size.toLong())
        // e7 cites a document that is nowhere: refused, the batch with it fails; e8 and its document come along all the same.
        val b = MemoryVault(Snapshot(profiles = listOf(Profile("a", "Sam")), documents = listOf(d9),
            entries = listOf(record("e8", "Avec ordonnance", listOf("d9")), record("e7", "Sans pièce", listOf("d404")))))
        runner(b).join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB)
        assertEquals(listOf("d9"), b.state.entries.single { it.id == "e8" }.attachmentIds)
        assertNotNull(b.state.documents.find { it.id == "d9" })
    }

    /** B joins A's share, sends e5, then restores an older file: its share is kept paused, as the app does (rule 60). */
    private fun restoredOnB(): Triple<MemoryVault, MemoryVault, Pair<ShareRunner, ShareRunner>> {
        val a = vaultA()
        val ra = runner(a)
        val shareA = ra.create("a", own, "Téléphone de Léa")
        val b = vaultB()
        val rb = runner(b)
        rb.join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB)
        val file = b.state
        b.add("e5")
        assertEquals("", rb.sync("a").error)
        ra.sync("a")
        // The restore: the vault becomes the file's state, the share stays aside in pause.
        b.state = file.copy(entries = file.entries.map { if (it.id == "e0") it.copy(title = "Bilan du fichier") else it })
        b.shares["a"] = b.shares.getValue("a").let { it.copy(status = it.status.copy(restored = ShareRestored(1L, "Sam"))) }
        return Triple(a, b, ra to rb)
    }

    @Test fun aPausedShareExchangesNothing() {
        val (_, b, runners) = restoredOnB()
        val rb = runners.second
        val before = b.shares.getValue("a")
        val writes = store.files.toMap()
        b.add("e6")
        assertEquals(before.status, rb.sync("a"))
        assertEquals(writes.keys, store.files.keys)
        assertNull(b.state.entries.find { it.id == "e5" })
        // Recorded meanwhile: it leaves at « Reprendre ».
        assertTrue(b.shares.getValue("a").meta.pending.isNotEmpty())
    }

    @Test fun resumeBringsTheProfileBackUpToDateAndSendsWhatWasNoted() {
        val (a, b, runners) = restoredOnB()
        val (ra, rb) = runners
        val devicesA = a.shares.getValue("a").meta.devices.keys
        val devB = b.shares.getValue("a").meta.device
        b.add("e6")
        a.write { s -> s.copy(entries = s.entries.map { if (it.id == "e0") it.copy(title = "Bilan corrigé") else it }) }
        ra.sync("a")
        val share = rb.resume("a")
        assertNull(share.status.restored)
        // Its own send after the archive (e5) comes back too, the newest version of e0 wins, e6 noted while paused stays.
        assertNotNull(b.state.entries.find { it.id == "e5" })
        assertNotNull(b.state.entries.find { it.id == "e6" })
        assertEquals("Bilan corrigé", b.state.entries.single { it.id == "e0" }.title)
        // The same phone: same id, no new phone at the others.
        assertEquals(devB, share.meta.device)
        assertEquals("", rb.sync("a").error)
        ra.sync("a")
        assertNotNull(a.state.entries.find { it.id == "e6" })
        assertEquals("Bilan corrigé", a.state.entries.single { it.id == "e0" }.title)
        assertEquals(devicesA, a.shares.getValue("a").meta.devices.keys)
        assertFailsWith<IllegalArgumentException> { rb.resume("a") }
    }

    @Test fun resumeWaitsForThisPhonesOwnSendsToBeOnTheStore() {
        val (_, b, runners) = restoredOnB()
        val path = ShareEngine.JOURNAL + b.shares.getValue("a").meta.device
        val journal = store.files.getValue(path)
        store.files.remove(path)
        val before = b.shares.getValue("a")
        assertEquals(ShareRunner.OWN_BEHIND, assertFailsWith<java.io.IOException> { runners.second.resume("a") }.message)
        assertEquals(before, b.shares.getValue("a"))
        store.files[path] = journal
        runners.second.resume("a")
        assertNotNull(b.state.entries.find { it.id == "e5" })
    }

    @Test fun resumeBringsBackAProfileTheFileDidNotHold() {
        val (_, b, runners) = restoredOnB()
        b.state = Snapshot(profiles = listOf(Profile("z", "Moi")))
        b.shares["a"] = b.shares.getValue("a").let { it.copy(status = it.status.copy(restored = ShareRestored(1L, "Sam", absent = true))) }
        // A local write elsewhere keeps the paused share of the missing profile.
        b.write { it.copy(profiles = it.profiles + Profile("y", "Autre")) }
        assertTrue("a" in b.shares)
        runners.second.resume("a")
        assertEquals("Sam", b.state.profiles.single { it.id == "a" }.name)
        assertNotNull(b.state.entries.find { it.id == "e5" })
    }

    @Test fun aScannedInvitationResumesAPausedShare() {
        val (a, b, runners) = restoredOnB()
        val invite = ShareInvite.decode(a.shares.getValue("a").invite("Sam").encode())
        val share = runners.second.join(invite, "Autre nom", ownB)
        assertNull(share.status.restored)
        assertNotNull(b.state.entries.find { it.id == "e5" })
    }

    @Test fun createUsesTheGivenSpace() {
        val a = vaultA()
        val share = runner(a).create("a", owner, "Téléphone de Léa", space = "esp1")
        assertEquals("esp1", share.meta.space)
        assertEquals(share, a.shares.getValue("a"))
        assertEquals(owner to "esp1", targets.last())
        assertEquals("esp1", ShareCrypto.openArchive(share.keyBytes(), "esp1", store.files.getValue("archive")).space)
        assertEquals(32, share.keyBytes().size)
        assertEquals(mapOf(share.meta.device to "Téléphone de Léa"), share.meta.devices)
        assertTrue(share.status.namePublished)
        assertTrue(Regex("[0-9a-f]{16}").matches(share.meta.device))
    }

    @Test fun createRefusesAJoinedTargetAndASharedProfile() {
        val a = vaultA()
        val ra = runner(a)
        assertFailsWith<IllegalArgumentException> { ra.create("a", ShareNextcloud.linkTarget("webdav", owner.link!!), "Téléphone de Léa") }
        assertTrue(a.shares.isEmpty())
        ra.create("a", own, "Téléphone de Léa")
        assertFailsWith<IllegalArgumentException> { ra.create("a", own, "Téléphone de Léa") }
    }

    @Test fun joinWithLinkUsesThePublicLink() {
        val a = vaultA()
        val shareA = runner(a).create("a", owner, "Téléphone de Léa", space = "esp1")
        val invite = ShareInvite.decode(shareA.invite("Sam").encode())
        val b = vaultB()
        val joined = runner(b).join(invite, "Téléphone de Sam")
        val target = b.shares.getValue("a").target
        assertEquals(joined.target, target)
        assertEquals(ShareAccess.LINK, target.access)
        assertEquals("anonymous", target.user)
        assertEquals(owner.link!!.url, target.url)
        assertEquals(owner.link!!.password, target.secret)
        assertEquals(target to "esp1", targets.last())
        assertTrue(b.state.entries.any { it.id == "e0" })
    }

    @Test fun joinWithKeyOnlyInviteNeedsOwnAccess() {
        val a = vaultA()
        val invite = ShareInvite.decode(runner(a).create("a", own, "Téléphone de Léa").invite("Sam").encode())
        val b = vaultB()
        val state = b.state
        val rb = runner(b)
        val e = assertFailsWith<IllegalArgumentException> { rb.join(invite, "Téléphone de Sam") }
        assertEquals("Cette invitation ne contient que la clé : choisissez WebDAV ou un dossier du téléphone pour rejoindre.", e.message)
        assertTrue(b.shares.isEmpty()); assertSame(state, b.state)
        assertFailsWith<IllegalArgumentException> { rb.join(invite, "Téléphone de Sam", ShareNextcloud.linkTarget("webdav", owner.link!!)) }
        assertTrue(b.shares.isEmpty())

        rb.join(invite, "Téléphone de Sam", ownB)
        assertEquals(ownB, b.shares.getValue("a").target)
        assertTrue(b.state.entries.any { it.id == "e0" })
    }

    @Test fun checkpointIsRewrittenWhenDue() {
        val a = vaultA()
        val ra = runner(a)
        ra.create("a", own, "Téléphone de Léa")
        val eightDays = System.currentTimeMillis() - 8 * 86_400_000L
        a.updateShare("a") { it.copy(status = it.status.copy(lastCheckpoint = eightDays)) }
        val before = store.files.getValue("archive")
        a.add("e1")
        val status = ra.sync("a")
        assertEquals("", status.error)
        assertFalse(before.contentEquals(store.files.getValue("archive")))
        assertEquals(1, status.checkpointPacket)
        assertTrue(status.lastCheckpoint > eightDays)
        assertEquals(status, a.shares.getValue("a").status)
        val checkpoint = ShareCrypto.openArchive(a.shares.getValue("a").keyBytes(), a.shares.getValue("a").meta.space, store.files.getValue("archive"))
        assertTrue(checkpoint.rows.keys.any { it == "${RowKind.ENTRY.name}/e1" })

        val again = store.files.getValue("archive")
        a.add("e2"); ra.sync("a")   // one packet since, but the checkpoint is fresh
        assertContentEquals(again, store.files.getValue("archive"))
    }

    // B4: a packet missing while later ones of the same phone are there is a gap, not the end: told, then read once it comes back.
    @Test fun missingPacketBeforeLaterOnesIsReported() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        b.add("e1"); rb.sync("a"); b.add("e2"); rb.sync("a"); b.add("e3"); rb.sync("a")
        val devB = b.shares.getValue("a").meta.device
        val shareB = b.shares.getValue("a")
        val path = "journal-$devB"
        val kept = store.files.getValue(path)
        val journal = ShareCrypto.openJournal(shareB.keyBytes(), shareB.meta.space, devB, kept)
        store.files[path] = ShareCrypto.sealJournal(shareB.keyBytes(), journal.copy(packets = journal.packets.filter { it.number != 2L }))
        val status = ra.sync("a")
        assertEquals("", status.error)
        assertEquals(1, status.unreadable)
        assertEquals(setOf("e0", "e1"), a.state.entries.map { it.id }.toSet())
        assertEquals(1L, a.shares.getValue("a").meta.applied[devB])
        store.files[path] = kept
        assertEquals(0, ra.sync("a").unreadable)
        assertEquals(setOf("e0", "e1", "e2", "e3"), a.state.entries.map { it.id }.toSet())
        // The last packet of a phone is not a gap: nothing after it.
        assertEquals(0, ra.sync("a").unreadable)
    }

    // B5: joining sets each PDF aside as soon as it is read; a retry after a local write does not download it again.
    @Test fun joinSetsPiecesAsideOnceEvenWhenRetried() {
        val a = vaultA(); val b = vaultB()
        val shareA = runner(a).create("a", own, "Téléphone de Léa")
        var writes = 0
        store.beforeGet = { path -> if (path == "journal-${shareA.meta.device}" && writes++ == 0) b.write { it.copy(profiles = it.profiles + Profile("y", "Autre")) } }
        store.reads.clear()
        runner(b).join(ShareInvite.decode(shareA.invite("Sam").encode()), "Téléphone de Sam", ownB)
        assertEquals(2, writes)   // the first commit failed on the local write: a second attempt
        assertEquals(listOf("documents-${shareA.meta.device}-1"), store.reads.filter { it.startsWith("documents-") || it.startsWith("pieces/") })
        assertContentEquals(pdf1, b.pdfs.getValue(d1.sha256))
        assertTrue(b.staged.isEmpty())
        assertEquals(setOf(d1.sha256), b.shares.getValue("a").status.packedPieces)
    }

    // B16: the pieces known whole on the store are not downloaded again at each checkpoint, even by a new runner.
    @Test fun checkpointDoesNotDownloadKnownPiecesAgain() {
        val a = vaultA()
        runner(a).create("a", own, "Téléphone de Léa")
        assertEquals(setOf(d1.sha256), a.shares.getValue("a").status.packedPieces)
        val pack = "documents-${a.shares.getValue("a").meta.device}-1"
        val eightDays = System.currentTimeMillis() - 8 * 86_400_000L
        a.updateShare("a") { it.copy(status = it.status.copy(lastCheckpoint = eightDays)) }
        a.add("e1")
        store.reads.clear()
        val status = runner(a).sync("a")
        assertEquals("", status.error)
        assertTrue(status.lastCheckpoint > eightDays)
        assertEquals(emptyList(), store.reads.filter { it.startsWith("documents-") || it.startsWith("pieces/") })
        // A documents file gone from the store is packed again at the next checkpoint.
        store.files.remove(pack)
        a.updateShare("a") { it.copy(status = it.status.copy(lastCheckpoint = eightDays)) }
        a.add("e2")
        assertEquals("", runner(a).sync("a").error)
        assertTrue(pack in store.files)
        // A removed PDF leaves the list.
        a.write { it.copy(entries = it.entries.map { e -> e.copy(attachmentIds = emptyList()) }, documents = emptyList()) }
        assertEquals(emptySet(), runner(a).sync("a").packedPieces)
    }

    // B15: renaming (or leaving) does not wait for the end of a slow sync: it stops before its next request, without an error.
    @Test fun renameStopsASlowSyncBeforeItsNextRequest() {
        val (a, _, runners) = pair()
        val ra = runners.first
        val before = ra.sync("a")
        val inList = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        var first = true
        store.beforeList = { prefix -> if (prefix == "" && first) { first = false; inList.countDown(); release.await() } }
        var result: ShareStatus? = null
        val sync = Thread { result = ra.sync("a") }.apply { start() }
        assertTrue(inList.await(5, java.util.concurrent.TimeUnit.SECONDS))
        val rename = Thread { ra.rename("a", "Nouveau nom") }.apply { start() }
        while (rename.state != Thread.State.WAITING && rename.state != Thread.State.TIMED_WAITING) Thread.sleep(5)
        store.reads.clear()
        release.countDown()
        sync.join(5_000); rename.join(5_000)
        assertFalse(sync.isAlive || rename.isAlive)
        assertEquals(emptyList(), store.reads)          // no request after the listing in flight
        assertEquals("", result!!.error)
        assertEquals(before.lastSync, result!!.lastSync)
        val device = a.shares.getValue("a").meta.device
        assertEquals("Nouveau nom", a.shares.getValue("a").meta.devices[device])
        store.beforeList = null
        assertEquals("", ra.sync("a").error)
    }

    @Test fun clockAheadIsReported() {
        val a = vaultA()
        val ra = runner(a, now = { System.currentTimeMillis() - 2 * 86_400_000L })
        ra.create("a", own, "Téléphone de Léa")
        a.add("e1")   // stamped by the real clock, two days ahead of the runner's
        assertTrue(ra.sync("a").clockAhead)
    }

    @Test fun joinBeforeFilesArriveIsRefused() {
        val a = vaultA()
        val invite = ShareInvite.decode(runner(a).create("a", own, "Téléphone de Léa").invite("Sam").encode())
        store.files.clear()   // the sync app has not copied anything yet
        val b = vaultB()
        val state = b.state
        val e = assertFailsWith<IllegalArgumentException> { runner(b).join(invite, "Téléphone de Sam", ownB) }
        assertEquals("Aucun partage de ce profil dans ce stockage : vérifiez l'adresse ou le dossier ; avec une application de synchronisation, " +
            "attendez qu'elle ait copié les fichiers, puis réessayez.", e.message)
        assertTrue(b.shares.isEmpty()); assertSame(state, b.state)
        assertTrue(store.files.isEmpty())
    }

    @Test fun joinWithAFolderForAWebdavInvite() {
        val a = vaultA()
        val invite = ShareInvite.decode(runner(a).create("a", own, "Téléphone de Léa").invite("Sam").encode())
        assertEquals("webdav", invite.transport); assertNull(invite.link)
        val b = vaultB()
        val folder = ShareFolder.target("content://com.android.externalstorage.documents/tree/primary%3ACarnet")
        runner(b).join(invite, "Téléphone de Sam", folder)
        assertEquals(folder, b.shares.getValue("a").target)
        assertEquals("dossier", b.shares.getValue("a").target.transport)
        assertEquals(folder to invite.space, targets.last())
        assertTrue(b.state.entries.any { it.id == "e0" })
    }

    @Test fun retargetKeepsTheShare() {
        val a = vaultA()
        val ra = runner(a)
        val first = ShareFolder.target("content://provider/tree/ancien")
        ra.create("a", first, "Téléphone de Léa")
        a.updateShare("a") { it.copy(status = it.status.copy(error = "Carnet Santé n'a plus accès au dossier du partage : choisissez-le de nouveau dans le partage du profil.")) }
        val before = a.shares.getValue("a")
        val second = ShareFolder.target("content://provider/tree/nouveau")
        ra.retarget("a", second)
        val after = a.shares.getValue("a")
        assertEquals(second, after.target)
        assertEquals("", after.status.error)
        assertEquals(before.meta, after.meta); assertEquals(before.key, after.key)
        // The pieces packed on the old store are packed again on the new one where missing.
        assertEquals(setOf(d1.sha256), before.status.packedPieces)
        assertEquals(before.status.copy(error = "", packedPieces = emptySet()), after.status)

        assertFailsWith<IllegalArgumentException> { ra.retarget("a", own) }   // another transport
        assertFailsWith<IllegalArgumentException> { ra.retarget("a", second.copy(access = ShareAccess.LINK)) }
        assertFailsWith<IllegalArgumentException> { ra.retarget("z", second) }
        assertEquals(second, a.shares.getValue("a").target)
        assertEquals("", ra.sync("a").error)
        assertEquals(second to before.meta.space, targets.last())
    }

    @Test fun retargetToAFolderWithoutTheShareIsRefused() {
        val a = vaultA()
        val first = ShareFolder.target("content://provider/tree/ancien")
        val parent = ShareFolder.target("content://provider/tree/parent")
        val empty = HookTransport()
        val ra = ShareRunner(a, { target, _ -> if (target == parent) empty else store })
        ra.create("a", first, "Téléphone de Léa")
        val error = "Carnet Santé n'a plus accès au dossier du partage : choisissez-le de nouveau dans le partage du profil."
        a.updateShare("a") { it.copy(status = it.status.copy(error = error)) }
        val before = a.shares.getValue("a")
        val e = assertFailsWith<IllegalArgumentException> { ra.retarget("a", parent) }
        assertEquals("Aucun partage de ce profil dans ce stockage : vérifiez l'adresse ou le dossier ; avec une application de synchronisation, " +
            "attendez qu'elle ait copié les fichiers, puis réessayez.", e.message)
        assertEquals(before, a.shares.getValue("a"))   // target and error unchanged
        assertTrue(empty.files.isEmpty())   // nothing written to the wrong folder
    }

    @Test fun messageOfIsFrenchForTheAppsOwnCalls() {
        assertEquals("Serveur introuvable. Vérifiez l'adresse et la connexion.", ShareRunner.messageOf(java.net.UnknownHostException("nc.example")))
        assertEquals("Le stockage ne répond pas.", ShareRunner.messageOf(java.net.SocketTimeoutException("timeout")))
        assertEquals("La connexion à Nextcloud a expiré : recommencez.", ShareRunner.messageOf(IOException("La connexion à Nextcloud a expiré : recommencez.")))
        assertEquals("La synchronisation a échoué.", ShareRunner.messageOf(IOException("unexpected end of stream")))
        assertEquals("La synchronisation a échoué.", ShareRunner.messageOf(RuntimeException("boom")))
    }
}
