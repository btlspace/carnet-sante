package fr.carnetsante

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.ui.*
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** B1: what a form holds outlives a lock (the screen leaves, then comes back) and a rebuilt screen. */
class DraftsTest {
    @get:Rule val compose = createComposeRule()

    @Composable private fun Screen() {
        var open by rememberDraft { mutableStateOf(false) }
        Button(onClick = { open = true }) { Text("Ouvrir") }
        if (open) FullScreenDialog("Formulaire", onDismiss = { open = false }, confirmLabel = "Enregistrer") {
            var name by rememberDraft { mutableStateOf("") }
            Field("Nom", name, { name = it })
        }
    }

    @Test fun aChangedFormComesBackAfterALock() {
        val store = DraftStore()
        var unlocked by mutableStateOf(true)
        compose.setContent { CarnetTheme { if (unlocked) KeepDrafts(store, keepAll = { unlocked }) { Screen() } } }
        compose.onNodeWithText("Ouvrir").performClick()
        compose.onNodeWithText("Nom").performTextInput("Rex")
        compose.runOnIdle { assertTrue(store.changed) }
        unlocked = false
        compose.onNodeWithText("Nom").assertDoesNotExist()
        unlocked = true
        // The keyboard opened by the typing may still be closing: the form is laid out again once it is gone.
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Rex").assertIsDisplayed() }.isSuccess }
        compose.onNodeWithText("Nom").assert(hasText("Rex"))
        // Still a changed form: leaving it asks first.
        compose.onNodeWithContentDescription("Fermer").performClick()
        compose.onNodeWithText("Abandonner la saisie ?").assertIsDisplayed()
    }

    @Test fun anUntouchedFormIsNotKeptAcrossALock() {
        val store = DraftStore()
        var unlocked by mutableStateOf(true)
        compose.setContent { CarnetTheme { if (unlocked) KeepDrafts(store, keepAll = { unlocked }) { Screen() } } }
        compose.onNodeWithText("Ouvrir").performClick()
        compose.onNodeWithText("Nom").assertIsDisplayed()
        compose.runOnIdle { assertFalse(store.changed) }
        unlocked = false
        compose.waitForIdle()
        unlocked = true
        // Nothing typed: the carnet opens afresh (rule 5).
        compose.onNodeWithText("Nom").assertDoesNotExist()
        compose.onNodeWithText("Ouvrir").assertIsDisplayed()
    }

    @Test fun aRebuiltScreenKeepsTheFormEvenUntouched() {
        val store = DraftStore()
        var shown by mutableStateOf(true)
        // keepAll true: the screen is rebuilt (rotation, theme) while the carnet stays open.
        compose.setContent { CarnetTheme { if (shown) KeepDrafts(store, keepAll = { true }) { Screen() } } }
        compose.onNodeWithText("Ouvrir").performClick()
        shown = false
        compose.waitForIdle()
        shown = true
        compose.onNodeWithText("Nom").assertIsDisplayed()
    }

    @Test fun leavingTheFormStopsCountingIt() {
        val store = DraftStore()
        compose.setContent { CarnetTheme { KeepDrafts(store, keepAll = { true }) { Screen() } } }
        compose.onNodeWithText("Ouvrir").performClick()
        compose.onNodeWithText("Nom").performTextInput("Rex")
        compose.runOnIdle { assertTrue(store.changed) }
        compose.onNodeWithContentDescription("Fermer").performClick()
        compose.onNodeWithText("Abandonner").performClick()
        compose.runOnIdle { assertFalse(store.changed) }
    }
}
