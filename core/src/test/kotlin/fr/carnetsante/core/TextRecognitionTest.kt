package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

class TextRecognitionTest {
    private val dictionary = listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j")
    private val space = dictionary.size + 1

    /** One step per winning class, with its probability; the rest of each row shares what is left. */
    private fun recognized(winners: List<Int>, probabilities: List<Float>): Recognized {
        val classes = dictionary.size + 2
        val data = FloatArray(winners.size * classes)
        winners.forEachIndexed { step, winner ->
            val rest = (1 - probabilities[step]) / (classes - 1)
            for (c in 0 until classes) data[step * classes + c] = if (c == winner) probabilities[step] else rest
        }
        return Recognized(winners.size, classes, data)
    }

    @Test fun decodeMergesRepeatsDropsBlanksAndTrimsSpaces() {
        val read = TextRecognition.decode(
            recognized(listOf(0, 5, 5, 0, 5, 7, space), listOf(0.99f, 0.8f, 0.8f, 0.97f, 0.7f, 0.6f, 0.95f)),
            dictionary,
        )
        assertNotNull(read)
        assertEquals("eeg", read.first)
        assertEquals((0.8 + 0.7 + 0.6) / 3, read.second, 1e-6)
    }

    @Test fun decodeKeepsInnerSpaces() {
        val read = TextRecognition.decode(recognized(listOf(1, space, 2), listOf(0.9f, 0.9f, 0.9f)), dictionary)
        assertEquals("a b", read?.first)
    }

    @Test fun decodeOfBlanksOnlyIsNull() {
        assertNull(TextRecognition.decode(recognized(listOf(0, 0, 0, 0), listOf(0.9f, 0.9f, 0.9f, 0.9f)), dictionary))
        assertNull(TextRecognition.decode(recognized(listOf(0, space, 0), listOf(0.9f, 0.9f, 0.9f)), dictionary))
    }

    private fun page(width: Int, height: Int, argb: Int = 0xFFFFFFFF.toInt()) = PageImage(width, height, IntArray(width * height) { argb })

    @Test fun inputKeepsTheAspectOfALongLine() {
        val input = TextRecognition.input(page(640, 200), TextRegion(320.0, 100.0, 480.0, 48.0, 0.0, 0.9))
        assertNotNull(input)
        assertEquals(480, input.width)
        assertEquals(3 * 48 * 480, input.data.size)
        // White: (1 − 0.5) / 0.5 everywhere.
        assertTrue(input.data.all { kotlin.math.abs(it - 1f) < 1e-5f })
    }

    @Test fun inputOfAShortZoneIsPaddedTo320WithZeros() {
        val input = TextRecognition.input(page(400, 200), TextRegion(200.0, 100.0, 100.0, 50.0, 0.0, 0.9))
        assertNotNull(input)
        assertEquals(320, input.width)
        assertEquals(3 * 48 * 320, input.data.size)
        val plane = 48 * 320
        for (ch in 0..2) for (y in 0 until 48) {
            for (x in 0 until 96) assertEquals(1f, input.data[ch * plane + y * 320 + x], 1e-5f)
            for (x in 96 until 320) assertEquals(0f, input.data[ch * plane + y * 320 + x])
        }
    }

    @Test fun inputChannelsAreBlueGreenRed() {
        val input = TextRecognition.input(page(400, 200, 0xFF0000FF.toInt()), TextRegion(200.0, 100.0, 480.0, 48.0, 0.0, 0.9))!!
        val plane = 48 * 480
        assertEquals(1f, input.data[0], 1e-5f)
        assertEquals(-1f, input.data[plane], 1e-5f)
        assertEquals(-1f, input.data[2 * plane], 1e-5f)
    }

    @Test fun inputFollowsTheTurnOfTheZone() {
        // A dark bar 40 px long, turned by 90°: sampled along the zone, it fills the line.
        val w = 200; val h = 200
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        for (y in 56 until 144) for (x in 94 until 106) pixels[y * w + x] = 0xFF000000.toInt()
        val input = TextRecognition.input(PageImage(w, h, pixels), TextRegion(100.0, 100.0, 80.0, 8.0, Math.PI / 2, 0.9))!!
        assertEquals(480, input.width)
        assertTrue(input.data.take(480 * 48).all { it < -0.9f }, "dark along the whole line")
    }

    @Test fun verticalZoneIsNotRead() {
        assertNull(TextRecognition.input(page(400, 200), TextRegion(200.0, 100.0, 20.0, 60.0, 0.0, 0.9)))
    }
}
