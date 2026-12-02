package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class RelationsTest {
    private fun entry(id: String, profile: String = "a", date: String = "2026-11-12", category: Category = Category.CONSULTATION) = Entry(
        id = id, profileId = profile, category = category, title = id, date = date,
        resource = buildJsonObject { put("resourceType", "Encounter") }
    )
    private val state = Snapshot(
        profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")),
        entries = listOf(entry("c1"), entry("o1", date = "2026-11-12T10:00:00+01:00", category = Category.PRESCRIPTION),
            entry("x1", date = "2026-11-20", category = Category.EXAM), entry("l1", "b")),
    ).validate()
    private fun invalid(block: () -> Unit) = assertEquals("Lien entre éléments invalide.", assertFailsWith<IllegalArgumentException> { block() }.message)

    @Test fun relateIsReadBothWays() {
        val next = state.relate("c1", "o1").relate("x1", "c1")
        assertEquals(listOf("o1"), next.entries.single { it.id == "c1" }.related)
        assertEquals(listOf("x1", "o1"), next.relatedTo("c1").map { it.id })
        assertEquals(listOf("c1"), next.relatedTo("o1").map { it.id })
        // Already linked either way: nothing changes.
        assertSame(next, next.relate("o1", "c1")); assertSame(next, next.relate("c1", "o1"))
        // A revision of an entry stores the link once.
        assertEquals(2, next.entries.single { it.id == "c1" }.version)
        val apart = next.unrelate("o1", "c1").unrelate("c1", "x1")
        assertEquals(emptyList(), apart.relatedTo("c1")); assertEquals(3, apart.entries.single { it.id == "c1" }.version)
        assertSame(apart, apart.unrelate("c1", "o1"))
    }
    @Test fun relatedToLeavesOutInactiveEntries() {
        val next = state.relate("c1", "o1").let { s -> s.copy(entries = s.entries.map { if (it.id == "o1") it.copy(active = false) else it }) }
        assertEquals(emptyList(), next.relatedTo("c1"))
    }
    @Test fun relationsAcrossProfilesAreRefused() {
        invalid { state.relate("c1", "l1") }
        invalid { state.relate("c1", "inconnu") }
        // An imported or restored snapshot with such a link is refused by validation, not a crash.
        invalid { state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("l1")) else it }).validate() }
        invalid { state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("absent")) else it }).validate() }
    }
    @Test fun selfRelationIsRefused() {
        invalid { state.relate("c1", "c1") }
        invalid { state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("c1")) else it }).validate() }
    }
    @Test fun duplicateRelationsAreRefused() {
        invalid { state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("o1", "o1")) else it }).validate() }
        invalid { state.copy(entries = state.entries.map { when (it.id) { "c1" -> it.copy(related = listOf("o1")); "o1" -> it.copy(related = listOf("c1")); else -> it } }).validate() }
    }
    @Test fun deleteEntryDropsItsRelations() {
        val linked = state.relate("c1", "o1").relate("x1", "o1").relate("c1", "x1")
        val next = linked.deleteEntry("o1")
        assertEquals(listOf("x1"), next.entries.single { it.id == "c1" }.related)
        assertEquals(emptyList(), next.entries.single { it.id == "x1" }.related)
        val c = next.changesFrom(linked)
        assertEquals(listOf("o1"), c.entries.deletes)
        assertEquals(setOf("c1", "x1"), c.entries.upserts.map { it.id }.toSet())
        assertEquals(linked.entries.single { it.id == "c1" }.version + 1, next.entries.single { it.id == "c1" }.version)
        // An entry that did not name the deleted one is not rewritten.
        assertEquals(listOf("o1"), linked.deleteEntry("o1").changesFrom(linked).entries.deletes)
        assertEquals(emptySet(), state.relate("c1", "o1").deleteEntry("x1").changesFrom(state.relate("c1", "o1")).entries.upserts.map { it.id }.toSet())
    }
    @Test fun oldEntryJsonWithoutRelatedStillDecodes() {
        val old = """{"id":"e1","profileId":"a","category":"CONSULTATION","title":"Consultation","resource":{"resourceType":"Encounter"}}"""
        val e = json.decodeFromString(Entry.serializer(), old)
        assertEquals(emptyList(), e.related)
        assertEquals(e, json.decodeFromString(Entry.serializer(), json.encodeToString(Entry.serializer(), e)))
    }
    @Test fun putEntryRelatesTheSavedEntry() {
        val order = entry("o2", category = Category.PRESCRIPTION)
        val next = state.putEntry(order, relatedTo = "c1")
        assertEquals(listOf("c1"), next.entries.single { it.id == "o2" }.related)
        assertEquals(listOf("o2"), next.relatedTo("c1").map { it.id })
        // Saved again with the same link: still one.
        assertEquals(listOf("c1"), next.putEntry(next.entries.single { it.id == "o2" }, relatedTo = "c1").entries.single { it.id == "o2" }.related)
        invalid { state.putEntry(entry("o3", category = Category.PRESCRIPTION), relatedTo = "l1") }
    }
    @Test fun revisionKeepsTheLinks() {
        val prior = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Généraliste", "2026-11-12")).copy(related = listOf("o1"))
        assertEquals(listOf("o1"), Clinical.revise(prior, ClinicalInput(Category.CONSULTATION, "Généraliste revu", "2026-11-12")).related)
    }
    @Test fun replacedImportKeepsTheLinksItHeld() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Alice"}]}},{"resource":{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Poids"},"subject":{"reference":"Patient/p"},"valueQuantity":{"value":70,"unit":"kg"}}}]}"""
        val first = Fhir.apply(state, Fhir.preview(raw), mapOf("Patient/p" to "a"))
        val imported = first.entries.single { it.source == Source.FHIR }.id
        val linked = first.relate(imported, "c1")
        val replaced = Fhir.apply(linked, Fhir.preview(raw.replace("70", "71")), mapOf("Patient/p" to "a"), replaceConflicts = true)
        assertEquals(listOf(imported), replaced.relatedTo("c1").map { it.id })
    }
}
