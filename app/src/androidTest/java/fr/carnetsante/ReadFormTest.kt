package fr.carnetsante

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.core.*
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/**
 * Rule 61: a form filled from a document read shows what was read, each field with its mark; the marks follow the values,
 * « C'est juste » lifts a doubt, and saving with a doubt left asks first. The proposals are written by hand, with fictitious
 * values; the extract is never cut ([ReadSource.crop] gives null), so the sheet quotes the text read.
 */
class ReadFormTest {
    @get:Rule val compose = createComposeRule()

    private fun evidence(row: Int, quote: String, doubt: Boolean = false) =
        Evidence(1, quote, Box(0.08, 0.30 + row * 0.04, 0.92, 0.33 + row * 0.04), doubt)

    private val ferritine = ResultInput("Ferritine", "318", "µg/L", low = "30", high = "400")
    private val results = listOf(
        ferritine,
        ResultInput("Hémoglobine", "14,2", "g/dL", low = "13", high = "17"),
        ResultInput("CRP", "3", "mg/L", high = "5"),
        ResultInput("TSH", "2,1", "mUI/L"),
    )

    /**
     * Four results, one in doubt. No date nor laboratory read: [ReadingForm.summary] counts date and laboratory among the
     * fields read, so four results alone give « 4 champs lus · 1 à vérifier », and the save carries these four results.
     */
    private val lab = DocumentProposal(ReadKind.LAB, results = results.mapIndexed { i, r ->
        Proposed(r, evidence(i, "${r.name} ${r.value} ${r.unit}", doubt = r == ferritine))
    })

    private var saved: ClinicalInput? = null

    private var dismissed = 0

    private fun show(proposal: DocumentProposal) {
        val source = ReadSource(proposal, "bilan-exemple.pdf · 1 page", crop = { null }, onChange = {})
        compose.setContent { CarnetTheme { EntryForm(null, onDismiss = { dismissed++ }, initialInput = DocumentReader.input(proposal), read = source, onSave = { saved = it }) } }
    }

    @Test fun labOpensFilledWithItsMarks() {
        show(lab)
        compose.onNodeWithText("Nouveau bilan").assertIsDisplayed()
        compose.onNodeWithText("Lu comme un bilan").assertIsDisplayed()
        compose.onNodeWithText("4 champs lus · 1 à vérifier").assertIsDisplayed()
        compose.onNodeWithTag("result-0-value").performScrollTo().assert(hasText("318"))
        compose.onNodeWithText("À vérifier").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Il reste 1 champ à vérifier : Ferritine").assertIsDisplayed()
    }

    /** The document read exists nowhere else yet: leaving the form untouched asks first, as a form typed in does. */
    @Test fun leavingTheUntouchedFormAsksFirst() {
        show(lab)
        compose.onNodeWithContentDescription("Fermer").performClick()
        compose.onNodeWithText("Abandonner la saisie ?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, dismissed) }
        compose.onNodeWithText("Abandonner").performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test fun changingTheValueTakesItsMarkAway() {
        show(lab)
        compose.onNodeWithTag("result-0-value").performScrollTo().performTextReplacement("310")
        compose.onNodeWithText("À vérifier").assertDoesNotExist()
        compose.onNodeWithText("Il reste 1 champ à vérifier : Ferritine").assertDoesNotExist()
        compose.onNodeWithText("4 champs lus").assertIsDisplayed()
        // Set back to the value read, it is in doubt again.
        compose.onNodeWithTag("result-0-value").performScrollTo().performTextReplacement("318")
        compose.onNodeWithText("À vérifier").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Il reste 1 champ à vérifier : Ferritine").assertIsDisplayed()
    }

    @Test fun itIsRightLiftsTheDoubtAndKeepsTheValue() {
        show(lab)
        compose.onNodeWithText("À vérifier").performScrollTo().performClick()
        compose.onNodeWithText("C'est juste").performScrollTo().performClick()
        compose.onNodeWithText("À vérifier").assertDoesNotExist()
        compose.onNodeWithText("Il reste 1 champ à vérifier : Ferritine").assertDoesNotExist()
        compose.onNodeWithTag("result-0-value").performScrollTo().assert(hasText("318"))
    }

    @Test fun savingWithADoubtAsksFirst() {
        show(lab)
        compose.onNodeWithText("Enregistrer").performClick()
        compose.onNodeWithText("Enregistrer sans vérifier ?").assertIsDisplayed()
        compose.runOnIdle { assertNull(saved) }
    }

    @Test fun savingWithoutDoubtSavesTheFourResults() {
        show(lab)
        compose.onNodeWithText("À vérifier").performScrollTo().performClick()
        compose.onNodeWithText("C'est juste").performScrollTo().performClick()
        compose.onNodeWithText("Enregistrer").performClick()
        compose.onNodeWithText("Enregistrer sans vérifier ?").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(Category.LAB, saved?.category)
            assertEquals(results, saved?.results)
        }
    }

    @Test fun prescriptionSaysWhatRemainsToComplete() {
        val prescription = DocumentProposal(ReadKind.PRESCRIPTION,
            date = Proposed("2026-11-12", evidence(0, "le 12/11/2026")),
            practitioner = Proposed("Dr Exemple", evidence(1, "Dr Exemple")),
            lines = listOf(
                Proposed(PrescriptionLine("Lévothyrox 75 µg", dose = "1 comprimé", frequency = "1 fois par jour"), evidence(2, "Lévothyrox 75 µg 1 comprimé 1 fois par jour")),
                Proposed(PrescriptionLine("Paracétamol 1 g", instructions = "selon douleurs"), evidence(3, "Paracétamol 1 g selon douleurs")),
            ))
        show(prescription)
        compose.onNodeWithText("Nouvelle ordonnance").assertIsDisplayed()
        compose.onNodeWithText("Lu comme une ordonnance").assertIsDisplayed()
        compose.onNodeWithText("2 médicaments lus · 1 à compléter").assertIsDisplayed()
        compose.onNodeWithText("Posologie à compléter. Lu : « selon douleurs »").performScrollTo().assertIsDisplayed()
    }

    @Test fun unreadRowIsAddedAsAnAnalysis() {
        val row = ReadRow(1, listOf(ReadLine(1, "Vitamine D 25-OH 28 ng/mL", Box(0.08, 0.6, 0.92, 0.63), 0.6)))
        val proposal = DocumentProposal(ReadKind.LAB, results = listOf(Proposed(results[3], evidence(0, "TSH 2,1 mUI/L"))), unread = listOf(row))
        show(proposal)
        compose.onNodeWithText("1 ligne non rangée").performScrollTo().performClick()
        compose.onNodeWithText("Lignes non rangées").assertIsDisplayed()
        compose.onNodeWithText("Ajouter comme analyse").performClick()
        compose.onNodeWithText("Lignes non rangées").assertDoesNotExist()
        compose.onNodeWithTag("result-1-name").performScrollTo().assertTextContains("Vitamine D 25-OH 28 ng/mL")
        compose.onNodeWithText("1 ligne non rangée").assertDoesNotExist()
    }
}
