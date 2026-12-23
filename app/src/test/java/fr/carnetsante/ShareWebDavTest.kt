package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.share.ShareWebDav
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.Credentials
import okhttp3.Headers.Companion.headersOf
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder

class ShareWebDavTest {
    private val server = MockWebServer()
    private val space = "esp"
    private val device = "0123456789abcdef"

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private val base get() = server.url("/remote.php/dav/files/sam/Carnet").toString()
    private val rootPath = "/remote.php/dav/files/sam/Carnet/esp/"
    private fun dav(user: String = "sam", secret: String = "mot-de-passe") = ShareWebDav(ShareTarget("webdav", base, user, secret), space)
    private fun status(code: Int, body: String = "") = MockResponse(code = code, body = body)
    private fun bytes(code: Int, bytes: ByteArray) = MockResponse.Builder().code(code).body(Buffer().write(bytes)).build()

    private fun multistatus(vararg children: Pair<String, Boolean>) = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">""" +
        children.joinToString("") { (href, folder) ->
            "<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype>${if (folder) "<d:collection/>" else ""}</d:resourcetype></d:prop>" +
                "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
        } + "</d:multistatus>"

    private inline fun <reified T : Throwable> fails(block: () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw e }
        fail("${T::class.java.simpleName} attendue"); throw AssertionError()
    }

    // B15: a request that never ends (a store sending a trickle) fails after a bounded time instead of holding the sync.
    @Test fun everyRequestHasABoundedDuration() {
        val client = ShareWebDav.client()
        assertEquals(ShareWebDav.CALL_TIMEOUT_MINUTES * 60_000, client.callTimeoutMillis.toLong())
        assertEquals(30_000, client.readTimeoutMillis)
    }

    @Test fun putWithoutOverwriteSendsIfNoneMatch() {
        server.enqueue(status(201))
        dav().put("paquets/$device/000000000001", byteArrayOf(1, 2, 3), overwrite = false)
        val r = server.takeRequest()
        assertEquals("PUT", r.method)
        assertEquals("${rootPath}paquets/$device/000000000001", r.url.encodedPath)
        assertEquals("*", r.headers["If-None-Match"])
        assertTrue(r.headers["Authorization"]!!.startsWith("Basic "))
        assertArrayEquals(byteArrayOf(1, 2, 3), r.body!!.toByteArray())
    }

    @Test fun overwriteSendsNoCondition() {
        server.enqueue(status(204))
        ShareWebDav(ShareTarget("webdav", base), space).put("instantane", byteArrayOf(1), overwrite = true)
        val r = server.takeRequest()
        assertNull(r.headers["If-None-Match"]); assertNull(r.headers["Authorization"]); assertNull(r.headers["X-Requested-With"])
    }

    @Test fun existingSameBytesIsNoOp() {
        server.enqueue(status(412)); server.enqueue(bytes(200, byteArrayOf(1, 2, 3)))
        dav().put("paquets/$device/000000000001", byteArrayOf(1, 2, 3), overwrite = false)
        assertEquals("PUT", server.takeRequest().method); assertEquals("GET", server.takeRequest().method)
    }

    @Test fun existingOtherBytesThrows() {
        server.enqueue(status(412)); server.enqueue(bytes(200, byteArrayOf(9, 9)))
        val e = fails<IllegalStateException> { dav().put("paquets/$device/000000000001", byteArrayOf(1, 2, 3), overwrite = false) }
        assertEquals("Ce paquet existe déjà sur le stockage.", e.message)
    }

    @Test fun missingParentCreatesFolders() {
        server.enqueue(status(409)); server.enqueue(status(405)); server.enqueue(status(201)); server.enqueue(status(201)); server.enqueue(status(201))
        dav().put("paquets/$device/000000000001", byteArrayOf(1), overwrite = false)
        val requests = List(5) { server.takeRequest() }
        assertEquals(listOf("PUT", "MKCOL", "MKCOL", "MKCOL", "PUT"), requests.map { it.method })
        assertEquals(listOf(rootPath, "${rootPath}paquets/", "${rootPath}paquets/$device/"), requests.subList(1, 4).map { it.url.encodedPath })
        assertEquals("*", requests[4].headers["If-None-Match"])
    }

    @Test fun missingParentAnswered404CreatesFolders() {
        // Nextcloud answers 404, not 409, to a PUT into a folder that does not exist.
        server.enqueue(status(404)); server.enqueue(status(405)); server.enqueue(status(201)); server.enqueue(status(201))
        dav().put("pieces/abc", byteArrayOf(1), overwrite = true)
        val requests = List(4) { server.takeRequest() }
        assertEquals(listOf("PUT", "MKCOL", "MKCOL", "PUT"), requests.map { it.method })
        assertEquals(listOf(rootPath, "${rootPath}pieces/"), requests.subList(1, 3).map { it.url.encodedPath })
    }

    @Test fun getMissingIsNull() {
        server.enqueue(status(404))
        assertNull(dav().get("instantane"))
    }

    @Test fun getReadsTheBytes() {
        server.enqueue(bytes(200, byteArrayOf(4, 5, 6)))
        assertArrayEquals(byteArrayOf(4, 5, 6), dav().get("pieces/abc"))
    }

    @Test fun truncatedBodyFails() {
        server.enqueue(MockResponse.Builder().code(200).body("0123456789").setHeader("Content-Length", 100)
            .onResponseEnd(SocketEffect.ShutdownConnection).build())
        fails<IOException> { dav().get("instantane") }
    }

    @Test fun listSendsPropfindDepthOne() {
        server.enqueue(status(207, multistatus("${rootPath}paquets/" to true, "${rootPath}paquets/$device/" to true, "${rootPath}paquets/fedcba9876543210/" to true)))
        assertEquals(listOf("paquets/$device/", "paquets/fedcba9876543210/"), dav().list("paquets/"))
        val r = server.takeRequest()
        assertEquals("PROPFIND", r.method); assertEquals("1", r.headers["Depth"]); assertEquals("${rootPath}paquets/", r.url.encodedPath)
        assertTrue(r.body!!.utf8().contains("resourcetype"))
        server.enqueue(status(404))
        assertEquals(emptyList<String>(), dav().list("appareils/"))
    }

    @Test fun captivePortalListingFails() {
        server.enqueue(status(207, "<html><body>Connexion au Wi-Fi</body></html>"))
        assertEquals("Réponse du stockage illisible.", fails<IOException> { dav().list("paquets/") }.message)
    }

    @Test fun listingOutsideTheSpaceFails() {
        server.enqueue(status(207, multistatus("/autre/paquets/" to true, "/autre/paquets/$device/" to true)))
        assertEquals("Le stockage répond avec des adresses hors du dossier du partage : vérifiez l'adresse du serveur (sous-dossier, proxy).",
            fails<IOException> { dav().list("paquets/") }.message)
        // Behind a proxy that hides a sub-path, the same folder is still recognised by its path.
        server.enqueue(status(207, multistatus("/cloud${rootPath}paquets/" to true, "/cloud${rootPath}paquets/$device/" to true)))
        assertEquals(listOf("paquets/$device/"), dav().list("paquets/"))
    }

    @Test fun unauthorizedSaysSo() {
        server.enqueue(status(401))
        assertEquals("Le stockage refuse l'identifiant ou le mot de passe d'application.", fails<IOException> { dav().get("instantane") }.message)
    }

    @Test fun redirectIsNotFollowed() {
        server.enqueue(MockResponse(code = 302, headers = headersOf("Location", server.url("/ailleurs").toString())))
        assertEquals("Le stockage redirige vers une autre adresse : vérifiez l'adresse du partage.", fails<IOException> { dav().get("instantane") }.message)
        assertEquals(1, server.requestCount)
    }

    @Test fun otherCodesSayTheirNumber() {
        server.enqueue(status(500))
        assertEquals("Le stockage a répondu 500.", fails<IOException> { dav().put("instantane", byteArrayOf(1), overwrite = true) }.message)
    }

    @Test fun refusesPlainHttpToPublicHost() {
        val e = fails<IllegalArgumentException> { ShareWebDav(ShareTarget("webdav", "http://example.org/dav"), space) }
        assertEquals("L'adresse du partage doit commencer par https:// (sauf sur le réseau local).", e.message)
        ShareWebDav(ShareTarget("webdav", "https://example.org/dav"), space)
    }

    /**
     * A tiny WebDAV server in memory: PUT (with `If-None-Match: *`), GET, PROPFIND depth 0 or 1 and MKCOL, with folders that must
     * exist. [home] and its parents exist from the start. With [publicLink] (a public link root, its folder and its password), paths
     * under the link root are served from that folder, like a Nextcloud public link: they need the Basic credentials `anonymous` /
     * password, and non-GET requests also need `X-Requested-With: XMLHttpRequest`, else 401.
     */
    private class MemoryDav(home: String = "/remote.php/dav/files/sam/Carnet/", private val publicLink: Triple<String, String, String>? = null) : Dispatcher() {
        val files = HashMap<String, ByteArray>()
        val folders = hashSetOf("/").apply {
            val segments = home.trim('/').split('/')
            segments.indices.forEach { add("/" + segments.subList(0, it + 1).joinToString("/") + "/") }
        }

        private fun parent(path: String) = path.trimEnd('/').substringBeforeLast('/') + "/"

        @Synchronized override fun dispatch(request: RecordedRequest): MockResponse {
            val asked = URLDecoder.decode(request.url.encodedPath, "UTF-8")
            var shown: (String) -> String = { it }
            val path = if (publicLink != null && asked.startsWith(publicLink.first)) {
                val (prefix, folder, password) = publicLink
                if (request.headers["Authorization"] != Credentials.basic("anonymous", password, Charsets.UTF_8)) return MockResponse(code = 401)
                if (request.method != "GET" && request.headers["X-Requested-With"] != "XMLHttpRequest") return MockResponse(code = 401)
                shown = { prefix + it.removePrefix(folder) }
                folder + asked.removePrefix(prefix)
            } else asked
            return when (request.method) {
                "PUT" -> when {
                    // Like Nextcloud: 404, not 409, for a PUT into a missing folder.
                    parent(path) !in folders -> MockResponse(code = 404)
                    path in files && request.headers["If-None-Match"] == "*" -> MockResponse(code = 412)
                    else -> { files[path] = request.body!!.toByteArray(); MockResponse(code = 201) }
                }
                "GET" -> files[path]?.let { MockResponse.Builder().code(200).body(Buffer().write(it)).build() } ?: MockResponse(code = 404)
                "MKCOL" -> when {
                    path in folders || path.trimEnd('/') in files -> MockResponse(code = 405)
                    parent(path) !in folders -> MockResponse(code = 409)
                    else -> { folders += path; MockResponse(code = 201) }
                }
                "PROPFIND" -> {
                    val depth = request.headers["Depth"]
                    if (depth != "1" && depth != "0") return MockResponse(code = 400)
                    if (path !in folders) return MockResponse(code = 404)
                    val kids = if (depth == "0") emptyList() else folders.filter { it != path && parent(it) == path }.map { it to true } +
                        files.keys.filter { parent(it) == path }.map { it to false }
                    val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">""" + (listOf(path to true) + kids).joinToString("") { (href, folder) ->
                        "<d:response><d:href>${ShareDav.encodePath(shown(href))}</d:href><d:propstat><d:prop><d:resourcetype>${if (folder) "<d:collection/>" else ""}</d:resourcetype></d:prop>" +
                            "<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
                    } + "</d:multistatus>"
                    MockResponse(code = 207, body = xml)
                }
                "DELETE" -> when {
                    path in files -> { files.remove(path); MockResponse(code = 204) }
                    path in folders -> { folders.removeAll { it.startsWith(path) }; files.keys.removeAll { it.startsWith(path) }; MockResponse(code = 204) }
                    else -> MockResponse(code = 404)
                }
                else -> MockResponse(code = 405)
            }
        }
    }

    @Test fun deleteRemovesAFileOrAFolderAndIgnoresAMissingOne() {
        val store = MemoryDav()
        server.dispatcher = store
        val dav = ShareWebDav(ShareTarget("webdav", base, "sam", "mot-de-passe"), space)
        dav.put("paquets/$device/000000000001", byteArrayOf(1), overwrite = false)
        dav.put("instantane", byteArrayOf(2), overwrite = true)
        dav.delete("instantane")
        assertNull(dav.get("instantane"))
        dav.delete("paquets/")
        assertEquals(emptyList<String>(), dav.list(""))
        dav.delete("paquets/")   // already gone: 404, not an error
    }

    @Test fun engineRoundTripOverWebDav() {
        val store = MemoryDav()
        server.dispatcher = store
        var time = 1_765_000_000_000L
        val key = Crypto.randomKey()
        val pdf = "%PDF-1.7 radio du genou".toByteArray()
        val doc = Document("d1", "a", "radio.pdf", Crypto.sha256(pdf), pdf.size.toLong())
        val record = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Radio", "2026-11-10")).copy(id = "e1", attachmentIds = listOf("d1"))

        // Phone A opens the space, then adds a record with its PDF and pushes it.
        val clockA = ShareClock("aaaaaaaaaaaaaaaa", now = { time++ })
        val engineA = ShareEngine(ShareWebDav(ShareTarget("webdav", base, "sam", "mot-de-passe"), space), key)
        var stateA = Snapshot(profiles = listOf(Profile("a", "Sam")))
        var metaA = engineA.start(stateA, "a", clockA.device, clockA, space) { error("aucun PDF") }
        assertEquals(space, metaA.space)
        val next = stateA.copy(documents = listOf(doc), entries = listOf(record)).validate()
        metaA = ShareDiff.record(stateA, next, metaA, clockA); stateA = next
        metaA = engineA.push(metaA, stateA) { pdf }
        assertTrue(metaA.pending.isEmpty())
        assertTrue("${rootPath}journal-aaaaaaaaaaaaaaaa" in store.files)
        assertTrue(store.folders.none { it.startsWith(rootPath) && it != rootPath })   // format 2: no folder in the space

        // Phone B joins from the same store and gets the record and the PDF.
        val clockB = ShareClock("bbbbbbbbbbbbbbbb", now = { time++ })
        val engineB = ShareEngine(ShareWebDav(ShareTarget("webdav", base, "sam", "mot-de-passe"), space), key)
        val joined = engineB.join(Snapshot(profiles = listOf(Profile("z", "Moi"))), metaA.space, "a", clockB.device, clockB)
        val stateB = joined.result.state
        assertEquals(listOf("d1"), stateB.entries.single { it.id == "e1" }.attachmentIds)
        assertArrayEquals(pdf, joined.pieces.getValue("d1"))
        assertEquals(mapOf("aaaaaaaaaaaaaaaa" to 1L), joined.result.meta.applied)
    }

    private val publicPath = "/public.php/dav/files/tok/"
    private val nextcloud get() = server.url("/").toString().trimEnd('/')
    private fun linkDav(password: String = "pw") =
        ShareWebDav(ShareNextcloud.linkTarget("webdav", ShareLink(ShareNextcloud.publicRoot(nextcloud, "tok"), password)), space)

    @Test fun publicLinkSendsAnonymousAuthAndRequestedWith() {
        server.enqueue(status(201)); server.enqueue(bytes(200, byteArrayOf(7))); server.enqueue(status(207, multistatus("${publicPath}paquets/" to true, "${publicPath}paquets/$device/" to true)))
        val dav = linkDav()
        dav.put("paquets/$device/000000000001", byteArrayOf(7), overwrite = false)
        assertArrayEquals(byteArrayOf(7), dav.get("instantane"))
        assertEquals(listOf("paquets/$device/"), dav.list("paquets/"))
        val requests = List(3) { server.takeRequest() }
        assertEquals(listOf("PUT", "GET", "PROPFIND"), requests.map { it.method })
        assertEquals(listOf("${publicPath}paquets/$device/000000000001", "${publicPath}instantane", "${publicPath}paquets/"), requests.map { it.url.encodedPath })
        for (r in requests) {
            assertEquals(Credentials.basic("anonymous", "pw", Charsets.UTF_8), r.headers["Authorization"])
            assertEquals("XMLHttpRequest", r.headers["X-Requested-With"])
        }
    }

    @Test fun deletedLinkSaysSo() {
        val gone = "Le lien de partage n'existe plus ou son mot de passe a changé : demandez une nouvelle invitation."
        server.enqueue(status(401))
        assertEquals(gone, fails<IOException> { linkDav().get("instantane") }.message)
        server.takeRequest()

        server.enqueue(status(404)); server.enqueue(status(404))
        assertEquals(gone, fails<IOException> { linkDav().list("paquets/") }.message)
        assertEquals("1", server.takeRequest().headers["Depth"])
        val root = server.takeRequest()
        assertEquals("PROPFIND", root.method); assertEquals("0", root.headers["Depth"]); assertEquals(publicPath, root.url.encodedPath)
        assertEquals("XMLHttpRequest", root.headers["X-Requested-With"])

        server.enqueue(status(404)); server.enqueue(status(207, multistatus(publicPath to true)))
        assertEquals(emptyList<String>(), linkDav().list("paquets/"))
        assertEquals(5, server.requestCount)
    }

    @Test fun engineRoundTripThroughPublicLink() {
        val folder = "/remote.php/dav/files/lea/Carnet santé/"
        val store = MemoryDav(home = folder, publicLink = Triple(publicPath, "${folder}esp1/", "pw"))
        server.dispatcher = store
        var time = 1_765_000_000_000L
        val key = Crypto.randomKey()
        val pdf = "%PDF-1.7 radio du genou".toByteArray()
        val doc = Document("d1", "a", "radio.pdf", Crypto.sha256(pdf), pdf.size.toLong())
        val record = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Radio", "2026-11-10")).copy(id = "e1", attachmentIds = listOf("d1"))

        // Phone A shares from its own Nextcloud account and pushes a record with its PDF into « Carnet santé/esp1 ».
        val owner = ShareNextcloud.ownerTarget(ShareNextcloud.LoginResult(nextcloud, "lea", "app-pw"), "lea", ShareNextcloud.LinkShare("42", "tok", 15), "pw")
        val clockA = ShareClock("aaaaaaaaaaaaaaaa", now = { time++ })
        val engineA = ShareEngine(ShareWebDav(owner, "esp1"), key)
        var stateA = Snapshot(profiles = listOf(Profile("a", "Léa")))
        var metaA = engineA.start(stateA, "a", clockA.device, clockA, "esp1") { error("aucun PDF") }
        val next = stateA.copy(documents = listOf(doc), entries = listOf(record)).validate()
        metaA = ShareDiff.record(stateA, next, metaA, clockA); stateA = next
        metaA = engineA.push(metaA, stateA) { pdf }
        assertTrue(metaA.pending.isEmpty())
        assertTrue("${folder}esp1/journal-aaaaaaaaaaaaaaaa" in store.files)

        // Phone B joins with the public link of the invitation only, and gets the record and the PDF.
        val clockB = ShareClock("bbbbbbbbbbbbbbbb", now = { time++ })
        val invite = ShareState(metaA, "k", owner).invite("Léa")
        val engineB = ShareEngine(ShareWebDav(ShareNextcloud.linkTarget(invite.transport, invite.link!!), "esp1"), key)
        val joined = engineB.join(Snapshot(profiles = listOf(Profile("z", "Moi"))), metaA.space, "a", clockB.device, clockB)
        assertEquals(listOf("d1"), joined.result.state.entries.single { it.id == "e1" }.attachmentIds)
        assertArrayEquals(pdf, joined.pieces.getValue("d1"))
        assertEquals(mapOf("aaaaaaaaaaaaaaaa" to 1L), joined.result.meta.applied)
    }
}
