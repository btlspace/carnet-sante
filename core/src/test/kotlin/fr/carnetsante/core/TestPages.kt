package fr.carnetsante.core

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/** Pages drawn by the tests: fictive documents only, never real health data. */
object TestPages {
    const val WIDTH = 1654
    const val HEIGHT = 2339
    private const val FONT_SIZE = 34

    private val HEADER = listOf("LABORATOIRE DU PARC", "Prélèvement du 12/11/2026")
    private val ROWS = listOf(
        listOf("Ferritine", "318", "µg/L", "30 - 400"),
        listOf("Hémoglobine", "14,2", "g/dL", "13,0 - 17,0"),
        listOf("CRP", "< 0,5", "mg/L", "< 5,0"),
    )
    /** Left edge of each of the four columns, in pixels. */
    private val COLUMNS = intArrayOf(160, 700, 980, 1240)

    /**
     * A fictive lab report on a 1654 × 2339 page (A4 at 200 dpi): black SansSerif text, 34 px, on white, each result
     * in four separate columns. [degrees] turns the page clockwise about its centre; the image grows to hold the
     * whole turned page (a quarter turn gives a 2339 × 1654 image), the corners filled with white.
     */
    fun labReport(degrees: Double = 0.0): PageImage {
        System.setProperty("java.awt.headless", "true")
        val page = BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB)
        page.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            color = Color.WHITE
            fillRect(0, 0, WIDTH, HEIGHT)
            color = Color.BLACK
            font = Font(Font.SANS_SERIF, Font.PLAIN, FONT_SIZE)
            var y = 200
            for (line in HEADER) { drawString(line, COLUMNS[0], y); y += 80 }
            y += 120
            for (row in ROWS) {
                row.forEachIndexed { i, cell -> drawString(cell, COLUMNS[i], y) }
                y += 80
            }
            dispose()
        }
        return toPage(if (degrees == 0.0) page else turned(page, degrees))
    }

    private fun turned(page: BufferedImage, degrees: Double): BufferedImage {
        val radians = Math.toRadians(degrees)
        val c = abs(cos(radians)); val s = abs(sin(radians))
        val width = ceil(page.width * c + page.height * s - 1e-6).toInt()
        val height = ceil(page.width * s + page.height * c - 1e-6).toInt()
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            color = Color.WHITE
            fillRect(0, 0, width, height)
            translate(width / 2.0, height / 2.0)
            rotate(radians)
            translate(-page.width / 2.0, -page.height / 2.0)
            drawImage(page, 0, 0, null)
            dispose()
        }
        return out
    }

    private fun toPage(image: BufferedImage): PageImage {
        val pixels = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
        return PageImage(image.width, image.height, pixels)
    }
}
