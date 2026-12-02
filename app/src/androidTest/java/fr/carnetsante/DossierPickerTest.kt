package fr.carnetsante

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import fr.carnetsante.ui.*
import fr.carnetsante.core.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class DossierPickerTest {
    @get:Rule val compose = createComposeRule()
    private val folders = listOf("Thyroïde", "Genou droit", "Grossesse 2026", "Bilan annuel", "Dos", "Asthme")
        .mapIndexed { i, title -> Dossier("f$i", "adult", title) }

    @Test fun addsToDossierFromSheet() {
        var selected by mutableStateOf(setOf("f0"))
        compose.setContent { CarnetTheme { DossierPicker(folders, selected, enabled = true, onChange = { selected = it }, onCreate = {}) } }
        compose.onNodeWithContentDescription("Retirer du dossier Thyroïde").assertIsDisplayed()
        compose.onNodeWithText("Ajouter à un dossier").performClick()
        // Six dossiers: the sheet can search them. It lists only the other ones.
        compose.onNodeWithText("Nouveau dossier…").assertIsDisplayed()
        compose.onAllNodesWithText("Thyroïde").assertCountEquals(1)
        compose.onNodeWithText("Chercher un dossier").performTextInput("gros")
        compose.onNodeWithText("Genou droit").assertDoesNotExist()
        compose.onNodeWithText("Grossesse 2026").performClick()
        compose.runOnIdle { assertEquals(setOf("f0", "f2"), selected) }
        // The sheet closes and the new dossier is a chip.
        compose.onNodeWithText("Nouveau dossier…").assertDoesNotExist()
        compose.onNodeWithContentDescription("Retirer du dossier Grossesse 2026").assertIsDisplayed()
    }

    @Test fun createsDossierInline() {
        var all by mutableStateOf(folders.take(2))
        var selected by mutableStateOf(emptySet<String>())
        val created = mutableListOf<String>()
        compose.setContent {
            CarnetTheme {
                DossierPicker(all, selected, enabled = true, onChange = { selected = it }, onCreate = { title ->
                    created += title
                    val d = Dossier("new", "adult", title); all = all + d; selected = selected + d.id
                })
            }
        }
        compose.onNodeWithText("Ajouter à un dossier").performClick()
        // Two dossiers: no search field.
        compose.onNodeWithText("Chercher un dossier").assertDoesNotExist()
        compose.onNodeWithText("Nouveau dossier…").performClick()
        compose.onNodeWithText("Créer").assertIsNotEnabled()
        compose.onNodeWithText("Titre du dossier").performTextInput("Cardiologie")
        compose.onNodeWithText("Créer").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf("Cardiologie"), created)
            assertEquals(setOf("new"), selected)
        }
        compose.onNodeWithText("Titre du dossier").assertDoesNotExist()
        compose.onNodeWithContentDescription("Retirer du dossier Cardiologie").assertIsDisplayed()
    }

    @Test fun removesChip() {
        var selected by mutableStateOf(setOf("f0", "f1"))
        var enabled by mutableStateOf(true)
        compose.setContent { CarnetTheme { DossierPicker(folders, selected, enabled = enabled, onChange = { selected = it }, onCreate = {}) } }
        compose.onNodeWithContentDescription("Retirer du dossier Thyroïde").performClick()
        compose.runOnIdle { assertEquals(setOf("f1"), selected) }
        compose.onNodeWithContentDescription("Retirer du dossier Thyroïde").assertDoesNotExist()
        // While the app is busy nothing can be removed or added.
        enabled = false
        compose.onNodeWithContentDescription("Retirer du dossier Genou droit").assertIsNotEnabled()
        compose.onNodeWithText("Ajouter à un dossier").assertIsNotEnabled()
    }

    @Test fun longListScrollsAndKeepsNewDossierInView() {
        val many = (1..15).map { Dossier("m$it", "adult", "Dossier ${it.toString().padStart(2, '0')}") }
        var selected by mutableStateOf(emptySet<String>())
        compose.setContent { CarnetTheme { DossierPicker(many, selected, enabled = true, onChange = { selected = it }, onCreate = {}) } }
        compose.onNodeWithText("Ajouter à un dossier").performClick()
        // Search on top and « Nouveau dossier… » below stay visible; only the list scrolls, down to its last dossier.
        compose.onNodeWithText("Chercher un dossier").assertIsDisplayed()
        compose.onNodeWithText("Nouveau dossier…").assertIsDisplayed()
        compose.onNodeWithText("Dossier 15").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(setOf("m15"), selected) }
    }

    @Test fun sheetRowsWaitWhileBusy() {
        var enabled by mutableStateOf(true)
        var selected by mutableStateOf(emptySet<String>())
        compose.setContent { CarnetTheme { DossierPicker(folders, selected, enabled = enabled, onChange = { selected = it }, onCreate = {}) } }
        compose.onNodeWithText("Ajouter à un dossier").performClick()
        enabled = false
        compose.onNodeWithText("Genou droit").assertIsNotEnabled().performClick()
        compose.runOnIdle { assertEquals(emptySet<String>(), selected) }
    }

    @Test fun recordFormShowsItsDossiers() {
        var selected by mutableStateOf(setOf("f1"))
        var saved: ClinicalInput? = null
        compose.setContent {
            CarnetTheme {
                EntryForm(null, Category.CONSULTATION, onDismiss = {}, dossierIds = selected, dossiers = folders,
                    onDossiers = { selected = it }, onSave = { saved = it })
            }
        }
        compose.onNodeWithContentDescription("Retirer du dossier Genou droit").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle { assertNotNull(saved) }
    }
}
