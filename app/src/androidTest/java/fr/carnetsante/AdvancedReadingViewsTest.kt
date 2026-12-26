package fr.carnetsante

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.core.DownloadFailure
import fr.carnetsante.core.DownloadState
import fr.carnetsante.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The pages of « Lecture avancée » (boards LectureAvancee, LectureAvanceeTelechargement, LectureAvanceeActive) and its card. */
class AdvancedReadingViewsTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()
    private val actions = AdvancedActions(start = { calls += "start" }, setWifiOnly = { calls += "wifi $it" }, pause = { calls += "pause" },
        resume = { calls += "resume" }, cancel = { calls += "cancel" }, setAnalyse = { calls += "analyse $it" }, delete = { calls += "delete" })

    private fun show(state: DownloadState, free: Long = 96_000_000_000) =
        compose.setContent { CarnetTheme { AdvancedReadingScreen(state, wifiOnly = true, analyse = true, free = free, actions = actions, onBack = { calls += "back" }, inDialog = true) } }

    @Test fun theConsentSaysWhatComesAndStartsOnlyOnTheButton() {
        show(DownloadState.Off)
        compose.onNodeWithText("1,3 Go à télécharger, une seule fois").assertIsDisplayed()
        compose.onNodeWithText("Il vous reste 96 Go libres sur ce téléphone.").assertIsDisplayed()
        compose.onNodeWithText("Depuis huggingface.co").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("En Wi-Fi uniquement").performScrollTo().assertIsOn()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
        compose.onNodeWithText("Télécharger et activer").performClick()
        compose.runOnIdle { assertEquals(listOf("start"), calls) }
    }

    @Test fun tooLittleSpaceDisablesTheDownload() {
        show(DownloadState.Off, free = 900_000_000)
        compose.onNodeWithText("Il faut 1,6 Go libres. Il vous reste 0,9 Go.").assertIsDisplayed()
        compose.onNodeWithText("Télécharger et activer").assertIsNotEnabled()
    }

    @Test fun theDownloadShowsWhatIsLeftAndPauses() {
        show(DownloadState.Running(420_000_000, 3_500_000))
        compose.onNodeWithText("420 Mo sur 1,3 Go · environ 4 min").assertIsDisplayed()
        compose.onNodeWithText("Mettre en pause").performClick()
        compose.runOnIdle { assertEquals(listOf("pause"), calls) }
    }

    @Test fun aPausedDownloadResumes() {
        show(DownloadState.Paused(420_000_000))
        compose.onNodeWithText("Reprendre").performClick()
        compose.runOnIdle { assertEquals(listOf("resume"), calls) }
    }

    @Test fun aWrongFileSaysSoAndOffersToRetry() {
        show(DownloadState.Failed(DownloadFailure.HASH))
        compose.onNodeWithText("Le fichier reçu ne correspond pas à l'empreinte attendue. Il a été supprimé.").assertIsDisplayed()
        compose.onNodeWithText("Réessayer").performClick()
        compose.runOnIdle { assertEquals(listOf("start"), calls) }
    }

    @Test fun theActivePageDeletesAfterConfirmation() {
        show(DownloadState.Ready("2026-12-23"))
        compose.onNodeWithText("Activée").assertIsDisplayed()
        compose.onNodeWithText("1,3 Go · téléchargé le 23 déc. 2026 depuis huggingface.co").assertIsDisplayed()
        compose.onNodeWithText("Supprimer le modèle").performScrollTo().performClick()
        compose.onNodeWithText("Supprimer le modèle ?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
        compose.onNodeWithText("Supprimer").performClick()
        compose.runOnIdle { assertEquals(listOf("delete"), calls) }
    }

    @Test fun theCardCanBeRefusedOrOpened() {
        var dismissed = 0; var more = 0
        compose.setContent { CarnetTheme { AdvancedOfferCard(onDismiss = { dismissed++ }, onMore = { more++ }) } }
        compose.onNodeWithText("Une posologie n'a pas été comprise").assertIsDisplayed()
        compose.onNodeWithText("Non merci").performClick()
        compose.onNodeWithText("En savoir plus").performClick()
        compose.runOnIdle { assertEquals(1, dismissed); assertEquals(1, more) }
    }
}
