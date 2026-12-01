package fr.carnetsante.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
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
    fun name(context: Context, uri: Uri): String = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.substringAfterLast('/')?.take(150) ?: "Document.pdf"
    /** Carnet summary. Journal notes stay out of it: they have their own export by period. */
    fun summaryPdf(state: Snapshot, selection: Selection): ByteArray {
        val profile = state.profiles.single { it.id == selection.profileId }
        val lines = mutableListOf("CARNET SANTÉ", profile.name, "Synthèse personnelle — ${java.time.LocalDate.now()}", "Les informations conservent leur source ; cette synthèse n'est pas un avis médical.", "")
        state.select(selection).filter { it.category !in Journal.categories }.forEach { e ->
            lines += "${e.date.ifBlank { "Date non renseignée" }} · ${e.category.label}"
            lines += Clinical.summaryLines(e)
            if (e.notes.isNotBlank()) lines += e.notes
            if (e.practitioner.isNotBlank()) lines += "Professionnel : ${e.practitioner}"
            lines += "Source : ${e.sourceLabel.ifBlank { e.source.label }}"
            e.attachmentIds.forEach { id -> lines += "Pièce jointe : ${state.documents.single { it.id == id }.name} (original dans l'export ZIP)" }
            lines += ""
        }
        return textPdf(lines)
    }
    /** A4 pages of plain text, wrapped to the page width, with a page footer. */
    fun textPdf(lines: List<String>): ByteArray {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
        val wrapped = lines.flatMap { line ->
            val result = mutableListOf<String>()
            line.split('\n').forEach { paragraph ->
                var rest = paragraph
                if (rest.isEmpty()) result += ""
                while (rest.isNotEmpty()) {
                    val count = paint.breakText(rest, true, 515f, null).coerceAtLeast(1)
                    val breakAt = if (count < rest.length) rest.lastIndexOf(' ', count).takeIf { it > 0 } ?: count else count
                    result += rest.take(breakAt); rest = rest.drop(breakAt).trimStart()
                }
            }; result
        }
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
