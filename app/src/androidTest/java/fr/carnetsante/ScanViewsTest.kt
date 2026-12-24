package fr.carnetsante

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** « Scanner un document » (mockup boards Ajouter, ScannerSource, LectureEnCours): the way in, the sources, the reading. */
class ScanViewsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun theAddSheetOffersToScanADocument() {
        val chosen = mutableListOf<AddChoice>()
        compose.setContent { CarnetTheme { AddSheet(daily = true, baby = false, pregnancy = false, onDismiss = {}, onChoice = { chosen += it }) } }
        compose.onNodeWithText("Importer un PDF").assertDoesNotExist()
        compose.onNodeWithText("Scanner un document").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf<AddChoice>(AddChoice.ScanDocument), chosen) }
    }

    @Test fun theDocumentTileLeadsToTheScanToo() {
        val chosen = mutableListOf<AddChoice>()
        compose.setContent { CarnetTheme { AddSheet(daily = true, baby = false, pregnancy = false, onDismiss = {}, onChoice = { chosen += it }) } }
        compose.onNodeWithText("Document").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf<AddChoice>(AddChoice.ScanDocument), chosen) }
    }

    @Test fun theSourceSheetCallsEachWay() {
        val calls = mutableListOf<String>()
        compose.setContent {
            CarnetTheme {
                ScanSourceSheet("Camille", onCamera = { calls += "camera" }, onPhotos = { calls += "photos" }, onPdf = { calls += "pdf" }, onDismiss = { calls += "dismiss" })
            }
        }
        compose.onNodeWithText("Pour Camille. L'app lit les ordonnances et les bilans imprimés, puis ouvre la fiche déjà remplie. Vous vérifiez avant d'enregistrer.")
            .assertIsDisplayed()
        compose.onNodeWithText("Une page après l'autre, jusqu'à 10", substring = true).assertExists()
        compose.onNodeWithText("Des photos déjà dans le téléphone", substring = true).assertExists()
        compose.onNodeWithText("Un document numérisé ou téléchargé", substring = true).assertExists()
        compose.onNodeWithText("La lecture se fait sur ce téléphone. Le document n'est envoyé nulle part.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Photographier le document", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Choisir des photos", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Choisir un PDF", substring = true).performScrollTo().performClick()
        compose.onNodeWithContentDescription("Fermer").performClick()
        compose.runOnIdle { assertEquals(listOf("camera", "photos", "pdf", "dismiss"), calls) }
    }

    @Test fun theReadingShowsItsPageAndStops() {
        var stops = 0
        compose.setContent { CarnetTheme { ReadingDialog(Scan.Reading("p", 1, 2), onStop = { stops++ }) } }
        compose.onNodeWithText("Lecture du document").assertIsDisplayed()
        compose.onNodeWithText("Page 1 sur 2").assertIsDisplayed()
        compose.onNodeWithText("Encore quelques secondes").assertIsDisplayed()
        compose.onNodeWithText("Tout se passe sur ce téléphone. Rien n'est envoyé.").assertIsDisplayed()
        compose.onNodeWithText("Arrêter et classer à la main").performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }

    @Test fun theProgressIsAnnouncedToScreenReaders() {
        compose.setContent { CarnetTheme { ReadingDialog(Scan.Reading("p", 1, 2), onStop = {}) } }
        compose.onNodeWithContentDescription("Lecture du document, page 1 sur 2").assertExists()
    }
}
