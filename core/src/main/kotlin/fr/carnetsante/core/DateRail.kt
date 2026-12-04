package fr.carnetsante.core

import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * The arithmetic of the date scrubber on the right edge of a dated list (mockup « Liste d'une rubrique », rule 26): one mark
 * per month that has items, placed on the track by the position of its first item in the list, the year labels and the month
 * dots that fit, and the month under the handle while it is dragged. The screen only draws and scrolls.
 */
object DateRail {
    /** The first item of a month in the list: its lazy index and its month. */
    data class Mark(val index: Int, val month: YearMonth)

    /** A year label on the track, at a fraction of its height (0 = top). */
    data class YearLabel(val year: Int, val fraction: Float)

    /**
     * One mark per run of items of the same month, in list order. Items without a date are skipped. Works for lists sorted
     * newest first as well as oldest first; a list in another order (by practitioner) should not get a rail at all.
     */
    fun marks(dated: List<Pair<Int, YearMonth?>>): List<Mark> {
        val out = mutableListOf<Mark>()
        dated.sortedBy { it.first }.forEach { (index, month) ->
            if (month == null) return@forEach
            if (out.lastOrNull()?.month != month) out += Mark(index, month)
        }
        return out
    }

    /** The month of a stored date, whatever its precision from the month on (« 2026-11 », « 2026-11-12 », « 2026-11-12T08:30… »). */
    fun month(date: String): YearMonth? = date.trim().takeIf { it.length >= 7 }?.let { runCatching { YearMonth.parse(it.take(7)) }.getOrNull() }

    /**
     * Where an item sits on the track: 0 at the top, 1 when the list is scrolled to its end. [span] is the number of first
     * visible positions the list can take (its item count minus the items that fit on a screen), at least 1.
     */
    fun fraction(index: Int, span: Int): Float = (index.toFloat() / span.coerceAtLeast(1)).coerceIn(0f, 1f)

    /** The item index a fraction of the track points at. */
    fun index(fraction: Float, span: Int): Int = Math.round(fraction.coerceIn(0f, 1f) * span.coerceAtLeast(1))

    /**
     * The month under the handle: the last mark at or above the given fraction, else the first one. At the very bottom, the
     * last month, even when it starts among the items of the last screen, beyond [span].
     */
    fun markAt(marks: List<Mark>, fraction: Float, span: Int): Mark? {
        if (marks.isEmpty()) return null
        if (fraction >= 1f) return marks.last()
        val target = index(fraction, span)
        return marks.lastOrNull { it.index <= target } ?: marks.first()
    }

    /** The year labels: one at the first mark of each year, dropping a label that would overlap the previous one. */
    fun yearLabels(marks: List<Mark>, span: Int, trackPx: Float, minGapPx: Float): List<YearLabel> {
        val out = mutableListOf<YearLabel>()
        marks.forEach { m ->
            if (out.lastOrNull()?.year == m.month.year) return@forEach
            val f = fraction(m.index, span)
            val last = out.lastOrNull()
            if (last == null || (f - last.fraction) * trackPx >= minGapPx) out += YearLabel(m.month.year, f)
        }
        return out
    }

    /** The month dots, as fractions of the track, dropping a dot that would touch the previous one. */
    fun dots(marks: List<Mark>, span: Int, trackPx: Float, minGapPx: Float): List<Float> {
        val out = mutableListOf<Float>()
        marks.forEach { m ->
            val f = fraction(m.index, span)
            if (out.isEmpty() || (f - out.last()) * trackPx >= minGapPx) out += f
        }
        return out
    }

    /** « Novembre 2026 », for the bubble and for accessibility. */
    fun label(month: YearMonth): String =
        month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) } + " " + month.year

    /** The rail only shows on a list longer than two screens. */
    fun isLong(contentPx: Float, viewportPx: Float): Boolean = viewportPx > 0f && contentPx > 2f * viewportPx
}
