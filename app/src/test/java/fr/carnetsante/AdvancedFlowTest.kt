package fr.carnetsante

import fr.carnetsante.core.ReadKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a document read goes through « Lecture avancée » (plan 3, task 6). */
class AdvancedFlowTest {
    @Test fun aPrescriptionWithALineToCompleteIsAnalysed() = assertTrue(ScanFlow.analyses(ReadKind.PRESCRIPTION, 2, ready = true, enabled = true))
    @Test fun aLabReportNeverIs() = assertFalse(ScanFlow.analyses(ReadKind.LAB, 2, ready = true, enabled = true))
    @Test fun nothingToCompleteNothingToAnalyse() = assertFalse(ScanFlow.analyses(ReadKind.PRESCRIPTION, 0, ready = true, enabled = true))
    @Test fun noModelNoAnalysis() = assertFalse(ScanFlow.analyses(ReadKind.PRESCRIPTION, 2, ready = false, enabled = true))
    @Test fun theSettingTurnedOffSkipsIt() = assertFalse(ScanFlow.analyses(ReadKind.PRESCRIPTION, 2, ready = true, enabled = false))
    @Test fun anUnknownKindIsNot() = assertFalse(ScanFlow.analyses(null, 2, ready = true, enabled = true))
}
