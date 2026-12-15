package fr.carnetsante.core

import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.*

class CardPdfTest {
    private fun jpeg(width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics(); g.color = java.awt.Color(11, 107, 88); g.fillRect(0, 0, width, height); g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    @Test fun twoCardPhotosMakeOnePdf() {
        val recto = jpeg(856, 540); val verso = jpeg(856, 540)
        val pdf = CardPdf.build(listOf(CardPdf.Photo(recto, 856, 540, true), CardPdf.Photo(verso, 856, 540, true)), "Carte Vitale – Camille Martin")
        checkPdf(pdf)
        val text = pdf.toString(Charsets.ISO_8859_1)
        assertTrue(text.endsWith("%%EOF\n"))
        assertEquals(2, Regex("/Filter /DCTDecode").findAll(text).count())
        assertTrue("(Carte Vitale \u0096 Camille Martin) Tj" in text, "the en dash is WinAnsi 0x96")
        assertTrue(pdf.size < recto.size + verso.size + 2000, "the JPEGs go in as they are")
        // Every xref offset points at its object.
        val xref = text.substringAfter("xref\n").lines().drop(2).takeWhile { it.endsWith(" n ") }
        xref.forEachIndexed { i, line -> assertTrue(text.startsWith("${i + 1} 0 obj", line.take(10).toInt()), "object ${i + 1}") }
        val start = text.substringAfter("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("xref", start))
    }

    @Test fun cardsAreDrawnAtRealSize() {
        val places = CardPdf.layout(listOf(CardPdf.Photo(jpeg(10, 6), 10, 6, true), CardPdf.Photo(jpeg(10, 6), 10, 6, true)))
        places.forEach { (_, _, w, h) -> assertEquals(242.65f, w, 0.05f); assertEquals(153.0f, h, 0.1f) }
        assertTrue(places[0][1] > places[1][1], "recto above verso")
    }

    @Test fun otherPhotosFitThePage() {
        val places = CardPdf.layout(listOf(CardPdf.Photo(jpeg(10, 30), 3000, 4000, false)))
        val (x, y, w, h) = places.single()
        assertTrue(x >= 40f && x + w <= 555.01f && y >= 39.99f && y + h <= 842f)
        assertEquals(3000f / 4000f, w / h, 0.001f)
    }

    @Test fun badInputIsRefused() {
        assertFailsWith<IllegalArgumentException> { CardPdf.build(emptyList(), "x") }
        assertFailsWith<IllegalArgumentException> { CardPdf.build(listOf(CardPdf.Photo("nope".toByteArray(), 1, 1, true)), "x") }
        assertEquals("a\\(b\\) ?", CardPdf.escape("a(b) ☃"))
    }
}
