package fr.carnetsante

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import fr.carnetsante.ui.*
import fr.carnetsante.core.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class IntakeFormTest {
    @get:Rule val compose = createComposeRule()
    @Test fun oneOffIntakeWithoutTreatment() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { IntakeForm(null, emptyList(), null, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithText("Médicament").performTextInput("Paracétamol 1 g")
        compose.onNodeWithText("Dose").performTextInput("1 comprimé")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val e = Clinical.create("p1", saved!!)
            assertEquals("Paracétamol 1 g", e.title); assertEquals("completed", e.resource.text("status")); assertNull(Clinical.details(e)["treatment"])
        }
    }
}
