package fr.carnetsante.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import fr.carnetsante.PdfBlock
import fr.carnetsante.SummaryDoc
import fr.carnetsante.core.*
import java.io.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

object Documents {
    suspend fun <T> withTemporaryPdf(context: Context, bytes: ByteArray, use: suspend (File) -> T): T {
        val file = File(context.cacheDir, "viewer/${newId()}.pdf")
        try {
            withContext(Dispatchers.IO) { file.parentFile!!.mkdirs(); file.writeBytes(bytes) }
            bytes.fill(0)
            return use(file)
        } finally {
            bytes.fill(0)
            withContext(NonCancellable + Dispatchers.IO) { file.delete() }
        }
    }
    fun read(context: Context, uri: Uri, limit: Int): ByteArray {
        require(uri.scheme == "content") { "Sélectionnez un fichier avec le sélecteur Android." }
        return context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) { val count = input.read(buffer); if (count < 0) break; require(out.size().toLong() + count <= limit) { "Fichier trop volumineux." }; out.write(buffer, 0, count) }
            out.toByteArray()
        } ?: throw IOException("Fichier inaccessible.")
    }
    /** Copies the picked file to [target] without holding it in memory; at most [limit] bytes, otherwise [target] is deleted. */
    fun copy(context: Context, uri: Uri, target: File, limit: Long) {
        require(uri.scheme == "content") { "Sélectionnez un fichier avec le sélecteur Android." }
        target.parentFile!!.mkdirs()
        try {
            (context.contentResolver.openInputStream(uri) ?: throw IOException("Fichier inaccessible.")).use { input ->
                FileOutputStream(target).use { out ->
                    val buffer = ByteArray(64 * 1024); var total = 0L
                    while (true) { val count = input.read(buffer); if (count < 0) break; total += count; require(total <= limit) { "Fichier trop volumineux." }; out.write(buffer, 0, count) }
                }
            }
        } catch (e: Exception) { target.delete(); throw e }
    }
    fun name(context: Context, uri: Uri): String = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.substringAfterLast('/')?.take(150) ?: "Document.pdf"
    /** Summary for the doctor ([SummaryDoc]). Journal notes stay out of it: they have their own export by period. */
    fun summaryPdf(state: Snapshot, selection: Selection): ByteArray = blocksPdf(SummaryDoc.blocks(state, selection, LocalDate.now()))
    /** Splits [line] into lines of at most [width] points, at spaces when possible; an empty paragraph stays as an empty line. */
    private fun wrap(line: String, paint: Paint, width: Float): List<String> {
        val result = mutableListOf<String>()
        line.split('\n').forEach { paragraph ->
            var rest = paragraph
            if (rest.isEmpty()) result += ""
            while (rest.isNotEmpty()) {
                val count = paint.breakText(rest, true, width, null).coerceAtLeast(1)
                val breakAt = if (count < rest.length) rest.lastIndexOf(' ', count).takeIf { it > 0 } ?: count else count
                result += rest.take(breakAt); rest = rest.drop(breakAt).trimStart()
            }
        }
        return result
    }
    /**
     * A4 pages (595 × 842, margins 40) of [blocks]: title 16 pt bold, headings 11 pt bold in the theme's green with 10 pt
     * above and a thin rule below, text 11 pt wrapped to 515 pt, rows with the label at x = 40 (170 pt) and the value at
     * x = 220 (335 pt). Baselines 17 pt apart; a new page when the next baseline would pass y = 790, and a heading is never
     * the last line of a page. Footer "Carnet Santé · n", as [textPdf].
     */
    fun blocksPdf(blocks: List<PdfBlock>): ByteArray {
        fun paint(size: Float, bold: Boolean = false, color: Int = Color.BLACK) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; if (bold) typeface = Typeface.DEFAULT_BOLD }
        val regular = paint(11f); val strong = paint(11f, bold = true); val muted = paint(11f, color = Color.rgb(0x5F, 0x63, 0x68))
        val title = paint(16f, bold = true); val heading = paint(11f, bold = true, color = Color.rgb(0x0B, 0x6B, 0x58))
        val rule = Paint().apply { color = Color.rgb(0xBD, 0xC1, 0xC6); strokeWidth = 0.5f }
        // One drawn line: the distance from the previous baseline, then (x, text, paint) to draw on its baseline.
        class Line(val advance: Float, val texts: List<Triple<Float, String, Paint>>, val heading: Boolean = false)
        val lines = blocks.flatMap { block ->
            when (block) {
                is PdfBlock.Title -> wrap(block.text, title, 515f).map { Line(22f, listOf(Triple(40f, it, title))) }
                is PdfBlock.Heading -> listOf(Line(27f, listOf(Triple(40f, block.text, heading)), heading = true))
                is PdfBlock.Text -> { val p = if (block.muted) muted else if (block.bold) strong else regular; wrap(block.text, p, 515f).map { Line(17f, listOf(Triple(40f, it, p))) } }
                is PdfBlock.Row -> {
                    val p = if (block.bold) strong else regular
                    val label = wrap(block.label, p, 170f); val value = wrap(block.value, p, 335f)
                    (0 until maxOf(label.size, value.size)).map { i -> Line(17f, listOfNotNull(label.getOrNull(i)?.let { Triple(40f, it, p) }, value.getOrNull(i)?.let { Triple(220f, it, p) })) }
                }
                PdfBlock.Space -> listOf(Line(9f, emptyList()))
            }
        }
        val document = PdfDocument()
        return try {
            var page: PdfDocument.Page? = null; var number = 0; var y = 0f; var top = true
            fun finish() { page?.let { it.canvas.drawText("Carnet Santé · $number", 40f, 812f, regular); document.finishPage(it) } }
            fun newPage() { finish(); number += 1; page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create()); top = true }
            newPage()
            lines.forEachIndexed { index, line ->
                // A heading moves to the next page with the line that follows it.
                val keep = if (line.heading) lines.getOrNull(index + 1)?.advance ?: 0f else 0f
                if (!top && y + line.advance + keep > 790f) newPage()
                if (top && line.texts.isEmpty()) return@forEachIndexed // no blank space at the top of a page
                y = if (top) 48f else y + line.advance; top = false
                val canvas = page!!.canvas
                line.texts.forEach { (x, text, p) -> canvas.drawText(text, x, y, p) }
                if (line.heading) canvas.drawLine(40f, y + 5f, 555f, y + 5f, rule)
            }
            finish()
            ByteArrayOutputStream().also { document.writeTo(it) }.toByteArray()
        } finally { document.close() }
    }
    /** A4 pages of plain text, wrapped to the page width, with a page footer. */
    fun textPdf(lines: List<String>): ByteArray {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
        val wrapped = lines.flatMap { wrap(it, paint, 515f) }
        val document = PdfDocument()
        return try {
            wrapped.chunked(43).forEachIndexed { index, pageLines ->
                val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                pageLines.forEachIndexed { line, text -> page.canvas.drawText(text, 40f, 48f + line * 17f, paint) }
                page.canvas.drawText("Carnet Santé · ${index + 1}", 40f, 812f, paint)
                document.finishPage(page)
            }
            ByteArrayOutputStream().also { document.writeTo(it) }.toByteArray()
        } finally { document.close() }
    }
}
