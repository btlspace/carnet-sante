package fr.carnetsante

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import fr.carnetsante.ui.*
import fr.carnetsante.core.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class EntryFormTest {
    @get:Rule val compose = createComposeRule()
    @Test fun manualWeightFormProducesUsableClinicalEntry() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { EntryForm(null, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithText("Titre").performTextInput("Poids du matin")
        compose.onNodeWithText("Valeur (kg)").performScrollTo().performTextInput("72.5")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            assertNotNull(saved)
            val record = Clinical.create("adult", saved!!)
            assertEquals("Poids du matin", record.title)
            assertEquals(72.5, Clinical.value(record)!!, 0.001)
            assertEquals("adult", record.profileId)
        }
    }
}
