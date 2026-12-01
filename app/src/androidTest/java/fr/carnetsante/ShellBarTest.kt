package fr.carnetsante

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
                        ShellTopBar(state, home = { Text("Sam") }, homeActions = { IconButton({}) { Icon(Icons.Outlined.Lock, "Verrouiller le carnet") } }, trailing = { Text("pastille") })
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
        compose.onNodeWithText("pastille").assertExists()
        compose.onNodeWithContentDescription("Retour").assertDoesNotExist()
    }

    @Test fun aPageReplacesTheProfile() {
        shell { Biologie() }
        compose.onAllNodesWithText("Biologie").assertCountEquals(1)
        compose.onAllNodesWithText("4 bilans").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Retour").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Ajouter").assertCountEquals(1)
        compose.onAllNodesWithText("pastille").assertCountEquals(1)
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
        compose.onNodeWithText("pastille").assertDoesNotExist()
        compose.onNodeWithText("Titre, note, médecin…").performTextInput("bilan")
        compose.runOnIdle { assertEquals("bilan", query) }
        compose.onNodeWithContentDescription("Effacer la recherche").performClick()
        compose.runOnIdle { assertEquals("", query) }
    }
}
