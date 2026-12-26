package fr.carnetsante.core

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class ModelDownloadTest {
    @Test fun sizesReadAsOnThePhone() {
        assertEquals("420 Mo", ModelDownload.size(420_000_000))
        assertEquals("1,3 Go", ModelDownload.size(AdvancedModel.BYTES))
        assertEquals("1,6 Go", ModelDownload.size(AdvancedModel.NEEDED))
        assertEquals("999 Mo", ModelDownload.size(999_400_000))
        assertEquals("96 Go", ModelDownload.size(96_000_000_000))
    }
    @Test fun progressSaysWhatIsLeft() {
        assertEquals("420 Mo sur 1,3 Go · environ 4 min", ModelDownload.progress(DownloadState.Running(420_000_000, 3_500_000)))
        assertEquals("1,2 Go sur 1,3 Go · moins d'une minute", ModelDownload.progress(DownloadState.Running(1_200_000_000, 3_500_000)))
        assertEquals("0 Mo sur 1,3 Go", ModelDownload.progress(DownloadState.Running(0, 0)))
    }
    @Test fun settingsLines() {
        assertEquals("Désactivée · un modèle d'IA à télécharger", ModelDownload.settingsLine(DownloadState.Off, true))
        assertEquals("Téléchargement · 38 %", ModelDownload.settingsLine(DownloadState.Running(490_000_000, 0), true))
        assertEquals("En attente du Wi-Fi", ModelDownload.settingsLine(DownloadState.Waiting(0), true))
        assertEquals("Téléchargement en pause", ModelDownload.settingsLine(DownloadState.Paused(10), true))
        assertEquals("Activée", ModelDownload.settingsLine(DownloadState.Ready("2026-12-23"), true))
        assertEquals("Installée · désactivée", ModelDownload.settingsLine(DownloadState.Ready("2026-12-23"), false))
        assertEquals("Le téléchargement a échoué", ModelDownload.settingsLine(DownloadState.Failed(DownloadFailure.NETWORK), true))
    }
    @Test fun space() {
        assertEquals("Il vous reste 96 Go libres sur ce téléphone.", ModelDownload.space(96_000_000_000))
        assertEquals("Il faut 1,6 Go libres. Il vous reste 0,9 Go.", ModelDownload.spaceMissing(900_000_000))
        assertNull(ModelDownload.spaceMissing(AdvancedModel.NEEDED))
    }
    @Test fun failures() {
        assertEquals("Le fichier reçu ne correspond pas à l'empreinte attendue. Il a été supprimé.", ModelDownload.failure(DownloadFailure.HASH, 0))
        assertEquals("Le téléchargement a échoué.", ModelDownload.failure(DownloadFailure.NETWORK, 0))
        assertEquals("Il faut 1,6 Go libres. Il vous reste 0,9 Go.", ModelDownload.failure(DownloadFailure.SPACE, 900_000_000))
    }
    @Test fun installed() {
        assertEquals("1,3 Go · téléchargé le 23 déc. 2026 depuis huggingface.co", ModelDownload.installed(DownloadState.Ready("2026-12-23")))
    }
}
