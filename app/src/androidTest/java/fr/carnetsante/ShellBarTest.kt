package fr.carnetsante

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import fr.carnetsante.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class ShellBarTest {
    @get:Rule val compose = createComposeRule()

    /** The shell's bar with a tab home, and [content] below it, as CarnetApp lays them out. */
    private fun shell(content: @Composable () -> Unit) {
        compose.setContent {
            CarnetTheme {
                val state = remember { ShellBarState() }
                CompositionLocalProvider(LocalShellBar provides state) {
                    Column {
                        ShellTopBar(state, home = { Text("Sam") }, homeActions = { IconButton({}) { Icon(Icons.Outlined.Lock, "Verrouiller le carnet") } })
                        content()
                    }
                }
            }
        }
    }

    @Composable private fun Biologie(subtitle: String = "4 bilans", onBack: () -> Unit = {}) =
        SubHeader("Biologie", onBack, subtitle = subtitle) { IconButton({}) { Icon(Icons.Outlined.Add, "Ajouter") } }

    @Test fun homeShowsTheProfileAndItsActions() {
        shell {}
        compose.onNodeWithText("Sam").assertExists()
        compose.onNodeWithContentDescription("Verrouiller le carnet").assertExists()
        compose.onNodeWithContentDescription("Retour").assertDoesNotExist()
    }

    @Test fun aPageReplacesTheProfile() {
        shell { Biologie() }
        compose.onAllNodesWithText("Biologie").assertCountEquals(1)
        compose.onAllNodesWithText("4 bilans").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Retour").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Ajouter").assertCountEquals(1)
        compose.onNodeWithText("Sam").assertDoesNotExist()
        compose.onNodeWithContentDescription("Verrouiller le carnet").assertDoesNotExist()
    }

    @Test fun backArrowCallsThePage() {
        var back = 0
        shell { Biologie(onBack = { back++ }) }
        compose.onNodeWithContentDescription("Retour").performClick()
        compose.runOnIdle { assertEquals(1, back) }
    }

    @Test fun subtitleFollowsThePage() {
        var subtitle by mutableStateOf("4 bilans")
        shell { Biologie(subtitle) }
        compose.onNodeWithText("4 bilans").assertExists()
        subtitle = "5 bilans"
        compose.onNodeWithText("5 bilans").assertExists()
        compose.onNodeWithText("4 bilans").assertDoesNotExist()
    }

    @Test fun leavingAPageRestoresTheProfile() {
        var open by mutableStateOf(true)
        shell { if (open) Biologie() }
        compose.onNodeWithText("Biologie").assertExists()
        open = false
        compose.onNodeWithText("Sam").assertExists()
        compose.onNodeWithText("Biologie").assertDoesNotExist()
        compose.onNodeWithContentDescription("Ajouter").assertDoesNotExist()
    }

    @Test fun aNestedPageWinsThenGivesBack() {
        var b by mutableStateOf(false)
        shell { if (b) SubHeader("Glycémie", {}) else Biologie() }
        compose.onNodeWithText("Biologie").assertExists()
        b = true
        compose.onAllNodesWithText("Glycémie").assertCountEquals(1)
        compose.onNodeWithText("Biologie").assertDoesNotExist()
        b = false
        compose.onAllNodesWithText("Biologie").assertCountEquals(1)
        compose.onNodeWithText("Glycémie").assertDoesNotExist()
    }

    @Test fun subHeaderWithoutShellDrawsInline() {
        compose.setContent { CarnetTheme { SubHeader("Biologie", {}) } }
        compose.onNodeWithText("Biologie").assertExists()
        compose.onNodeWithContentDescription("Retour").assertExists()
    }

    @Test fun searchPageShowsAFocusedField() {
        var query by mutableStateOf("")
        shell { SearchHeader(query, { query = it }, {}) }
        compose.onNodeWithText("Titre, note, médecin…").assertIsFocused()
        compose.onNodeWithText("Titre, note, médecin…").performTextInput("bilan")
        compose.runOnIdle { assertEquals("bilan", query) }
        compose.onNodeWithContentDescription("Effacer la recherche").performClick()
        compose.runOnIdle { assertEquals("", query) }
    }

    /** The shell with the search icon on the home, two buttons standing for the tabs, and the search page while it is open. */
    private fun searchShell() {
        compose.setContent {
            CarnetTheme {
                val state = remember { ShellBarState() }
                var searching by remember { mutableStateOf(false) }
                CompositionLocalProvider(LocalShellBar provides state) {
                    Column {
                        ShellTopBar(state, home = { Text("Sam") }, homeActions = { IconButton({ searching = true }) { Icon(Icons.Outlined.Search, "Rechercher dans le carnet") } })
                        Row {
                            TextButton({ searching = false }) { Text("Carnet") }
                            TextButton({ searching = false }) { Text("Mesures") }
                        }
                        if (searching) {
                            var query by remember { mutableStateOf("") }
                            SearchHeader(query, { query = it }, { searching = false })
                        }
                    }
                }
            }
        }
    }

    @Test fun searchIconTurnsTheBarIntoAField() {
        searchShell()
        compose.onNodeWithContentDescription("Rechercher dans le carnet").performClick()
        compose.onNodeWithText("Titre, note, médecin…").assertExists()
        compose.onNodeWithText("Titre, note, médecin…").assertIsFocused()
        compose.onNodeWithText("Sam").assertDoesNotExist()
        compose.onNodeWithContentDescription("Retour").performClick()
        compose.onNodeWithText("Sam").assertExists()
    }

    @Test fun choosingATabClosesTheSearch() {
        searchShell()
        compose.onNodeWithContentDescription("Rechercher dans le carnet").performClick()
        compose.onNodeWithText("Titre, note, médecin…").performTextInput("bilan")
        compose.onNodeWithText("bilan").assertExists()
        compose.onNodeWithText("Mesures").performClick()
        compose.onNodeWithText("bilan").assertDoesNotExist()
        compose.onNodeWithText("Titre, note, médecin…").assertDoesNotExist()
        compose.onNodeWithText("Sam").assertExists()
        compose.onNodeWithContentDescription("Rechercher dans le carnet").performClick()
        compose.onNodeWithText("Titre, note, médecin…").assertExists()
        compose.onNodeWithText("bilan").assertDoesNotExist()
    }

    /** The bar as CarnetApp draws it: the tab's own icons between the search and the lock. */
    private fun shellWithTabActions(content: @Composable () -> Unit) {
        compose.setContent {
            CarnetTheme {
                val state = remember { ShellBarState() }
                CompositionLocalProvider(LocalShellBar provides state) {
                    Column {
                        ShellTopBar(state, home = { Text("Sam") }, homeActions = {
                            state.tabActions?.invoke(this)
                            IconButton({}) { Icon(Icons.Outlined.Lock, "Verrouiller le carnet") }
                        })
                        content()
                    }
                }
            }
        }
    }

    @Test fun aTabHomePutsItsExportInTheBarAndTakesItBack() {
        var shown by mutableStateOf(true)
        var exports = 0
        shellWithTabActions { if (shown) TabBarActions { IconButton({ exports++ }) { Icon(Icons.Outlined.Add, "Exporter le carnet") } } }
        compose.onAllNodesWithContentDescription("Exporter le carnet").assertCountEquals(1)
        compose.onNodeWithContentDescription("Exporter le carnet").performClick()
        assertEquals(1, exports)
        shown = false
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Exporter le carnet").assertDoesNotExist()
        compose.onNodeWithContentDescription("Verrouiller le carnet").assertExists()
    }

    @Test fun anOpenedPageHidesTheTabActions() {
        shellWithTabActions {
            TabBarActions { IconButton({}) { Icon(Icons.Outlined.Add, "Exporter le carnet") } }
            Biologie()
        }
        compose.onNodeWithContentDescription("Exporter le carnet").assertDoesNotExist()
        compose.onNodeWithText("Biologie").assertExists()
    }
}
