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

    /** Board SaisiePriseAlerte (rule 42): an intake noted on the other phone of a shared profile is named before saving, « Annuler » first. */
    @Test fun doubleDoseAlertShowsOtherPhoneName() {
        var saved: ClinicalInput? = null
        val text = "Téléphone de Lou a déjà noté une prise de Doliprane à 8:40 (il y a 20 min)."
        compose.setContent { CarnetTheme { IntakeForm(null, emptyList(), null, onDismiss = {}, warning = { text }, onSave = { saved = it }) } }
        compose.onNodeWithText("Médicament").performTextInput("Doliprane")
        compose.onNodeWithText("Dose").performTextInput("1 comprimé")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.onNodeWithText("Prise déjà notée").assertIsDisplayed()
        compose.onNodeWithText(text).assertIsDisplayed()
        compose.runOnIdle { assertNull(saved) }
        val cancel = compose.onNodeWithText("Annuler").getUnclippedBoundsInRoot()
        val anyway = compose.onNodeWithText("Enregistrer quand même").getUnclippedBoundsInRoot()
        assertTrue(cancel.top < anyway.top)
        compose.onNodeWithText("Annuler").performClick()
        compose.onNodeWithText("Prise déjà notée").assertDoesNotExist()
        compose.runOnIdle { assertNull(saved) }
        // Saving stays possible: « Enregistrer quand même ».
        compose.onNodeWithText("Enregistrer").performClick()
        compose.onNodeWithText("Enregistrer quand même").performClick()
        compose.runOnIdle { assertEquals("Doliprane", saved?.title) }
    }

    @Test fun noAlertSavesAtOnce() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { IntakeForm(null, emptyList(), null, onDismiss = {}, warning = { null }, onSave = { saved = it }) } }
        compose.onNodeWithText("Médicament").performTextInput("Doliprane")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.onNodeWithText("Prise déjà notée").assertDoesNotExist()
        compose.runOnIdle { assertEquals("Doliprane", saved?.title) }
    }
}
