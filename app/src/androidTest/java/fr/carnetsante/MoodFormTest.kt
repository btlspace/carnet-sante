package fr.carnetsante

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import fr.carnetsante.ui.*
import fr.carnetsante.core.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class MoodFormTest {
    @get:Rule val compose = createComposeRule()
    @Test fun pickingASmileyAndACommentProducesAMood() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { MoodForm(null, null, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithContentDescription("Content").performClick()
        compose.onNodeWithText("Commentaire").performScrollTo().performTextInput("Bonne journée")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val entry = Clinical.create("p1", saved!!)
            assertEquals(4, Journal.level(entry)); assertTrue(Journal.factors(entry).isEmpty()); assertEquals("Bonne journée", entry.notes)
        }
    }
}
