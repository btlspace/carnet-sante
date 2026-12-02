package fr.carnetsante.core

import java.util.Locale
import kotlin.math.roundToLong

/** The size of a file as the app shows it next to its name: « 1,2 Mo », « 340 ko », « 512 o ». */
object FileSizes {
    private const val KILO = 1024L
    private const val MEGA = 1024L * 1024L

    fun label(bytes: Long): String {
        val kilobytes = (bytes.toDouble() / KILO).roundToLong()
        return when {
            bytes < KILO -> "$bytes o"
            // From 1000 ko on, megabytes: no four-digit « 1023 ko » just under a megabyte.
            kilobytes < 1000 -> "$kilobytes ko"
            else -> "%.1f Mo".format(Locale.FRANCE, bytes.toDouble() / MEGA)
        }
    }
}
