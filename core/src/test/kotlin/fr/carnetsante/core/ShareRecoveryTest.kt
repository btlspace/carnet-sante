package fr.carnetsante.core

import org.junit.Test
import java.util.Base64
import kotlin.test.*

class ShareRecoveryTest {
    private val key = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
    private val link = ShareInvite("webdav", "s1", "p1", key, "Léo Martin", ShareLink("https://cloud.exemple.fr/public.php/dav/files/AbCdEf123/", "mot de passe"))
    private val own = ShareInvite("dossier", "s2", "p2", key, "Filou")

    @Test fun roundTrip() {
        val recovery = ShareRecovery(1_797_000_000_000L, listOf(link, own))
        val text = recovery.encode()
        assertTrue(ShareRecovery.looksLike(text))
        assertFalse(ShareRecovery.looksLike(link.encode()))
        val back = ShareRecovery.decode(" ${text.chunked(40).joinToString("\n")} ")
        assertEquals(recovery, back)
        assertEquals(setOf("p1", "p2"), back.profileIds)
        assertFalse(key in back.toString())
        assertFalse("mot de passe" in back.toString())
    }

    @Test fun refusesWhatIsNotAKey() {
        assertFailsWith<IllegalArgumentException> { ShareRecovery.decode(link.encode()) }
        assertFailsWith<IllegalArgumentException> { ShareRecovery.decode("carnetsante-secours:1:abc") }
        assertFailsWith<IllegalArgumentException> { ShareRecovery.decode(ShareRecovery(0, emptyList()).encode()) }
        assertFailsWith<IllegalArgumentException> { ShareRecovery.decode(ShareRecovery(0, listOf(link, link)).encode()) }
        assertFailsWith<IllegalArgumentException> { ShareRecovery.decode(ShareRecovery(0, listOf(link.copy(key = "court"))).encode()) }
        assertTrue(assertFailsWith<IllegalArgumentException> { ShareRecovery.decode("carnetsante-secours:2:abc") }.message!!.contains("plus récente"))
    }
}
