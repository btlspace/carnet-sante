package fr.carnetsante

import androidx.compose.ui.geometry.Offset
import fr.carnetsante.core.WhoGrowth
import fr.carnetsante.ui.ChartView
import fr.carnetsante.ui.ChartZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board CroissanceZoom: the zoom of the growth curve, its grid and its marks. */
class ChartZoomTest {
    private val full = ChartView(0.0, 6.0)
    private val twoWeeks = WhoGrowth.months(14)

    @Test fun aPinchNarrowsAroundTheFingers() {
        val v = ChartZoom.transform(full, full, twoWeeks, anchor = 0.5f, factor = 2f, pan = 0f)
        assertEquals(1.5, v.start, 1e-9); assertEquals(4.5, v.end, 1e-9)
        assertTrue(ChartZoom.zoomed(v, full))
    }

    @Test fun theZoomStopsAtTwoWeeksAndAtTheWholeCurve() {
        val tight = ChartZoom.transform(full, full, twoWeeks, 0f, 1000f, 0f)
        assertEquals(twoWeeks, tight.span, 1e-9); assertEquals(0.0, tight.start, 1e-9)
        val wide = ChartZoom.transform(tight, full, twoWeeks, 0.5f, 0.001f, 0f)
        assertEquals(full, wide)
        assertFalse(ChartZoom.zoomed(wide, full))
    }

    @Test fun aDragMovesTheViewWithoutLeavingTheData() {
        val v = ChartView(1.0, 2.0)
        val right = ChartZoom.transform(v, full, twoWeeks, 0f, 1f, pan = -0.5f) // finger to the left: later ages
        assertEquals(1.5, right.start, 1e-9)
        val past = ChartZoom.transform(v, full, twoWeeks, 0f, 1f, pan = 5f)
        assertEquals(0.0, past.start, 1e-9); assertEquals(1.0, past.span, 1e-9)
    }

    @Test fun theGridHasAtMostFiveIntervals() {
        assertEquals(listOf(2.0, 4.0, 6.0, 8.0, 10.0), ChartZoom.valueTicks(2.4, 9.3))
        assertEquals(listOf(3.0, 3.5, 4.0, 4.5, 5.0), ChartZoom.valueTicks(3.18, 4.9))
        assertEquals(listOf(3.4, 3.5), ChartZoom.valueTicks(3.4, 3.4))
    }

    @Test fun shortViewsSpeakInWeeks() {
        val sixWeeks = ChartView(0.0, WhoGrowth.months(42))
        assertEquals(listOf("0", "1 sem.", "2 sem.", "3 sem.", "4 sem.", "5 sem.", "6 sem."), ChartZoom.ageMarks(sixWeeks).map { it.second })
        assertEquals("De la naissance à 6 semaines", ChartZoom.agePeriod(sixWeeks))
        assertEquals(listOf("0", "2 sem.", "4 sem.", "6 sem.", "8 sem."), ChartZoom.ageMarks(ChartView(0.0, WhoGrowth.months(56))).map { it.second })
        assertEquals((0..6).map { "$it" }, ChartZoom.ageMarks(full).map { it.second })
        assertEquals("De la naissance à 6 mois", ChartZoom.agePeriod(full))
        assertEquals("De 2 à 6 mois", ChartZoom.agePeriod(ChartView(2.0, 6.0)))
    }

    @Test fun closeDotsTurnSmall() {
        val dots = listOf(Offset(0f, 0f), Offset(5f, 0f), Offset(40f, 0f), Offset(80f, 0f))
        assertEquals(listOf(true, true, false, false), ChartZoom.crowded(dots, 12f))
    }
}
