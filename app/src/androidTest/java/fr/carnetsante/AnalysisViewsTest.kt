package fr.carnetsante

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.core.Evidence
import fr.carnetsante.core.ReadMark
import fr.carnetsante.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** « Analyse de l'ordonnance » and the extract of a line completed by « Lecture avancée » (plan 3, task 6). */
class AnalysisViewsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun theAnalysisShowsItsLineAndCanBeSkipped() {
        var stops = 0
        compose.setContent { CarnetTheme { ReadingDialog(Scan.Analysing("p", 1, 2), onStop = { stops++ }) } }
        compose.onNodeWithText("Analyse de l'ordonnance").assertIsDisplayed()
        compose.onNodeWithText("Médicament 1 sur 2").assertIsDisplayed()
        compose.onNodeWithText("De 10 à 30 secondes").assertIsDisplayed()
        compose.onNodeWithText("Tout se passe sur ce téléphone. Rien n'est envoyé.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Analyse de l'ordonnance, médicament 1 sur 2").assertExists()
        compose.onNodeWithText("Passer l'analyse").performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }

    @Test fun aLineCompletedByTheModelSaysSoAndIsToCheck() {
        val evidence = Evidence(1, "Paracétamol 1 g : 1 comprimé toutes les 6 heures si douleurs", null, doubt = true)
        val opened = ReadOpened(ReadField.LINE, 0, "Paracétamol 1 g", ReadMark.DOUBT, "Paracétamol 1 g", "", evidence)
        compose.setContent { CarnetTheme { EvidenceSheet(opened, crop = { null }, onDismiss = {}, onCorrect = {}, onConfirm = {}, advanced = true) } }
        compose.onNodeWithText("Complété par la lecture avancée. Comparez avec le document.").assertIsDisplayed()
        compose.onNodeWithText("À vérifier").assertExists()
    }
}
