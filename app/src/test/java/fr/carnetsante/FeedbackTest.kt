package fr.carnetsante

import fr.carnetsante.core.Category
import org.junit.Assert.*
import org.junit.Test

class FeedbackTest {
    @Test fun aNewEntryNamesWhatWasSaved() {
        assertEquals("Mesure enregistrée", Feedback.saved(Category.MEASURE, edit = false))
        assertEquals("Prise notée", Feedback.saved(Category.INTAKE, edit = false))
        assertEquals("Humeur enregistrée", Feedback.saved(Category.MOOD, edit = false))
    }

    @Test fun anEditSaysTheChangesAreSaved() {
        Category.entries.forEach { assertEquals("Modifications enregistrées", Feedback.saved(it, edit = true)) }
    }

    @Test fun everyCategoryHasAShortConfirmation() {
        Category.entries.forEach { val text = Feedback.saved(it, edit = false); assertTrue(text, text.isNotBlank() && text.length <= 32) }
    }
}
