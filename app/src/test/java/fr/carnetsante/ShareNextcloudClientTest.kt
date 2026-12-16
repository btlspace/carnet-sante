package fr.carnetsante

import fr.carnetsante.core.ShareAccess
import fr.carnetsante.core.ShareNextcloud
import fr.carnetsante.share.ShareNextcloudClient
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Credentials
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

class ShareNextcloudClientTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    /** The Nextcloud base URL of the mock server, as [ShareNextcloud.server] gives it. */
    private val base get() = server.url("/").toString().trimEnd('/')
    private val client = ShareNextcloudClient()
    private val login get() = ShareNextcloud.LoginResult(base, "lea", "app-pw")

    private fun status(code: Int, body: String = "") = MockResponse(code = code, body = body)

    private fun startJson(endpoint: String = "$base/index.php/login/v2/poll") =
        """{"poll":{"token":"tok123","endpoint":"$endpoint"},"login":"$base/index.php/login/v2/flow/abc"}"""

    private fun resultJson() = """{"server":"$base","loginName":"lea","appPassword":"app-pw"}"""

    private fun ocs(code: Int, permissions: Int = 15) =
        """{"ocs":{"meta":{"status":"ok","statuscode":$code,"message":"OK"},"data":{"id":42,"token":"AbCd1234","permissions":$permissions}}}"""

    private fun user(id: String = "lea") = """{"ocs":{"meta":{"status":"ok","statuscode":200,"message":"OK"},"data":{"id":"$id","display-name":"Léa"}}}"""

    private fun deleted() = """{"ocs":{"meta":{"status":"ok","statuscode":200,"message":"OK"},"data":[]}}"""

    private fun form(body: String): Map<String, String> = body.split('&').associate {
        val (k, v) = it.split('=', limit = 2)
        URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
    }

    private inline fun <reified T : Throwable> fails(block: () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw e }
        fail("${T::class.java.simpleName} attendue"); throw AssertionError()
    }

    @Test fun loginFlowHappyPath() {
        server.enqueue(status(200, startJson()))
        server.enqueue(status(404)); server.enqueue(status(404)); server.enqueue(status(200, resultJson()))
        val start = client.startLogin(base)
        assertEquals("$base/index.php/login/v2/flow/abc", start.login)
        val sleeps = mutableListOf<Long>()
        val result = client.awaitLogin(start, base, sleep = { sleeps += it })
        assertEquals(ShareNextcloud.LoginResult(base, "lea", "app-pw"), result)
        assertEquals(listOf(2000L, 2000L), sleeps)

        val first = server.takeRequest()
        assertEquals("POST", first.method); assertEquals("/index.php/login/v2", first.url.encodedPath)
        assertEquals("Carnet Sante (Android)", first.headers["User-Agent"])
        repeat(3) {
            val poll = server.takeRequest()
            assertEquals("POST", poll.method); assertEquals("/index.php/login/v2/poll", poll.url.encodedPath)
            assertEquals("token=tok123", poll.body!!.utf8())
        }
        assertEquals(4, server.requestCount)
    }

    @Test fun loginTimesOut() {
        server.enqueue(status(200, startJson()))
        repeat(20) { server.enqueue(status(404)) }
        val start = client.startLogin(base)
        var clock = 0L
        val e = fails<IOException> {
            client.awaitLogin(start, base, timeoutMs = 10_000, intervalMs = 2_000, sleep = { clock += it }, now = { clock })
        }
        assertEquals("La connexion à Nextcloud a expiré : recommencez.", e.message)
        // Polls at 0, 2, 4, 6 and 8 s; none at 10 s, the deadline.
        assertEquals(1 + 5, server.requestCount)
        assertEquals(10_000L, clock)
    }

    @Test fun loginCancelStopsPolling() {
        server.enqueue(status(200, startJson()))
        repeat(10) { server.enqueue(status(404)) }
        val start = client.startLogin(base)
        var calls = 0
        fails<InterruptedException> {
            client.awaitLogin(start, base, sleep = { if (++calls == 3) throw InterruptedException() })
        }
        assertEquals(1 + 3, server.requestCount)
    }

    @Test fun interruptCancelsAPollInFlight() {
        server.enqueue(status(200, startJson()))
        server.enqueue(MockResponse.Builder().code(404).headersDelay(20, TimeUnit.SECONDS).build())
        val start = client.startLogin(base)
        val caller = Thread.currentThread()
        val interrupter = Thread { Thread.sleep(300); caller.interrupt() }.apply { start() }
        val began = System.nanoTime()
        try {
            fails<InterruptedException> { client.awaitLogin(start, base, sleep = {}) }
        } finally { interrupter.join(); Thread.interrupted() }
        val elapsed = (System.nanoTime() - began) / 1_000_000
        assertTrue("Annulé en $elapsed ms", elapsed < 5_000)
        assertEquals(2, server.requestCount)
    }

    @Test fun connectionFailureWhilePollingIsRetried() {
        server.enqueue(status(200, startJson()))
        val start = client.startLogin(base)
        val dead = ShareNextcloud.LoginStart(start.login, "$base/coupe", start.token)
        server.close()
        var clock = 0L
        val e = fails<IOException> { client.awaitLogin(dead, base, timeoutMs = 6_000, sleep = { clock += it }, now = { clock }) }
        assertEquals("La connexion à Nextcloud a expiré : recommencez.", e.message)
    }

    @Test fun pollHttpErrorIsThrown() {
        server.enqueue(status(200, startJson())); server.enqueue(status(500))
        val start = client.startLogin(base)
        val e = fails<IOException> { client.awaitLogin(start, base, sleep = {}) }
        assertEquals("Nextcloud a répondu 500.", e.message)
        assertEquals(2, server.requestCount)
    }

    @Test fun startLoginErrorSaysToCheckTheAddress() {
        server.enqueue(status(404))
        assertEquals("Nextcloud a répondu 404 : vérifiez l'adresse du serveur.", fails<IOException> { client.startLogin(base) }.message)
    }

    @Test fun loginOnOtherHostIsRefused() {
        server.enqueue(status(200, startJson(endpoint = "https://evil.example/index.php/login/v2/poll")))
        fails<IllegalArgumentException> { client.startLogin(base) }
        assertEquals(1, server.requestCount)
    }

    @Test fun createLinkSendsPermissionsAndPassword() {
        server.enqueue(status(200, user())); server.enqueue(status(405)); server.enqueue(status(201)); server.enqueue(status(200, ocs(100)))
        val target = client.createLink(login, "esp1")
        val auth = Credentials.basic("lea", "app-pw", Charsets.UTF_8)

        val who = server.takeRequest()
        assertEquals("GET", who.method)
        assertEquals("/ocs/v2.php/cloud/user", who.url.encodedPath)
        assertEquals("format=json", who.url.encodedQuery)
        assertEquals("true", who.headers["OCS-APIRequest"]); assertEquals(auth, who.headers["Authorization"])
        val folder = server.takeRequest(); val space = server.takeRequest()
        assertEquals(listOf("MKCOL", "MKCOL"), listOf(folder.method, space.method))
        assertEquals("/remote.php/dav/files/lea/Carnet%20sant%C3%A9/", folder.url.encodedPath)
        assertEquals("/remote.php/dav/files/lea/Carnet%20sant%C3%A9/esp1/", space.url.encodedPath)
        assertEquals(auth, folder.headers["Authorization"]); assertEquals(auth, space.headers["Authorization"])

        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/ocs/v2.php/apps/files_sharing/api/v1/shares", post.url.encodedPath)
        assertEquals("format=json", post.url.encodedQuery)
        assertEquals("true", post.headers["OCS-APIRequest"]); assertEquals("application/json", post.headers["Accept"])
        assertEquals(auth, post.headers["Authorization"])
        val sent = form(post.body!!.utf8())
        assertEquals("/Carnet santé/esp1", sent["path"])
        assertEquals("3", sent["shareType"]); assertEquals("15", sent["permissions"])
        val password = sent.getValue("password")
        assertEquals(24, password.length)

        assertEquals(ShareAccess.OWNER, target.access)
        assertEquals("$base/public.php/dav/files/AbCd1234/", target.link!!.url)
        assertEquals(password, target.link!!.password)
        assertEquals("42", target.linkId)
        assertEquals("lea", target.user); assertEquals("app-pw", target.secret)
        assertEquals("$base/remote.php/dav/files/lea/Carnet%20sant%C3%A9", target.url)
    }

    @Test fun linkWithoutWriteIsRefused() {
        server.enqueue(status(200, user())); server.enqueue(status(201)); server.enqueue(status(201)); server.enqueue(status(200, ocs(100, permissions = 1))); server.enqueue(status(200, deleted()))
        val e = fails<IOException> { client.createLink(login, "esp1") }
        assertTrue(e.message!!.contains("écriture"))
        // The refused link is deleted: no half-working link stays on the owner's Nextcloud.
        repeat(4) { server.takeRequest() }
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("/ocs/v2.php/apps/files_sharing/api/v1/shares/42", delete.url.encodedPath)
        assertEquals("true", delete.headers["OCS-APIRequest"])
        assertEquals(Credentials.basic("lea", "app-pw", Charsets.UTF_8), delete.headers["Authorization"])
    }

    // B13: a share that could not be created on a new link leaves neither the link nor its folder behind.
    @Test fun discardDeletesTheLinkAndTheSpaceFolder() {
        server.enqueue(status(200, user())); server.enqueue(status(405)); server.enqueue(status(201)); server.enqueue(status(200, ocs(100)))
        val target = client.createLink(login, "esp1")
        repeat(4) { server.takeRequest() }
        server.enqueue(status(200, deleted())); server.enqueue(status(204))
        client.discard(login, target, "esp1")
        val auth = Credentials.basic("lea", "app-pw", Charsets.UTF_8)
        val link = server.takeRequest()
        assertEquals("DELETE", link.method)
        assertEquals("/ocs/v2.php/apps/files_sharing/api/v1/shares/42", link.url.encodedPath)
        assertEquals("true", link.headers["OCS-APIRequest"]); assertEquals(auth, link.headers["Authorization"])
        val folder = server.takeRequest()
        assertEquals("DELETE", folder.method)
        assertEquals("/remote.php/dav/files/lea/Carnet%20sant%C3%A9/esp1/", folder.url.encodedPath)
        assertEquals(auth, folder.headers["Authorization"])
        // Best effort: failures are ignored.
        server.enqueue(status(500)); server.enqueue(status(500))
        client.discard(login, target, "esp1")
        assertEquals(8, server.requestCount)
    }

    @Test fun failedDeletionOfARefusedLinkKeepsTheRefusal() {
        server.enqueue(status(200, user())); server.enqueue(status(201)); server.enqueue(status(201)); server.enqueue(status(200, ocs(100, permissions = 1))); server.enqueue(status(500))
        assertEquals("Nextcloud n'a pas accordé l'écriture au lien public : l'administrateur limite peut-être les liens publics.",
            fails<IOException> { client.createLink(login, "esp1") }.message)
        assertEquals(5, server.requestCount)
    }

    @Test fun ocsErrorWithHttpCodeReadsTheBody() {
        server.enqueue(status(200, user())); server.enqueue(status(201)); server.enqueue(status(201)); server.enqueue(status(403, ocs(403)))
        assertEquals(
            "Nextcloud refuse de créer le lien public : l'administrateur limite peut-être les liens publics ou leur mot de passe.",
            fails<IOException> { client.createLink(login, "esp1") }.message,
        )
        server.enqueue(status(200, user())); server.enqueue(status(201)); server.enqueue(status(201)); server.enqueue(status(404, ocs(404)))
        assertEquals("Le dossier du partage est introuvable sur Nextcloud.", fails<IOException> { client.createLink(login, "esp1") }.message)
        server.enqueue(status(200, user())); server.enqueue(status(201)); server.enqueue(status(201)); server.enqueue(status(502, "<html>Bad gateway</html>"))
        assertEquals("Nextcloud a répondu 502.", fails<IOException> { client.createLink(login, "esp1") }.message)
    }

    @Test fun emailLoginUsesTheUserIdForTheFolder() {
        val mail = ShareNextcloud.LoginResult(base, "alice@example.org", "app-pw")
        server.enqueue(status(200, user("alice"))); server.enqueue(status(201)); server.enqueue(status(201)); server.enqueue(status(200, ocs(100)))
        val target = client.createLink(mail, "esp1")
        val auth = Credentials.basic("alice@example.org", "app-pw", Charsets.UTF_8)
        val requests = List(4) { server.takeRequest() }
        assertTrue(requests.all { it.headers["Authorization"] == auth })
        assertEquals("/remote.php/dav/files/alice/Carnet%20sant%C3%A9/", requests[1].url.encodedPath)
        assertEquals("/remote.php/dav/files/alice/Carnet%20sant%C3%A9/esp1/", requests[2].url.encodedPath)
        assertEquals("$base/remote.php/dav/files/alice/Carnet%20sant%C3%A9", target.url)
        // Basic auth keeps the login name.
        assertEquals("alice@example.org", target.user)
    }

    @Test fun unreadableUserIdStopsBeforeAnyFolder() {
        server.enqueue(status(200, """{"ocs":{"meta":{"statuscode":200},"data":{"id":"../x"}}}"""))
        fails<IllegalArgumentException> { client.createLink(login, "esp1") }
        server.enqueue(status(200, """{"ocs":{"meta":{"statuscode":997,"message":"Unauthorised"},"data":[]}}"""))
        assertEquals("Nextcloud a répondu 997.", fails<IOException> { client.createLink(login, "esp1") }.message)
        assertEquals(2, server.requestCount)
    }

    @Test fun wrongAppPasswordSaysSo() {
        server.enqueue(status(401))
        assertEquals("Nextcloud refuse le mot de passe d'application : reconnectez-vous.", fails<IOException> { client.createLink(login, "esp1") }.message)
        assertEquals(1, server.requestCount)
    }

    @Test fun secretsStayOutOfErrors() {
        val failures = listOf(
            listOf(status(401)),
            listOf(status(500)),
            listOf(status(200, user()), status(401)),
            listOf(status(200, user()), status(500)),
            listOf(status(200, user()), status(201), status(201), status(401)),
            listOf(status(200, user()), status(201), status(201), status(403, ocs(403))),
            listOf(status(200, user()), status(201), status(201), status(200, ocs(100, permissions = 1)), status(200, deleted())),
            listOf(status(200, user()), status(201), status(201), status(200, "pas du JSON")),
            listOf(status(200, user()), status(201), status(201), status(500, "pas du JSON")),
        )
        for (answers in failures) {
            answers.forEach(server::enqueue)
            val before = server.requestCount
            val e = fails<Exception> { client.createLink(login, "esp1") }
            val requests = List(server.requestCount - before) { server.takeRequest() }
            val posted = requests.lastOrNull { it.method == "POST" }
            val message = generateSequence<Throwable>(e) { it.cause }.joinToString(" | ") { it.toString() }
            assertFalse(message, message.contains("app-pw"))
            posted?.body?.utf8()?.let { body -> form(body)["password"]?.let { assertFalse(message, message.contains(it)) } }
        }
    }
}
