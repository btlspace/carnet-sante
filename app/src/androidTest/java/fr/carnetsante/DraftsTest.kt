package fr.carnetsante

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.SoftwareKeyboardController
import fr.carnetsante.ui.*
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** B1: what a form holds outlives a lock (the screen leaves, then comes back) and a rebuilt screen. */
class DraftsTest {
    @get:Rule val compose = createComposeRule()

    private var keyboard: SoftwareKeyboardController? = null
    private var focus: FocusManager? = null

    @Composable private fun Screen() {
        var open by rememberDraft { mutableStateOf(false) }
        Button(onClick = { open = true }) { Text("Ouvrir") }
        if (open) FullScreenDialog("Formulaire", onDismiss = { open = false }, confirmLabel = "Enregistrer") {
            var name by rememberDraft { mutableStateOf("") }
            keyboard = LocalSoftwareKeyboardController.current; focus = LocalFocusManager.current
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
        // The carnet locks after a while in the background: the keyboard is gone by then.
        compose.runOnIdle { keyboard?.hide(); focus?.clearFocus(force = true) }
        compose.waitForIdle()
        unlocked = false
        compose.onNodeWithText("Nom").assertDoesNotExist()
        unlocked = true
        compose.waitForIdle()
        compose.onNodeWithText("Nom").assert(hasText("Rex"))
        val shown = runCatching { compose.onNodeWithText("Nom").assertIsDisplayed() }
        if (shown.isFailure) throw AssertionError("Formulaire retrouvé mais pas affiché :\n" +
            compose.onAllNodes(isRoot()).fetchSemanticsNodes().joinToString("\n") { "racine ${it.boundsInWindow} placée=${it.layoutInfo.isPlaced}" } + "\n" +
            compose.onAllNodes(hasText("Rex") or hasText("Nom") or hasText("Formulaire"), useUnmergedTree = true).fetchSemanticsNodes()
                .joinToString("\n") { n -> "  ${n.config} ${n.boundsInWindow} placée=${n.layoutInfo.isPlaced}" }, shown.exceptionOrNull())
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

    @Test fun aLockAfterTheScreenLeftKeepsOnlyAChangedForm() {
        // The screen is torn down in the background while the carnet is open (kept whole), then the carnet locks.
        val store = DraftStore()
        var shown by mutableStateOf(true)
        compose.setContent { CarnetTheme { if (shown) KeepDrafts(store, keepAll = { true }) { Screen() } } }
        compose.onNodeWithText("Ouvrir").performClick()
        shown = false
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(store.onLock()) }
        shown = true
        // Nothing typed: the carnet opens afresh after the unlock (rule 5).
        compose.onNodeWithText("Nom").assertDoesNotExist()
        compose.onNodeWithText("Ouvrir").performClick()
        compose.onNodeWithText("Nom").performTextInput("Rex")
        compose.runOnIdle { keyboard?.hide(); focus?.clearFocus(force = true) }
        shown = false
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(store.onLock()) }
        shown = true
        compose.waitForIdle()
        compose.onNodeWithText("Nom").assert(hasText("Rex"))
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
