package fr.carnetsante

import fr.carnetsante.ui.PressureReference
import fr.carnetsante.ui.Span
import fr.carnetsante.ui.SuiviPeriods
import fr.carnetsante.ui.Window
import fr.carnetsante.ui.dayHead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Rule 47: the periods of the Suivi detail pages and the blood pressure reference. */
class SuiviPeriodsTest {
    private val today = LocalDate.of(2026, 12, 2)

    @Test fun aMonthEndsTodayAndCountsThirtyDays() {
        val w = SuiviPeriods.window(Span.MONTH, 0, today)
        assertEquals(LocalDate.of(2026, 11, 3), w.from)
        assertEquals(today, w.to)
        assertEquals(30, w.days.size)
        assertEquals("Du 3 nov. au 2 déc.", SuiviPeriods.label(Span.MONTH, w))
    }

    @Test fun theLeftArrowGoesOnePeriodBack() {
        val w = SuiviPeriods.window(Span.WEEK, 1, today)
        assertEquals(LocalDate.of(2026, 11, 19), w.from)
        assertEquals(LocalDate.of(2026, 11, 25), w.to)
        assertTrue(LocalDate.of(2026, 11, 20) in w)
        assertFalse(today in w)
        assertFalse(null in w)
    }

    @Test fun aWeekNamesItsDays() {
        assertEquals("Du jeu. 26 nov. au mer. 2 déc.", SuiviPeriods.label(Span.WEEK, SuiviPeriods.window(Span.WEEK, 0, today)))
        assertEquals("auj.", SuiviPeriods.shortDay(today, today))
        assertEquals("lun.", SuiviPeriods.shortDay(LocalDate.of(2026, 11, 30), today))
    }

    @Test fun weeksStartOnMonday() {
        val weeks = SuiviPeriods.weeks(Window(LocalDate.of(2026, 11, 3), today))
        assertEquals(LocalDate.of(2026, 11, 2), weeks.first())
        assertEquals(LocalDate.of(2026, 11, 30), weeks.last())
        assertEquals(5, weeks.size)
    }

    @Test fun journalDaysAreNamed() {
        assertEquals("Aujourd'hui", dayHead(today, today))
        assertEquals("Hier", dayHead(today.minusDays(1), today))
        assertEquals("Dimanche 29 novembre", dayHead(LocalDate.of(2026, 11, 29), today))
    }

    @Test fun pressureReferenceIs135Over85() {
        assertTrue(PressureReference.above(listOf(138.0, 82.0)))
        assertTrue(PressureReference.above(listOf(128.0, 86.0)))
        assertFalse(PressureReference.above(listOf(124.0, 79.0)))
        assertFalse(PressureReference.above(listOf(140.0)))
    }
}
