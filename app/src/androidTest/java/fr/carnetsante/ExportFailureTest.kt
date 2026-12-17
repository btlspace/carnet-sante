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
            ExportDialog("p1", Snapshot(), busy = false, onDismiss = {}, initialFormat = "backup", fixedFormat = true) { _, _, password, _ -> passwords += String(password) }
        } }
        val secret = "une phrase assez longue"
        compose.onAllNodes(hasSetTextAction())[0].performTextInput(secret)
        compose.onAllNodes(hasSetTextAction())[1].performTextInput(secret)
        compose.onNodeWithText("Choisir la destination").performClick()
        // Tried again without typing anything: the same passphrase goes.
        compose.onNodeWithText("Choisir la destination").performClick()
        compose.runOnIdle { assertEquals(listOf(secret, secret), passwords) }
    }

    /** Board ReglagesSauvegardeDocument (review B9): the unreadable document is named, and « Sauvegarder sans ce document » leaves it out. */
    @Test fun aBlockedBackupCanBeMadeWithoutTheDocument() {
        val bytes = "%PDF-1.4".toByteArray()
        val doc = Document("bad", "p1", "courrier-endocrino.pdf", Crypto.sha256(bytes), bytes.size.toLong())
        val visit = Entry(id = "v", profileId = "p1", category = Category.CONSULTATION, title = "Pédiatrie", date = "2026-12-12",
            resource = kotlinx.serialization.json.buildJsonObject { put("resourceType", kotlinx.serialization.json.JsonPrimitive("Encounter")) }, attachmentIds = listOf("bad"))
        val state = Snapshot(profiles = listOf(Profile("p1", "Léo Martin")), entries = listOf(visit), documents = listOf(doc))
        val tries = mutableListOf<Set<String>>()
        var opened: Entry? = null
        compose.setContent { CarnetTheme {
            ExportDialog("p1", state, busy = false, onDismiss = {}, initialFormat = "backup", fixedFormat = true, failed = true,
                block = BackupBlock("bad", "courrier-endocrino.pdf"), onOpen = { opened = it }) { _, _, _, skip -> tries += skip }
        } }
        compose.onNodeWithText("Un document bloque la sauvegarde").assertIsDisplayed()
        compose.onNodeWithText("« courrier-endocrino.pdf » ne peut plus être lu. Tout le reste du carnet est intact.").assertIsDisplayed()
        compose.onNodeWithText("Consultation · Pédiatrie", substring = true).performClick()
        compose.runOnIdle { assertEquals("v", opened?.id) }
        val secret = "une phrase assez longue"
        compose.onAllNodes(hasSetTextAction())[0].performTextInput(secret)
        compose.onAllNodes(hasSetTextAction())[1].performTextInput(secret)
        compose.onNodeWithText("Sauvegarder sans ce document").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(setOf("bad")), tries) }
    }
}
