package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class RemovalTest {
    private fun entry(id: String, attachments: List<String> = emptyList(), category: Category = Category.CONSULTATION) = Entry(
        id = id, profileId = "a", category = category, title = id, date = "2026-11-12",
        resource = buildJsonObject { put("resourceType", "Encounter") }, attachmentIds = attachments,
    )
    private val d1 = Document("d1", "a", "courrier.pdf", "h1", 10)
    private val d2 = Document("d2", "a", "partage.pdf", "h2", 20)
    private val state = Snapshot(
        profiles = listOf(Profile("a", "Alice")),
        entries = listOf(entry("c1", listOf("d1", "d2")), entry("o1", listOf("d2")), entry("x1"), entry("b1")),
        documents = listOf(d1, d2),
    ).validate().relate("c1", "o1").relate("x1", "c1").relate("c1", "b1")

    @Test fun reachCountsOwnPdfsAndLinksBothWays() {
        // d2 is also joined to o1: it stays, so only d1 goes.
        assertEquals(RemovalReach(1, 3), Removal.reach(state, "c1"))
        assertEquals(RemovalReach(0, 1), Removal.reach(state, "o1"))
        assertEquals(RemovalReach(0, 0), Removal.reach(state, "absent"))
    }
    @Test fun detailNamesWhatGoes() {
        assertEquals("Avec son PDF et ses 3 liens", Removal.detail(RemovalReach(1, 3)))
        assertEquals("Avec ses 2 PDF", Removal.detail(RemovalReach(2, 0)))
        assertEquals("Avec son lien", Removal.detail(RemovalReach(0, 1)))
        assertNull(Removal.detail(RemovalReach(0, 0)))
    }
    @Test fun hideAndApplyLeaveAGoneEntryAlone() {
        val hidden = Removal.hide(state, "c1")
        assertTrue(hidden.entries.none { it.id == "c1" })
        assertEquals(listOf("d2"), hidden.documents.map { it.id })
        // The vault itself still holds everything until the deletion is written: « Annuler » shows the state as it was.
        assertTrue(state.entries.any { it.id == "c1" })
        assertSame(hidden, Removal.hide(hidden, "c1"))
        assertSame(hidden, Removal.apply(hidden, "c1", deletePublished = true))
        // The others are shown as stored: a form opened meanwhile keeps their link to c1 once « Annuler » brings it back.
        assertEquals(state.entries.filter { it.id != "c1" }, hidden.entries)
        assertTrue(Removal.apply(state, "c1", deletePublished = false).entries.none { "c1" in it.related })
        assertEquals(emptyList(), hidden.relatedTo("o1").map { it.id })
    }
}
