package fr.carnetsante

import fr.carnetsante.ExportChoice.available
import fr.carnetsante.ExportChoice.bounds
import fr.carnetsante.ExportChoice.periodLine
import fr.carnetsante.ExportChoice.selection
import fr.carnetsante.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ExportChoiceTest {
    private val today = LocalDate.of(2026, 12, 1)

    @Test fun presetPeriods() {
        assertEquals("" to "", bounds(ExportPeriod.ALL, today, null, null))
        assertEquals("2026-09-01" to "2026-12-01", bounds(ExportPeriod.MONTHS_3, today, null, null))
        assertEquals("2025-12-01" to "2026-12-01", bounds(ExportPeriod.MONTHS_12, today, null, null))
    }

    @Test fun customPeriodMayBeOpenButNotReversed() {
        assertEquals("2026-01-10" to "", bounds(ExportPeriod.CUSTOM, today, LocalDate.of(2026, 1, 10), null))
        assertEquals("" to "2026-04-01", bounds(ExportPeriod.CUSTOM, today, null, LocalDate.of(2026, 4, 1)))
        assertEquals("2026-04-01" to "2026-04-01", bounds(ExportPeriod.CUSTOM, today, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 1)))
        assertNull(bounds(ExportPeriod.CUSTOM, today, LocalDate.of(2026, 5, 1), LocalDate.of(2026, 4, 1)))
    }

    @Test fun everythingCheckedMeansNoCategoryFilter() {
        val available = listOf(Category.ALLERGY, Category.TREATMENT, Category.LAB)
        val all = selection("a", available.toSet(), available, "2026-09-01" to "")
        assertNull(all.categories); assertEquals("2026-09-01", all.from); assertEquals("", all.to); assertEquals("a", all.profileId)
        assertEquals(Category.entries.toSet() - Category.TREATMENT, selection("a", setOf(Category.ALLERGY, Category.LAB), available, "" to "").categories)
    }

    @Test fun pdfOffersNoJournalCategory() {
        val allergy = Clinical.create("a", ClinicalInput(Category.ALLERGY, "Pénicilline", "2010"))
        val lab = Clinical.create("a", ClinicalInput(Category.LAB, "Bilan", "2026-11-10", results = listOf(ResultInput("Ferritine", "90", "µg/L"))))
        val inactive = Clinical.create("a", ClinicalInput(Category.VACCINE, "Grippe", "2025-10-20")).copy(active = false)
        val mood = Clinical.create("a", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01T09:00:00+01:00", value = "3"))
        val other = Clinical.create("b", ClinicalInput(Category.CONDITION, "Asthme", "2018"))
        val state = Snapshot(profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")), entries = listOf(lab, mood, allergy, inactive, other))
        assertEquals(listOf(Category.ALLERGY, Category.LAB), available(state, "a", "pdf"))
        assertEquals(listOf(Category.ALLERGY, Category.LAB, Category.MOOD), available(state, "a", "csv"))
    }

    @Test fun periodLines() {
        assertEquals("Toute la période", periodLine("" to ""))
        assertEquals("Du 01/09/2026 au 01/12/2026", periodLine("2026-09-01" to "2026-12-01"))
        assertEquals("Depuis le 01/09/2026", periodLine("2026-09-01" to ""))
        assertEquals("Jusqu'au 01/12/2026", periodLine("" to "2026-12-01"))
    }

    @Test fun uncheckingOneCategoryKeepsTheEmptySectionsOfTheOthers() {
        val allergy = Clinical.create("a", ClinicalInput(Category.ALLERGY, "Pénicilline", "2010"))
        val lab = Clinical.create("a", ClinicalInput(Category.LAB, "Bilan", "2026-11-10", results = listOf(ResultInput("Ferritine", "90", "µg/L"))))
        val state = Snapshot(profiles = listOf(Profile("a", "Alice")), entries = listOf(allergy, lab))
        val available = available(state, "a", "pdf")
        val blocks = SummaryDoc.blocks(state, selection("a", setOf(Category.ALLERGY), available, "" to ""), today)
        assertEquals(listOf("ALLERGIES", "TRAITEMENTS EN COURS", "ANTÉCÉDENTS", "VACCINATIONS", "DÉTAIL"), blocks.filterIsInstance<PdfBlock.Heading>().map { it.text })
        assertTrue(PdfBlock.Text("Aucun antécédent renseigné.", muted = true) in blocks)
        assertTrue(PdfBlock.Text("Rubriques : Allergies, Traitements, Antécédents, Vaccinations", muted = true) in blocks)
    }
}
