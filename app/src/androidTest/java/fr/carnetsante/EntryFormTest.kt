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

class EntryFormTest {
    @get:Rule val compose = createComposeRule()
    @Test fun manualWeightFormProducesUsableClinicalEntry() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { EntryForm(null, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithText("Titre").performTextInput("Poids du matin")
        compose.onNodeWithText("Valeur (kg)").performScrollTo().performTextInput("72.5")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            assertNotNull(saved)
            val record = Clinical.create("adult", saved!!)
            assertEquals("Poids du matin", record.title)
            assertEquals(72.5, Clinical.value(record)!!, 0.001)
            assertEquals("adult", record.profileId)
        }
    }

    @Test fun treatmentOfAKnownMedicationAsksNeitherNameNorRoute() {
        val item = DirectoryItem(kind = DirectoryKind.MEDICATION, name = "Lévothyroxine 75 µg", profileId = "adult", form = "comprimé", route = "Voie orale")
        val card = DirectoryCard(DirectoryKind.MEDICATION, item.name, item, emptyList(), "adult")
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { EntryForm(null, onDismiss = {}, initialInput = ClinicalInput(Category.TREATMENT, item.name, "2026-11-01"),
            medicationCard = { card }, onSave = { saved = it }) } }
        compose.onNodeWithText("Comprimés · voie orale · de la fiche du médicament").assertIsDisplayed()
        compose.onAllNodesWithText("Voie").assertCountEquals(0)
        compose.onAllNodesWithText("Médicament (nom et dosage)").assertCountEquals(0)
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            assertEquals(item.name, saved?.title)
            assertEquals("Voie orale", saved?.details?.get("route"))
        }
    }

    /**
     * The form of an appointment (mockup « Saisie d'un rendez-vous », rule 22): the practitioner first, whose card gives the
     * title; « À prendre » trades the date for an optional deadline and keeps the appointment upcoming.
     */
    @Test fun appointmentToBookTakesItsTitleFromThePractitioner() {
        val tomorrow = java.time.LocalDate.now().plusDays(1)
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { EntryForm(null, Category.CONSULTATION, onDismiss = {}, initialInput = ClinicalInput(Category.CONSULTATION, "", tomorrow.toString()),
            practitionerSpecialty = { if (it == "Dr Lenoir") "Ophtalmologie" else "" }, onSave = { saved = it }) } }
        compose.onNodeWithText("Heure").assertExists()
        compose.onNodeWithText("Professionnel (facultatif)").performTextInput("Dr Lenoir")
        compose.onNodeWithText("Repris de la fiche de Dr Lenoir", substring = true).assertExists()
        compose.onNodeWithText("À prendre").performClick()
        compose.onNodeWithText("Heure").assertDoesNotExist()
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val input = saved!!
            assertEquals("Ophtalmologie", input.title)
            assertEquals(Appointments.TO_BOOK, input.details[Appointments.BOOKING])
            assertEquals(java.time.LocalDate.now().toString(), input.date)
            assertTrue(Appointments.toBook(Clinical.create("adult", input)))
        }
    }

    /** Rule 41: an allergy's choices are illustrated tiles; tapping one picks its code, the allergen can be cleared by tapping it again. */
    @Test fun allergyChoicesAreTiles() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { EntryForm(null, Category.ALLERGY, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithText("Allergène (ex. pénicilline, arachide)").performTextInput("Pénicilline")
        compose.onNodeWithText("Intolérance").performScrollTo().performClick()
        compose.onNodeWithText("Aliment").performScrollTo().performClick()
        compose.onNodeWithText("Aliment").performClick()
        compose.onNodeWithText("Médicament").performScrollTo().performClick()
        compose.onNodeWithText("Élevée").performScrollTo().performClick()
        compose.onNodeWithText("Élevée : une réaction grave est possible.").assertExists()
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val details = saved!!.details
            assertEquals("intolerance", details["allergyType"])
            assertEquals("medication", details["allergyCategory"])
            assertEquals("high", details["criticality"])
        }
    }

    /** Rule 41 (board SaisieTraitement): the usual frequencies are tiles, any other is typed under « Autre ». */
    @Test fun treatmentFrequencyIsATileOrTypedUnderOther() {
        val item = DirectoryItem(kind = DirectoryKind.MEDICATION, name = "Lévothyroxine 75 µg", profileId = "adult", form = "comprimé", route = "Voie orale")
        val card = DirectoryCard(DirectoryKind.MEDICATION, item.name, item, emptyList(), "adult")
        val saved = mutableListOf<ClinicalInput>()
        compose.setContent { CarnetTheme { EntryForm(null, onDismiss = {}, initialInput = ClinicalInput(Category.TREATMENT, item.name, "2026-11-01"),
            medicationCard = { card }, onSave = { saved += it }) } }
        compose.onNodeWithText("Matin et soir").performScrollTo().performClick()
        compose.onNodeWithText("Autre fréquence").assertDoesNotExist()
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle { assertEquals("Matin et soir", saved.last().details["frequency"]) }
        compose.onNodeWithText("Autre").performScrollTo().performClick()
        compose.onNodeWithText("Autre fréquence").performScrollTo().performTextInput("1 jour sur 2")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle { assertEquals("1 jour sur 2", saved.last().details["frequency"]) }
    }

    /** The empty PDF row: « Joindre un PDF » marked « Facultatif » (a date field's « Facultatif » placeholder is another node). */
    private val optionalPdfRow = hasText("Joindre un PDF") and hasText("Facultatif")

    @Test fun savesWithoutPdf() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { EntryForm(null, Category.CONSULTATION, onDismiss = {}, onSave = { saved = it }) } }
        // The PDF row is offered under « Plus de détails » (rule 10) and said optional; saving does not wait for it.
        compose.onNodeWithText("Plus de détails").performScrollTo().performClick()
        compose.onNode(optionalPdfRow).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Enregistrer").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertNotNull(saved)
            assertEquals("Consultation", Clinical.create("adult", saved!!).title)
        }
    }

    @Test fun pdfRowShowsChosenFile() {
        var pdfs by mutableStateOf(emptyList<PendingPdf>())
        var picks = 0
        compose.setContent {
            CarnetTheme {
                EntryForm(null, Category.PRESCRIPTION, onDismiss = {}, pdfs = pdfs,
                    onPickPdf = { picks++; pdfs = pdfs + PendingPdf("ordonnance.pdf", ByteArray(1_258_291), "adult") },
                    onDropPdf = { index -> pdfs = pdfs.filterIndexed { i, _ -> i != index } }, onSave = {})
            }
        }
        compose.onNodeWithText("Plus de détails").performScrollTo().performClick()
        compose.onNodeWithText("Joindre un PDF").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, picks) }
        // The chosen file: its name, its size, and ✕ to take it back.
        compose.onNodeWithText("ordonnance.pdf").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1,2 Mo").assertIsDisplayed()
        compose.onNode(optionalPdfRow).assertDoesNotExist()
        compose.onNodeWithContentDescription("Retirer ordonnance.pdf").performClick()
        compose.onNodeWithText("ordonnance.pdf").assertDoesNotExist()
        compose.onNode(optionalPdfRow).assertExists()
    }

    /** Rule 10 (board SaisieTraitementDetails): the status and the prescriber of a treatment are folded under « Plus de détails », which says what it holds. */
    @Test fun treatmentDetailsAreFolded() {
        compose.setContent { CarnetTheme { EntryForm(null, onDismiss = {}, initialInput = ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01"), onSave = {}) } }
        compose.onNodeWithText("Statut, prescripteur, notes, document", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Prescrit par (facultatif)").assertDoesNotExist()
        compose.onNodeWithText("Plus de détails").performClick()
        compose.onNodeWithText("Moins de détails").assertExists()
        compose.onNodeWithText("Prescrit par (facultatif)").performScrollTo().assertIsDisplayed()
    }

    /** Rule 48 (board SaisieMesureErreur): a missing number is said under the fields, and typing clears it. */
    @Test fun missingDiastolicIsSaidUnderTheField() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { EntryForm(null, Category.MEASURE, onDismiss = {}, fixedMeasure = "BloodPressure", onSave = { saved = it }) } }
        compose.onNodeWithText("Systolique (mmHg)").performScrollTo().performTextInput("124")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.onNodeWithText("Il manque le second chiffre, par exemple 80.").assertIsDisplayed()
        compose.runOnIdle { assertNull(saved) }
        compose.onNodeWithText("Diastolique (mmHg)").performTextInput("80")
        compose.onAllNodesWithText("Il manque le second chiffre, par exemple 80.").assertCountEquals(0)
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle { assertNotNull(saved) }
    }
}
