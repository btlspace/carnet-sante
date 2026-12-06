package fr.carnetsante

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import fr.carnetsante.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

/** Rule 30: a long text is cut once, in the middle; the layout never adds a second cut at the end. */
class MiddleTextTest {
    @get:Rule val compose = createComposeRule()
    // The title a prescription of five lines gets: whole, so that the only ellipsis is the one of the screen.
    private val title = fr.carnetsante.core.Prescriptions.defaultTitle(listOf("Lévothyrox 75 µg", "Paracétamol 1 g", "Vitamine D 100 000 UI", "Amoxicilline 500 mg", "Amoxicilline 1 g")
        .map { fr.carnetsante.core.PrescriptionLine(it) })
    private val detail = "Dr Camille Martin-Lefèvre · 5 médicaments"

    private fun layoutOf(description: String): Pair<String, TextLayoutResult> {
        val node = compose.onNodeWithContentDescription(description).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        compose.runOnUiThread { node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results) }
        return node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text } to results.single()
    }

    @Test fun aLongTextIsCutOnlyInTheMiddleAtEveryWidth() {
        var width by mutableStateOf(140)
        compose.setContent {
            CarnetTheme {
                Box(Modifier.width(width.dp)) {
                    androidx.compose.foundation.layout.Column {
                        MiddleText(title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        MiddleText(detail, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    }
                }
            }
        }
        for (w in 140..260 step 3) {
            compose.runOnIdle { width = w }
            compose.waitForIdle()
            for (whole in listOf(title, detail)) {
                // The whole text stays the spoken description when it is cut; a text that fits has none and is skipped.
                if (compose.onAllNodesWithContentDescription(whole).fetchSemanticsNodes().isEmpty()) continue
                val (shown, layout) = layoutOf(whole)
                assertTrue("coupe au milieu à $w dp : $shown", shown.contains(" … "))
                assertEquals("une seule coupe à $w dp : $shown", 1, shown.count { it == '…' })
                assertFalse("seconde coupe à la fin à $w dp : $shown", layout.hasVisualOverflow)
            }
        }
        // The title never fits in two lines at these widths: it has been checked each time.
        compose.onNodeWithContentDescription(title).assertExists()
    }
}
