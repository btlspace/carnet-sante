package fr.carnetsante.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fictive numbers only: the keys are computed, the people do not exist. */
class NirTest {
    @Test fun `spaces are dropped and the key is checked`() {
        assertEquals("287037511604232", Nir.normalize(" 2 87 03 75 116 042 32 "))
        assertTrue(Nir.valid("287037511604232"))
        assertFalse(Nir.valid("287037511604231"))
        assertFalse(Nir.valid("28703751160423"))
        assertFalse(Nir.valid("987037511604232"))
    }

    @Test fun `Corsica counts as 19 and 18`() {
        val a = "1850520040123"; val b = "185052B040123"
        assertEquals(97 - ("1850519040123".toLong() % 97).toInt(), Nir.key(a.replace("20", "2A")))
        assertTrue(Nir.valid(b + "%02d".format(Nir.key(b))))
        assertTrue(Nir.valid(Nir.normalize("1 85 05 2a 040 123") + "%02d".format(Nir.key("185052A040123"))))
    }

    @Test fun `problems are said in words`() {
        assertNull(Nir.problem(""))
        assertNull(Nir.problem("2 87 03 75 116 042 32"))
        assertEquals("Le numéro compte 15 caractères, clé comprise : il en manque 2.", Nir.problem("2 87 03 75 116 042"))
        assertEquals("La clé (les deux derniers chiffres) ne correspond pas : vérifiez le numéro.", Nir.problem("2 87 03 75 116 042 31"))
        assertEquals("Ce numéro ne ressemble pas à un numéro de sécurité sociale.", Nir.problem("ABCDEFGHIJKLMNO"))
    }

    @Test fun `shown whole in the PDF and masked on screen`() {
        assertEquals("2 87 03 75 116 042 32", Nir.format("287037511604232"))
        assertEquals("2 87 03 •• ••• ••• ••", Nir.masked("287037511604232"))
    }

    @Test fun `the vault refuses a wrong number and any number on an animal`() {
        Snapshot(profiles = listOf(Profile("p", "Camille", nir = "287037511604232"))).validate()
        assertFailsWith<IllegalArgumentException> { Snapshot(profiles = listOf(Profile("p", "Camille", nir = "287037511604231"))).validate() }
        assertFailsWith<IllegalArgumentException> { Snapshot(profiles = listOf(Profile("p", "Filou", kind = ProfileKind.ANIMAL, nir = "287037511604232"))).validate() }
    }

    @Test fun `the number never leaves in a FHIR export`() {
        val state = Snapshot(profiles = listOf(Profile("p", "Camille", nir = "287037511604232")))
        assertFalse(Fhir.export(state, Selection("p")).toString().contains("287037511604232"))
    }
}
