package fr.carnetsante.core

import org.junit.Test
import java.util.Base64
import kotlin.test.*

class ShareInviteTest {
    private val key = Base64.getUrlEncoder().withoutPadding().encodeToString(Crypto.randomKey())
    private val publicRoot = "https://nas.example.org/public.php/dav/files/aB3dE5fG7hJ9kL1/"
    private fun invite(transport: String = "webdav", key: String = this.key, profileId: String = newId(), link: ShareLink? = ShareLink(publicRoot, "link-pw")) =
        ShareInvite(transport, newId(), profileId, key, "Sam", link)
    private fun refused(text: String) = assertFailsWith<IllegalArgumentException> { ShareInvite.decode(text) }.message
    private fun b64(json: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
    private val notInvite = "Ce QR code n'est pas une invitation Carnet Santé."
    private val badLink = "Le lien de l'invitation est invalide."

    @Test fun turnkeyInviteRoundTrip() {
        val i = invite()
        val text = i.encode()
        assertTrue(text.startsWith("carnetsante-partage:2:")); assertFalse(text.contains('='))
        assertEquals(i, ShareInvite.decode(text))
        assertTrue(ShareInvite.decode(text).hasAccess())
        val padded = text + "=".repeat((4 - text.substringAfterLast(':').length % 4) % 4)
        assertEquals(i, ShareInvite.decode(padded))
    }

    @Test fun keyOnlyInviteRoundTrip() {
        val i = invite(link = null)
        val decoded = ShareInvite.decode(i.encode())
        assertEquals(i, decoded)
        assertNull(decoded.link); assertFalse(decoded.hasAccess())
    }

    @Test fun versionOneInviteIsRefused() {
        val v1 = "carnetsante-partage:1:" + b64("""{"transport":"webdav","url":"https://nas.example.org/dav","space":"s","profileId":"p","key":"$key","user":"lea","secret":"pw","profileName":"Sam"}""")
        assertEquals("Cette invitation vient d'une version précédente de Carnet Santé : demandez-en une nouvelle.", refused(v1))
    }

    @Test fun badLinkIsRefused() {
        assertEquals(badLink, refused(invite(link = ShareLink("https://nas.example.org/remote.php/dav/files/lea/", "pw")).encode()))
        assertEquals(badLink, refused(invite(link = ShareLink(publicRoot, " ")).encode()))
        assertEquals(badLink, refused(invite(link = ShareLink("http://nas.example.org/public.php/dav/files/abc/", "pw")).encode()))
    }

    @Test fun plainHttpLinkOnlyOnLocalNetwork() {
        val local = "http://192.168.1.20/public.php/dav/files/abc/"
        assertEquals(local, ShareInvite.decode(invite(link = ShareLink(local, "pw")).encode()).link?.url)
        assertEquals(badLink, refused(invite(link = ShareLink("http://nas.example.org/public.php/dav/files/abc/", "pw")).encode()))
    }

    @Test fun inviteCarriesNoAccountField() {
        val json = String(Base64.getUrlDecoder().decode(invite().encode().substringAfterLast(':')))
        assertFalse("\"user\"" in json); assertFalse("\"secret\"" in json); assertFalse("\"url\":\"https://nas.example.org/dav\"" in json)
    }

    @Test fun inviteWithoutProfileIsRefused() {
        assertEquals(notInvite, refused(invite(profileId = " ").encode()))
        val tree = String(Base64.getUrlDecoder().decode(invite().encode().substringAfterLast(':'))).replace(Regex(""""profileId":"[^"]*","""), "")
        assertEquals(notInvite, refused("carnetsante-partage:2:" + b64(tree)))
    }

    @Test fun foreignQrIsRefused() {
        assertEquals(notInvite, refused("shc:/123456"))
        assertEquals(notInvite, refused(invite().encode().replace(":2:", ":3:")))
        assertEquals(notInvite, refused("carnetsante-partage:2:" + b64("not json")))
    }

    @Test fun shortKeyIsRefused() {
        assertEquals("La clé de l'invitation est invalide.", refused(invite(key = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16))).encode()))
    }

    @Test fun unknownTransportIsRefused() {
        assertEquals("Le type de partage de l'invitation est inconnu.", refused(invite(transport = "ftp").encode()))
        assertEquals("dossier", ShareInvite.decode(invite(transport = "dossier", link = null).encode()).transport)
    }

    @Test fun folderInviteRoundTrip() {
        val i = invite(transport = "dossier", link = null)
        val decoded = ShareInvite.decode(i.encode())
        assertEquals(i, decoded)
        assertEquals("dossier", decoded.transport); assertNull(decoded.link); assertFalse(decoded.hasAccess())
    }

    @Test fun linkOnlyWithWebdav() {
        assertEquals(badLink, refused(invite(transport = "dossier").encode()))
        assertEquals(badLink, refused(invite(transport = "serveur").encode()))
        assertNotNull(ShareInvite.decode(invite(transport = "webdav").encode()).link)
    }

    @Test fun toStringNeverPrintsASecret() {
        val i = invite()
        val state = ShareState(
            ShareMeta(i.space, i.profileId, "device-1"), i.key,
            ShareTarget("webdav", "https://nas.example.org/dav/", "alice", "app-pw-123", ShareAccess.OWNER, "https://nas.example.org", i.link, "42"),
        )
        for (text in listOf(i.toString(), state.toString(), state.target.toString(), i.link.toString())) {
            assertFalse(text.contains(i.key), text); assertFalse(text.contains("link-pw"), text); assertFalse(text.contains("app-pw-123"), text)
        }
        assertTrue(i.toString().contains("Sam") && state.toString().contains(i.space))
    }
}
