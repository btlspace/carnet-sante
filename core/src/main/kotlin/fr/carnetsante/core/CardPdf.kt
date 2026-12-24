package fr.carnetsante.core

import java.nio.charset.Charset
import java.util.Locale

/**
 * One A4 page holding photos of a paper (mockup rule 39), written by hand so that the JPEGs go in as they are
 * (DCTDecode): a card of two photos weighs a few hundred kilobytes, not the megabytes of an uncompressed bitmap.
 *
 * A photo taken in the card frame ([Photo.card]) is drawn at the real size of a bank card (85,6 × 54 mm), recto above
 * verso, so that the page prints like a photocopy; any other photo is fitted to the width of the page, the photos
 * sharing its height. [title] (« Carte Vitale – Camille Martin ») heads the page, in Helvetica.
 */
object CardPdf {
    /** A baseline JPEG in RGB (Android's `Bitmap.compress` makes one) of [width] × [height] pixels. */
    class Photo(val jpeg: ByteArray, val width: Int, val height: Int, val card: Boolean)

    private const val PAGE_W = 595f
    private const val PAGE_H = 842f
    private const val MARGIN = 40f
    /** ISO/IEC 7810 ID-1 in points (1 mm = 72 / 25,4 pt). */
    const val CARD_W = 85.6f * 72f / 25.4f
    const val CARD_H = 53.98f * 72f / 25.4f

    fun build(photos: List<Photo>, title: String): ByteArray {
        require(photos.isNotEmpty() && photos.size <= 4) { "Une à quatre photos sont attendues." }
        PdfWriter.checkPhotos(photos)
        val places = layout(photos)
        val content = StringBuilder()
        val heading = title.trim()
        if (heading.isNotEmpty()) content.append("BT /F1 14 Tf ${n(MARGIN)} ${n(PAGE_H - MARGIN - 14)} Td (").append(escape(heading)).append(") Tj ET\n")
        places.forEachIndexed { i, (x, y, w, h) -> content.append("q ${n(w)} 0 0 ${n(h)} ${n(x)} ${n(y)} cm /Im$i Do Q\n") }
        val contentBytes = content.toString().toByteArray(Charsets.ISO_8859_1)

        val pdf = PdfWriter()
        val images = photos.indices.joinToString(" ") { "/Im$it ${5 + it} 0 R" }
        pdf.obj { pdf.ascii("<< /Type /Catalog /Pages 2 0 R >>") }
        pdf.obj { pdf.ascii("<< /Type /Pages /Kids [3 0 R] /Count 1 >>") }
        pdf.obj { pdf.ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(PAGE_W)} ${n(PAGE_H)}] /Contents 4 0 R /Resources << /Font << /F1 ${5 + photos.size} 0 R >> /XObject << $images >> >> >>") }
        pdf.stream(contentBytes)
        photos.forEach { pdf.image(it) }
        pdf.obj { pdf.ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>") }
        return pdf.finish()
    }

    /** Where each photo goes: x, y (bottom left, PDF points) and its drawn width and height. */
    internal fun layout(photos: List<Photo>): List<List<Float>> {
        val top = PAGE_H - MARGIN - 14 - 24f
        val gap = 24f
        if (photos.all { it.card }) {
            var y = top
            return photos.map { y -= CARD_H; listOf((PAGE_W - CARD_W) / 2, y, CARD_W, CARD_H).also { y -= gap } }
        }
        val width = PAGE_W - 2 * MARGIN
        val slot = (top - MARGIN - gap * (photos.size - 1)) / photos.size
        var y = top
        return photos.map { p ->
            val scale = minOf(width / p.width, slot / p.height)
            val w = p.width * scale; val h = p.height * scale
            y -= h
            listOf((PAGE_W - w) / 2, y, w, h).also { y -= gap }
        }
    }

    private fun n(value: Float) = String.format(Locale.ROOT, "%.2f", value)

    private val winAnsi: Charset = Charset.forName("windows-1252")
    /** [text] for a PDF string in WinAnsiEncoding: what it cannot hold becomes « ? », parentheses and backslashes escaped. */
    internal fun escape(text: String): String {
        val encoder = winAnsi.newEncoder()
        return text.map { c -> if (c.code >= 32 && encoder.canEncode(c)) c else '?' }.joinToString("").let { safe ->
            val bytes = safe.toByteArray(winAnsi)
            buildString { bytes.forEach { b -> val ch = (b.toInt() and 0xFF).toChar(); if (ch == '(' || ch == ')' || ch == '\\') append('\\'); append(ch) } }
        }
    }
}
