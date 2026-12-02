package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class DossiersTest {
    private fun entry(id: String, profile: String = "a") = Entry(
        id = id, profileId = profile, category = Category.CONSULTATION, title = id,
        resource = buildJsonObject { put("resourceType", "Encounter") }
    )
    private val state = Snapshot(
        profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")),
        entries = listOf(entry("e1"), entry("e2"), entry("l1", "b")),
        dossiers = listOf(Dossier("f1", "a", "Genou droit"), Dossier("f2", "a", "Thyroïde"), Dossier("f3", "a", "Bilan annuel"), Dossier("g1", "b", "Lou")),
        links = listOf(Link("f1", "e1"), Link("f2", "e2")),
    ).validate()
    private fun dossiersOf(s: Snapshot, id: String) = s.links.filter { it.entryId == id }.map { it.dossierId }.toSet()

    @Test fun offeredLeavesOutSelectedAndSortsByTitle() {
        val mine = state.dossiers.filter { it.profileId == "a" }
        assertEquals(listOf("f3", "f2"), Dossiers.offered(mine, setOf("f1")).map { it.id })
    }
    @Test fun offeredSearchIgnoresCaseAndAccents() {
        val mine = state.dossiers.filter { it.profileId == "a" }
        assertEquals(listOf("f2"), Dossiers.offered(mine, emptySet(), "THYROIDE").map { it.id })
        assertEquals(listOf("f1"), Dossiers.offered(mine, emptySet(), " genou d").map { it.id })
        assertEquals(emptyList(), Dossiers.offered(mine, emptySet(), "rein"))
        assertEquals(3, Dossiers.offered(mine, emptySet(), "  ").size)
    }
    @Test fun searchFieldAboveFiveDossiers() {
        val five = (1..5).map { Dossier("d$it", "a", "D$it") }
        assertFalse(Dossiers.searchable(five))
        assertTrue(Dossiers.searchable(five + Dossier("d6", "a", "D6")))
    }
    @Test fun setDossiersReplacesLinksAsARevision() {
        val next = state.setDossiers("e1", setOf("f2", "f3"))
        assertEquals(setOf("f2", "f3"), dossiersOf(next, "e1"))
        assertEquals(setOf("f2"), dossiersOf(next, "e2"))
        assertEquals(2, next.entries.single { it.id == "e1" }.version)
        assertEquals(1, next.entries.single { it.id == "e2" }.version)
        // Only that entry's row and links are written.
        val changes = next.changesFrom(state)
        assertEquals(listOf("e1"), changes.entries.upserts.map { it.id })
    }
    @Test fun setDossiersWithTheSameDossiersChangesNothing() {
        assertSame(state, state.setDossiers("e1", setOf("f1")))
    }
    @Test fun setDossiersLeavesOutOtherProfilesAndUnknownIds() {
        val next = state.setDossiers("e1", setOf("f1", "g1", "nope"))
        assertSame(state, next)
        assertEquals(emptySet(), dossiersOf(state.setDossiers("e1", setOf("g1")), "e1"))
    }
    @Test fun setDossiersKeepsItsOwnProfileDossiersWhenOthersAreLeftOut() {
        val next = state.setDossiers("e1", setOf("f1", "f3", "g1", "nope"))
        assertEquals(setOf("f1", "f3"), dossiersOf(next, "e1"))
        assertTrue(next.links.none { it.dossierId == "g1" || it.dossierId == "nope" })
        assertEquals(2, next.entries.single { it.id == "e1" }.version)
    }
    @Test fun setDossiersOfAnUnknownEntryFails() {
        assertEquals("Élément introuvable.", assertFailsWith<IllegalArgumentException> { state.setDossiers("x", setOf("f1")) }.message)
    }
    @Test fun addDossierCreatesItAndPutsTheEntryInIt() {
        val next = state.addDossier(Dossier("n1", "a", "  Grossesse 2026 "), "e1")
        assertEquals("Grossesse 2026", next.dossiers.single { it.id == "n1" }.title)
        assertEquals(setOf("f1", "n1"), dossiersOf(next, "e1"))
        assertEquals(2, next.entries.single { it.id == "e1" }.version)
        val alone = state.addDossier(Dossier("n2", "a", "Dos"))
        assertTrue(alone.links == state.links && alone.dossiers.any { it.id == "n2" })
    }
    @Test fun addDossierRefusesBlankTitleAndOtherProfile() {
        assertFailsWith<IllegalArgumentException> { state.addDossier(Dossier("n1", "a", "  ")) }
        assertFailsWith<IllegalArgumentException> { state.addDossier(Dossier("n1", "b", "Lou 2"), "e1") }
        assertFailsWith<IllegalArgumentException> { state.addDossier(Dossier("n1", "zz", "Fantôme")) }
    }
}
