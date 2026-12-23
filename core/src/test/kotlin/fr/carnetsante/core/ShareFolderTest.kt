package fr.carnetsante.core

import org.junit.Test
import java.io.IOException
import kotlin.test.*

/**
 * A picked folder in memory, with the habits of real Storage Access Framework providers: a name that exists already is
 * de-duplicated to `name (1)` on create and rename (like the platform's file system provider), and switches for a tree that
 * cannot rename, a write that drops its last byte, files kept cloud-only and a revoked permission.
 */
class MemoryTree : ShareFolderTree {
    class Node(val folder: Boolean, var bytes: ByteArray, var modified: Long)

    /** Nodes by full path (`space/paquets/…`). */
    val nodes = LinkedHashMap<String, Node>()
    /** Every content ever stored at a path, in order. */
    val history = HashMap<String, MutableList<ByteArray>>()
    val reads = ArrayList<String>()
    var calls = 0
    var renames = true
    var dropLastByte = false
    var security = false
    val cloudOnly = HashSet<String>()
    var time = 0L
    var beforeRename: ((String) -> Unit)? = null
    var beforeCreate: ((String) -> Unit)? = null

    private fun key(dir: List<String>, name: String = "") = (dir + name).filter { it.isNotEmpty() }.joinToString("/")
    private fun enter() { calls++; if (security) throw SecurityException("Permission Denial") }

    /** Stores [bytes] at the full [path] directly, as the third-party sync app would; parent folders are created. */
    fun file(path: String, bytes: ByteArray, modified: Long = time) {
        val parts = path.split('/')
        for (i in 1 until parts.size) nodes.getOrPut(parts.take(i).joinToString("/")) { Node(true, ByteArray(0), modified) }
        nodes[path] = Node(false, bytes.copyOf(), modified)
    }

    fun files(): Map<String, ByteArray> = nodes.filterValues { !it.folder }.mapValues { it.value.bytes }

    private fun store(path: String, bytes: ByteArray) {
        val written = if (dropLastByte && bytes.isNotEmpty()) bytes.copyOf(bytes.size - 1) else bytes.copyOf()
        val node = nodes[path]
        if (node == null) nodes[path] = Node(false, written, time) else { node.bytes = written; node.modified = time }
        history.getOrPut(path) { ArrayList() } += written
    }

    private fun unique(dir: List<String>, name: String): String {
        if (key(dir, name) !in nodes) return name
        var n = 1
        while (key(dir, "$name ($n)") in nodes) n++
        return "$name ($n)"
    }

    override fun children(dir: List<String>): List<ShareFolderTree.Entry>? {
        enter()
        val base = key(dir)
        if (base.isNotEmpty() && nodes[base]?.folder != true) return null
        return nodes.filterKeys { it.substringBeforeLast('/', "") == base && it != base }
            .map { (k, v) -> ShareFolderTree.Entry(k.substringAfterLast('/'), v.folder, v.modified) }
    }

    override fun read(dir: List<String>, name: String): ByteArray? {
        enter()
        val path = key(dir, name)
        reads += path
        val node = nodes[path]?.takeIf { !it.folder } ?: return null
        if (path in cloudOnly) throw IOException("Document is not available offline")
        return node.bytes.copyOf()
    }

    override fun create(dir: List<String>, name: String, bytes: ByteArray): String {
        enter()
        beforeCreate?.invoke(name)
        for (i in 1..dir.size) nodes.getOrPut(key(dir.take(i))) { Node(true, ByteArray(0), time) }
        val given = unique(dir, name)
        store(key(dir, given), bytes)
        return given
    }

    override fun rename(dir: List<String>, from: String, to: String): String? {
        enter()
        if (!renames) return null
        beforeRename?.invoke(to)
        val node = nodes.remove(key(dir, from)) ?: throw IOException("Missing $from")
        val given = unique(dir, to)
        nodes[key(dir, given)] = node
        history.getOrPut(key(dir, given)) { ArrayList() } += node.bytes.copyOf()
        return given
    }

    override fun overwrite(dir: List<String>, name: String, bytes: ByteArray) {
        enter()
        if (nodes[key(dir, name)]?.folder != false) throw IOException("Missing $name")
        store(key(dir, name), bytes)
    }

    override fun delete(dir: List<String>, name: String) {
        enter()
        val path = key(dir, name)
        nodes.keys.removeAll { it == path || it.startsWith("$path/") }
    }
}

class ShareFolderTest {
    private val space = "esp1"
    private val tree = MemoryTree()
    private fun transport(t: MemoryTree = tree, hasAccess: () -> Boolean = { true }, now: () -> Long = { t.time }) =
        ShareFolderTransport(t, space, hasAccess, now = now)
    private val exists = "Ce paquet existe déjà sur le stockage."
    private val packet = "paquets/0123456789abcdef/000000000001"
    private val full = "$space/$packet"
    private val bytes = "paquet scellé".toByteArray()
    private val other = "autre paquet".toByteArray()

    private fun leftovers(t: MemoryTree = tree) = t.nodes.keys.filter { '(' in it || ShareFolder.TEMP_PREFIX in it }

    @Test fun aCutReplaceKeepsTheOldFile() {
        val t = transport()
        t.put("journal-0123456789abcdef", byteArrayOf(1), overwrite = true)
        t.put("journal-0123456789abcdef", byteArrayOf(2), overwrite = true)   // a normal replace: the old copy goes
        assertContentEquals(byteArrayOf(2), t.get("journal-0123456789abcdef"))
        assertTrue(tree.nodes.keys.none { ShareFolder.OLD_PREFIX in it })
        // The new file cannot take the name: the old one is never lost.
        tree.beforeRename = { to -> if (to == "journal-0123456789abcdef") throw IOException("coupé") }
        assertFailsWith<IOException> { t.put("journal-0123456789abcdef", byteArrayOf(3), overwrite = true) }
        assertContentEquals(byteArrayOf(2), t.get("journal-0123456789abcdef"))
        tree.beforeRename = null
        assertContentEquals(byteArrayOf(2), t.get("journal-0123456789abcdef"))
        assertTrue(tree.nodes.keys.none { ShareFolder.OLD_PREFIX in it })   // given its name back
        // Cut after setting aside (the app stopped): the listing gives the file its name back.
        val (dir, _) = ShareFolder.locate(space, "")
        tree.rename(dir, "journal-0123456789abcdef", ShareFolder.OLD_PREFIX + "journal-0123456789abcdef")
        assertEquals(listOf("journal-0123456789abcdef"), t.list(""))
        assertContentEquals(byteArrayOf(2), tree.read(dir, "journal-0123456789abcdef"))
    }

    // --- The transport over one tree ---

    @Test fun conflictCopiesAndTempsAreIgnored() {
        tree.time = 1_000_000_000L
        val dir = "$space/paquets/0123456789abcdef"
        tree.file("$dir/000000000001", bytes)
        tree.file("$dir/000000000001.sync-conflict-20261216-101010-ABCDEFG", other)
        tree.file("$dir/000000000001 (1)", other)
        tree.file("$dir/.carnet-tmp-00ff00ff00ff00ff", other)
        tree.file("$dir/.stfolder", ByteArray(0))
        tree.file("$dir/sous/000000000001", bytes)
        val t = transport()
        assertEquals(listOf("paquets/0123456789abcdef/000000000001", "paquets/0123456789abcdef/sous/"), t.list("paquets/0123456789abcdef/"))
        assertEquals(listOf("paquets/0123456789abcdef/"), t.list("paquets/"))
        for (bad in listOf("paquets/0123456789abcdef/000000000001.sync-conflict-20261216-101010-ABCDEFG", "paquets/0123456789abcdef/000000000001 (1)",
            "paquets/0123456789abcdef/.carnet-tmp-00ff00ff00ff00ff", "paquets/0123456789abcdef/.stfolder")) {
            assertEquals("Chemin de partage invalide.", assertFailsWith<IllegalArgumentException> { t.get(bad) }.message)
        }
        assertTrue(tree.reads.isEmpty())
        assertTrue("$dir/.carnet-tmp-00ff00ff00ff00ff" in tree.nodes)   // fresh: kept
    }

    @Test fun putWithoutOverwriteFailsWhenPresent() {
        tree.file(full, bytes)
        val t = transport()
        assertEquals(exists, assertFailsWith<IllegalStateException> { t.put(packet, other, overwrite = false) }.message)
        val writes = tree.history.values.sumOf { it.size }
        t.put(packet, bytes, overwrite = false)
        assertEquals(writes, tree.history.values.sumOf { it.size })
        assertContentEquals(bytes, tree.files().getValue(full))
        assertTrue(leftovers().isEmpty())
    }

    @Test fun putWritesThroughATempThenRenames() {
        val t = transport()
        t.put(packet, bytes, overwrite = false)
        assertContentEquals(bytes, t.get(packet))
        assertTrue(tree.history.getValue(full).all { it.contentEquals(bytes) })
        assertTrue(tree.history.keys.any { ShareFolder.isTempName(it.substringAfterLast('/')) })   // went through a temp
        assertTrue(leftovers().isEmpty())

        tree.dropLastByte = true   // a cut write never reaches the final name
        assertEquals(ShareFolder.INCOMPLETE, assertFailsWith<IOException> { t.put("pieces/abc", bytes, overwrite = false) }.message)
        assertNull(tree.history["$space/pieces/abc"])
        assertTrue(leftovers().isEmpty())
    }

    @Test fun putWithoutRenameWritesThenVerifies() {
        tree.renames = false
        val t = transport()
        t.put(packet, bytes, overwrite = false)
        assertContentEquals(bytes, tree.files().getValue(full))
        assertTrue(leftovers().isEmpty())
        t.put("appareils/0123456789abcdef", other, overwrite = false)
        assertContentEquals(other, tree.files().getValue("$space/appareils/0123456789abcdef"))
        assertTrue(leftovers().isEmpty())

        tree.dropLastByte = true
        assertEquals(ShareFolder.INCOMPLETE, assertFailsWith<IOException> { t.put("pieces/abc", bytes, overwrite = false) }.message)
        assertEquals(ShareFolder.INCOMPLETE, assertFailsWith<IOException> { transport().put("pieces/abd", bytes, overwrite = false) }.message)
        assertFalse("$space/pieces/abc" in tree.nodes || "$space/pieces/abd" in tree.nodes)
        assertTrue(leftovers().isEmpty())
    }

    @Test fun renameClashCountsAsPresent() {
        tree.beforeRename = { name -> if (name == "000000000001") tree.file(full, bytes) }
        transport().put(packet, bytes, overwrite = false)
        assertContentEquals(bytes, tree.files().getValue(full))
        assertTrue(leftovers().isEmpty())

        tree.nodes.clear()
        tree.beforeRename = { name -> if (name == "000000000001") tree.file(full, other) }
        assertEquals(exists, assertFailsWith<IllegalStateException> { transport().put(packet, bytes, overwrite = false) }.message)
        assertContentEquals(other, tree.files().getValue(full))
        assertTrue(leftovers().isEmpty())

        val plain = MemoryTree().apply { renames = false }
        plain.beforeCreate = { name -> if (name == "000000000001") plain.file(full, other) }
        assertEquals(exists, assertFailsWith<IllegalStateException> { transport(plain).put(packet, bytes, overwrite = false) }.message)
        assertContentEquals(other, plain.files().getValue(full))
        assertTrue(leftovers(plain).isEmpty())
    }

    @Test fun overwriteReplacesTheFile() {
        for (renames in listOf(true, false)) {
            val t = MemoryTree().apply { this.renames = renames }
            t.file("$space/instantane", bytes)
            val transport = transport(t)
            transport.put("instantane", other, overwrite = true)
            assertContentEquals(other, t.files().getValue("$space/instantane"), "renames=$renames")
            transport.put("instantane", bytes, overwrite = true)   // the second one knows whether the tree renames
            assertContentEquals(bytes, t.files().getValue("$space/instantane"), "renames=$renames")
            transport.put("appareils/0123456789abcdef", other, overwrite = true)   // absent: written as new
            assertContentEquals(other, t.files().getValue("$space/appareils/0123456789abcdef"))
            assertTrue(t.history.values.flatten().all { it.contentEquals(bytes) || it.contentEquals(other) })
            assertTrue(leftovers(t).isEmpty(), "renames=$renames")
        }
    }

    @Test fun absentIsNullOrEmpty() {
        val t = transport()
        assertNull(t.get("instantane"))
        assertNull(t.get(packet))
        assertEquals(emptyList(), t.list("paquets/"))
        tree.file("$space/instantane", bytes)
        assertEquals(emptyList(), t.list("appareils/"))
        assertEquals(listOf("instantane"), t.list(""))
    }

    @Test fun cloudOnlyFileSaysSo() {
        tree.file(full, bytes)
        tree.cloudOnly += full
        assertEquals(ShareFolder.UNAVAILABLE, assertFailsWith<IOException> { transport().get(packet) }.message)
    }

    @Test fun revokedPermissionSaysSo() {
        tree.file(full, bytes)
        val revoked = transport(hasAccess = { false })
        for (call in listOf<() -> Unit>({ revoked.get(packet) }, { revoked.list("paquets/") }, { revoked.put("instantane", bytes, overwrite = true) }))
            assertEquals(ShareFolder.REVOKED, assertFailsWith<IOException> { call() }.message)
        assertEquals(0, tree.calls)

        tree.security = true
        val t = transport()
        for (call in listOf<() -> Unit>({ t.get(packet) }, { t.list("paquets/") }, { t.put("instantane", bytes, overwrite = true) }))
            assertEquals(ShareFolder.REVOKED, assertFailsWith<IOException> { call() }.message)
    }

    @Test fun pathsAreMapped() {
        assertEquals(listOf("s", "paquets", "0123456789abcdef") to "000000000001", ShareFolder.locate("s", "paquets/0123456789abcdef/000000000001"))
        assertEquals(listOf("s", "paquets") to "", ShareFolder.locate("s", "paquets/"))
        assertEquals(listOf("s") to "instantane", ShareFolder.locate("s", "instantane"))
        assertEquals(listOf("s") to "", ShareFolder.locate("s", ""))
        for (bad in listOf("paquets/../x", "..", ".", "a b", "x.y", "paquets//x", "/x", "pieces/abc (1)"))
            assertEquals("Chemin de partage invalide.", assertFailsWith<IllegalArgumentException> { ShareFolder.locate("s", bad) }.message, bad)
        assertFailsWith<IllegalArgumentException> { ShareFolder.locate("x.y", "instantane") }
        assertEquals(ShareTarget("dossier", "content://tree/1"), ShareFolder.target("content://tree/1"))
        assertEquals(ShareAccess.OWN, ShareFolder.target("content://tree/1").access)
        val temp = ShareFolder.tempName { ByteArray(it) { 0xab.toByte() } }
        assertEquals(".carnet-tmp-abababababababab", temp)
        assertTrue(ShareFolder.isTempName(temp)); assertFalse(ShareFolder.isShareName(temp))
        assertFalse(ShareFolder.isTempName("000000000001"))
        assertTrue(ShareFolder.isShareName("0123456789abcdef") && ShareFolder.isShareName("instantane") && ShareFolder.isShareName(newId()))
        assertFalse(ShareFolder.isShareName("x".repeat(129)) || ShareFolder.isShareName("") || ShareFolder.isShareName(".nomedia"))
    }

    @Test fun staleTempsAreCleaned() {
        val now = 100 * 86_400_000L
        tree.time = now
        val dir = "$space/paquets/0123456789abcdef"
        tree.file("$dir/.carnet-tmp-0000000000000001", bytes, modified = now - 25 * 3_600_000L)
        tree.file("$dir/.carnet-tmp-0000000000000002", bytes, modified = now - 3_600_000L)
        tree.file("$dir/.carnet-tmp-zz", bytes, modified = now - 25 * 3_600_000L)   // not of this format
        tree.file("$dir/000000000001", bytes, modified = now - 25 * 3_600_000L)
        assertEquals(listOf("paquets/0123456789abcdef/000000000001"), transport().list("paquets/0123456789abcdef/"))
        assertFalse("$dir/.carnet-tmp-0000000000000001" in tree.nodes)
        assertTrue("$dir/.carnet-tmp-0000000000000002" in tree.nodes)
        assertTrue("$dir/.carnet-tmp-zz" in tree.nodes)
        assertTrue("$dir/000000000001" in tree.nodes)
    }

    // --- The engine through two folders and a third-party sync ---

    private val pdf1 = "%PDF-1.7 compte-rendu".toByteArray()
    private val d1 = Document("d1", "a", "compte-rendu.pdf", Crypto.sha256(pdf1), pdf1.size.toLong())
    private val pdf2 = "%PDF-1.7 ordonnance".toByteArray()
    private val d2 = Document("d2", "a", "ordonnance.pdf", Crypto.sha256(pdf2), pdf2.size.toLong())
    private fun record(id: String, attachments: List<String> = emptyList()) =
        Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Visite $id", "2026-11-10")).copy(id = id, attachmentIds = attachments)
    private fun MemoryVault.add(id: String) = write { it.copy(entries = it.entries + record(id)) }
    private fun MemoryVault.addWithPdf(id: String) {
        pdfs[d2.sha256] = pdf2
        write { it.copy(documents = it.documents + d2, entries = it.entries + record(id, listOf("d2"))) }
    }

    private val trees = HashMap<String, MemoryTree>()
    private val treeA = MemoryTree().also { trees["content://a/tree/carnet"] = it }
    private val treeB = MemoryTree().also { trees["content://b/tree/carnet"] = it }
    private fun runner(vault: ShareVault) = ShareRunner(vault, { target, space ->
        assertEquals(ShareFolder.TRANSPORT, target.transport)
        ShareFolderTransport(trees.getValue(target.url), space)
    })

    /** The third-party sync app: copies the files of [from] into [to] (all, or those [only] keeps), maybe altered by [change]. */
    private fun copy(from: MemoryTree, to: MemoryTree, only: (String) -> Boolean = { true }, change: (String, ByteArray) -> ByteArray = { _, b -> b }) {
        for ((path, b) in from.files()) if (only(path)) to.file(path, change(path, b))
    }

    private fun vaultA() = MemoryVault(Snapshot(profiles = listOf(Profile("a", "Sam")), documents = listOf(d1), entries = listOf(record("e0", listOf("d1")))))
        .also { it.pdfs[d1.sha256] = pdf1 }

    /** A shares profile "a" into its folder, the sync app copies it, B joins from its own folder. */
    private fun pair(): Triple<MemoryVault, MemoryVault, Pair<ShareRunner, ShareRunner>> {
        val a = vaultA(); val b = MemoryVault(Snapshot(profiles = listOf(Profile("z", "Moi"))))
        val ra = runner(a); val rb = runner(b)
        val invite = ShareInvite.decode(ra.create("a", ShareFolder.target("content://a/tree/carnet"), "Téléphone de Léa").invite("Sam").encode())
        assertEquals("dossier", invite.transport); assertNull(invite.link)
        copy(treeA, treeB)
        rb.join(invite, "Téléphone de Sam", ShareFolder.target("content://b/tree/carnet"))
        return Triple(a, b, ra to rb)
    }

    @Test fun twoFoldersExchangeARecordAndItsPdf() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        assertTrue(b.state.entries.any { it.id == "e0" })
        assertContentEquals(pdf1, b.pdfs.getValue(d1.sha256))
        assertEquals("dossier", b.shares.getValue("a").target.transport)

        b.addWithPdf("e1")
        assertEquals("", rb.sync("a").error)
        copy(treeB, treeA)
        assertEquals("", ra.sync("a").error)
        assertTrue(a.state.entries.any { it.id == "e1" && it.attachmentIds == listOf("d2") })
        assertContentEquals(pdf2, a.pdfs.getValue(d2.sha256))
        assertEquals(ShareRows.of(a.state, "a"), ShareRows.of(b.state, "a"))
        assertEquals(2, a.shares.getValue("a").meta.devices.size)
    }

    @Test fun halfCopiedPacketWaits() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        b.add("e1"); rb.sync("a")
        copy(treeB, treeA)
        assertEquals("", ra.sync("a").error)
        b.add("e2"); rb.sync("a")
        val journal = Regex(".*/journal-" + b.shares.getValue("a").meta.device)
        copy(treeB, treeA, change = { path, bytes -> if (journal.matches(path)) bytes.copyOf(bytes.size / 2) else bytes })
        val status = ra.sync("a")
        assertEquals("", status.error)
        assertEquals(1, status.unreadable)
        assertTrue(a.state.entries.any { it.id == "e1" }); assertFalse(a.state.entries.any { it.id == "e2" })

        copy(treeB, treeA)
        val next = ra.sync("a")
        assertEquals("", next.error); assertEquals(0, next.unreadable)
        assertTrue(a.state.entries.any { it.id == "e2" })
    }

    @Test fun packetBeforeItsPieceFailsThenRecovers() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        b.addWithPdf("e1"); assertEquals("", rb.sync("a").error)
        copy(treeB, treeA, only = { "/documents-" !in it })
        val state = a.state
        val meta = a.shares.getValue("a").meta
        assertEquals("Pièce jointe absente du stockage.", ra.sync("a").error)
        assertSame(state, a.state); assertEquals(meta, a.shares.getValue("a").meta)

        copy(treeB, treeA)
        assertEquals("", ra.sync("a").error)
        assertContentEquals(pdf2, a.pdfs.getValue(d2.sha256))
        assertTrue(a.state.entries.any { it.id == "e1" })
    }

    @Test fun conflictCopyOfTheCheckpointIsIgnored() {
        val (a, b, runners) = pair()
        val (ra, rb) = runners
        val old = System.currentTimeMillis() - 8 * 86_400_000L
        a.add("ea"); b.add("eb")
        a.updateShare("a") { it.copy(status = it.status.copy(lastCheckpoint = old)) }
        b.updateShare("a") { it.copy(status = it.status.copy(lastCheckpoint = old)) }
        assertEquals("", ra.sync("a").error); assertEquals("", rb.sync("a").error)
        val space = a.shares.getValue("a").meta.space
        assertFalse(treeA.files().getValue("$space/archive").contentEquals(treeB.files().getValue("$space/archive")))

        // The sync app keeps A's checkpoint and B's as a conflict copy, with both phones' packets.
        val treeC = MemoryTree().also { trees["content://c/tree/carnet"] = it }
        copy(treeB, treeC)
        treeC.file("$space/archive.sync-conflict-20261216-101010-ABCDEFG", treeB.files().getValue("$space/archive"))
        treeC.file("$space/archive (1)", "illisible".toByteArray())
        copy(treeA, treeC)
        val c = MemoryVault(Snapshot(profiles = listOf(Profile("y", "Autre"))))
        runner(c).join(a.shares.getValue("a").invite("Sam"), "Tablette", ShareFolder.target("content://c/tree/carnet"))
        assertEquals(setOf("e0", "ea", "eb"), c.state.entries.map { it.id }.toSet())
        assertContentEquals(pdf1, c.pdfs.getValue(d1.sha256))
        assertTrue(treeC.reads.none { "conflict" in it || "(1)" in it })
    }
}
