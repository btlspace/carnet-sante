package fr.carnetsante.core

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
        PdfWriter.checkPhotos(photos)
        val pdf = PdfWriter()
        // Objects: 1 catalog, 2 pages, then for page i: 3 + 3i page, 4 + 3i content, 5 + 3i image.
        val kids = photos.indices.joinToString(" ") { "${3 + 3 * it} 0 R" }
        pdf.obj { pdf.ascii("<< /Type /Catalog /Pages 2 0 R >>") }
        pdf.obj { pdf.ascii("<< /Type /Pages /Kids [$kids] /Count ${photos.size} >>") }
        photos.forEachIndexed { i, p ->
            val scale = LONG_SIDE / maxOf(p.width, p.height)
            val w = n(p.width * scale); val h = n(p.height * scale)
            pdf.obj { pdf.ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Contents ${4 + 3 * i} 0 R /Resources << /XObject << /Im0 ${5 + 3 * i} 0 R >> >> >>") }
            pdf.stream("q $w 0 0 $h 0 0 cm /Im0 Do Q\n".toByteArray(Charsets.ISO_8859_1))
            pdf.image(p)
        }
        return pdf.finish()
    }

    /** Two decimals at most, without trailing zeros: 631.5, 842. */
    private fun n(value: Float) = String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
}
