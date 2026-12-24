package fr.carnetsante.core

import org.junit.Test
import java.util.concurrent.CancellationException
import kotlin.math.PI
import kotlin.test.*

/** PageReader without the models: a fake engine returns a drawn detection map and spells fixed texts. */
class PageReaderLogicTest {
    private val dictionary = listOf("a", "b", "c", "d")
    private val width = 640
    private val height = 320
    private val page = PageImage(width, height, IntArray(width * height) { 0xFFFFFFFF.toInt() })

    private class Band(val x0: Int, val x1: Int, val y0: Int, val y1: Int)

    /** [texts]: the classes read for each call to recognize, in order (0 = blank), at probability [probability]. */
    private inner class FakeEngine(private val bands: List<Band>, private val texts: List<List<Int>>, private val probability: Float = 0.9f) : OcrEngine {
        var recognized = 0
        override fun detect(input: FloatArray, height: Int, width: Int): FloatArray {
            assertEquals(this@PageReaderLogicTest.width, width) // the page is small enough not to be shrunk
            assertEquals(this@PageReaderLogicTest.height, height)
            val map = FloatArray(height * width)
            for (b in bands) for (y in b.y0 until b.y1) for (x in b.x0 until b.x1) map[y * width + x] = 0.9f
            return map
        }
        override fun recognize(input: FloatArray, width: Int): Recognized {
            assertEquals(3 * TextRecognition.HEIGHT * width, input.size)
            val winners = texts[recognized++]
            val classes = dictionary.size + 2
            val data = FloatArray(winners.size * classes)
            winners.forEachIndexed { step, c ->
                for (k in 0 until classes) data[step * classes + k] = if (k == c) probability else (1 - probability) / (classes - 1)
            }
            return Recognized(winners.size, classes, data)
        }
        override fun close() {}
    }

    private fun region(angle: Double) = TextRegion(100.0, 100.0, 200.0, 30.0, angle, 0.9)

    @Test fun sidewaysWhenMoreThanHalfTheRegionsRunUpOrDown() {
        assertTrue(PageReader.sideways(listOf(region(PI / 2), region(-PI / 2 + 0.05), region(0.0))))
        assertFalse(PageReader.sideways(listOf(region(PI / 2), region(0.0))))
        assertFalse(PageReader.sideways(listOf(region(0.03), region(-0.03), region(PI / 2))))
        assertFalse(PageReader.sideways(emptyList()))
        // A short zone boxed upright but taller than wide (a word on a page turned by 90°) counts as vertical.
        assertTrue(PageReader.sideways(listOf(TextRegion(50.0, 50.0, 20.0, 60.0, 0.0, 0.9))))
    }

    @Test fun pageTurnedSidewaysReadsNothing() {
        val bands = (0 until 5).map { Band(50 + it * 100, 66 + it * 100, 20, 300) }
        val engine = FakeEngine(bands, List(5) { listOf(1, 2) })
        val regions = TextDetection.regions(engine.detect(FloatArray(0), height, width), height, width, page)
        assertEquals(5, regions.size)
        assertTrue(PageReader.sideways(regions))
        assertEquals(emptyList(), PageReader.read(page, 1, engine, dictionary))
        assertEquals(0, engine.recognized)
    }

    @Test fun linesCarryTextConfidenceAndBoxesInFractionsOfThePage() {
        // The first band touches the top left corner: pushed out, its box leaves the page and is clamped.
        val bands = listOf(Band(0, 200, 0, 20), Band(300, 600, 150, 170))
        val engine = FakeEngine(bands, listOf(listOf(0, 1, 1, 0, 2, 6), listOf(3, 0, 4)), probability = 0.8f)
        val lines = PageReader.read(page, 3, engine, dictionary)
        assertEquals(2, lines.size)
        val (first, second) = lines
        assertEquals("ab", first.text)
        assertEquals("cd", second.text)
        lines.forEach {
            assertEquals(3, it.page)
            assertEquals(0.8, it.confidence, 1e-6)
            assertTrue(it.box.left in 0.0..1.0 && it.box.right in 0.0..1.0 && it.box.top in 0.0..1.0 && it.box.bottom in 0.0..1.0, "${it.box}")
            assertTrue(it.box.left < it.box.right && it.box.top < it.box.bottom)
        }
        assertEquals(0.0, first.box.left)
        assertEquals(0.0, first.box.top)
        assertTrue(first.box.right > 200.0 / width && first.box.right < 230.0 / width, "${first.box}")
        // Around the band 300..600 × 150..170, pushed out by about 13 px.
        assertTrue(second.box.left > 280.0 / width && second.box.left < 300.0 / width, "${second.box}")
        assertTrue(second.box.right > 600.0 / width && second.box.right < 620.0 / width, "${second.box}")
        assertTrue(second.box.top > 130.0 / height && second.box.top < 150.0 / height, "${second.box}")
        assertTrue(second.box.bottom > 170.0 / height && second.box.bottom < 190.0 / height, "${second.box}")
    }

    @Test fun zonesWithNothingReadAreLeftOut() {
        val bands = listOf(Band(40, 300, 30, 50), Band(40, 300, 150, 170))
        val engine = FakeEngine(bands, listOf(listOf(0, 0, 0), listOf(1)))
        assertEquals(listOf("a"), PageReader.read(page, 1, engine, dictionary).map { it.text })
    }

    @Test fun checkThatThrowsStopsTheReading() {
        val bands = listOf(Band(40, 300, 30, 50), Band(40, 300, 130, 150), Band(40, 300, 230, 250))
        val engine = FakeEngine(bands, List(3) { listOf(1) })
        var checks = 0
        val stop = CancellationException("Arrêt")
        val thrown = assertFailsWith<CancellationException> {
            PageReader.read(page, 1, engine, dictionary) { if (++checks == 2) throw stop }
        }
        assertSame(stop, thrown)
        assertEquals(2, checks)
        assertEquals(1, engine.recognized)
    }
}
