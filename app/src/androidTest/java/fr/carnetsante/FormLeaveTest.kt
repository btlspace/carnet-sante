package fr.carnetsante

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FormLeaveTest {
    @get:Rule val compose = createComposeRule()

    /** A form whose fields were changed asks before it is left; an untouched one closes at once. */
    @Test fun aChangedFormAsksBeforeLeaving() {
        var dismissed = 0
        compose.setContent { CarnetTheme { FullScreenDialog("Formulaire", onDismiss = { dismissed++ }, confirmLabel = "Enregistrer") {
            var name by remember { mutableStateOf("") }
            Field("Nom", name, { name = it })
        } } }
        compose.onNodeWithText("Nom").performTextInput("Rex")
        compose.onNodeWithContentDescription("Fermer").performClick()
        compose.onNodeWithText("Abandonner la saisie ?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, dismissed) }
        compose.onNodeWithText("Continuer la saisie").performClick()
        compose.onNodeWithText("Abandonner la saisie ?").assertDoesNotExist()
        compose.onNodeWithContentDescription("Fermer").performClick()
        compose.onNodeWithText("Abandonner").performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test fun anUntouchedFormClosesAtOnce() {
        var dismissed = 0
        compose.setContent { CarnetTheme { FullScreenDialog("Formulaire", onDismiss = { dismissed++ }, confirmLabel = "Enregistrer") {
            var name by remember { mutableStateOf("") }
            Field("Nom", name, { name = it })
        } } }
        compose.onNodeWithContentDescription("Fermer").performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }
}
