package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import java.time.YearMonth

class DateRailTest {
    private fun d(s: String) = DateRail.month(s)

    @Test fun oneMarkPerRunOfTheSameMonthSkippingUndatedItems() {
        // A heading (index 2, no date), then November twice, March, then a 2025 heading and May.
        val marks = DateRail.marks(listOf(2 to null, 3 to d("2026-11-12"), 4 to d("2026-11-02"), 5 to d("2026-03-14"), 6 to null, 7 to d("2025-05-10")))
        assertEquals(listOf(DateRail.Mark(3, YearMonth.of(2026, 11)), DateRail.Mark(5, YearMonth.of(2026, 3)), DateRail.Mark(7, YearMonth.of(2025, 5))), marks)
    }

    @Test fun oldestFirstListsWorkToo() {
        val marks = DateRail.marks(listOf(0 to d("2024-01-03"), 1 to d("2024-02-01"), 2 to d("2026-06-30")))
        assertEquals(listOf(YearMonth.of(2024, 1), YearMonth.of(2024, 2), YearMonth.of(2026, 6)), marks.map { it.month })
        assertEquals(YearMonth.of(2024, 2), DateRail.markAt(marks, 0.5f, 2)?.month)
    }

    @Test fun fractionAndIndexAreInverseAndClamped() {
        assertEquals(0f, DateRail.fraction(0, 40))
        assertEquals(0.5f, DateRail.fraction(20, 40))
        assertEquals(1f, DateRail.fraction(55, 40))
        assertEquals(20, DateRail.index(0.5f, 40))
        assertEquals(40, DateRail.index(1.4f, 40))
        assertEquals(0, DateRail.index(0.3f, 0))
    }

    @Test fun theHandlePointsAtTheMonthItIsIn() {
        val marks = listOf(DateRail.Mark(3, YearMonth.of(2026, 11)), DateRail.Mark(10, YearMonth.of(2026, 3)), DateRail.Mark(30, YearMonth.of(2025, 5)))
        assertEquals(YearMonth.of(2026, 11), DateRail.markAt(marks, 0f, 40)?.month) // above the first mark: still its month
        assertEquals(YearMonth.of(2026, 3), DateRail.markAt(marks, 0.5f, 40)?.month)
        assertEquals(YearMonth.of(2025, 5), DateRail.markAt(marks, 1f, 40)?.month)
        assertNull(DateRail.markAt(emptyList(), 0.5f, 40))
        // A month that starts in the last screen (index 95 > span 91) is still reached at the bottom of the track.
        assertEquals(YearMonth.of(2024, 1), DateRail.markAt(marks + DateRail.Mark(95, YearMonth.of(2024, 1)), 1f, 91)?.month)
    }

    @Test fun monthOfAStoredDateWhateverItsPrecision() {
        assertEquals(YearMonth.of(2026, 11), DateRail.month("2026-11"))
        assertEquals(YearMonth.of(2026, 11), DateRail.month(" 2026-11-12 "))
        assertEquals(YearMonth.of(2026, 11), DateRail.month("2026-11-12T08:30:00+01:00"))
        assertNull(DateRail.month("2026"))
        assertNull(DateRail.month(""))
    }

    @Test fun yearLabelsAndDotsThatWouldOverlapAreDropped() {
        val marks = listOf(DateRail.Mark(0, YearMonth.of(2026, 11)), DateRail.Mark(1, YearMonth.of(2026, 10)), DateRail.Mark(2, YearMonth.of(2025, 12)),
            DateRail.Mark(50, YearMonth.of(2024, 6)), DateRail.Mark(99, YearMonth.of(2023, 1)))
        // Track of 1000 px for 100 positions: 10 px per item.
        val labels = DateRail.yearLabels(marks, 100, 1000f, minGapPx = 40f)
        assertEquals(listOf(2026, 2024, 2023), labels.map { it.year }) // 2025 sits 20 px under 2026
        assertEquals(listOf(0f, 0.02f, 0.5f, 0.99f), DateRail.dots(marks, 100, 1000f, minGapPx = 12f))
    }

    @Test fun theScrubberStartsWithWhatIsToCome() {
        val past = listOf(DateRail.Mark(3, YearMonth.of(2026, 11)), DateRail.Mark(5, YearMonth.of(2026, 3)), DateRail.Mark(8, YearMonth.of(2025, 5)))
        assertEquals(past, DateRail.withUpcoming(2, emptyList(), past))
        val marks = DateRail.withUpcoming(2, listOf("2026-12-08T10:30:00+01:00", "2027-01-04"), past)
        assertEquals(DateRail.Mark(2, YearMonth.of(2026, 12), upcoming = true), marks.first())
        assertEquals("À venir", DateRail.label(marks.first()))
        assertEquals("Novembre 2026", DateRail.label(marks[1]))
        // « À venir » then 2026 for the past, though the appointment is in 2026 too.
        assertEquals(listOf("À venir", "2026", "2025"), DateRail.yearLabels(marks, 10, 1000f, minGapPx = 40f).map { it.text })
    }

    @Test fun frenchMonthLabel() {
        assertEquals("Novembre 2026", DateRail.label(YearMonth.of(2026, 11)))
        assertEquals("Août 2025", DateRail.label(YearMonth.of(2025, 8)))
    }

    @Test fun onlyListsLongerThanTwoScreens() {
        assertTrue(DateRail.isLong(2001f, 1000f))
        assertFalse(DateRail.isLong(2000f, 1000f))
        assertFalse(DateRail.isLong(500f, 0f))
    }
}
