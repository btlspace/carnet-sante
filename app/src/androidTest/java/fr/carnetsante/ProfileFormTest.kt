package fr.carnetsante

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import fr.carnetsante.ui.*
import fr.carnetsante.core.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class ProfileFormTest {
    @get:Rule val compose = createComposeRule()

    @Test fun anAnimalGetsItsKindSpeciesAndIcon() {
        var saved: Profile? = null
        compose.setContent { CarnetTheme { ProfileForm(null, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithText("Animal").performClick()
        compose.onNodeWithText("Nom").performTextInput("Rex")
        compose.onNodeWithText("Espèce (facultatif)").performTextInput("Chien")
        // Rule 9: the species picks its line icon; another one can be chosen.
        compose.onNodeWithContentDescription("Chien").performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription("Autre").performScrollTo().performClick()
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val p = saved!!
            assertEquals("Rex", p.name); assertEquals(ProfileKind.ANIMAL, p.kind); assertEquals("Chien", p.species); assertEquals("other", p.icon)
        }
    }

    /** Rule 9: a person shows initials only, and an emoji of an older version is dropped on saving. */
    @Test fun aPersonHasInitialsOnly() {
        var saved: Profile? = null
        val prior = Profile("p1", "Sam Martin", icon = "👨")
        compose.setContent { CarnetTheme { ProfileForm(prior, onDismiss = {}, onSave = { saved = it }) } }
        compose.onAllNodesWithText("Icône").assertCountEquals(0)
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val p = saved!!
            assertEquals("p1", p.id); assertEquals(ProfileKind.HUMAN, p.kind); assertEquals("", p.icon); assertEquals("", p.species)
        }
    }
}
