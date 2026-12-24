package fr.carnetsante.core

import java.time.LocalDate
import java.util.concurrent.CancellationException
import kotlin.test.*
import org.junit.AfterClass
import org.junit.Test

/** PageReader with the app's PP-OCRv6 models (JvmOcrEngine) on the drawn lab page. */
class PageReaderTest {
    companion object {
        private val engine by lazy { JvmOcrEngine() }
        private val straight by lazy { read(TestPages.labReport()) }

        private fun read(page: PageImage, check: () -> Unit = {}) = PageReader.read(page, 1, engine, engine.dictionary, check)

        @AfterClass @JvmStatic fun close() { engine.close() }
    }

    /**
     * The line holding [text]. The model's dictionary holds both the micro sign (U+00B5) and the Greek mu (U+03BC),
     * and the model writes the Greek mu: the reading rules (LabReading.unitKey) fold the two, so this lookup does too.
     */
    private fun List<ReadLine>.with(text: String) = firstOrNull { micro(text) in micro(it.text) } ?: fail("« $text » non lu : ${map { it.text }}")
    private fun micro(s: String) = s.replace('\u03BC', '\u00B5')

    private fun assertReadsTheResults(lines: List<ReadLine>) {
        lines.with("Ferritine"); lines.with("318"); lines.with("µg/L"); lines.with("14,2"); lines.with("g/dL")
    }

    @Test fun theStraightPageReadsTheResults() {
        assertReadsTheResults(straight)
        assertTrue(straight.all { it.page == 1 })
    }

    @Test fun theBoxesOfANameAndItsValueShareTheirHeight() {
        val name = straight.with("Ferritine").box; val value = straight.with("318").box
        assertTrue(name.top < value.bottom && value.top < name.bottom, "$name / $value")
    }

    @Test fun theValueIsReadConfidently() {
        val value = straight.with("318")
        assertTrue(value.confidence > 0.90, "confiance de « ${value.text} » : ${value.confidence}")
    }

    @Test fun aPageTiltedByTwoDegreesReadsTheSameTexts() {
        assertReadsTheResults(read(TestPages.labReport(2.0)))
    }

    @Test fun theDocumentReaderFillsTheLabReport() {
        val proposal = DocumentReader.read(ReadDocument(1, straight), Snapshot(), "p", LocalDate.parse("2026-12-24"))
        assertEquals(ReadKind.LAB, proposal.kind)
        assertEquals("2026-11-12", proposal.date?.value)
        val ferritin = proposal.results.map { it.value }.firstOrNull { it.name.contains("Ferritine") }
            ?: fail("Ferritine absente : ${proposal.results.map { it.value }}")
        assertEquals("318", ferritin.value)
        assertEquals("µg/L", ferritin.unit)
        assertEquals("30", ferritin.low)
        assertEquals("400", ferritin.high)
    }

    @Test fun aPageTurnedByAQuarterReadsNothing() {
        assertEquals(emptyList(), read(TestPages.labReport(90.0)))
    }

    /** Upside down, the model spells garbage ("Feritine", "LA D PDRC"): the rules fill no form from it. */
    @Test fun aPageTurnedUpsideDownFillsNoForm() {
        val lines = read(TestPages.labReport(180.0))
        val proposal = DocumentReader.read(ReadDocument(1, lines), Snapshot(), "p", LocalDate.parse("2026-12-24"))
        assertEquals(ReadKind.OTHER, proposal.kind, "${lines.map { it.text }}")
        assertNull(proposal.date)
        assertEquals(emptyList(), proposal.results)
        assertEquals(emptyList(), proposal.lines)
    }

    @Test fun checkThrowingStopsTheReading() {
        var calls = 0
        assertFailsWith<CancellationException> {
            read(TestPages.labReport()) { if (++calls == 2) throw CancellationException("arrêt") }
        }
        assertEquals(2, calls)
    }
}
