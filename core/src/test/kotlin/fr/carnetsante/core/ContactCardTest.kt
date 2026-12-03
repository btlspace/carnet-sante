package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

class ContactCardTest {
    private val doctor = DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Claire Martin", specialty = "Médecin généraliste", organization = "Cabinet des Lilas",
        phone = "01 23 45 67 89", email = "cabinet@example.org", address = "12 rue des Lilas\n75019 Paris", website = "https://www.doctolib.fr/claire-martin",
        notes = "Code de la porte 1234")

    @Test fun aPractitionerCard() {
        val card = ContactCard.of(doctor)!!
        val lines = card.split("\r\n").filter { it.isNotEmpty() }
        assertEquals("BEGIN:VCARD", lines.first()); assertEquals("VERSION:3.0", lines[1]); assertEquals("END:VCARD", lines.last())
        assertTrue("FN:Dr Claire Martin" in lines)
        assertTrue("N:Dr Claire Martin;;;;" in lines)
        assertTrue("ORG:Cabinet des Lilas" in lines)
        assertTrue("TITLE:Médecin généraliste" in lines)
        assertTrue("TEL;TYPE=WORK,VOICE:01 23 45 67 89" in lines)
        assertTrue("EMAIL;TYPE=INTERNET,WORK:cabinet@example.org" in lines)
        assertTrue("ADR;TYPE=WORK:;;12 rue des Lilas\\, 75019 Paris;;;;" in lines, "address on one line, comma escaped")
        assertTrue("URL:https://www.doctolib.fr/claire-martin" in lines)
        assertFalse(card.contains("1234"), "the notes stay in the application")
        assertTrue(card.endsWith("\r\n"))
    }

    @Test fun aFacilityCard() {
        val lab = DirectoryItem(kind = DirectoryKind.ORGANIZATION, name = "Laboratoire; du centre", organizationType = "Laboratoire")
        val lines = ContactCard.of(lab)!!.split("\r\n")
        assertTrue("ORG:Laboratoire\\; du centre" in lines); assertTrue("X-ABShowAs:COMPANY" in lines); assertTrue("TITLE:Laboratoire" in lines)
        assertTrue("N:;;;;" in lines); assertTrue(lines.none { it.startsWith("TEL") || it.startsWith("URL") }, "empty fields are left out")
        assertNull(ContactCard.of(DirectoryItem(kind = DirectoryKind.MEDICATION, name = "Doliprane", profileId = "p1")))
    }

    @Test fun theWebsiteIsAUriNotText() {
        val lines = ContactCard.of(doctor.copy(website = "https://cabinet.example/rdv;service=1,2"))!!.split("\r\n")
        assertTrue("URL:https://cabinet.example/rdv;service=1,2" in lines, "no backslash in a URI value")
    }

    @Test fun longLinesAreFoldedWithoutCuttingACharacter() {
        val folded = ContactCard.fold("NOTE:" + "é".repeat(80))
        val parts = folded.split("\r\n")
        assertTrue(parts.size > 1)
        parts.forEach { assertTrue(it.toByteArray(Charsets.UTF_8).size <= 75, it) }
        assertTrue(parts.drop(1).all { it.startsWith(" ") })
        assertEquals("NOTE:" + "é".repeat(80), parts.first() + parts.drop(1).joinToString("") { it.drop(1) })
    }

    @Test fun fileName() {
        assertEquals("Dr Claire Martin.vcf", ContactCard.fileName(doctor))
        assertEquals("A B.vcf", ContactCard.fileName(doctor.copy(name = "A/B")))
    }
}
