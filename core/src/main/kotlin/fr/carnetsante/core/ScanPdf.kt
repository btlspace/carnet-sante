package fr.carnetsante.core

import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * The photos of a paper document made into a PDF, one photo per page, the page in the proportions of the photo
 * (long side 842 pt, the height of an A4 page), with no margin and no title. Written like [CardPdf.build]: the JPEGs
 * go in as they are (DCTDecode).
 */
object ScanPdf {
    const val MAX_PAGES = 10
    private const val LONG_SIDE = 842f

    /** Une photo par page, la page aux proportions de la photo (grand côté 842 pt), sans marge ni titre. */
    fun build(photos: List<CardPdf.Photo>): ByteArray {
        require(photos.size in 1..MAX_PAGES) { "Une à dix pages sont attendues." }
        photos.forEach { p ->
            require(p.width in 1..10000 && p.height in 1..10000) { "Photo invalide." }
            require(p.jpeg.size >= 4 && p.jpeg[0] == 0xFF.toByte() && p.jpeg[1] == 0xD8.toByte()) { "Photo invalide." }
        }
        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun ascii(text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))
        fun obj(body: () -> Unit) { offsets += out.size(); ascii("${offsets.size} 0 obj\n"); body(); ascii("\nendobj\n") }
        ascii("%PDF-1.4\n%âãÏÓ\n")
        // Objects: 1 catalog, 2 pages, then for page i: 3 + 3i page, 4 + 3i content, 5 + 3i image.
        val kids = photos.indices.joinToString(" ") { "${3 + 3 * it} 0 R" }
        obj { ascii("<< /Type /Catalog /Pages 2 0 R >>") }
        obj { ascii("<< /Type /Pages /Kids [$kids] /Count ${photos.size} >>") }
        photos.forEachIndexed { i, p ->
            val scale = LONG_SIDE / maxOf(p.width, p.height)
            val w = n(p.width * scale); val h = n(p.height * scale)
            val content = "q $w 0 0 $h 0 0 cm /Im0 Do Q\n".toByteArray(Charsets.ISO_8859_1)
            obj { ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Contents ${4 + 3 * i} 0 R /Resources << /XObject << /Im0 ${5 + 3 * i} 0 R >> >> >>") }
            obj { ascii("<< /Length ${content.size} >>\nstream\n"); out.write(content); ascii("\nendstream") }
            obj {
                ascii("<< /Type /XObject /Subtype /Image /Width ${p.width} /Height ${p.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${p.jpeg.size} >>\nstream\n")
                out.write(p.jpeg); ascii("\nendstream")
            }
        }
        val xref = out.size()
        ascii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { ascii(String.format(Locale.ROOT, "%010d 00000 n \n", it)) }
        ascii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    /** Two decimals at most, without trailing zeros: 631.5, 842. */
    private fun n(value: Float) = String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
}
