package fr.carnetsante

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.core.*
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Rule 17, board SaisieCouche: a new diaper is saved by the first tap on its content, and can be taken back. */
class DiaperQuickTest {
    @get:Rule val compose = createComposeRule()

    @Test fun firstTapSavesThenUndoTakesItBack() {
        val taps = mutableListOf<ClinicalInput>()
        var undone = false
        var savedAt by mutableStateOf<String?>(null)
        compose.setContent { CarnetTheme {
            DiaperForm(null, onDismiss = {}, quick = DiaperQuick(savedAt, onTap = { taps += it; savedAt = "14:20" }, onUndo = { undone = true; savedAt = null })) { _, _, _ -> }
        } }
        compose.onNodeWithText("Pipi").performClick()
        compose.onNodeWithText("Couche notée à 14:20").assertIsDisplayed()
        compose.onNodeWithText("Terminé").assertIsDisplayed()
        // A second choice completes the same diaper on « Terminé »: it is not saved twice.
        compose.onNodeWithText("Selles").performClick()
        compose.runOnIdle { assertEquals(1, taps.size); assertEquals("pee", taps.single().details[BabyLog.CONTENT]) }
        compose.onNodeWithText("Annuler").performClick()
        compose.runOnIdle { assertTrue(undone) }
        compose.onAllNodesWithText("Couche notée à 14:20").assertCountEquals(0)
    }
}
