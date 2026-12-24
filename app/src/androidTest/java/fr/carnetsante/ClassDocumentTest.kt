package fr.carnetsante

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.core.*
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/**
 * « Classer le document » (board LectureEchec): why the reading gave nothing, the document kept, its type as illustrated
 * tiles, and what the reading proposed (date, practitioner) filled in. Fictitious file names and values only.
 */
class ClassDocumentTest {
    @get:Rule val compose = createComposeRule()

    private var saved: ClinicalInput? = null
    private var retaken = 0

    private fun show(read: ReadResult?, pdf: PendingPdf = read?.pdf ?: PendingPdf("compte-rendu-exemple.pdf", ByteArray(8), "p1")) {
        compose.setContent {
            CarnetTheme {
                PdfImportDialog(pdf, busy = false, profileName = "Camille Exemple", onDismiss = {}, onSave = { saved = it }, read = read, onRetake = { retaken++ })
            }
        }
    }

    private fun result(outcome: ReadOutcome, photos: Boolean, pages: Int = 1, proposal: DocumentProposal? = null) =
        ReadResult(PendingPdf(if (photos) "Photo" else "compte-rendu-exemple.pdf", ByteArray(8), "p1"), pages, photos, proposal, outcome)

    private val tiles = listOf("Document", "Ordonnance", "Bilan", "Examen", "Consultation")

    @Test fun unreadablePhotoShowsWhyRetakeAndTiles() {
        show(result(ReadOutcome.UNREADABLE, photos = true))
        compose.onNodeWithText("Classer le document").assertIsDisplayed()
        compose.onNodeWithText("Je n'ai pas pu lire ce document").assertIsDisplayed()
        compose.onNodeWithText("Il est peut-être manuscrit, flou ou d'un autre genre. Il est gardé : classez-le à la main, ou reprenez la photo.").assertIsDisplayed()
        compose.onNodeWithText("Rangé dans le coffre chiffré").assertIsDisplayed()
        compose.onNodeWithText("Photo du", substring = true).assertIsDisplayed()
        tiles.forEach { compose.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        compose.onNodeWithText("Reprendre la photo").performClick()
        assertEquals(1, retaken)
    }

    @Test fun unreadablePdfHasNoRetake() {
        show(result(ReadOutcome.UNREADABLE, photos = false))
        compose.onNodeWithText("Je n'ai pas pu lire ce document").assertIsDisplayed()
        compose.onNodeWithText("Il est peut-être manuscrit, flou ou d'un autre genre. Il est gardé : classez-le à la main.").assertIsDisplayed()
        compose.onNodeWithText("Reprendre la photo").assertDoesNotExist()
        compose.onNodeWithText("reprenez la photo", substring = true).assertDoesNotExist()
        compose.onNodeWithText("compte-rendu-exemple.pdf · 1 page").assertIsDisplayed()
    }

    @Test fun stoppedHasNoBanner() {
        show(result(ReadOutcome.STOPPED, photos = true))
        compose.onNodeWithText("Je n'ai pas pu lire ce document").assertDoesNotExist()
        compose.onNodeWithText("Reprendre la photo").assertDoesNotExist()
        compose.onNodeWithText("Classer le document").assertIsDisplayed()
    }

    @Test fun photosUnavailableHaveNoRetake() {
        show(result(ReadOutcome.UNAVAILABLE, photos = true))
        compose.onNodeWithText("La lecture n'est pas disponible sur ce téléphone").assertIsDisplayed()
        compose.onNodeWithText("Reprendre la photo").assertDoesNotExist()
    }

    @Test fun tooLongSaysHowManyPages() {
        show(result(ReadOutcome.TOO_LONG, photos = false, pages = 14))
        compose.onNodeWithText("Ce document est trop long pour être lu").assertIsDisplayed()
        compose.onNodeWithText("Il a 14 pages et la lecture s'arrête à 10.", substring = true).assertIsDisplayed()
    }

    @Test fun unavailableSaysSo() {
        show(result(ReadOutcome.UNAVAILABLE, photos = false))
        compose.onNodeWithText("La lecture n'est pas disponible sur ce téléphone").assertIsDisplayed()
        compose.onNodeWithText("Le document est gardé : classez-le à la main.").assertIsDisplayed()
    }

    @Test fun proposedDateAndPractitionerFillTheirFields() {
        val proposal = DocumentProposal(ReadKind.OTHER, date = Proposed("2026-11-12", Evidence(1, "12/11/2026", null)),
            practitioner = Proposed("Laboratoire Exemple", Evidence(1, "Laboratoire Exemple", null)))
        show(result(ReadOutcome.STOPPED, photos = false, proposal = proposal))
        compose.onNodeWithText(Dates.display("2026-11-12", short = true), substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Laboratoire Exemple").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Ajouter au carnet").performClick()
        assertEquals("2026-11-12", saved?.date)
        assertEquals("Laboratoire Exemple", saved?.practitioner)
    }

    @Test fun withoutTitleNothingIsSaved() {
        show(null)
        compose.onNodeWithText("Titre").performScrollTo().performTextClearance()
        compose.onNodeWithText("Ajouter au carnet").performClick()
        compose.onNodeWithText("Indiquez un titre et une date.").performScrollTo().assertIsDisplayed()
        assertNull(saved)
    }

    @Test fun theChosenTileGivesTheCategory() {
        show(result(ReadOutcome.UNREADABLE, photos = true))
        compose.onNodeWithText("Titre").performScrollTo().performTextReplacement("Bilan de novembre")
        compose.onNodeWithText("Bilan").performScrollTo().performClick()
        compose.onNodeWithText("Ajouter au carnet").performClick()
        assertEquals(Category.LAB, saved?.category)
        assertEquals("Bilan de novembre", saved?.title)
    }
}
