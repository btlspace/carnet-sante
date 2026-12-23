package fr.carnetsante

import fr.carnetsante.core.BabyLog
import fr.carnetsante.core.Category
import fr.carnetsante.core.Clinical
import fr.carnetsante.core.ClinicalInput
import fr.carnetsante.core.Entry
import fr.carnetsante.ui.BabyPagesData
import fr.carnetsante.ui.DiaperRead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rule 59 (boards Couches, Couche, CoucheSimple): a saved diaper reads all that its form noted, and an empty field shows nothing. */
class DiaperReadTest {
    private fun diaper(details: Map<String, String>, notes: String = ""): Entry =
        Clinical.create("p", ClinicalInput(Category.DIAPER, "", "2026-12-13T21:05:00+01:00", notes = notes, details = details))

    private fun lines(details: Map<String, String>) = BabyPagesData.diaperLines(BabyLog.diaper(diaper(details))!!)

    @Test fun theRowSaysTheStoolThenThePee() {
        assertEquals(listOf("Jaune moutarde, molles, beaucoup", "Pipi : un peu"),
            lines(mapOf("content" to "both", "pee" to "little", "color" to "mustard", "consistency" to "soft", "stoolAmount" to "lot")))
        assertEquals(listOf("Quantité : normale"), lines(mapOf("content" to "pee", "pee" to "normal")))
        assertEquals(listOf("Jaune d'or, grumeleuses, un peu"), lines(mapOf("content" to "stool", "color" to "golden", "consistency" to "seedy", "stoolAmount" to "little")))
        assertEquals(listOf("Quantité normale"), lines(mapOf("content" to "stool", "stoolAmount" to "normal")))
        assertEquals(emptyList<String>(), lines(mapOf("content" to "pee")))
        assertEquals(emptyList<String>(), lines(mapOf("content" to "dry")))
    }

    @Test fun theRowShowsTheFirstLineOfTheNote() {
        assertEquals("Fesses un peu rouges, crème mise.", BabyPagesData.noteLine("\n  Fesses un peu rouges, crème mise.\nÀ revoir demain matin."))
        assertEquals("", BabyPagesData.noteLine("  "))
    }

    @Test fun thePageHasATileForEachNotedValueOnly() {
        val full = diaper(mapOf("content" to "both", "pee" to "little", "color" to "mustard", "consistency" to "soft", "stoolAmount" to "lot"))
        val d = BabyLog.diaper(full)!!
        assertEquals(listOf("Un peu" to "Quantité"), DiaperRead.peeValues(d).map { it.label to it.field })
        assertEquals(listOf("Jaune moutarde" to "Couleur", "Molle" to "Consistance", "Beaucoup" to "Quantité"), DiaperRead.stoolValues(d).map { it.label to it.field })
        assertEquals("mustard", DiaperRead.stoolValues(d).first().swatch)
        assertFalse(DiaperRead.nothingMore(full, d))
        val partial = BabyLog.diaper(diaper(mapOf("content" to "stool", "consistency" to "pasty")))!!
        assertEquals(listOf("Consistance"), DiaperRead.stoolValues(partial).map { it.field })
        assertEquals(emptyList<DiaperRead.Value>(), DiaperRead.peeValues(partial))
    }

    @Test fun nothingNotedSaysSoUnlessThereIsANote() {
        val bare = diaper(mapOf("content" to "pee"))
        assertTrue(DiaperRead.nothingMore(bare, BabyLog.diaper(bare)!!))
        val noted = diaper(mapOf("content" to "pee"), notes = "A débordé dans le body")
        assertFalse(DiaperRead.nothingMore(noted, BabyLog.diaper(noted)!!))
        assertEquals("Pipi", DiaperRead.contentOption("pee").label)
        assertEquals("Sèche", DiaperRead.contentOption("dry").label)
    }
}
