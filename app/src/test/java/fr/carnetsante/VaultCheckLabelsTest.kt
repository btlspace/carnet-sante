package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.documentPlace
import fr.carnetsante.ui.previousCheckLabel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Words of « Vérifier le coffre » (rule 58): where a document is, and what the check before found. */
class VaultCheckLabelsTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val camille = Profile("p1", "Camille Martin")
    private val leo = Profile("p2", "Léo Martin")
    private val irm = Document("d1", "p1", "compte-rendu-irm.pdf", "h1", 10)
    private val vitale = Document("d2", "p2", "vitale.pdf", "h2", 10, paper = "Carte Vitale")
    private val exam = Clinical.create("p1", ClinicalInput(Category.DOCUMENT, "IRM du genou", "2025-03-03")).copy(attachmentIds = listOf("d1"))

    @Test fun aDocumentIsPlacedByItsRecordAndItsProfile() {
        val state = Snapshot(profiles = listOf(camille, leo), entries = listOf(exam), documents = listOf(irm, vitale)).validate()
        assertEquals("IRM du genou, 3 mars 2025 · Camille", documentPlace(state, irm))
        assertEquals("Papiers de Léo", documentPlace(state, vitale))
        // A single profile is not named.
        val alone = Snapshot(profiles = listOf(camille), entries = listOf(exam), documents = listOf(irm)).validate()
        assertEquals("IRM du genou, 3 mars 2025", documentPlace(alone, irm))
    }

    @Test fun thePreviousCheckIsSaidWithItsDay() {
        val at = ZonedDateTime.of(2026, 11, 2, 21, 0, 0, 0, paris).toInstant().toEpochMilli()
        val advice = "À refaire avant de changer de téléphone, ou après une restauration."
        assertEquals("Vérification précédente : 2 novembre 2026, rien à signaler. $advice", previousCheckLabel(VaultCheckMark(at, 0), paris))
        assertEquals("Vérification précédente : 2 novembre 2026, 3 points à voir. $advice", previousCheckLabel(VaultCheckMark(at, 3), paris))
        assertEquals("Première vérification sur ce téléphone. $advice", previousCheckLabel(null, paris))
    }
}
