package fr.carnetsante.core

import kotlinx.serialization.decodeFromString
import org.junit.Test
import java.time.LocalDate
import kotlin.test.*

class PapersTest {
    private val camille = Profile("p1", "Camille Martin")
    private val filou = Profile("a1", "Filou", kind = ProfileKind.ANIMAL, species = "Chat")
    private fun doc(id: String, profile: String = "p1") = Document(id, profile, "$id.pdf", "hash-$id", 10)
    private val base = Snapshot(profiles = listOf(camille, filou)).validate()

    @Test fun oldDocumentsReadAsAttachments() {
        val d = json.decodeFromString<Document>("""{"id":"d","profileId":"p1","name":"a.pdf","sha256":"x","size":1}""")
        assertEquals("", d.paper); assertEquals("", d.added); assertEquals("", d.validUntil)
    }

    @Test fun papersAreListedKindsFirst() {
        val s = base.putPaper(doc("z"), "Ordonnance de lunettes", "", "2026-12-01")
            .putPaper(doc("m"), "Carte mutuelle", "2026-12-31", "2026-01-05")
            .putPaper(doc("v"), "  Carte Vitale ", "", "2026-12-03")
            .putPaper(doc("c", "a1"), "Passeport", "", "2026-12-03")
        assertEquals(listOf("Carte Vitale", "Carte mutuelle", "Ordonnance de lunettes"), Papers.list(s, "p1").map { it.paper })
        assertEquals(listOf("Passeport"), Papers.list(s, "a1").map { it.paper })
        assertEquals("2026-01-05", s.documents.single { it.id == "m" }.added)
    }

    @Test fun renamingKeepsTheDayAdded() {
        val s = base.putPaper(doc("v"), "Carte Vitale", "", "2026-12-03")
        val renamed = s.putPaper(s.documents.single(), "Carte Vitale de Camille", "2030-01-01", "2026-12-15")
        val d = renamed.documents.single()
        assertEquals("Carte Vitale de Camille", d.paper); assertEquals("2026-12-03", d.added); assertEquals("2030-01-01", d.validUntil)
    }

    @Test fun invalidPapersAreRefused() {
        assertFailsWith<IllegalArgumentException> { base.putPaper(doc("v"), " ", "", "2026-12-03") }
        assertFailsWith<IllegalArgumentException> { base.putPaper(doc("v"), "x".repeat(61), "", "2026-12-03") }
        assertFailsWith<IllegalArgumentException> { base.putPaper(doc("v"), "Carte", "31/12/2026", "2026-12-03") }
        assertFailsWith<IllegalArgumentException> { base.putPaper(doc("v", "nobody"), "Carte", "", "2026-12-03") }
        assertFailsWith<IllegalArgumentException> { base.copy(documents = listOf(doc("v").copy(validUntil = "2026-12-31"))).validate() }
    }

    @Test fun aPaperIsNeverARecordAttachment() {
        val withPaper = base.putPaper(doc("v"), "Carte Vitale", "", "2026-12-03")
        val entry = Clinical.create("p1", ClinicalInput(Category.DOCUMENT, "Scan", "2026-12-01"))
        assertFailsWith<IllegalArgumentException> { withPaper.putEntry(entry, listOf(withPaper.documents.single())) }
        // An attachment cannot become a paper either: the same file is stored again as a separate document.
        val attached = base.putEntry(entry, listOf(doc("x")))
        assertFailsWith<IllegalArgumentException> { attached.putPaper(attached.documents.single(), "Carte Vitale", "", "2026-12-03") }
        val both = attached.putPaper(doc("v").copy(sha256 = "hash-x"), "Carte Vitale", "", "2026-12-03")
        assertEquals(setOf("x", "v"), both.documents.map { it.id }.toSet())
        assertEquals(setOf("x"), both.attachmentIds(Selection("p1")))
        // Deleting the record takes its attachment, never the paper.
        assertEquals(listOf("v"), both.deleteEntry(entry.id).documents.map { it.id })
    }

    @Test fun removingAPaperDeletesItsDocument() {
        val s = base.putPaper(doc("w"), "Carte mutuelle", "", "2026-12-03")
        assertTrue(s.removePaper("w").documents.isEmpty())
        assertSame(base, base.removePaper("none"))
        val entry = Clinical.create("p1", ClinicalInput(Category.DOCUMENT, "Scan", "2026-12-01"))
        val attached = base.putEntry(entry, listOf(doc("x")))
        assertSame(attached, attached.removePaper("x"), "an attachment is not a paper")
    }

    @Test fun deletingTheProfileDeletesItsPapers() {
        val s = base.putPaper(doc("v"), "Carte Vitale", "", "2026-12-03").putPaper(doc("c", "a1"), "Passeport", "", "2026-12-03")
        assertEquals(listOf("c"), s.deleteProfile("p1").documents.map { it.id })
    }

    @Test fun papersStayOutOfExports() {
        val entry = Clinical.create("p1", ClinicalInput(Category.ALLERGY, "Pénicilline", "2020"))
        val s = base.putEntry(entry).putPaper(doc("v"), "Carte Vitale", "", "2026-12-03")
        assertTrue(s.attachmentIds(Selection("p1")).isEmpty())
        assertFalse(Fhir.export(s, Selection("p1"), emptyMap()).toString().contains("Carte Vitale"))
    }

    @Test fun expiryAndFileName() {
        val d = doc("m").copy(paper = "Carte mutuelle", validUntil = "2026-12-31")
        assertFalse(Papers.expired(d, LocalDate.parse("2026-12-31")))
        assertTrue(Papers.expired(d, LocalDate.parse("2027-01-01")))
        assertFalse(Papers.expired(d.copy(validUntil = ""), LocalDate.parse("2027-01-01")))
        assertEquals("Carte mutuelle – Camille Martin.pdf", Papers.fileName(d, camille))
        assertEquals("Carte A B – Camille.pdf", Papers.fileName(d.copy(paper = "Carte A/B"), Profile("x", "Camille")))
        assertEquals("Carte mutuelle.pdf", Papers.fileName(d, null))
    }

    @Test fun kindsDependOnTheProfile() {
        assertEquals("Carte Vitale", Papers.kinds(false).first())
        assertTrue("Passeport" in Papers.kinds(true) && "Carte Vitale" !in Papers.kinds(true))
    }

    @Test fun backupKeepsPapers() {
        val bytes = "%PDF-1.4\ncarte".toByteArray()
        val d = Document("v", "p1", "carte.pdf", Crypto.sha256(bytes), bytes.size.toLong())
        val s = base.putPaper(d, "Carte Vitale", "2027-03-31", "2026-12-03")
        val out = java.io.ByteArrayOutputStream()
        Archives.backup(s, { bytes.copyOf() }, "phrase secrète longue".toCharArray(), out)
        val restored = Archives.restore(out.toByteArray().inputStream(), "phrase secrète longue".toCharArray()) { _, b -> b.fill(0) }
        assertEquals(s.documents, restored.documents)
    }
}
