package fr.carnetsante

import fr.carnetsante.ui.ImportErrors
import fr.carnetsante.ui.ImportFailure
import fr.carnetsante.ui.ImportProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rule 48 (board ErreurImport): a failed import says why and what to do. */
class ImportErrorsTest {
    @Test fun readerMessagesNameTheProblem() {
        assertEquals(ImportProblem.TOO_LARGE, ImportErrors.problemOf("Fichier trop volumineux."))
        assertEquals(ImportProblem.NOT_PDF, ImportErrors.problemOf("Un PDF valide de 25 Mo maximum est attendu."))
        assertEquals(ImportProblem.UNREADABLE, ImportErrors.problemOf(null))
        assertEquals(ImportProblem.UNREADABLE, ImportErrors.problemOf("Autre chose"))
    }

    @Test fun theSentenceNamesTheFile() {
        assertEquals("« bilan-sanguin-2026.pdf » est protégé par un mot de passe.", ImportErrors.sentence(ImportFailure("bilan-sanguin-2026.pdf", ImportProblem.PROTECTED)))
        assertEquals("Ce fichier n'est pas un PDF.", ImportErrors.sentence(ImportFailure("", ImportProblem.NOT_PDF)))
    }

    @Test fun everyProblemHasAWayOut() {
        ImportProblem.entries.forEach { assertTrue(ImportErrors.remedy(it).isNotBlank()) }
    }
}
