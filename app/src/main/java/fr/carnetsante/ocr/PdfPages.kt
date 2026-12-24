package fr.carnetsante.ocr

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import fr.carnetsante.core.Box
import fr.carnetsante.core.PageImage
import kotlin.math.roundToInt

/**
 * A PDF opened in memory for Android's PDF reader: its bytes are copied into an anonymous memory file ([Os.memfd_create]),
 * never into a file of the cache, and the copy goes with [close]. One page is rendered at a time (the reader allows no
 * more), on a white background.
 */
class PdfPages(bytes: ByteArray) : AutoCloseable {
    private val renderer: PdfRenderer
    val count: Int

    init {
        val memory = Os.memfd_create("document", 0)
        val descriptor = try {
            var written = 0
            while (written < bytes.size) written += Os.write(memory, bytes, written, bytes.size - written)
            Os.lseek(memory, 0L, OsConstants.SEEK_SET)
            ParcelFileDescriptor.dup(memory)
        } finally { Os.close(memory) }
        // The reader owns the descriptor from here and closes it with itself; a refused PDF closes it at once.
        renderer = try { PdfRenderer(descriptor) } catch (e: Exception) { runCatching { descriptor.close() }; throw e }
        count = renderer.pageCount
    }

    /** Page [index] (from 0), its long side [longSide] pixels, as the pixels the reading takes. */
    fun render(index: Int, longSide: Int = 2000): PageImage {
        val bitmap = bitmap(index, longSide)
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return PageImage(bitmap.width, bitmap.height, pixels)
        } finally { bitmap.eraseColor(Color.WHITE); bitmap.recycle() }
    }

    /**
     * The strip of page [index] that holds [box], at the page's full width, widened above and below by [margin] times the
     * height of the box (1.0: one line more on each side), the page rendered with its long side [longSide] pixels.
     */
    fun crop(index: Int, box: Box, margin: Double, longSide: Int = 2000): Bitmap {
        val page = bitmap(index, longSide)
        val strip = try {
            val extra = box.height * margin
            val top = ((box.top - extra) * page.height).roundToInt().coerceIn(0, page.height - 1)
            val bottom = ((box.bottom + extra) * page.height).roundToInt().coerceIn(top + 1, page.height)
            Bitmap.createBitmap(page, 0, top, page.width, bottom - top)
        } catch (e: Throwable) { page.eraseColor(Color.WHITE); page.recycle(); throw e }
        // The whole page asked for is the page itself; otherwise its pixels are wiped before it is freed, as in render.
        if (strip !== page) { page.eraseColor(Color.WHITE); page.recycle() }
        return strip
    }

    override fun close() = renderer.close()

    private fun bitmap(index: Int, longSide: Int): Bitmap {
        require(index in 0 until count) { "Page introuvable." }
        renderer.openPage(index).use { page ->
            val scale = longSide.toDouble() / maxOf(page.width, page.height)
            val width = (page.width * scale).roundToInt().coerceAtLeast(1)
            val height = (page.height * scale).roundToInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            try { page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } catch (e: Throwable) { bitmap.recycle(); throw e }
            return bitmap
        }
    }
}
