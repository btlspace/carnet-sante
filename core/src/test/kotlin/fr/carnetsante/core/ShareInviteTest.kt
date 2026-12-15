package fr.carnetsante.core

import org.junit.Test
import java.util.Base64
import kotlin.test.*

class ShareInviteTest {
    private val key = Base64.getUrlEncoder().withoutPadding().encodeToString(Crypto.randomKey())
    private fun invite(url: String = "https://nas.example.org/dav", transport: String = "webdav", key: String = this.key, profileId: String = newId()) =
        ShareInvite(transport, url, newId(), profileId, key, "sam", "secret", "Sam")
    private fun refused(text: String) = assertFailsWith<IllegalArgumentException> { ShareInvite.decode(text) }.message
    private val notInvite = "Ce QR code n'est pas une invitation Carnet Santé."

    @Test fun inviteRoundTrip() {
        val i = invite()
        val text = i.encode()
        assertTrue(text.startsWith("carnetsante-partage:1:")); assertFalse(text.contains('='))
        assertEquals(i, ShareInvite.decode(text))
        val padded = text + "=".repeat((4 - text.substringAfterLast(':').length % 4) % 4)
        assertEquals(i, ShareInvite.decode(padded))
        assertTrue(i.profileId.isNotBlank())
    }
    @Test fun inviteWithoutProfileIsRefused() {
        assertEquals(notInvite, refused(invite(profileId = " ").encode()))
        val tree = String(Base64.getUrlDecoder().decode(invite().encode().substringAfterLast(':'))).replace(Regex(""""profileId":"[^"]*","""), "")
        assertEquals(notInvite, refused("carnetsante-partage:1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(tree.toByteArray())))
    }
    @Test fun foreignQrIsRefused() {
        assertEquals(notInvite, refused("shc:/123456"))
        assertEquals(notInvite, refused(invite().encode().replace(":1:", ":2:")))
    }
    @Test fun plainHttpIsRefusedExceptLocal() {
        assertNotNull(refused(invite("http://nas.example.org").encode()))
        assertNotNull(refused(invite("http://192.169.1.20").encode()))
        assertNotNull(refused(invite("http://nas.example.org/x?h=192.168.1.20").encode()))
        for (url in listOf("http://192.168.1.20", "http://10.0.0.2:8080/dav", "http://172.20.1.1", "http://127.0.0.1", "http://localhost:3000", "http://box.tail1234.ts.net/dav", "https://nas.example.org"))
            assertEquals(url, ShareInvite.decode(invite(url).encode()).url)
    }
    @Test fun shortKeyIsRefused() {
        assertNotNull(refused(invite(key = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16))).encode()))
    }
    @Test fun unknownTransportIsRefused() {
        assertNotNull(refused(invite(transport = "ftp").encode()))
        assertEquals("dossier", ShareInvite.decode(invite(transport = "dossier").encode()).transport)
    }
}
