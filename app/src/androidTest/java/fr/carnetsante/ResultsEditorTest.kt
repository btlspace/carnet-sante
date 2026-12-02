package fr.carnetsante

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The results editor is an aligned table: four boxes of one size per result, and « Suivant » goes from box to box, then to the next result. */
class ResultsEditorTest {
    @get:Rule val compose = createComposeRule()

    private var results by mutableStateOf(listOf<ResultInput>())

    /** The editor at the width of a narrow phone's form (a 384 dp screen less the form's margins). */
    private fun show(initial: List<ResultInput>) {
        results = initial
        compose.setContent { CarnetTheme { Column(Modifier.width(352.dp)) { ResultsEditor(Category.LAB, results, { results = it }) } } }
    }

    private fun waitForFocus(tag: String) = compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(tag).assertIsFocused() }.isSuccess }

    @Test fun nextChainsBoxesAndAddsARow() {
        show(listOf(ResultInput("Ferritine"), ResultInput("CRP")))
        compose.onNodeWithTag("result-0-value").performClick()
        compose.onNodeWithTag("result-0-value").performTextInput("250")
        // Value → unit → min → max → value of the next result.
        listOf("result-0-value", "result-0-unit", "result-0-low", "result-0-high").forEach { tag ->
            compose.onNodeWithTag(tag).assertIsFocused().performImeAction()
        }
        waitForFocus("result-1-value")
        compose.runOnIdle { assertEquals("250", results[0].value); assertEquals(2, results.size) }
        // On the last box of the last result, « Suivant » adds a result and places the cursor on its name.
        listOf("result-1-value", "result-1-unit", "result-1-low", "result-1-high").forEach { tag ->
            compose.onNodeWithTag(tag).assertIsFocused().performImeAction()
        }
        compose.runOnIdle { assertEquals(3, results.size); assertTrue(results[2].isBlank()) }
        waitForFocus("result-2-name")
        // The name field stays open and keeps the keyboard while the name is typed, letter after letter.
        compose.onNodeWithTag("result-2-name").performTextInput("T")
        compose.onNodeWithTag("result-2-name").assertIsFocused().performTextInput("SH")
        compose.onNodeWithTag("result-2-name").assertIsFocused()
        compose.onNodeWithTag("result-2-name").performImeAction()
        waitForFocus("result-2-value")
        compose.runOnIdle { assertEquals("TSH", results[2].name) }
        // Once named, the row shows its name as text again.
        compose.onNodeWithTag("result-2-name").assertDoesNotExist()
    }

    @Test fun aRowAddedWithTheButtonKeepsItsNameFieldWhileTyping() {
        show(listOf(ResultInput("Ferritine", "250", "µg/L")))
        compose.onNodeWithText("Ajouter une analyse").performClick()
        waitForFocus("result-1-name")
        compose.onNodeWithTag("result-1-name").performTextInput("C")
        compose.onNodeWithTag("result-1-name").assertIsFocused().performTextInput("RP")
        compose.onNodeWithTag("result-1-name").performImeAction()
        waitForFocus("result-1-value")
        compose.runOnIdle { assertEquals("CRP", results[1].name) }
        // Removing the first row hands nothing to the second: it keeps its name and its boxes, now first.
        compose.onNodeWithContentDescription("Options : Ferritine").performClick()
        compose.onNodeWithText("Supprimer").performClick()
        compose.runOnIdle { assertEquals(listOf("CRP"), results.map { it.name }) }
        compose.onNodeWithTag("result-0-name").assertDoesNotExist()
        compose.onNodeWithTag("result-0-value").assertExists()
    }

    @Test fun boxesHaveTheSameHeight() {
        show(listOf(
            ResultInput("Hémoglobine glyquée (HbA1c) en pourcentage de l'hémoglobine totale", "14,2", "mUI/L", low = "13", high = "17"),
            ResultInput("CRP", "0,5", "mg/L", comparator = "<", high = "5"),
            ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200"),
        ))
        val boxes = listOf("value", "unit", "low", "high")
        val first = compose.onNodeWithTag("result-0-value").getBoundsInRoot()
        for (row in 0..2) for (box in boxes) {
            val b = compose.onNodeWithTag("result-$row-$box").getBoundsInRoot()
            assertEquals("Hauteur de $box, ligne $row", (first.bottom - first.top).value, (b.bottom - b.top).value, 1f)
            assertEquals("Largeur de $box, ligne $row", (first.right - first.left).value, (b.right - b.left).value, 1f)
        }
        // Boxes of one column line up from one result to the next.
        for (box in boxes) assertEquals(compose.onNodeWithTag("result-0-$box").getBoundsInRoot().left.value, compose.onNodeWithTag("result-2-$box").getBoundsInRoot().left.value, 1f)
    }
}
