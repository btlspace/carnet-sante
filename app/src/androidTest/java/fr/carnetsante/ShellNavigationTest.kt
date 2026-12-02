package fr.carnetsante

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The system back button on the shell's tab homes, through the same [TabHomeBack] as CarnetApp. */
class ShellNavigationTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var dispatcher: OnBackPressedDispatcher
    /** Back presses no handler of the shell took: in the app, they leave it. */
    private var left = 0
    /** Tabs [TabHomeBack] asked for. */
    private val asked = mutableListOf<Int>()

    /** A fake shell laid out as CarnetApp: a catch-all standing for leaving the app, the tab-home back, then the tab's content (Suivi can open a page with its own handler, as TrackingScreen does). */
    private fun shell(start: Int) {
        compose.setContent {
            CarnetTheme {
                dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                BackHandler { left++ }
                var tab by remember { mutableIntStateOf(start) }
                TabHomeBack(tab, enabled = true) { asked += it; tab = it }
                key(tab) {
                    Column {
                        when (tab) {
                            ShellTabs.HOME -> Text("Contenu Accueil")
                            ShellTabs.TRACKING -> {
                                var page by remember { mutableStateOf(false) }
                                BackHandler(enabled = page) { page = false }
                                if (page) Text("Page Glycémie")
                                else { Text("Contenu Suivi"); TextButton({ page = true }) { Text("Ouvrir Glycémie") } }
                            }
                            else -> Text("Contenu Carnet")
                        }
                    }
                }
            }
        }
    }

    private fun back() { compose.runOnUiThread { dispatcher.onBackPressed() }; compose.waitForIdle() }

    @Test fun backOnSuiviShowsAccueil() {
        shell(ShellTabs.TRACKING)
        compose.onNodeWithText("Contenu Suivi").assertExists()
        back()
        compose.onNodeWithText("Contenu Accueil").assertExists()
        compose.onNodeWithText("Contenu Suivi").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(ShellTabs.HOME), asked); assertEquals(0, left) }
    }

    @Test fun backOnCarnetShowsAccueil() {
        shell(ShellTabs.RECORD)
        back()
        compose.onNodeWithText("Contenu Accueil").assertExists()
        compose.runOnIdle { assertEquals(listOf(ShellTabs.HOME), asked); assertEquals(0, left) }
    }

    @Test fun backClosesAPageOfSuiviBeforeShowingAccueil() {
        shell(ShellTabs.TRACKING)
        compose.onNodeWithText("Ouvrir Glycémie").performClick()
        compose.onNodeWithText("Page Glycémie").assertExists()
        back()
        compose.onNodeWithText("Contenu Suivi").assertExists()
        compose.onNodeWithText("Page Glycémie").assertDoesNotExist()
        compose.runOnIdle { assertTrue(asked.isEmpty()) }
        back()
        compose.onNodeWithText("Contenu Accueil").assertExists()
        compose.runOnIdle { assertEquals(listOf(ShellTabs.HOME), asked); assertEquals(0, left) }
    }

    @Test fun backOnAccueilIsLeftToTheApp() {
        shell(ShellTabs.HOME)
        back()
        compose.onNodeWithText("Contenu Accueil").assertExists()
        compose.runOnIdle { assertTrue("Sur Accueil, le retour ne change pas d'onglet", asked.isEmpty()); assertEquals(1, left) }
    }

    @Test fun disabledHandlerLeavesBackToTheApp() {
        var tab by mutableIntStateOf(ShellTabs.TRACKING)
        compose.setContent {
            CarnetTheme {
                dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                BackHandler { left++ }
                TabHomeBack(tab, enabled = false) { asked += it; tab = it }
                Text(ShellTabs.titles[ShellTabs.valid(tab)])
            }
        }
        back()
        compose.onNodeWithText("Suivi").assertExists()
        compose.runOnIdle { assertTrue(asked.isEmpty()); assertEquals(1, left) }
    }
}
