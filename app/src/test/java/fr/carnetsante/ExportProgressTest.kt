package fr.carnetsante

import fr.carnetsante.ui.ExportOutcome
import fr.carnetsante.ui.ExportProgress
import org.junit.Assert.assertEquals
import org.junit.Test

/** B21: an export page closes only once its file is ready or handed to the file picker; a task that ends without one failed. */
class ExportProgressTest {
    @Test fun runningWhileTheTaskRuns() = assertEquals(ExportOutcome.RUNNING, ExportProgress.outcome(2, 2, ready = false, busy = true))
    @Test fun doneOnceTheFileIsReady() = assertEquals(ExportOutcome.DONE, ExportProgress.outcome(2, 2, ready = true, busy = true))
    @Test fun doneOnceTheFileWasHandedOver() = assertEquals(ExportOutcome.DONE, ExportProgress.outcome(2, 3, ready = false, busy = false))
    @Test fun failedWhenTheTaskEndsWithoutAFile() = assertEquals(ExportOutcome.FAILED, ExportProgress.outcome(2, 2, ready = false, busy = false))
}
