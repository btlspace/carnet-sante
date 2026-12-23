package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

/** « Vérifier le coffre » (rule 58): files without a record, and what the screen does with them. */
class VaultCheckTest {
    private val camille = Profile("p1", "Camille Martin")
    private fun doc(id: String, paper: String = "") = Document(id, "p1", "$id.pdf", "hash-$id", 10, paper = paper)
    private val used = doc("used")
    private val lost = doc("lost")
    private val card = doc("card", paper = "Carte Vitale")
    private val record = Clinical.create("p1", ClinicalInput(Category.DOCUMENT, "IRM", "2026-03-03")).copy(attachmentIds = listOf(used.id))
    private val state = Snapshot(profiles = listOf(camille), entries = listOf(record), documents = listOf(used, lost, card)).validate()

    @Test fun anOrphanIsNeitherAnAttachmentNorAPaper() {
        assertEquals(listOf("lost"), VaultCheck.orphans(state).map { it.id })
    }

    @Test fun aDocumentReservedForARecordSetAsideIsNeverAnOrphan() {
        assertEquals(emptyList(), VaultCheck.orphans(state, reserved = setOf("lost")))
        assertSame(state, VaultCheck.dropOrphans(state, setOf("lost"), reserved = setOf("lost")))
    }

    @Test fun deletingDropsOnlyOrphans() {
        val next = VaultCheck.dropOrphans(state, setOf("lost", "used", "card"))
        assertEquals(listOf("used", "card"), next.documents.map { it.id })
        assertEquals(state.entries, next.entries)
    }

    @Test fun keepingMakesADocumentRecordDatedToday() {
        val next = VaultCheck.keepOrphan(state, "lost", "2026-12-23")
        val kept = next.entries.single { "lost" in it.attachmentIds }
        assertEquals(Category.DOCUMENT, kept.category)
        assertEquals("lost", kept.title)
        assertEquals("2026-12-23", kept.date)
        assertEquals(emptyList(), VaultCheck.orphans(next))
        assertFailsWith<IllegalArgumentException> { VaultCheck.keepOrphan(state, "used", "2026-12-23") }
    }

    @Test fun theResultCountsEveryProblem() {
        val fine = VaultCheck.Result(0, 6000, 3, 412, 0, 38, 64L shl 20, emptyList(), emptyList())
        assertTrue(fine.ok)
        assertEquals(4, fine.copy(aside = 1, unreadable = listOf("a", "b"), orphans = listOf("c")).problems)
    }

    @Test fun theDurationIsSaidInWords() {
        assertEquals("Vérifié à l'instant, en moins d'une seconde", VaultCheck.durationLabel(300))
        assertEquals("Vérifié à l'instant, en 1 seconde", VaultCheck.durationLabel(1200))
        assertEquals("Vérifié à l'instant, en 6 secondes", VaultCheck.durationLabel(5800))
        assertEquals("Vérifié à l'instant, en 2 minutes", VaultCheck.durationLabel(125_000))
        assertEquals("412 éléments", VaultCheck.count(412, "élément"))
        assertEquals("1 document", VaultCheck.count(1, "document"))
    }
}
