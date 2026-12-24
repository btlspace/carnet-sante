package fr.carnetsante

import fr.carnetsante.core.ReadKind
import org.junit.Assert.assertEquals
import org.junit.Test

class ScanStateTest {
    @Test fun noReadingOnThisPhone() = assertEquals(ReadOutcome.UNAVAILABLE, ScanFlow.outcome(false, 2, null))

    @Test fun moreThanTenPages() = assertEquals(ReadOutcome.TOO_LONG, ScanFlow.outcome(true, 11, null))

    @Test fun anotherKindOfDocument() = assertEquals(ReadOutcome.UNREADABLE, ScanFlow.outcome(true, 2, ReadKind.OTHER))

    @Test fun aLabReport() = assertEquals(ReadOutcome.READ, ScanFlow.outcome(true, 2, ReadKind.LAB))

    @Test fun noPage() = assertEquals(ReadOutcome.UNREADABLE, ScanFlow.outcome(true, 0, null))
}
