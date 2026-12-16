package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.byCategory
import fr.carnetsante.ui.historyGroups
import org.junit.Assert.*
import org.junit.Test

class CardHistoryTest {
    private fun record(category: Category, title: String, date: String, notes: String = "") =
        Clinical.create("p1", ClinicalInput(category, title, date, notes, practitioner = "Dr Martin"))
    private val entries = listOf(
        record(Category.CONSULTATION, "Suivi annuel", "2026-11-28", "Tension un peu haute"),
        record(Category.CONSULTATION, "Première consultation", "2025-05-10"),
        record(Category.PRESCRIPTION, "Escitalopram 10 mg", "2026-11-12"),
        record(Category.EXAM, "Échographie thyroïdienne", "2026-09-03"),
    )

    @Test fun oneGroupPerCategoryLatestFirst() {
        val groups = byCategory(entries)
        assertEquals(listOf(Category.CONSULTATION, Category.PRESCRIPTION, Category.EXAM), groups.map { it.first })
        assertEquals(listOf("Suivi annuel", "Première consultation"), groups.first().second.map { it.title })
    }

    @Test fun historyIsFilteredByCategoryAndSearchAndGroupedByYear() {
        assertEquals(listOf("2026" to 3, "2025" to 1), historyGroups(entries, null, "").map { it.first to it.second.size })
        assertEquals(listOf("2026" to 1, "2025" to 1), historyGroups(entries, Category.CONSULTATION, "").map { it.first to it.second.size })
        assertEquals(listOf("Suivi annuel"), historyGroups(entries, null, "tension haute").flatMap { it.second }.map { it.title })
        assertEquals("accents ignored", listOf("Échographie thyroïdienne"), historyGroups(entries, null, "echographie").flatMap { it.second }.map { it.title })
        assertTrue(historyGroups(entries, Category.EXAM, "escitalopram").isEmpty())
    }

    @Test fun appointmentsToComeAreGroupedOnTop() {
        val withVisit = entries + Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Contrôle", "2026-12-08", practitioner = "Dr Martin"))
        val groups = historyGroups(withVisit, null, "", java.time.LocalDate.of(2026, 12, 2))
        assertEquals(listOf(fr.carnetsante.ui.HealthData.UPCOMING to 1, "2026" to 3, "2025" to 1), groups.map { it.first to it.second.size })
    }
}
