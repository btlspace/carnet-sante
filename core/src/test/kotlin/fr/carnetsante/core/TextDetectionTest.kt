package fr.carnetsante.core

import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tan
import kotlin.test.*

class TextDetectionTest {
    private fun page(width: Int, height: Int, argb: Int = 0xFFFFFFFF.toInt()) = PageImage(width, height, IntArray(width * height) { argb })

    @Test fun inputIsScaledToMultiplesOf32() {
        val input = TextDetection.input(page(1414, 2000))
        assertEquals(1280, input.height)
        assertEquals(896, input.width)
        assertEquals(3 * 1280 * 896, input.data.size)
        assertEquals((1 - 0.485f) / 0.229f, input.data[0], 1e-4f)
        assertEquals((1 - 0.456f) / 0.224f, input.data[1280 * 896], 1e-4f)
        assertEquals((1 - 0.406f) / 0.225f, input.data[2 * 1280 * 896], 1e-4f)
    }

    @Test fun smallImagesAreNotEnlarged() {
        val input = TextDetection.input(page(100, 10))
        assertEquals(96, input.width)
        assertEquals(32, input.height)
    }

    @Test fun channelsAreBlueGreenRed() {
        // Pure blue: the first channel is full, the others empty.
        val input = TextDetection.input(page(64, 64, 0xFF0000FF.toInt()))
        val plane = 64 * 64
        assertEquals((1 - 0.485f) / 0.229f, input.data[0], 1e-4f)
        assertEquals((0 - 0.456f) / 0.224f, input.data[plane], 1e-4f)
        assertEquals((0 - 0.406f) / 0.225f, input.data[2 * plane], 1e-4f)
    }

    private fun map(width: Int, height: Int, fill: (FloatArray) -> Unit) = FloatArray(width * height).also(fill)

    private fun band(map: FloatArray, width: Int, x0: Int, x1: Int, y0: Int, y1: Int, p: Float) {
        for (y in y0 until y1) for (x in x0 until x1) map[y * width + x] = p
    }

    @Test fun twoHorizontalBandsGiveTwoRegionsTopFirst() {
        val w = 320; val h = 160
        val probs = map(w, h) { band(it, w, 40, 280, 100, 116, 0.9f); band(it, w, 40, 280, 30, 46, 0.9f) }
        val image = page(w * 2, h * 2)
        val regions = TextDetection.regions(probs, h, w, image)
        assertEquals(2, regions.size)
        val (top, bottom) = regions
        assertTrue(top.cy < bottom.cy)
        assertEquals(76.0, top.cy, 1.0) // band 30..46 on the map, ×2 on the page
        regions.forEach { r ->
            assertEquals(0.0, r.angle, 0.01)
            assertTrue(r.width > 240 * 2, "wider than the band: ${r.width}")
            assertTrue(r.height > 16 * 2, "taller than the band: ${r.height}")
            assertEquals(320.0, r.cx, 1.0)
            assertEquals(0.9, r.score, 1e-3)
        }
    }

    @Test fun regionsOnOneLineGoLeftToRight() {
        val w = 320; val h = 100
        val probs = map(w, h) { band(it, w, 200, 300, 41, 57, 0.9f); band(it, w, 20, 120, 40, 56, 0.9f) }
        val regions = TextDetection.regions(probs, h, w, page(w, h))
        assertEquals(2, regions.size)
        assertTrue(regions[0].cx < regions[1].cx)
    }

    @Test fun tiltedBandGivesItsAngle() {
        val w = 400; val h = 200
        val slope = tan(2 * PI / 180)
        val probs = map(w, h) { m ->
            for (x in 40 until 360) {
                val yc = 100 + (x - 200) * slope
                for (y in (yc - 8).roundToInt() until (yc + 8).roundToInt()) m[y * w + x] = 0.9f
            }
        }
        val region = TextDetection.regions(probs, h, w, page(w, h)).single()
        assertEquals(2.0, abs(region.angle) * 180 / PI, 0.3)
        assertTrue(region.angle > 0, "y grows downwards: the band goes down to the right")
    }

    @Test fun uprightNarrowBlobStaysUpright() {
        // A lone digit: 6 wide, 10 tall on the map. It must not be turned by 90°.
        val w = 64; val h = 64
        val probs = map(w, h) { band(it, w, 20, 26, 20, 30, 0.9f) }
        val region = TextDetection.regions(probs, h, w, page(w, h)).single()
        assertEquals(0.0, region.angle, 1e-9)
        val grow = 6 * 10 * 1.4 / (2 * (6 + 10))
        assertEquals(6 + 2 * grow, region.width, 1e-6) // width along x
        assertEquals(10 + 2 * grow, region.height, 1e-6)
        assertEquals(23.0, region.cx, 1e-6)
        assertEquals(25.0, region.cy, 1e-6)
    }

    @Test fun nearSquareAsymmetricBlobIsAxisAligned() {
        // An 8×7 block with a 3×3 knob at its bottom right: PCA alone would tilt it by about 45°.
        val w = 64; val h = 64
        val probs = map(w, h) { band(it, w, 10, 18, 10, 17, 0.9f); band(it, w, 18, 21, 17, 20, 0.9f) }
        val region = TextDetection.regions(probs, h, w, page(w, h)).single()
        assertEquals(0.0, region.angle, 1e-9)
        assertEquals(15.5, region.cx, 1e-6) // x 10..21
        assertEquals(15.0, region.cy, 1e-6) // y 10..20
        assertTrue(region.width > region.height)
    }

    @Test fun elongatedVerticalBandStaysSideways() {
        // Text running down the page (a page turned sideways): the box follows it.
        val w = 100; val h = 300
        val probs = map(w, h) { band(it, w, 30, 46, 20, 260, 0.9f) }
        val region = TextDetection.regions(probs, h, w, page(w, h)).single()
        assertEquals(90.0, abs(region.angle) * 180 / PI, 0.5)
        assertTrue(region.width > 240, "width runs along the band: ${region.width}")
        assertTrue(region.height in 16.0..60.0, "height across the band: ${region.height}")
    }

    @Test fun faintBandIsDropped() {
        val w = 320; val h = 100
        val probs = map(w, h) { band(it, w, 40, 280, 40, 56, 0.3f) }
        assertTrue(TextDetection.regions(probs, h, w, page(w, h)).isEmpty())
    }

    @Test fun twoPixelSpeckIsDropped() {
        val w = 64; val h = 64
        val probs = map(w, h) { band(it, w, 30, 32, 30, 31, 0.9f) }
        assertTrue(TextDetection.regions(probs, h, w, page(w, h)).isEmpty())
    }
}
