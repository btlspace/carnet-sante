package fr.carnetsante.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The text-recognition step of PP-OCR (a CTC model): [input] cuts one detected zone out of the page for the model,
 * [decode] turns its output into text and a confidence.
 */
object TextRecognition {
    const val HEIGHT = 48
    private const val MIN_WIDTH = 16
    private const val MAX_WIDTH = 3200
    /** The model's input is padded on the right to this width at least. */
    private const val PADDED_WIDTH = 320
    /** A zone this many times taller than wide holds vertical text, which the model does not read. */
    private const val VERTICAL = 1.5

    class Input(val data: FloatArray, val width: Int)

    /**
     * The rotated rectangle of [region], sampled (bilinear) to a height of 48 and a width of 48 × width / height,
     * bounded to 16..3200, padded on the right with zeros up to 320; planes B, G, R normalised by (v / 255 − 0.5) / 0.5.
     * Null pour une zone plus haute que large de moitié (texte vertical).
     */
    fun input(image: PageImage, region: TextRegion): Input? {
        if (region.width <= 0 || region.height <= 0 || region.height > VERTICAL * region.width) return null
        val sampled = (HEIGHT * region.width / region.height).roundToInt().coerceIn(MIN_WIDTH, MAX_WIDTH)
        val width = max(sampled, PADDED_WIDTH)
        val plane = HEIGHT * width
        val data = FloatArray(3 * plane)
        val ux = cos(region.angle); val uy = sin(region.angle)
        val px = image.pixels
        for (y in 0 until HEIGHT) {
            // Across the text, from the top edge of the zone to its bottom edge.
            val v = ((y + 0.5) / HEIGHT - 0.5) * region.height
            for (x in 0 until sampled) {
                val u = ((x + 0.5) / sampled - 0.5) * region.width
                // Page coordinates of the sample; pixel centres lie at k + 0.5.
                val fx = (region.cx + u * ux - v * uy - 0.5).coerceIn(0.0, image.width - 1.0)
                val fy = (region.cy + u * uy + v * ux - 0.5).coerceIn(0.0, image.height - 1.0)
                val x0 = floor(fx).toInt(); val x1 = min(x0 + 1, image.width - 1); val wx = (fx - x0).toFloat()
                val y0 = floor(fy).toInt(); val y1 = min(y0 + 1, image.height - 1); val wy = (fy - y0).toFloat()
                val a = px[y0 * image.width + x0]; val b = px[y0 * image.width + x1]
                val c = px[y1 * image.width + x0]; val d = px[y1 * image.width + x1]
                val i = y * width + x
                // Channel 0 is blue (shift 0), 1 green (8), 2 red (16).
                for (ch in 0..2) {
                    val shift = 8 * ch
                    val top = ((a shr shift) and 0xFF) * (1 - wx) + ((b shr shift) and 0xFF) * wx
                    val bottom = ((c shr shift) and 0xFF) * (1 - wx) + ((d shr shift) and 0xFF) * wx
                    val value = top * (1 - wy) + bottom * wy
                    data[ch * plane + i] = (value / 255f - 0.5f) / 0.5f
                }
            }
        }
        return Input(data, width)
    }

    /**
     * Texte et confiance, ou null si rien n'est lu. [dictionary] : les lignes de dict.txt.
     * Each step keeps its most likely class; neighbouring repeats merge (the first step of a run counts), class 0 (blank)
     * is dropped; class i is dictionary[i − 1] and class dictionary.size + 1 the space. The confidence is the mean
     * probability of the characters kept once the text is trimmed of its edge spaces.
     */
    fun decode(recognized: Recognized, dictionary: List<String>): Pair<String, Double>? {
        val chars = ArrayList<String>()
        val probabilities = ArrayList<Float>()
        var previous = -1
        for (step in 0 until recognized.steps) {
            val row = step * recognized.classes
            var best = 0
            for (c in 1 until recognized.classes) if (recognized.probabilities[row + c] > recognized.probabilities[row + best]) best = c
            if (best != previous && best != 0) {
                val char = when {
                    best <= dictionary.size -> dictionary[best - 1]
                    best == dictionary.size + 1 -> " "
                    else -> null
                }
                if (char != null) { chars += char; probabilities += recognized.probabilities[row + best] }
            }
            previous = best
        }
        var start = 0
        var end = chars.size
        while (start < end && chars[start].isBlank()) start++
        while (end > start && chars[end - 1].isBlank()) end--
        if (start == end) return null
        val text = chars.subList(start, end).joinToString("")
        val confidence = probabilities.subList(start, end).sumOf { it.toDouble() } / (end - start)
        return text to confidence
    }
}

/** One page read: detection, then recognition zone after zone. */
object PageReader {
    /**
     * Les lignes lues d'une page, numérotée [page] à partir de 1. [check] est appelé entre deux lignes et peut lever
     * pour arrêter. It is called before each zone is recognised, so an arrest costs at most one model run.
     * Each line's box is the upright rectangle that holds its rotated zone, in fractions of the page, bounded to 0..1.
     * A [sideways] page gives no line.
     */
    fun read(image: PageImage, page: Int, engine: OcrEngine, dictionary: List<String>, check: () -> Unit = {}): List<ReadLine> {
        val input = TextDetection.input(image)
        val map = engine.detect(input.data, input.height, input.width)
        val regions = TextDetection.regions(map, input.height, input.width, image)
        if (sideways(regions)) return emptyList()
        val lines = ArrayList<ReadLine>()
        for (region in regions) {
            check()
            val cut = TextRecognition.input(image, region) ?: continue
            val (text, confidence) = TextRecognition.decode(engine.recognize(cut.data, cut.width), dictionary) ?: continue
            lines += ReadLine(page, text, box(region, image), confidence)
        }
        return lines
    }

    /**
     * Vrai quand la page semble tournée d'un quart de tour : plus de la moitié des zones détectées sont plus hautes
     * que larges. "Taller than wide" is measured on the page, by the upright rectangle that holds the rotated zone:
     * an elongated zone whose text runs up or down (angle near ±π/2) counts, and so does a short zone boxed upright
     * (angle 0) whose height exceeds its width, as a word turned by 90° often is.
     */
    fun sideways(regions: List<TextRegion>): Boolean {
        val vertical = regions.count { r ->
            val c = abs(cos(r.angle)); val s = abs(sin(r.angle))
            r.width * s + r.height * c > r.width * c + r.height * s
        }
        return vertical * 2 > regions.size
    }

    private fun box(region: TextRegion, image: PageImage): Box {
        val c = abs(cos(region.angle)); val s = abs(sin(region.angle))
        val halfX = (region.width * c + region.height * s) / 2
        val halfY = (region.width * s + region.height * c) / 2
        fun fx(x: Double) = (x / image.width).coerceIn(0.0, 1.0)
        fun fy(y: Double) = (y / image.height).coerceIn(0.0, 1.0)
        return Box(fx(region.cx - halfX), fy(region.cy - halfY), fx(region.cx + halfX), fy(region.cy + halfY))
    }
}
