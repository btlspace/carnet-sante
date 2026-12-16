package fr.carnetsante

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import fr.carnetsante.ui.*
import fr.carnetsante.core.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate

class SleepNoteFormTest {
    @get:Rule val compose = createComposeRule()
    @Test fun qualityAndCommentProduceANoteForTheWakeDate() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { SleepNoteForm(null, LocalDate.parse("2026-12-01"), null, noteFor = { null }, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithText("Bonne").performScrollTo().performClick()
        compose.onNodeWithText("Plus de détails").performScrollTo().performClick()
        compose.onNodeWithText("Notes").performScrollTo().performTextInput("Endormi vite")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val e = Clinical.create("p1", saved!!)
            assertEquals("2026-12-01", e.date); assertEquals(4, Journal.level(e)); assertEquals("Endormi vite", e.notes)
        }
    }
}
