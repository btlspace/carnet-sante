package fr.carnetsante.core

import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * The hand-written PDF structure shared by [CardPdf] and [ScanPdf]: header, numbered objects (1, 2, … in the order
 * of [obj]), content streams, JPEG image XObjects copied as they are (DCTDecode), then the xref table and trailer
 * (object 1 is the catalog). Each caller formats its own numbers.
 */
internal class PdfWriter {
    private val out = ByteArrayOutputStream()
    private val offsets = mutableListOf<Int>()

    init { ascii("%PDF-1.4\n%âãÏÓ\n") }

    fun ascii(text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))

    fun bytes(data: ByteArray) = out.write(data)

    /** The next object, numbered from 1 in the order of the calls. */
    fun obj(body: () -> Unit) { offsets += out.size(); ascii("${offsets.size} 0 obj\n"); body(); ascii("\nendobj\n") }

    fun stream(content: ByteArray) = obj { ascii("<< /Length ${content.size} >>\nstream\n"); bytes(content); ascii("\nendstream") }

    fun image(photo: CardPdf.Photo) = obj {
        ascii("<< /Type /XObject /Subtype /Image /Width ${photo.width} /Height ${photo.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${photo.jpeg.size} >>\nstream\n")
        bytes(photo.jpeg); ascii("\nendstream")
    }

    /** The xref table and trailer; the writer is done. */
    fun finish(): ByteArray {
        val xref = out.size()
        ascii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { ascii(String.format(Locale.ROOT, "%010d 00000 n \n", it)) }
        ascii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }

    companion object {
        /** Each photo must be 1 to 10000 pixels a side and start like a JPEG (FF D8): « Photo invalide. » otherwise. */
        fun checkPhotos(photos: List<CardPdf.Photo>) = photos.forEach { p ->
            require(p.width in 1..10000 && p.height in 1..10000) { "Photo invalide." }
            require(p.jpeg.size >= 4 && p.jpeg[0] == 0xFF.toByte() && p.jpeg[1] == 0xD8.toByte()) { "Photo invalide." }
        }
    }
}
