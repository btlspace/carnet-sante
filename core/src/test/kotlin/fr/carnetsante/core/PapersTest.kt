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

    @Test fun theMenuNamesASinglePaperWithItsArticle() {
        fun line(label: String, name: String = "") = Document("d", "p1", "d.pdf", "h", 1, paper = label, paperName = name).let { Papers.sendLine(it, Papers.titles(listOf(it)).getValue("d")) }
        assertEquals("Envoyer la carte mutuelle", line("Carte mutuelle"))
        assertEquals("Envoyer la carte Vitale", line("Carte Vitale"))
        assertEquals("Envoyer la carte mutuelle MGEN", line("Carte mutuelle", "MGEN"))
        assertEquals("Envoyer l’attestation de droits", line("Attestation de droits"))
        assertEquals("Envoyer la pièce d’identité", line("Pièce d’identité"))
        assertEquals("Envoyer le passeport", line("Passeport"))
        assertEquals("Envoyer l’assurance", line("Assurance"))
        assertEquals("Envoyer « Ordonnance de lunettes »", line("Ordonnance de lunettes"))
        assertEquals("Envoyer « Ordonnance de lunettes Lou »", line("Ordonnance de lunettes", "Lou"))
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

    @Test fun twoPapersOfTheSameKindNeverReadTheSame() {
        val s = base.putPaper(doc("v"), "Carte Vitale", "", "2026-12-01")
            .putPaper(doc("m"), "Carte mutuelle", "2026-12-31", "2026-12-02", name = " MGEN ")
            .putPaper(doc("h"), "Carte mutuelle", "", "2026-12-03", name = "Harmonie Mutuelle")
        val papers = Papers.list(s, "p1")
        val titles = Papers.titles(papers)
        assertEquals(listOf("Carte Vitale", "MGEN", "Harmonie Mutuelle"), papers.map { titles.getValue(it.id) })
        val m = s.documents.single { it.id == "m" }
        assertEquals("Carte mutuelle", m.paper); assertEquals("MGEN", m.paperName)
        assertEquals("Carte mutuelle", Papers.kindLine(m, "MGEN"))
        assertNull(Papers.kindLine(s.documents.single { it.id == "v" }, "Carte Vitale"))
        assertEquals("Carte mutuelle MGEN – Camille Martin.pdf", Papers.fileName(s, m))
        assertEquals("Carte Vitale – Camille Martin.pdf", Papers.fileName(s, s.documents.single { it.id == "v" }))
        assertTrue(Papers.hasKind(s, "p1", "carte mutuelle"))
        assertFalse(Papers.hasKind(s, "p1", "Pièce d’identité"))
        assertFalse(Papers.hasKind(s, "a1", "Carte Vitale"))
    }

    @Test fun anUnnamedSecondPaperIsNumbered() {
        val s = base.putPaper(doc("a"), "Carte mutuelle", "", "2026-12-01")
            .putPaper(doc("b"), "Carte mutuelle", "", "2026-12-02")
            .putPaper(doc("c"), "Carte mutuelle", "", "2026-12-03", name = "Carte mutuelle")
        val titles = Papers.titles(Papers.list(s, "p1"))
        assertEquals(mapOf("a" to "Carte mutuelle", "b" to "Carte mutuelle 2", "c" to "Carte mutuelle 3"), titles)
        assertEquals("", s.documents.single { it.id == "c" }.paperName, "a name that repeats the kind is dropped")
        val names = s.documents.map { Papers.fileName(s, it) }
        assertEquals(names.size, names.toSet().size)
        assertEquals("Carte mutuelle 2 – Camille Martin.pdf", Papers.fileName(s, s.documents.single { it.id == "b" }))
        // Two papers given the same name are numbered too.
        val twice = base.putPaper(doc("x"), "Carte mutuelle", "", "2026-12-01", name = "MGEN").putPaper(doc("y"), "Carte mutuelle", "", "2026-12-02", name = "mgen")
        assertEquals(listOf("MGEN", "mgen 2"), Papers.list(twice, "p1").map { Papers.title(twice, it) })
        assertEquals("Carte mutuelle mgen 2 – Camille Martin.pdf", Papers.fileName(twice, twice.documents.single { it.id == "y" }))
    }

    @Test fun renamingSetsOrClearsTheName() {
        val s = base.putPaper(doc("m"), "Carte mutuelle", "", "2026-12-03")
        val named = s.putPaper(s.documents.single(), "Carte mutuelle", "", "2026-12-15", name = "MGEN")
        assertEquals("MGEN", named.documents.single().paperName); assertEquals("2026-12-03", named.documents.single().added)
        assertEquals("", named.putPaper(named.documents.single(), "Carte mutuelle", "", "2026-12-16", name = "  ").documents.single().paperName)
        assertFailsWith<IllegalArgumentException> { s.putPaper(doc("n"), "Carte mutuelle", "", "2026-12-03", name = "x".repeat(61)) }
        assertFailsWith<IllegalArgumentException> { base.copy(documents = listOf(doc("v").copy(paperName = "MGEN"))).validate() }
    }

    @Test fun oldLabelsKeepWorking() {
        // Before names, a second card could only be told apart by typing its label: « Carte mutuelle MGEN ».
        val old = json.decodeFromString<Document>("""{"id":"d","profileId":"p1","name":"a.pdf","sha256":"x","size":1,"paper":"Carte mutuelle MGEN"}""")
        assertEquals("", old.paperName)
        assertEquals("Carte mutuelle", Papers.kindOf(old.paper, false))
        assertNull(Papers.kindOf("Carte mutuellement", false))
        assertNull(Papers.kindOf("Ordonnance de lunettes", false))
        assertEquals("Carte mutuelle" to "MGEN", Papers.split(old.paper, false))
        assertEquals("Carte Vitale" to "", Papers.split("carte vitale", false))
        assertEquals("Ordonnance de lunettes" to "", Papers.split("Ordonnance de lunettes", false))
        val s = base.copy(documents = listOf(old, doc("v").copy(paper = "Carte Vitale"), doc("o").copy(paper = "Autre chose"))).validate()
        assertEquals(listOf("v", "d", "o"), Papers.list(s, "p1").map { it.id }, "an old label sorts with its kind")
        assertEquals("Carte mutuelle MGEN – Camille Martin.pdf", Papers.fileName(s, old))
        assertTrue(Papers.hasKind(s, "p1", "Carte mutuelle"), "an old label counts for its kind")
    }

    @Test fun backupKeepsTheName() {
        val bytes = "%PDF-1.4\ncarte".toByteArray()
        val d = Document("m", "p1", "carte.pdf", Crypto.sha256(bytes), bytes.size.toLong())
        val s = base.putPaper(d, "Carte mutuelle", "", "2026-12-03", name = "MGEN")
        val out = java.io.ByteArrayOutputStream()
        Archives.backup(s, { bytes.copyOf() }, "phrase secrète longue".toCharArray(), out)
        val restored = Archives.restore(out.toByteArray().inputStream(), "phrase secrète longue".toCharArray()) { _, b -> b.fill(0) }
        assertEquals("MGEN", restored.documents.single().paperName)
    }

    @Test fun fileNamesStayUniqueOnceTheKindIsAdded() {
        // « MGEN » gets its kind in front of it, and meets the paper named « Carte mutuelle MGEN » and an old label.
        val both = base.putPaper(doc("a"), "Carte mutuelle", "", "2026-12-01", name = "MGEN")
            .putPaper(doc("b"), "Carte mutuelle", "", "2026-12-02", name = "Carte mutuelle MGEN")
            .putPaper(doc("c"), "Carte mutuelle MGEN", "", "2026-12-03")
        val names = Papers.fileNames(Papers.list(both, "p1"), camille)
        assertEquals(3, names.values.map { Vocabulary.key(it) }.toSet().size, names.toString())
        assertEquals(names, both.documents.associate { it.id to Papers.fileName(both, it) })
    }

    @Test fun splitFindsTheKindWhateverItsSpacing() {
        assertEquals("Carte mutuelle" to "MGEN", Papers.split("Carte  mutuelle MGEN", false))
        assertEquals("Carte mutuelle" to "MGEN", Papers.split("carte mutuelle – MGEN", false))
        assertEquals("Pièce d’identité" to "de Léo", Papers.split("Piece d'identite de Léo", false))
    }

    @Test fun anEmptyNameStaysOutOfTheJson() {
        // Older versions read documents strictly: a document without a name must look as it did before.
        val d = doc("v").copy(paper = "Carte Vitale")
        assertFalse("paperName" in json.encodeToString(Document.serializer(), d))
        assertTrue("paperName" in json.encodeToString(Document.serializer(), d.copy(paperName = "MGEN")))
    }
}
