package fr.carnetsante.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import fr.carnetsante.PdfAlign
import fr.carnetsante.PdfBlock
import fr.carnetsante.PdfFigure
import fr.carnetsante.PdfStyle
import fr.carnetsante.core.*
import java.io.*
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
    /**
     * A photo picked for a paper, turned upright (EXIF) and at most 2000 px on its long side, as a JPEG for [CardPdf]:
     * decoded by [android.graphics.ImageDecoder], which refuses what is not an image.
     */
    fun photo(context: Context, uri: Uri): CardPdf.Photo {
        require(uri.scheme == "content") { "Sélectionnez un fichier avec le sélecteur Android." }
        val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = try {
            android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                val long = maxOf(info.size.width, info.size.height)
                if (long > 2000) { val scale = 2000f / long; decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1)) }
            }
        } catch (e: IOException) { throw IllegalArgumentException("Cette image ne peut pas être lue.") }
        try { return jpeg(bitmap, card = false) } finally { bitmap.recycle() }
    }
    /** [bitmap] as a JPEG (quality 85) on a white background, at most 2000 px on its long side; [card]: taken in the card frame. */
    fun jpeg(bitmap: android.graphics.Bitmap, card: Boolean): CardPdf.Photo {
        val long = maxOf(bitmap.width, bitmap.height)
        val scaled = if (long > 2000) android.graphics.Bitmap.createScaledBitmap(bitmap, (bitmap.width * 2000L / long).toInt().coerceAtLeast(1), (bitmap.height * 2000L / long).toInt().coerceAtLeast(1), true) else bitmap
        // A JPEG has no transparency: a transparent PNG would turn black.
        val opaque = android.graphics.Bitmap.createBitmap(scaled.width, scaled.height, android.graphics.Bitmap.Config.ARGB_8888)
        Canvas(opaque).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(scaled, 0f, 0f, null) }
        if (scaled !== bitmap) scaled.recycle()
        try {
            val out = ByteArrayOutputStream()
            check(opaque.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)) { "Photo illisible." }
            return CardPdf.Photo(out.toByteArray(), opaque.width, opaque.height, card)
        } finally { opaque.recycle() }
    }
    fun name(context: Context, uri: Uri): String = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.substringAfterLast('/')?.take(150) ?: "Document.pdf"
    /**
     * The fonts of a PDF: Figtree (the app's variable font) in regular, semi-bold and bold; the system's default
     * without a [context] (tests).
     */
    private class Faces(context: Context?) {
        /** A weight of the document's font. */
        class Face(val weight: Int)
        // One variable font file: each paint asks for its weight on the « wght » axis.
        private val figtree: Typeface? = context?.let { runCatching { it.resources.getFont(fr.carnetsante.R.font.figtree) }.getOrNull() }
        val regular = Face(400); val semi = Face(600); val bold = Face(700)
        fun paint(size: Float, color: Int = PdfStyle.INK, face: Face = regular) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = size; this.color = color; fontFeatureSettings = "'tnum'"
            if (figtree != null) { typeface = figtree; fontVariationSettings = "'wght' ${face.weight}" }
            else typeface = if (face.weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }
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
     * A4 pages (595 × 842, margins 40) of [blocks], laid out as rule 36 of the mockup: Figtree, body 10 pt on 14 pt
     * lines, section headings and the header rule in the theme's green, tables with fixed columns whose header is
     * repeated on each page and whose rows are never cut (a row taller than a page goes on over the next ones). A heading is never the last thing on a page. Footer: the
     * « not a medical opinion » line, then « Carnet santé · name · n/N » (the name of the [PdfBlock.Header], if any).
     */
    fun blocksPdf(blocks: List<PdfBlock>, context: Context? = null): ByteArray {
        val faces = Faces(context)
        val left = 40f; val width = PdfStyle.WIDTH; val top = 40f; val bottom = 774f
        val body = faces.paint(10f); val strong = faces.paint(10f, face = faces.semi); val muted = faces.paint(10f, PdfStyle.MUTED)
        val warn = faces.paint(10f, PdfStyle.WARN, faces.bold)
        val small = faces.paint(8f, PdfStyle.MUTED); val label = faces.paint(8f, PdfStyle.MUTED, faces.semi)
        fun pen(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeWidth = w; style = Paint.Style.STROKE }
        fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        // One piece that is never cut: its height and how to draw it with its top at y. [keep] ties it to the next piece;
        // [repeat] is the table header drawn again when the piece opens a page; [gap] is blank space, dropped at a page top.
        class Piece(val height: Float, val keep: Boolean = false, val repeat: Piece? = null, val gap: Boolean = false, val draw: (Canvas, Float) -> Unit = { _, _ -> })
        fun lines(text: String, paint: Paint, w: Float, x: Float = left, lead: Float = 14f): List<Piece> =
            wrap(text, paint, w).map { line -> Piece(lead) { c, y -> c.drawText(line, x, y + lead - 3.5f, paint) } }
        val pieces = mutableListOf<Piece>()
        var name = ""
        blocks.forEach { block ->
            when (block) {
                is PdfBlock.Header -> {
                    name = block.name
                    val big = faces.paint(22f, face = faces.bold); val kind = faces.paint(11f, PdfStyle.ACCENT, faces.bold)
                    val side = maxOf(kind.measureText(block.document), muted.measureText(block.issued)) + 24f
                    val names = wrap(block.name, big, width - side); val identity = block.lines.flatMap { wrap(it, body, width - side) }
                    val height = names.size * 28f + 2f + identity.size * 14f + 12f
                    pieces += Piece(height + 1.5f) { c, y ->
                        names.forEachIndexed { i, t -> c.drawText(t, left, y + 28f * i + 22f, big) }
                        val base = y + names.size * 28f + 2f
                        identity.forEachIndexed { i, t -> c.drawText(t, left, base + 14f * i + 10.5f, body) }
                        val low = y + height - 12f
                        if (block.issued.isNotEmpty()) c.drawText(block.issued, left + width - muted.measureText(block.issued), low - 3.5f, muted)
                        c.drawText(block.document, left + width - kind.measureText(block.document), low - (if (block.issued.isEmpty()) 3.5f else 17.5f), kind)
                        c.drawLine(left, y + height + 0.75f, left + width, y + height + 0.75f, pen(PdfStyle.ACCENT, 1.5f))
                    }
                }
                is PdfBlock.Title -> { val p = faces.paint(16f, face = faces.bold); pieces += lines(block.text, p, width, lead = 22f) }
                is PdfBlock.Heading -> {
                    val p = faces.paint(11f, PdfStyle.ACCENT, faces.bold)
                    pieces += Piece(18f, gap = true)
                    pieces += Piece(20f, keep = true) { c, y -> c.drawText(block.text, left, y + 11f, p); c.drawLine(left, y + 19.5f, left + width, y + 19.5f, pen(PdfStyle.ACCENT, 1f)) }
                }
                is PdfBlock.Text -> pieces += lines(block.text, if (block.muted) muted else if (block.bold) strong else body, width)
                is PdfBlock.Row -> {
                    val p = if (block.bold) strong else body
                    val l = wrap(block.label, strong, 170f); val v = wrap(block.value, p, width - 180f); val n = maxOf(l.size, v.size)
                    pieces += Piece(n * 14f + 6f) { c, y ->
                        l.forEachIndexed { i, t -> c.drawText(t, left, y + 14f * i + 13.5f, strong) }
                        v.forEachIndexed { i, t -> c.drawText(t, left + 180f, y + 14f * i + 13.5f, p) }
                    }
                }
                is PdfBlock.Table -> {
                    val total = block.columns.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.001f)
                    val widths = block.columns.map { width * it.weight / total }
                    val xs = widths.runningFold(left) { x, w -> x + w }
                    fun cell(c: Canvas, i: Int, text: String, y: Float, p: Paint) {
                        val x = if (block.columns[i].end) xs[i] + widths[i] - p.measureText(text) - (if (i == block.columns.lastIndex) 0f else 8f) else xs[i]
                        c.drawText(text, x, y, p)
                    }
                    val titles = block.columns.mapIndexed { i, col -> wrap(col.title, label, widths[i] - 8f) }
                    val titleLines = titles.maxOfOrNull { it.size } ?: 1
                    val header = Piece(6f + titleLines * 11f + 4f, keep = true) { c, y ->
                        // Titles sit on the bottom line, whatever their number of lines.
                        titles.forEachIndexed { i, t -> t.forEachIndexed { n, line -> cell(c, i, line, y + 6f + (titleLines - t.size + n) * 11f + 8.5f, label) } }
                        c.drawLine(left, y + 6f + titleLines * 11f + 3.75f, left + width, y + 6f + titleLines * 11f + 3.75f, pen(PdfStyle.RULE_STRONG, 0.5f))
                    }
                    block.rows.forEachIndexed { r, row ->
                        val cells = block.columns.indices.map { i ->
                            val p = if ((r to i) in block.warn) warn else if (i == 0) strong else body
                            p to wrap(row.getOrElse(i) { "" }, p, widths[i] - 8f)
                        }
                        val n = cells.maxOf { it.second.size }
                        if (r == 0) pieces += header
                        // A row is never cut, unless it alone is taller than a page: it then goes on, 40 lines at a time.
                        (0 until n step 40).forEach { from ->
                            val lines = minOf(40, n - from)
                            pieces += Piece(lines * 14f + (if (from == 0) 5f else 0f) + (if (from + lines == n) 5f else 0f), repeat = header) { c, y ->
                                if (r > 0 && from == 0) c.drawLine(left, y + 0.25f, left + width, y + 0.25f, pen(PdfStyle.RULE, 0.5f))
                                val first = y + (if (from == 0) 5f else 0f)
                                cells.forEachIndexed { i, (p, text) -> text.drop(from).take(lines).forEachIndexed { k, line -> cell(c, i, line, first + 14f * k + 10.5f, p) } }
                            }
                        }
                    }
                }
                is PdfBlock.Note -> {
                    val text = wrap(block.text, faces.paint(9f, PdfStyle.INK), width - 24f); val p = faces.paint(9f)
                    pieces += Piece(6f, gap = true)
                    pieces += Piece(text.size * 13f + 16f) { c, y ->
                        c.drawRoundRect(left, y, left + width, y + text.size * 13f + 16f, 6f, 6f, fill(PdfStyle.ACCENT_SOFT))
                        text.forEachIndexed { i, t -> c.drawText(t, left + 12f, y + 8f + 13f * i + 9.5f, p) }
                    }
                }
                is PdfBlock.Figure -> pieces += Piece(block.height) { c, at ->
                    block.draw(object : PdfFigure {
                        override val width = PdfStyle.WIDTH
                        override fun rect(x: Float, y: Float, w: Float, h: Float, color: Int, radius: Float) { c.drawRoundRect(left + x, at + y, left + x + w, at + y + h, radius, radius, fill(color)) }
                        override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, stroke: Float) { c.drawLine(left + x1, at + y1, left + x2, at + y2, pen(color, stroke)) }
                        override fun text(text: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, align: PdfAlign) {
                            val p = faces.paint(size, color, if (bold) faces.bold else faces.regular)
                            val shift = when (align) { PdfAlign.START -> 0f; PdfAlign.CENTER -> p.measureText(text) / 2; PdfAlign.END -> p.measureText(text) }
                            c.drawText(text, left + x - shift, at + y, p)
                        }
                    })
                }
                PdfBlock.Space -> pieces += Piece(8f, gap = true)
            }
        }
        // Pages of (piece, top): a piece moves to the next page with what it is kept with; a table header is repeated.
        val pages = mutableListOf(mutableListOf<Pair<Piece, Float>>()); var y = top
        fun place(piece: Piece) { pages.last() += piece to y; y += piece.height }
        var index = 0
        while (index < pieces.size) {
            val piece = pieces[index]; val fresh = pages.last().isEmpty()
            if (piece.gap) { if (!fresh) y += piece.height; index += 1; continue }
            var group = piece.height; var next = index
            while (pieces[next].keep && next + 1 < pieces.size) { next += 1; group += pieces[next].height }
            if (!fresh && y + group > bottom) {
                pages += mutableListOf<Pair<Piece, Float>>(); y = top
                piece.repeat?.let(::place)
            }
            place(piece); index += 1
        }
        val document = PdfDocument()
        return try {
            pages.forEachIndexed { n, content ->
                val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, n + 1).create()); val c = page.canvas
                content.forEach { (piece, at) -> piece.draw(c, at) }
                c.drawLine(left, 790f, left + width, 790f, pen(PdfStyle.RULE_STRONG, 0.5f))
                val mark = listOf("Carnet santé", name, "${n + 1}/${pages.size}").filter { it.isNotBlank() }.joinToString(" · ")
                c.drawText(mark, left + width - small.measureText(mark), 803f, small)
                wrap(PdfStyle.FOOTNOTE, small, width - small.measureText(mark) - 24f).take(2).forEachIndexed { i, t -> c.drawText(t, left, 803f + 11f * i, small) }
                document.finishPage(page)
            }
            ByteArrayOutputStream().also { document.writeTo(it) }.toByteArray()
        } finally { document.close() }
    }
}
