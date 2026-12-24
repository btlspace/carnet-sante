package fr.carnetsante.core

import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.*

class ScanPdfTest {
    private fun photo(width: Int, height: Int): CardPdf.Photo {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics(); g.color = java.awt.Color.WHITE; g.fillRect(0, 0, width, height); g.dispose()
        val jpeg = ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
        return CardPdf.Photo(jpeg, width, height, false)
    }

    @Test fun onePagePerPhoto() {
        val pdf = ScanPdf.build(listOf(photo(1500, 2000), photo(2000, 1500), photo(800, 800)))
        val text = pdf.toString(Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue("/Count 3" in text)
        assertEquals(3, Regex("/MediaBox").findAll(text).count())
        assertEquals("/MediaBox [0 0 631.5 842]", Regex("/MediaBox \\[[^]]*]").find(text)!!.value)
        assertTrue("/MediaBox [0 0 842 631.5]" in text)
        assertTrue("/MediaBox [0 0 842 842]" in text)
        assertEquals(3, Regex("/Filter /DCTDecode").findAll(text).count())
        assertTrue(text.endsWith("%%EOF\n"))
        // Every xref offset points at its object.
        val xref = text.substringAfter("xref\n").lines().drop(2).takeWhile { it.endsWith(" n ") }
        assertEquals(11, xref.size)
        xref.forEachIndexed { i, line -> assertTrue(text.startsWith("${i + 1} 0 obj", line.take(10).toInt()), "object ${i + 1}") }
        val start = text.substringAfter("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("xref", start))
    }

    @Test fun oneToTenPages() {
        val small = photo(20, 30)
        for (count in listOf(0, 11)) {
            val e = assertFailsWith<IllegalArgumentException> { ScanPdf.build(List(count) { small }) }
            assertEquals("Une à dix pages sont attendues.", e.message)
        }
        assertTrue(ScanPdf.build(List(ScanPdf.MAX_PAGES) { small }).toString(Charsets.ISO_8859_1).contains("/Count 10"))
    }
}
