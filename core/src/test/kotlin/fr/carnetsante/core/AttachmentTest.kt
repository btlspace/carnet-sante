package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class AttachmentTest {
    private fun entry(id: String, docs: List<String>, profile: String = "a", refs: Map<String, String> = emptyMap()) = Entry(
        id = id, profileId = profile, category = Category.EXAM, title = id, attachmentIds = docs, attachmentReferences = refs,
        resource = buildJsonObject { put("resourceType", "DiagnosticReport") }
    )
    private val d1 = Document("d1", "a", "compte-rendu.pdf", "h1", 10)
    private val d2 = Document("d2", "a", "image.pdf", "h2", 20)
    private val state = Snapshot(
        profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")), documents = listOf(d1, d2),
        entries = listOf(entry("e1", listOf("d1", "d2")), entry("e2", listOf("d1"))),
        dossiers = listOf(Dossier("f1", "a", "Genou"), Dossier("f2", "a", "Dos"), Dossier("g1", "b", "Lou")),
        links = listOf(Link("f1", "e1")),
    ).validate()

    @Test fun detachKeepsDocumentUsedElsewhere() {
        val next = state.detach("e1", "d1")
        assertEquals(listOf("d2"), next.entries.single { it.id == "e1" }.attachmentIds)
        assertEquals(listOf("d1"), next.entries.single { it.id == "e2" }.attachmentIds)
        assertEquals(listOf("d1", "d2"), next.documents.map { it.id })
    }
    @Test fun detachDropsUnusedDocument() {
        val next = state.detach("e1", "d2")
        assertEquals(listOf("d1"), next.entries.single { it.id == "e1" }.attachmentIds)
        assertEquals(listOf("d1"), next.documents.map { it.id })
    }
    @Test fun detachClearsAttachmentReference() {
        val withRef = state.copy(entries = state.entries.map { if (it.id == "e1") it.copy(attachmentReferences = mapOf("Binary/x" to "d2", "Binary/y" to "d1")) else it }).validate()
        val next = withRef.detach("e1", "d2")
        assertEquals(mapOf("Binary/y" to "d1"), next.entries.single { it.id == "e1" }.attachmentReferences)
    }
    @Test fun putEntryAppendsNewAndKnownDocumentsOnce() {
        val d3 = Document("d3", "a", "ordonnance.pdf", "h3", 30)
        val next = state.putEntry(entry("e2", listOf("d1")), listOf(d1, d3, d3))
        assertEquals(listOf("d1", "d3"), next.entries.single { it.id == "e2" }.attachmentIds)
        assertEquals(listOf("d1", "d2", "d3"), next.documents.map { it.id })
        assertEquals(state.links, next.links)
    }
    @Test fun putEntryWithoutDossiersKeepsItsLinks() {
        val next = state.putEntry(entry("e1", listOf("d1", "d2")).copy(title = "Revu"))
        assertEquals("Revu", next.entries.single { it.id == "e1" }.title)
        assertEquals(listOf(Link("f1", "e1")), next.links)
    }
    @Test fun putEntryReplacesItsLinksByDossiersOfItsProfile() {
        val next = state.putEntry(entry("e1", listOf("d1", "d2")), dossierIds = setOf("f2", "g1", "inconnu"))
        assertEquals(listOf(Link("f2", "e1")), next.links)
        assertEquals(emptyList(), state.putEntry(entry("e1", listOf("d1", "d2")), dossierIds = emptySet()).links)
    }
    @Test fun putEntryAddsANewEntry() {
        val next = state.putEntry(entry("e3", emptyList()), dossierIds = setOf("f1"))
        assertEquals(listOf("e1", "e2", "e3"), next.entries.map { it.id })
        assertEquals(setOf(Link("f1", "e1"), Link("f1", "e3")), next.links.toSet())
    }
}
