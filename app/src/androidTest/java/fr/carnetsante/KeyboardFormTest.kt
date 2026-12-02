package fr.carnetsante

import android.view.KeyEvent
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Forms open in a [FullScreenDialog]: the soft keyboard must neither hide the field being typed in nor take the first back press away from it. */
@OptIn(ExperimentalLayoutApi::class)
class KeyboardFormTest {
    @get:Rule val compose = createComposeRule()

    @Volatile private var imeVisible = false
    @Volatile private var imeBottom = 0
    @Volatile private var windowHeight = 0

    @Composable private fun ProbeKeyboard() {
        val density = LocalDensity.current
        val view = LocalView.current
        val visible = WindowInsets.isImeVisible
        val bottom = WindowInsets.ime.getBottom(density)
        SideEffect { imeVisible = visible; imeBottom = bottom; windowHeight = view.rootView.height }
    }

    /** The emulator may have no soft keyboard (hardware keyboard setting): there is then nothing to check. */
    private fun waitForKeyboard(shown: Boolean): Boolean = runCatching {
        compose.waitUntil(5_000) { imeVisible == shown }
        true
    }.getOrDefault(false)

    @Test fun focusedLastFieldStaysAboveTheKeyboard() {
        var fieldBottom = 0f
        compose.setContent { CarnetTheme { FullScreenDialog("Formulaire", onDismiss = {}, confirmLabel = "Enregistrer") {
            ProbeKeyboard()
            var values by remember { mutableStateOf(List(12) { "" }) }
            values.forEachIndexed { i, v -> Field("Champ $i", v, { text -> values = values.toMutableList().also { it[i] = text } }) }
            var last by remember { mutableStateOf("") }
            Field("Dernier champ", last, { last = it }, lines = 3, modifier = Modifier.onGloballyPositioned { fieldBottom = it.boundsInWindow().bottom })
        } } }
        compose.onNodeWithText("Dernier champ").performScrollTo().performClick()
        assumeTrue("Pas de clavier logiciel sur cet appareil", waitForKeyboard(true))
        // Let the keyboard animation and the scroll that follows it end.
        Thread.sleep(1_000); compose.waitForIdle()
        compose.runOnIdle {
            val visibleBottom = windowHeight - imeBottom
            assertTrue("Champ en bas à $fieldBottom px, clavier à partir de $visibleBottom px", fieldBottom <= visibleBottom + 1)
        }
        // Typing still reaches the field once it is in view.
        compose.onNodeWithText("Dernier champ").performTextInput("Visible")
        compose.onNodeWithText("Visible").assertExists()
    }

    @Test fun firstBackOnlyClosesTheKeyboardSecondLeavesTheForm() {
        var dismissed = 0
        compose.setContent { CarnetTheme { FullScreenDialog("Formulaire", onDismiss = { dismissed++ }, confirmLabel = "Enregistrer") {
            ProbeKeyboard()
            var name by remember { mutableStateOf("") }
            Field("Nom", name, { name = it })
        } } }
        compose.onNodeWithText("Nom").performClick()
        assumeTrue("Pas de clavier logiciel sur cet appareil", waitForKeyboard(true))
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        assertTrue("Le clavier doit se fermer au premier retour", waitForKeyboard(false))
        Thread.sleep(500); compose.waitForIdle()
        compose.runOnIdle { assertEquals("Le premier retour ne doit pas quitter la page", 0, dismissed) }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.runOnIdle { assertEquals("Le second retour quitte la page", 1, dismissed) }
    }

    /** Some keyboards close on back and still let the dialog see that press: it must not leave the form either. */
    @Test fun backArrivingRightAfterTheKeyboardLeftKeepsTheForm() {
        var dismissed = 0
        var keyboard: SoftwareKeyboardController? = null
        compose.setContent { CarnetTheme { FullScreenDialog("Formulaire", onDismiss = { dismissed++ }, confirmLabel = "Enregistrer") {
            ProbeKeyboard()
            keyboard = LocalSoftwareKeyboardController.current
            var name by remember { mutableStateOf("") }
            Field("Nom", name, { name = it })
        } } }
        compose.onNodeWithText("Nom").performClick()
        assumeTrue("Pas de clavier logiciel sur cet appareil", waitForKeyboard(true))
        compose.runOnUiThread { keyboard!!.hide() }
        assertTrue(waitForKeyboard(false))
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.runOnIdle { assertEquals("Un retour juste après la fermeture du clavier ne quitte pas la page", 0, dismissed) }
        Thread.sleep(600)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }
}
