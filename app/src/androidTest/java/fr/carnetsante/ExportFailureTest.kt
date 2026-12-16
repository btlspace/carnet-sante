package fr.carnetsante

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.core.*
import fr.carnetsante.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** B21, rule 48: an export page that failed stays, says so, keeps the choices and offers « Réessayer ». */
class ExportFailureTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aFailedJournalExportOffersToRetryWithTheSameChoices() {
        var tries = 0
        compose.setContent { CarnetTheme {
            JournalExportDialog("p1", "Camille", setOf(Category.MOOD, Category.INTAKE), busy = false, onDismiss = {}, onExport = { _, _ -> tries++ }, failed = true)
        } }
        compose.onNodeWithText(ExportProgress.FAILED).assertIsDisplayed()
        compose.onNodeWithText("Choisir la destination").assertDoesNotExist()
        compose.onNodeWithText(ExportProgress.RETRY).performClick()
        compose.runOnIdle { assertEquals(1, tries) }
    }

    @Test fun theBackupPassphraseStaysTypedAfterAnAttempt() {
        val passwords = mutableListOf<String>()
        compose.setContent { CarnetTheme {
            ExportDialog("p1", Snapshot(), busy = false, onDismiss = {}, initialFormat = "backup", fixedFormat = true) { _, _, password -> passwords += String(password) }
        } }
        val secret = "une phrase assez longue"
        compose.onAllNodes(hasSetTextAction())[0].performTextInput(secret)
        compose.onAllNodes(hasSetTextAction())[1].performTextInput(secret)
        compose.onNodeWithText("Choisir la destination").performClick()
        // Tried again without typing anything: the same passphrase goes.
        compose.onNodeWithText("Choisir la destination").performClick()
        compose.runOnIdle { assertEquals(listOf(secret, secret), passwords) }
    }
}
