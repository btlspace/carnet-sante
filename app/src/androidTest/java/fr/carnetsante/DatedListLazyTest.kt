package fr.carnetsante

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import fr.carnetsante.ui.*
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** B20: « Voir les N autres mesures » opens a long list at once, composing only the rows on screen. */
class DatedListLazyTest {
    @get:Rule val compose = createComposeRule()
    private val rows = (0 until 5000).map { "Relevé $it" }

    @Test fun aLongListOpensLazily() {
        compose.setContent {
            CarnetTheme {
                var all by remember { mutableStateOf(false) }
                LazyColumn(Modifier.fillMaxSize().testTag("list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item("label") { SectionLabel("Mesures") }
                    datedListCard("list", rows, 4, all, { all = true }, { n -> "Voir les $n autres mesures" }) { r -> DatedRow(r, "saisie", "120", onClick = {}) }
                    item("note") { Text("Fin") }
                }
            }
        }
        compose.onNodeWithText("Relevé 3").assertExists()
        compose.onNodeWithText("Relevé 4").assertDoesNotExist()
        compose.onNodeWithText("Voir les 4996 autres mesures").performClick()
        compose.waitForIdle()
        // Open in full: the first rows are there, the far ones are not composed until scrolled to.
        compose.onNodeWithText("Relevé 4").assertExists()
        compose.onNodeWithText("Voir les 4996 autres mesures").assertDoesNotExist()
        val composed = compose.onAllNodes(hasText("Relevé ", substring = true)).fetchSemanticsNodes().size
        assertTrue("$composed rows composed", composed < 200)
        compose.onNodeWithText("Relevé 4999").assertDoesNotExist()
        // The last piece, and the item after the card, come when scrolled to.
        compose.onNodeWithTag("list").performScrollToKey("note")
        compose.onNodeWithText("Relevé 4999").assertExists()
        compose.onNodeWithText("Fin").assertIsDisplayed()
    }
}
