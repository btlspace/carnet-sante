package fr.carnetsante.core

import org.junit.Test
import java.io.IOException
import kotlin.test.*

class ShareNextcloudTest {
    private val server = "https://cloud.example.org"
    private val otherHost = "Nextcloud renvoie vers une autre adresse : vérifiez l'adresse du serveur."
    private val unreadable = "Réponse de Nextcloud illisible."
    private fun bytes(s: String) = s.toByteArray(Charsets.UTF_8)
    private fun share(code: Int, data: String) = bytes("""{"ocs":{"meta":{"status":"x","statuscode":$code,"message":"m"},"data":$data}}""")

    @Test fun serverAddressIsNormalized() {
        assertEquals(server, ShareNextcloud.server("cloud.example.org"))
        assertEquals(server, ShareNextcloud.server("  https://cloud.example.org/  "))
        assertEquals("https://cloud.example.org/nextcloud", ShareNextcloud.server("https://cloud.example.org/nextcloud/index.php/apps/files/"))
        assertEquals("https://cloud.example.org:8443", ShareNextcloud.server("HTTPS://cloud.example.org:8443/index.php"))
        val bad = "Adresse Nextcloud invalide : elle doit commencer par https://."
        for (input in listOf("http://cloud.example.org", "https://cloud.example.org/?a=b", "https://cloud.example.org/#x", "ftp://cloud.example.org", "", "https://lea:pw@cloud.example.org"))
            assertEquals(bad, assertFailsWith<IllegalArgumentException>(input) { ShareNextcloud.server(input) }.message)
        assertEquals("$server/index.php/login/v2", ShareNextcloud.loginStartUrl(server))
    }

    @Test fun loginStartIsParsed() {
        val body = """{"poll":{"token":"mQUYQdffOSAMJYtm8pVpkOsVqXt5hglnuSpO5EMbgJMNEPFGaiDe8OUjvrJ2WcYcBSLgqynu9jaPFvZHMl83ybMvp6aDIDARjTFIBpRWod6p32fL9LIpIStvc6k8Wrs1","endpoint":"https:\/\/cloud.example.org\/login\/v2\/poll"},"login":"https:\/\/cloud.example.org\/login\/v2\/flow\/guyjGtcKPTKCi4epIRIupIexgJ8wNInMFSfHabACRPZUkmEaWZSM54bFkFuzWksbps7jmTFQjeskLpyJXyhpHlgK8sZBn9HXLXjohIx5iXgJKdOkkZTYCzUWHlsg3YFg"}"""
        val start = ShareNextcloud.parseLoginStart(bytes(body), server)
        assertEquals("https://cloud.example.org/login/v2/poll", start.endpoint)
        assertTrue(start.login.startsWith("https://cloud.example.org/login/v2/flow/"))
        assertTrue(start.token.startsWith("mQUYQ"))
        for (b in listOf("{}", "nope", """{"poll":{"token":"t"},"login":"https://cloud.example.org/x"}""", """{"poll":{"token":5,"endpoint":"https://cloud.example.org/p"},"login":"https://cloud.example.org/x"}"""))
            assertEquals(unreadable, assertFailsWith<IllegalArgumentException>(b) { ShareNextcloud.parseLoginStart(bytes(b), server) }.message)
    }

    @Test fun loginOnOtherHostIsRefused() {
        fun body(endpoint: String, login: String = "https://cloud.example.org/login/v2/flow/abc") =
            bytes("""{"poll":{"token":"t","endpoint":"$endpoint"},"login":"$login"}""")
        for (b in listOf(body("https://evil.example/login/v2/poll"), body("https://cloud.example.org/p", "https://evil.example/flow"),
            body("https://cloud.example.org:444/p"), body("http://cloud.example.org/p"), body("https://cloud.example.org.evil.example/p")))
            assertEquals(otherHost, assertFailsWith<IllegalArgumentException> { ShareNextcloud.parseLoginStart(b, server) }.message)
        val result = """{"server":"https://evil.example","loginName":"lea","appPassword":"app-password-xyz"}"""
        assertEquals(otherHost, assertFailsWith<IllegalArgumentException> { ShareNextcloud.parseLoginResult(bytes(result), server) }.message)
        val plain = """{"server":"http://cloud.example.org","loginName":"lea","appPassword":"app-password-xyz"}"""
        assertEquals(otherHost, assertFailsWith<IllegalArgumentException> { ShareNextcloud.parseLoginResult(bytes(plain), server) }.message)
    }

    @Test fun loginResultIsParsed() {
        val r = ShareNextcloud.parseLoginResult(bytes("""{"server":"https:\/\/cloud.example.org\/","loginName":"lea","appPassword":"app-password-xyz"}"""), server)
        assertEquals(ShareNextcloud.LoginResult(server, "lea", "app-password-xyz"), r)
        for (b in listOf("""{"server":"https://cloud.example.org","loginName":"","appPassword":"p"}""", """{"server":"https://cloud.example.org","loginName":"lea"}""", "[]"))
            assertEquals(unreadable, assertFailsWith<IllegalArgumentException>(b) { ShareNextcloud.parseLoginResult(bytes(b), server) }.message)
    }

    @Test fun loginResultHidesItsPassword() {
        val result = ShareNextcloud.LoginResult(server, "lea", "app-password-xyz")
        assertFalse("app-password-xyz" in result.toString())
        val link = ShareLink(ShareNextcloud.publicRoot(server, "tok"), "link-password-abc")
        assertFalse("link-password-abc" in link.toString())
        val owner = ShareNextcloud.ownerTarget(result, "lea", ShareNextcloud.LinkShare("42", "tok", 15), "link-password-abc")
        assertFalse("app-password-xyz" in owner.toString()); assertFalse("link-password-abc" in owner.toString())
        val joined = ShareNextcloud.linkTarget("webdav", link)
        assertFalse("link-password-abc" in joined.toString())
    }

    @Test fun targetsOfBothPhones() {
        val owner = ShareNextcloud.ownerTarget(ShareNextcloud.LoginResult(server, "lea", "app-pw"), "lea", ShareNextcloud.LinkShare("42", "tok", 15), "link-pw")
        assertEquals(ShareTarget("webdav", "$server/remote.php/dav/files/lea/Carnet%20sant%C3%A9", "lea", "app-pw", ShareAccess.OWNER, server,
            ShareLink("$server/public.php/dav/files/tok/", "link-pw"), "42"), owner)
        assertEquals("$server/remote.php/dav/files/lea/Carnet%20sant%C3%A9/esp1/", owner.spaceRoot("esp1"))
        assertEquals(owner.link, owner.publicLink())
        val joined = ShareNextcloud.linkTarget("webdav", owner.link!!)
        assertEquals(ShareTarget("webdav", "$server/public.php/dav/files/tok/", "anonymous", "link-pw", ShareAccess.LINK), joined)
    }

    @Test fun ownerFolderUsesTheUserIdAndAuthTheLogin() {
        val owner = ShareNextcloud.ownerTarget(ShareNextcloud.LoginResult(server, "alice@example.org", "app-pw"), "alice", ShareNextcloud.LinkShare("42", "tok", 15), "link-pw")
        assertEquals("$server/remote.php/dav/files/alice/Carnet%20sant%C3%A9", owner.url)
        assertEquals("alice@example.org", owner.user)
    }

    @Test fun userIdIsReadFromOcs() {
        assertEquals("https://cloud.example.org/ocs/v2.php/cloud/user?format=json", ShareNextcloud.userUrl(server))
        fun user(code: Int, data: String) = bytes("""{"ocs":{"meta":{"status":"ok","statuscode":$code,"message":"OK"},"data":$data}}""")
        assertEquals("alice", ShareNextcloud.parseUserId(user(200, """{"id":"alice","display-name":"Alice"}""")))
        assertEquals("alice", ShareNextcloud.parseUserId(user(100, """{"id":"alice"}""")))
        assertEquals("Nextcloud a répondu 997.", assertFailsWith<IOException> { ShareNextcloud.parseUserId(user(997, "[]")) }.message)
        for (b in listOf(user(200, """{"id":null}"""), user(200, """{"id":42}"""), user(200, """{"id":"a/b"}"""), user(200, """{"id":".."}"""),
            user(200, """{"id":""}"""), user(200, "[]"), bytes("<html>")))
            assertEquals(unreadable, assertFailsWith<IllegalArgumentException> { ShareNextcloud.parseUserId(b) }.message)
    }

    @Test fun nullOrBooleanShareIdIsRefused() {
        for (id in listOf("null", "true", "1.5", "{}"))
            assertEquals(unreadable, assertFailsWith<IllegalArgumentException>(id) { ShareNextcloud.parseShare(share(200, """{"id":$id,"token":"abc","permissions":15}""")) }.message, id)
        assertNull(ShareNextcloud.createdShareId(share(200, """{"id":null,"token":"abc","permissions":1}""")))
    }

    @Test fun davFolderIsEncoded() {
        assertEquals("https://cloud.example.org/remote.php/dav/files/l%C3%A9a%40example.org/Carnet%20sant%C3%A9", ShareNextcloud.davFolder(server, "léa@example.org"))
        for (name in listOf("a/b", "", "..", "."))
            assertEquals(unreadable, assertFailsWith<IllegalArgumentException>(name) { ShareNextcloud.davFolder(server, name) }.message)
    }

    @Test fun shareFormIsAWritablePasswordLink() {
        assertEquals("$server/ocs/v2.php/apps/files_sharing/api/v1/shares?format=json", ShareNextcloud.sharesUrl(server))
        assertEquals(listOf("path" to "/Carnet santé/esp1", "shareType" to "3", "permissions" to "15", "password" to "pw"), ShareNextcloud.shareForm("esp1", "pw"))
    }

    @Test fun shareIsParsed() {
        val v2 = bytes("""{"ocs":{"meta":{"status":"ok","statuscode":200,"message":"OK"},"data":{"id":42,"token":"aB3dE5fG7hJ9kL1","permissions":15}}}""")
        assertEquals(ShareNextcloud.LinkShare("42", "aB3dE5fG7hJ9kL1", 15), ShareNextcloud.parseShare(v2))
        val v1 = bytes("""{"ocs":{"meta":{"status":"ok","statuscode":100,"message":"OK"},"data":{"id":"42","token":"aB3dE5fG7hJ9kL1","permissions":31,"other":[1]}}}""")
        assertEquals(ShareNextcloud.LinkShare("42", "aB3dE5fG7hJ9kL1", 31), ShareNextcloud.parseShare(v1))
    }

    @Test fun shareErrorsAreFrench() {
        assertEquals("Nextcloud refuse de créer le lien public : l'administrateur limite peut-être les liens publics ou leur mot de passe.",
            assertFailsWith<IOException> { ShareNextcloud.parseShare(share(403, "[]")) }.message)
        assertEquals("Le dossier du partage est introuvable sur Nextcloud.", assertFailsWith<IOException> { ShareNextcloud.parseShare(share(404, "[]")) }.message)
        assertEquals("Nextcloud a répondu 400.", assertFailsWith<IOException> { ShareNextcloud.parseShare(share(400, "[]")) }.message)
        assertEquals("Nextcloud n'a pas accordé l'écriture au lien public : l'administrateur limite peut-être les liens publics.",
            assertFailsWith<IOException> { ShareNextcloud.parseShare(share(200, """{"id":42,"token":"abc","permissions":1}""")) }.message)
        for (b in listOf(share(200, """{"id":42,"token":"a/b","permissions":15}"""), share(200, """{"id":42,"permissions":15}"""), share(200, """{"token":"abc","permissions":15}"""),
            share(200, """{"id":42,"token":"abc","permissions":"x"}"""), bytes("<html>"), bytes("""{"ocs":{}}""")))
            assertEquals(unreadable, assertFailsWith<IllegalArgumentException> { ShareNextcloud.parseShare(b) }.message)
    }

    @Test fun refusedLinkIdIsReadForItsDeletion() {
        assertEquals("42", ShareNextcloud.createdShareId(share(200, """{"id":42,"token":"abc","permissions":1}""")))
        assertEquals("42", ShareNextcloud.createdShareId(share(100, """{"id":"42","token":"abc","permissions":1}""")))
        assertNull(ShareNextcloud.createdShareId(share(403, """{"id":42}""")))
        assertNull(ShareNextcloud.createdShareId(share(200, """{"id":"4/2"}""")))
        assertNull(ShareNextcloud.createdShareId(bytes("<html>")))
        assertEquals("$server/ocs/v2.php/apps/files_sharing/api/v1/shares/42?format=json", ShareNextcloud.shareUrl(server, "42"))
        assertFailsWith<IllegalArgumentException> { ShareNextcloud.shareUrl(server, "4/2") }
    }

    @Test fun publicRootRule() {
        assertEquals("$server/public.php/dav/files/aB3/", ShareNextcloud.publicRoot(server, "aB3"))
        assertTrue(ShareNextcloud.isPublicRoot(ShareNextcloud.publicRoot(server, "aB3")))
        assertTrue(ShareNextcloud.isPublicRoot("$server/nextcloud/public.php/dav/files/aB3"))
        assertTrue(ShareNextcloud.isPublicRoot("http://192.168.1.20/public.php/dav/files/abc/"))
        for (url in listOf("$server/remote.php/dav/files/lea/", "$server/public.php/dav/files/a/b/", "http://cloud.example.org/public.php/dav/files/abc/",
            "$server/public.php/dav/files/abc/?x=1", "$server/public.php/dav/files/abc/#x", "$server/public.php/dav/files//", "$server/public.php/dav/files/a%2Fb/", "not a url"))
            assertFalse(ShareNextcloud.isPublicRoot(url), url)
    }

    @Test fun linkPasswordHasEveryClass() {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789-_.!"
        repeat(1_000) {
            val p = ShareNextcloud.linkPassword()
            assertEquals(24, p.length)
            assertTrue(p.all { it in alphabet }, p)
            assertTrue(p.any { it.isUpperCase() } && p.any { it.isLowerCase() } && p.any { it.isDigit() } && p.any { it in "-_.!" }, p)
        }
        // A source that only yields bytes above the accepted range then a fixed pattern: rejected bytes are skipped.
        var n = 0
        val pattern = byteArrayOf(0, 24, 49, 57)
        val p = ShareNextcloud.linkPassword { size -> ByteArray(size) { if (n++ % 2 == 0) 250.toByte() else pattern[(n / 2) % 4] } }
        assertEquals(24, p.length); assertTrue(p.all { it in "Aa2-" }, p)
    }
}
