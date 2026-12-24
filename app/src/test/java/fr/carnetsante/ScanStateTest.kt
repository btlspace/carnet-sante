package fr.carnetsante

import fr.carnetsante.core.ReadKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanStateTest {
    @Test fun noReadingOnThisPhone() = assertEquals(ReadOutcome.UNAVAILABLE, ScanFlow.outcome(false, 2, null))

    @Test fun moreThanTenPages() = assertEquals(ReadOutcome.TOO_LONG, ScanFlow.outcome(true, 11, null))

    @Test fun anotherKindOfDocument() = assertEquals(ReadOutcome.UNREADABLE, ScanFlow.outcome(true, 2, ReadKind.OTHER))

    @Test fun aLabReport() = assertEquals(ReadOutcome.READ, ScanFlow.outcome(true, 2, ReadKind.LAB))

    @Test fun noPage() = assertEquals(ReadOutcome.UNREADABLE, ScanFlow.outcome(true, 0, null))

    @Test fun aFileReceivedDuringAReadingDoesNotOpen() = assertFalse(ScanFlow.opensNow(reading = true, scanning = true, read = false, classifying = false))

    @Test fun aFileReceivedWhileTheDocumentReadIsOpenDoesNotOpen() {
        assertFalse(ScanFlow.opensNow(reading = false, scanning = false, read = true, classifying = false))
        assertFalse(ScanFlow.opensNow(reading = false, scanning = false, read = false, classifying = true))
        assertFalse(ScanFlow.opensNow(reading = false, scanning = true, read = false, classifying = false))
    }

    @Test fun aFileReceivedWithNothingOpenOpens() = assertTrue(ScanFlow.opensNow(reading = false, scanning = false, read = false, classifying = false))

    @Test fun aFileReceivedWhileLockedWaitsForTheUnlock() {
        assertEquals(InputFate.WAIT, ScanFlow.fate(unlocked = false, busy = false, opens = false))
        assertEquals(InputFate.WAIT, ScanFlow.fate(unlocked = false, busy = true, opens = true))
    }

    @Test fun aFileReceivedDuringADocumentInProgressIsRefused() {
        assertEquals(InputFate.REFUSED, ScanFlow.fate(unlocked = true, busy = false, opens = false))
        assertEquals(InputFate.REFUSED, ScanFlow.fate(unlocked = true, busy = true, opens = false))
    }

    @Test fun aFileReceivedDuringATaskWaitsForItsEnd() = assertEquals(InputFate.WAIT, ScanFlow.fate(unlocked = true, busy = true, opens = true))

    @Test fun aFileReceivedWhenIdleOpens() = assertEquals(InputFate.OPEN, ScanFlow.fate(unlocked = true, busy = false, opens = true))

    @Test fun aRefusedFileIsToBeSharedAgain() =
        assertEquals("Terminez d'abord le document en cours, puis partagez ce fichier à nouveau.", ScanFlow.FINISH_FIRST)

    @Test fun tooManyPagesSaysTheLimit() = assertEquals("10 pages au plus.", ScanFlow.TOO_MANY_PAGES)

    private fun pdf(name: String) = PendingPdf(name, ByteArray(4), "p1")

    @Test fun aLockKeepingAFormKeepsTheDocumentToClassifyAndItsReading() {
        val photo = pdf("Photo")
        val read = ReadResult(photo, 1, photos = true, proposal = null, outcome = ReadOutcome.UNREADABLE)
        val kept = ScanFlow.onLock(keep = true, formPdfs = emptyList(), pendingPdf = photo, read = read)
        assertSame(photo, kept.pendingPdf)
        assertSame(read, kept.read)
        assertTrue(kept.wiped.isEmpty())
    }

    @Test fun aLockKeepingAFormKeepsTheReadingWhosePdfWasTakenOff() {
        val document = pdf("bilan.pdf"); val joined = pdf("ordonnance.pdf")
        val read = ReadResult(document, 1, photos = false, proposal = null, outcome = ReadOutcome.READ)
        val kept = ScanFlow.onLock(keep = true, formPdfs = listOf(joined), pendingPdf = null, read = read)
        assertSame(read, kept.read)
        assertEquals(listOf(joined), kept.formPdfs)
        assertTrue(kept.wiped.isEmpty())
    }

    @Test fun aLockWithoutAFormWipesEachDocumentOnce() {
        val photo = pdf("Photo"); val joined = pdf("ordonnance.pdf")
        val read = ReadResult(photo, 1, photos = true, proposal = null, outcome = ReadOutcome.STOPPED)
        val kept = ScanFlow.onLock(keep = false, formPdfs = listOf(joined), pendingPdf = photo, read = read)
        assertNull(kept.pendingPdf); assertNull(kept.read); assertTrue(kept.formPdfs.isEmpty())
        assertEquals(2, kept.wiped.size)
        assertTrue(kept.wiped.any { it === photo } && kept.wiped.any { it === joined })
    }

    @Test fun theDocumentReadTakenOffItsFormIsNotWipedYet() {
        val document = pdf("bilan.pdf"); val other = pdf("ordonnance.pdf")
        val read = ReadResult(document, 1, photos = false, proposal = null, outcome = ReadOutcome.READ)
        assertFalse(ScanFlow.wipesOnDrop(document, read))
        assertTrue(ScanFlow.wipesOnDrop(other, read))
        assertTrue(ScanFlow.wipesOnDrop(document, null))
    }
}
