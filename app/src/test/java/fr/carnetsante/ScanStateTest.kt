package fr.carnetsante

import fr.carnetsante.core.ReadKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanStateTest {
    @Test fun noReadingOnThisPhone() = assertEquals(ReadOutcome.UNAVAILABLE, ScanFlow.outcome(false, 2, null))

    @Test fun moreThanTenPages() = assertEquals(ReadOutcome.TOO_LONG, ScanFlow.outcome(true, 11, null))

    @Test fun anotherKindOfDocument() = assertEquals(ReadOutcome.UNREADABLE, ScanFlow.outcome(true, 2, ReadKind.OTHER))

    @Test fun aLabReport() = assertEquals(ReadOutcome.READ, ScanFlow.outcome(true, 2, ReadKind.LAB))

    @Test fun noPage() = assertEquals(ReadOutcome.UNREADABLE, ScanFlow.outcome(true, 0, null))

    @Test fun aFileReceivedDuringAReadingWaits() = assertFalse(ScanFlow.opensNow(reading = true, scanning = true, read = false, classifying = false))

    @Test fun aFileReceivedWhileTheDocumentReadIsOpenWaits() {
        assertFalse(ScanFlow.opensNow(reading = false, scanning = false, read = true, classifying = false))
        assertFalse(ScanFlow.opensNow(reading = false, scanning = false, read = false, classifying = true))
        assertFalse(ScanFlow.opensNow(reading = false, scanning = true, read = false, classifying = false))
    }

    @Test fun aFileReceivedWithNothingOpenOpens() = assertTrue(ScanFlow.opensNow(reading = false, scanning = false, read = false, classifying = false))

    @Test fun tooManyPagesSaysTheLimit() = assertEquals("10 pages au plus.", ScanFlow.TOO_MANY_PAGES)
}
