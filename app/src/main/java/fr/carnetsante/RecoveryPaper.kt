package fr.carnetsante

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import fr.carnetsante.core.ShareRecovery
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The paper of a recovery key (rule 51, board CleSecours): one A4 page with its QR code, the code to type and what it opens. Made in
 * memory: the app writes it only where the user saves it, or hands it to the print service.
 */
object RecoveryPaper {
    private const val W = 595; private const val H = 842

    /** The day the key was made: « 16 déc. 2026 ». */
    fun day(key: ShareRecovery): String =
        Instant.ofEpochMilli(key.made).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH))

    fun pdf(key: ShareRecovery, names: List<String>): ByteArray {
        val text = key.encode()
        val doc = PdfDocument()
        try {
            val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK }
            val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; color = Color.BLACK }
            val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 7.5f; typeface = Typeface.MONOSPACE; color = Color.BLACK }
            var number = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create())
            var y = 64f
            page.canvas.drawText("Carnet Santé · clé de secours", 48f, y, title); y += 26f
            page.canvas.drawText("Ouvre ${names.joinToString(", ")} · faite le ${day(key)}", 48f, y, body); y += 18f
            for (line in listOf(
                "Sur un nouveau téléphone : installez Carnet Santé, puis « Restaurer une sauvegarde » › « Ma clé de secours »",
                "(ou Réglages › Partage du profil › Rejoindre), et visez ce QR code.",
                "Rangez cette page hors du téléphone : avec elle, on peut lire ces profils.",
            )) { page.canvas.drawText(line, 48f, y, body); y += 16f }
            y += 12f
            // Past about seven profiles the code no longer fits a QR code: the page then holds the code alone.
            val qr = runCatching { QrCodes.encode(text) }.getOrNull()
            if (qr != null) {
                val size = 300
                page.canvas.drawBitmap(qr, null, Rect((W - size) / 2, y.toInt(), (W + size) / 2, y.toInt() + size), Paint().apply { isFilterBitmap = false })
                y += size + 28f
                page.canvas.drawText("Le même code, à recopier si le QR code ne se lit pas :", 48f, y, body)
            } else page.canvas.drawText("Trop de profils pour un QR code : recopiez ce code dans « Rejoindre un partage ».", 48f, y, body)
            y += 14f
            for (line in text.chunked(96)) {
                if (y > H - 48) {
                    doc.finishPage(page); number++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create()); y = 64f
                }
                page.canvas.drawText(line, 48f, y, mono); y += 10f
            }
            doc.finishPage(page)
            return ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
        } finally { doc.close() }
    }

    /** Hands [pdf] to the print service of the phone. */
    fun print(context: Context, pdf: ByteArray, done: () -> Unit = {}) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print("Clé de secours Carnet Santé", object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
                if (cancel?.isCanceled == true) { callback.onLayoutCancelled(); return }
                callback.onLayoutFinished(PrintDocumentInfo.Builder("cle-de-secours.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new)
            }
            override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
                try {
                    FileOutputStream(destination.fileDescriptor).use { it.write(pdf) }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) { callback.onWriteFailed(e.message) }
            }
            override fun onFinish() = done()
        }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }

    /** How long the copied code stays in the clipboard (review B30): time to paste it in a password manager. */
    const val CLIPBOARD_MILLIS = 60_000L
    private const val CLIP_LABEL = "Clé de secours Carnet Santé"
    private val clipboardTimer = Handler(Looper.getMainLooper())
    private val clearToken = Any()

    /**
     * Copies the code, marked sensitive (the clipboard preview does not show it), and empties the clipboard after
     * [CLIPBOARD_MILLIS]: this code opens every protected profile, a keyboard's clipboard history must not keep it.
     */
    fun copy(context: Context, key: ShareRecovery) {
        val app = context.applicationContext
        val clip = ClipData.newPlainText(CLIP_LABEL, key.encode())
        clip.description.extras = android.os.PersistableBundle().apply {
            if (Build.VERSION.SDK_INT >= 33) putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) else putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        copied = key.encode()
        clipboardTimer.removeCallbacksAndMessages(clearToken)
        clipboardTimer.postAtTime({ clear(app) }, clearToken, SystemClock.uptimeMillis() + CLIPBOARD_MILLIS)
    }

    /**
     * The code copied and not cleared since: only then is the clipboard looked at. Kept here, not taken from the page, which
     * makes a new key (another date) when it is recreated (a rotation): the copied one is what must go.
     */
    @Volatile private var copied: String? = null

    /**
     * Empties the clipboard if it still holds the code copied by [copy] (the page closes, or [CLIPBOARD_MILLIS] passed), and only after
     * « Copier le code »: the clipboard is never read otherwise. Its label is read first (no « collé » notice from Android), its
     * text only when the label is ours. In the background Android hides the clipboard from the app: it is emptied then too, as a
     * password manager does, since the code may still be there.
     */
    fun clear(context: Context) {
        val code = copied ?: return
        clipboardTimer.removeCallbacksAndMessages(clearToken)
        copied = null
        val manager = context.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        runCatching {
            val description = manager.primaryClipDescription
            val ours = when {
                description == null -> true
                description.label != CLIP_LABEL -> false
                else -> manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.let { it == code } ?: true
            }
            if (ours) manager.clearPrimaryClip()
        }
    }
}
