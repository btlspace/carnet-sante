package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

class UnprotectedChangesTest {
    private fun consult(id: String, profile: String) = Clinical.create(profile, ClinicalInput(Category.CONSULTATION, "Visite", "2026-12-12")).copy(id = id)
    private val base = Snapshot(profiles = listOf(Profile("leo", "Léo"), Profile("filou", "Filou")))

    @Test fun onlyWhatNoShareKeepsCounts() {
        val leo = base.copy(entries = listOf(consult("e1", "leo")))
        assertFalse(leo.touchesUnprotected(base, setOf("leo")))
        assertTrue(leo.touchesUnprotected(base, emptySet()))
        val filou = leo.copy(entries = leo.entries + consult("e2", "filou"))
        assertTrue(filou.touchesUnprotected(leo, setOf("leo")))
        // Deleting a record of an unprotected profile counts; of a protected one, not.
        assertTrue(leo.touchesUnprotected(filou, setOf("leo")))
        assertFalse(base.touchesUnprotected(leo, setOf("leo")))
        // Nothing changed: nothing to count.
        assertFalse(base.touchesUnprotected(base, emptySet()))
    }

    @Test fun aCardOfEveryProfileIsProtectedOnlyWhenEveryProfileIs() {
        val card = base.copy(directory = listOf(DirectoryItem(id = "c1", kind = DirectoryKind.PRACTITIONER, name = "Dr Martin")))
        assertTrue(card.touchesUnprotected(base, setOf("leo")))
        assertFalse(card.touchesUnprotected(base, setOf("leo", "filou")))
    }
}
