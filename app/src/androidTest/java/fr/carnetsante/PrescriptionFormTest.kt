package fr.carnetsante

import androidx.compose.foundation.layout.Column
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

class PrescriptionFormTest {
    @get:Rule val compose = createComposeRule()

    @Test fun threeLinePrescriptionSavesEachLine() {
        val typed = listOf(
            PrescriptionLine("Lévothyrox 75 µg", dose = "1 comprimé"),
            PrescriptionLine("Paracétamol 1 g", dose = "1 cp si douleur"),
            PrescriptionLine("Vitamine D 100 000 UI", dose = "1 ampoule"),
        )
        var saved by mutableStateOf<Entry?>(null)
        // The form, then once saved the lines as the record's details show them.
        compose.setContent {
            CarnetTheme {
                val entry = saved
                if (entry == null) EntryForm(null, Category.PRESCRIPTION, onDismiss = {}, onSave = { saved = Clinical.create("adult", it) })
                else Column { PrescriptionLinesList(Prescriptions.lines(entry)) }
            }
        }
        typed.forEachIndexed { index, line ->
            if (index > 0) compose.onNodeWithText("Ajouter un médicament").performScrollTo().performClick()
            compose.onNodeWithText("Médicament").performScrollTo().performTextInput(line.medication)
            compose.onNodeWithText("Dose").performScrollTo().performTextInput(line.dose)
        }
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val entry = saved
            assertNotNull(entry)
            assertEquals(typed.map { it.medication }, Prescriptions.lines(entry!!).map { it.medication })
            assertEquals(typed.map { it.dose }, Prescriptions.lines(entry).map { it.dose })
            assertEquals(Prescriptions.defaultTitle(typed), entry.title)
        }
        typed.forEach { compose.onNodeWithText(Prescriptions.summary(it)).assertIsDisplayed() }
    }

    @Test fun treatmentFromMonthDatedPrescriptionKeepsTheMonth() {
        val prescription = Clinical.create("adult", ClinicalInput(Category.PRESCRIPTION, "", "2026-11", lines = listOf(PrescriptionLine("Amoxicilline 1 g"))))
        val input = Prescriptions.treatmentInput(prescription, Prescriptions.lines(prescription).single())
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { EntryForm(null, onDismiss = {}, initialInput = input, onSave = { saved = it }) } }
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            assertEquals(Category.TREATMENT, saved?.category)
            assertEquals("2026-11", saved?.date)
        }
    }
}
