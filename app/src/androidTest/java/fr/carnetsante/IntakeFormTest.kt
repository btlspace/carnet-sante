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

    /** Rule 35: the usual medication is already chosen, its quantity is a number and the unit comes from its card's form. */
    @Test fun quantityTakesTheUnitOfTheMedicationForm() {
        var saved: ClinicalInput? = null
        val names = DirectoryNames(medications = listOf("Spasfon"), medicationForms = mapOf(Directory.key("Spasfon") to "comprimé"),
            quickIntakes = listOf(QuickIntake("Spasfon", "1 comprimé", null)))
        compose.setContent { CarnetTheme { androidx.compose.runtime.CompositionLocalProvider(LocalDirectoryNames provides names) {
            IntakeForm(null, emptyList(), null, onDismiss = {}, onSave = { saved = it })
        } } }
        compose.onNodeWithText("Statut").assertDoesNotExist()
        compose.onNodeWithText("comprimé").assertExists()
        compose.onNodeWithContentDescription("Un de plus").performClick()
        compose.onNodeWithText("comprimés").assertExists()
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val e = Clinical.create("p1", saved!!)
            assertEquals("Spasfon", e.title); assertEquals("2 comprimés", Journal.details(e)["dose"]); assertEquals("completed", e.resource.text("status"))
        }
    }
}
