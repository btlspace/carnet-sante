package fr.carnetsante.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Zone de texte tournée, en pixels de l'image de page : centre, largeur le long du texte, hauteur, angle en radians.
 * The angle is measured in image coordinates (y grows downwards): a positive angle goes down to the right.
 */
data class TextRegion(val cx: Double, val cy: Double, val width: Double, val height: Double, val angle: Double, val score: Double)

/**
 * The text-detection step of PP-OCR (a DB model): [input] prepares the page for the model, [regions] turns its
 * probability map into rotated boxes, one per line or word of text.
 */
object TextDetection {
    const val LONG_SIDE = 1280
    private const val THRESHOLD = 0.2f
    private const val MIN_SCORE = 0.45
    private const val MAX_REGIONS = 3000
    private const val MIN_SIDE = 3.0
    private const val UNCLIP = 1.4
    /** Long side over short side of the pushed-out box under which a component is boxed upright (angle 0). */
    private const val MIN_ELONGATION = 1.5
    private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    class Input(val data: FloatArray, val height: Int, val width: Int)

    /**
     * The page shrunk so that its long side is at most [LONG_SIDE] (never enlarged), each side rounded to the nearest
     * multiple of 32 (32 at least), bilinear; planes B, G, R normalised by (v / 255 − mean) / std.
     */
    fun input(image: PageImage): Input {
        val scale = min(1.0, LONG_SIDE.toDouble() / max(image.width, image.height))
        val width = side(image.width * scale)
        val height = side(image.height * scale)
        val plane = width * height
        val data = FloatArray(3 * plane)
        val sx = image.width.toDouble() / width
        val sy = image.height.toDouble() / height
        val px = image.pixels
        for (y in 0 until height) {
            val fy = ((y + 0.5) * sy - 0.5).coerceIn(0.0, image.height - 1.0)
            val y0 = floor(fy).toInt(); val y1 = min(y0 + 1, image.height - 1); val wy = (fy - y0).toFloat()
            for (x in 0 until width) {
                val fx = ((x + 0.5) * sx - 0.5).coerceIn(0.0, image.width - 1.0)
                val x0 = floor(fx).toInt(); val x1 = min(x0 + 1, image.width - 1); val wx = (fx - x0).toFloat()
                val a = px[y0 * image.width + x0]; val b = px[y0 * image.width + x1]
                val c = px[y1 * image.width + x0]; val d = px[y1 * image.width + x1]
                val i = y * width + x
                // Channel 0 is blue (shift 0), 1 green (8), 2 red (16).
                for (ch in 0..2) {
                    val shift = 8 * ch
                    val top = ((a shr shift) and 0xFF) * (1 - wx) + ((b shr shift) and 0xFF) * wx
                    val bottom = ((c shr shift) and 0xFF) * (1 - wx) + ((d shr shift) and 0xFF) * wx
                    val v = top * (1 - wy) + bottom * wy
                    data[ch * plane + i] = (v / 255f - MEAN[ch]) / STD[ch]
                }
            }
        }
        return Input(data, height, width)
    }

    private fun side(value: Double) = max(32, (value / 32).roundToInt() * 32)

    /**
     * The text regions of the model's map ([height] × [width] probabilities), in pixels of [image]: the map cut at 0.2,
     * connected components (8 neighbours, 3000 at most), each one boxed by the rotated rectangle along its principal
     * axis, or upright (angle 0) when that box, pushed out, is less than 1.5 times as long as it is high; dropped when its mean probability is under 0.45 or its short side under 3 map pixels; each side pushed out
     * by area × 1.4 / perimeter; sorted top to bottom, then left to right within a line.
     */
    fun regions(probabilities: FloatArray, height: Int, width: Int, image: PageImage): List<TextRegion> {
        require(probabilities.size == width * height) { "Carte invalide." }
        val size = width * height
        val seen = BooleanArray(size)
        val stack = IntArray(size)
        val members = IntArray(size)
        val found = mutableListOf<TextRegion>()
        val sx = image.width.toDouble() / width
        val sy = image.height.toDouble() / height
        var components = 0
        for (start in 0 until size) {
            if (seen[start] || probabilities[start] <= THRESHOLD) continue
            if (components == MAX_REGIONS) break
            components++
            // Flood fill (8 neighbours) with an explicit stack.
            var top = 0; var count = 0
            stack[top++] = start; seen[start] = true
            while (top > 0) {
                val p = stack[--top]
                members[count++] = p
                val x = p % width; val y = p / width
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = x + dx; val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue
                    val q = ny * width + nx
                    if (!seen[q] && probabilities[q] > THRESHOLD) { seen[q] = true; stack[top++] = q }
                }
            }
            box(probabilities, width, members, count, sx, sy)?.let { found += it }
        }
        return readingOrder(found)
    }

    /** The rotated rectangle of one component, or null when it is too faint or too thin. */
    private fun box(probabilities: FloatArray, width: Int, members: IntArray, count: Int, sx: Double, sy: Double): TextRegion? {
        var sum = 0.0; var mx = 0.0; var my = 0.0
        for (k in 0 until count) {
            val p = members[k]
            sum += probabilities[p]; mx += p % width + 0.5; my += p / width + 0.5
        }
        val score = sum / count
        if (score < MIN_SCORE) return null
        mx /= count; my /= count
        var cxx = 0.0; var cyy = 0.0; var cxy = 0.0
        for (k in 0 until count) {
            val p = members[k]
            val dx = p % width + 0.5 - mx; val dy = p / width + 0.5 - my
            cxx += dx * dx; cyy += dy * dy; cxy += dx * dy
        }
        val angle = 0.5 * atan2(2 * cxy, cxx - cyy)
        var frame = Frame(members, count, width, mx, my, cos(angle), sin(angle))
        // A short component (a digit, a short token) has no reliable principal axis: PCA would turn an upright 6 × 10
        // blob by 90°, a near-square one by about 45°. Box it upright instead; only elongated components keep the axis.
        if (max(frame.gw, frame.gh) / min(frame.gw, frame.gh) < MIN_ELONGATION) frame = Frame(members, count, width, mx, my, 1.0, 0.0)
        val ux = frame.ux; val uy = frame.uy
        val minU = frame.minU; val maxU = frame.maxU; val minV = frame.minV; val maxV = frame.maxV
        if (min(frame.w, frame.h) < MIN_SIDE) return null
        val gw = frame.gw; val gh = frame.gh
        val cu = (minU + maxU) / 2; val cv = (minV + maxV) / 2
        val cx = mx + cu * ux - cv * uy
        val cy = my + cu * uy + cv * ux
        // Back to page pixels; the two scales differ only by the rounding to multiples of 32.
        val alongX = gw * ux * sx; val alongY = gw * uy * sy
        val acrossX = -gh * uy * sx; val acrossY = gh * ux * sy
        return TextRegion(cx * sx, cy * sy, hypot(alongX, alongY), hypot(acrossX, acrossY), atan2(alongY, alongX), score)
    }

    /**
     * The extents of a component's pixels (unit squares) along the axis ([ux], [uy]) and across it, around its centre
     * ([mx], [my]): [w] × [h], and [gw] × [gh] once each side is pushed out by area × 1.4 / perimeter.
     */
    private class Frame(members: IntArray, count: Int, width: Int, mx: Double, my: Double, val ux: Double, val uy: Double) {
        var minU = Double.MAX_VALUE; var maxU = -Double.MAX_VALUE; var minV = Double.MAX_VALUE; var maxV = -Double.MAX_VALUE
        val w: Double; val h: Double; val gw: Double; val gh: Double
        init {
            for (k in 0 until count) {
                val p = members[k]
                val dx = p % width + 0.5 - mx; val dy = p / width + 0.5 - my
                val u = dx * ux + dy * uy; val v = -dx * uy + dy * ux
                minU = min(minU, u); maxU = max(maxU, u); minV = min(minV, v); maxV = max(maxV, v)
            }
            // Each pixel is a unit square: its half extent along either axis is (|cos| + |sin|) / 2.
            val half = (abs(ux) + abs(uy)) / 2
            w = maxU - minU + 2 * half
            h = maxV - minV + 2 * half
            val grow = w * h * UNCLIP / (2 * (w + h))
            gw = w + 2 * grow; gh = h + 2 * grow
        }
    }

    /** Top to bottom; regions whose centres lie within half a line height of a line's first region go left to right. */
    private fun readingOrder(regions: List<TextRegion>): List<TextRegion> {
        val byTop = regions.sortedWith(compareBy({ it.cy }, { it.cx }))
        val ordered = ArrayList<TextRegion>(byTop.size)
        var i = 0
        while (i < byTop.size) {
            val first = byTop[i]
            var j = i + 1
            while (j < byTop.size && byTop[j].cy - first.cy < first.height / 2) j++
            byTop.subList(i, j).sortedBy { it.cx }.let { ordered += it }
            i = j
        }
        return ordered
    }
}
