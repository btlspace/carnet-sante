package fr.carnetsante

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * The clear files handed to other apps (papers, documents, QR code, vCard, exports) live in `cache/exports/<id>/`. They are
 * deleted once [KEEP_MILLIS] have passed since they were written: by a sweep scheduled when they are written, at each lock,
 * and at the next start for a process that died meanwhile (review B10). Not at once on lock: the share sheet sends the app to
 * the background, and with « Verrouiller immédiatement » the receiving app would find the file gone.
 */
object ExportFiles {
    const val KEEP_MILLIS = 10 * 60 * 1000L

    fun root(context: Context): File = File(context.cacheDir, "exports")

    /** Deletes the folders of [root] whose newest file is at least [keepMillis] old at [now]; returns how many were deleted. */
    fun sweep(root: File, now: Long, keepMillis: Long = KEEP_MILLIS): Int {
        var deleted = 0
        root.listFiles()?.forEach { folder ->
            val newest = folder.walkTopDown().maxOfOrNull { it.lastModified() } ?: 0L
            if (now - newest >= keepMillis && folder.deleteRecursively()) deleted++
        }
        return deleted
    }

    /** Sweeps the exports of [context] once [KEEP_MILLIS] have passed (plus a margin), for a file just written there. */
    fun scheduleSweep(context: Context) {
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            Thread { runCatching { sweep(root(app), System.currentTimeMillis()) } }.start()
        }, KEEP_MILLIS + 5_000L)
    }

    /** What to do with the destination the file picker returned for an export (review B24). */
    enum class Destination {
        /** Write the prepared file there. */
        WRITE,
        /** The picker was cancelled: nothing was created. */
        CANCELLED,
        /**
         * The picker created a file but the export it was for is gone (Android closed the app meanwhile, or it expired): the
         * empty file is deleted and the user asked to start again.
         */
        LOST,
    }

    fun destination(picked: Boolean, prepared: File?, now: Long): Destination = when {
        !picked -> Destination.CANCELLED
        prepared == null || !prepared.isFile || now - prepared.lastModified() >= KEEP_MILLIS -> Destination.LOST
        else -> Destination.WRITE
    }

    const val LOST_MESSAGE = "L'export a été interrompu avant l'enregistrement. Le fichier vide a été supprimé : recommencez l'export."
}
