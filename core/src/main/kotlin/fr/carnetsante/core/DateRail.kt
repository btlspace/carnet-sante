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
    /**
     * The first item of a month in the list: its lazy index and its month. [upcoming] marks the group « À venir » pinned on top
     * of the list (rule 49): one mark for all of it, its month that of the soonest appointment, read « À venir ».
     */
    data class Mark(val index: Int, val month: YearMonth, val upcoming: Boolean = false)

    /** A year label on the track, at a fraction of its height (0 = top); « À venir » when [upcoming]. */
    data class YearLabel(val year: Int, val fraction: Float, val upcoming: Boolean = false) {
        val text: String get() = if (upcoming) UPCOMING else year.toString()
    }

    /** The label of the group of appointments to come, on the track and in the bubble. */
    const val UPCOMING = "À venir"

    /**
     * [marks] behind one mark for the group « À venir » at lazy index [index], when [upcoming] is not empty: the scrubber
     * starts with what is to come (rule 49), then the past by month.
     */
    fun withUpcoming(index: Int, upcoming: List<String>, marks: List<Mark>): List<Mark> {
        val month = upcoming.firstNotNullOfOrNull { month(it) } ?: YearMonth.now()
        return if (upcoming.isEmpty()) marks else listOf(Mark(index, month, upcoming = true)) + marks
    }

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
            val previous = out.lastOrNull()
            if (previous != null && !previous.upcoming && !m.upcoming && previous.year == m.month.year) return@forEach
            val f = fraction(m.index, span)
            if (previous == null || (f - previous.fraction) * trackPx >= minGapPx) out += YearLabel(m.month.year, f, m.upcoming)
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

    /** « Novembre 2026 », or « À venir » for the group of appointments to come: for the bubble and for accessibility. */
    fun label(mark: Mark): String = if (mark.upcoming) UPCOMING else label(mark.month)

    /** « Novembre 2026 ». */
    fun label(month: YearMonth): String =
        month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) } + " " + month.year

    /** The rail only shows on a list longer than two screens. */
    fun isLong(contentPx: Float, viewportPx: Float): Boolean = viewportPx > 0f && contentPx > 2f * viewportPx
}
