package fr.carnetsante

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.core.*
import fr.carnetsante.ocr.Ocr
import fr.carnetsante.ocr.OnnxOcrEngine
import fr.carnetsante.ocr.PdfPages
import fr.carnetsante.storage.Documents
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** The reading on the phone, from a page drawn here (a fictive lab report, as core's TestPages) to the proposal. */
@RunWith(AndroidJUnit4::class)
class DocumentScanTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun aDrawnLabReportIsReadInMemory() {
        val before = files()
        val page = labReport()
        val photo = try { Documents.jpeg(page, card = false) } finally { page.recycle() }
        val pdf = ScanPdf.build(listOf(photo))
        assertTrue(Ocr.available(context))
        val lines = PdfPages(pdf).use { pages ->
            assertEquals(1, pages.count)
            val image = pages.render(0)
            assertEquals(2000, maxOf(image.width, image.height))
            OnnxOcrEngine(context).use { engine -> PageReader.read(image, 1, engine, Ocr.dictionary(context)) }
        }
        assertEquals(before, files())
        val proposal = DocumentReader.read(ReadDocument(1, lines), Snapshot(), "p", LocalDate.of(2026, 12, 24))
        assertEquals(ReadKind.LAB, proposal.kind)
        val ferritin = proposal.results.map { it.value }.single { it.name == "Ferritine" }
        assertEquals("318", ferritin.value)
        assertEquals("µg/L", ferritin.unit)
    }

    @Test fun aCheckThatThrowsStopsTheReading() {
        val page = labReport()
        val pdf = try { ScanPdf.build(listOf(Documents.jpeg(page, card = false))) } finally { page.recycle() }
        val image = PdfPages(pdf).use { it.render(0) }
        val engine = OnnxOcrEngine(context)
        try {
            var checks = 0
            assertThrows(Stopped::class.java) { PageReader.read(image, 1, engine, Ocr.dictionary(context)) { checks++; throw Stopped() } }
            assertEquals(1, checks)
        } finally { engine.close() }
    }

    @Test fun aLargePhotoIsBroughtToTwoThousandPixels() {
        val big = Bitmap.createBitmap(8000, 6000, Bitmap.Config.ARGB_8888)
        val photo = try { Documents.jpeg(big, card = false) } finally { big.recycle() }
        assertEquals(2000, maxOf(photo.width, photo.height))
    }

    @Test fun elevenPhotosAreNotRead() {
        val application = context.applicationContext as Application
        var vm: CarnetViewModel? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            vm = CarnetViewModel(application).also { model ->
                model.scanPhotos(List(11) { Uri.parse("content://fr.carnetsante.test/photo$it") })
            }
        }
        val state = vm!!.ui.value
        assertEquals("10 pages au plus.", state.message)
        assertNull(state.scan)
        assertNull(state.read)
    }

    private class Stopped : RuntimeException()

    /** Every file of the app's cache and files, to see that the reading writes none. */
    private fun files(): Set<String> = listOf(context.cacheDir, context.filesDir).flatMap { root ->
        root.walkTopDown().filter(File::isFile).map { it.path }.toList()
    }.toSet()

    /** The lines of core's TestPages report, on a 1414 × 2000 page: black sans serif on white, each result in four columns. */
    private fun labReport(): Bitmap {
        val bitmap = Bitmap.createBitmap(1414, 2000, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 29f; typeface = Typeface.SANS_SERIF }
        val columns = floatArrayOf(137f, 598f, 838f, 1060f)
        var y = 171f
        for (line in listOf("LABORATOIRE DU PARC", "Prélèvement du 12/11/2026")) { canvas.drawText(line, columns[0], y, paint); y += 68f }
        y += 103f
        for (row in listOf(listOf("Ferritine", "318", "µg/L", "30 - 400"), listOf("Hémoglobine", "14,2", "g/dL", "13,0 - 17,0"), listOf("CRP", "< 0,5", "mg/L", "< 5,0"))) {
            row.forEachIndexed { i, cell -> canvas.drawText(cell, columns[i], y, paint) }
            y += 68f
        }
        return bitmap
    }
}
