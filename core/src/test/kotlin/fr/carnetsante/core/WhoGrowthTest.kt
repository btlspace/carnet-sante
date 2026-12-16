package fr.carnetsante.core

import org.junit.Test
import kotlin.math.abs
import kotlin.test.*

/** Rule 40: the growth curve sits on the WHO standards and says where the baby stands in words. */
class WhoGrowthTest {
    @Test fun theMedianIsWhoM() {
        assertEquals(3.2322, WhoGrowth.value(GrowthMeasure.WEIGHT, true, 0.0, 0.0)!!, 1e-4)
        assertEquals(6.4237, WhoGrowth.value(GrowthMeasure.WEIGHT, true, 4.0, 0.0)!!, 1e-4)
        assertEquals(75.7488, WhoGrowth.value(GrowthMeasure.LENGTH, false, 12.0, 0.0)!!, 1e-4)
    }

    @Test fun zAndValueAreInverse() {
        val v = WhoGrowth.value(GrowthMeasure.WEIGHT, false, 7.3, 1.5)!!
        assertEquals(1.5, WhoGrowth.z(GrowthMeasure.WEIGHT, false, 7.3, v)!!, 1e-9)
        // WHO table: a girl of 4 months at +1 SD weighs about 7.3 kg.
        assertEquals(7.3, WhoGrowth.value(GrowthMeasure.WEIGHT, true, 4.0, 1.0)!!, 0.06)
    }

    @Test fun betweenTwoMonthsTheParametersAreInterpolated() {
        val m3 = WhoGrowth.value(GrowthMeasure.HEAD, true, 3.0, 0.0)!!
        val m4 = WhoGrowth.value(GrowthMeasure.HEAD, true, 4.0, 0.0)!!
        val mid = WhoGrowth.value(GrowthMeasure.HEAD, true, 3.5, 0.0)!!
        assertTrue(mid > m3 && mid < m4)
    }

    @Test fun outsideTwoYearsThereIsNoReference() {
        assertNull(WhoGrowth.lms(GrowthMeasure.WEIGHT, true, 25.0))
        assertNull(WhoGrowth.lms(GrowthMeasure.WEIGHT, true, -0.1))
        assertNotNull(WhoGrowth.lms(GrowthMeasure.WEIGHT, true, 24.0))
        assertNull(WhoGrowth.z(GrowthMeasure.WEIGHT, true, 3.0, 0.0))
    }

    @Test fun zonesAreSaidInWords() {
        assertEquals(GrowthZone.USUAL, WhoGrowth.zone(0.4))
        assertEquals(GrowthZone.WIDE_LOW, WhoGrowth.zone(-1.5))
        assertEquals(GrowthZone.WIDE_HIGH, WhoGrowth.zone(1.5))
        assertEquals(GrowthZone.BELOW, WhoGrowth.zone(-2.5))
        assertEquals(GrowthZone.ABOVE, WhoGrowth.zone(2.5))
        assertEquals("Zoé grandit dans la zone habituelle pour son âge.", WhoGrowth.sentence("Zoé", GrowthZone.USUAL))
        GrowthZone.entries.forEach { assertFalse(Regex("\\d").containsMatchIn(WhoGrowth.sentence("Zoé", it))) }
    }
    @Test fun theFirstThirteenWeeksFollowTheWeeklyTables() {
        // WHO weekly tables (0 to 13 weeks): a girl's median weight at 1 and 2 weeks, a boy's length at 6 weeks, a girl's head at 13 weeks.
        assertEquals(3.3388, WhoGrowth.value(GrowthMeasure.WEIGHT, true, WhoGrowth.months(7), 0.0)!!, 1e-4)
        assertEquals(3.5693, WhoGrowth.value(GrowthMeasure.WEIGHT, true, WhoGrowth.months(14), 0.0)!!, 1e-4)
        assertEquals(56.2357, WhoGrowth.value(GrowthMeasure.LENGTH, false, WhoGrowth.months(42), 0.0)!!, 1e-4)
        val (l, m, s) = WhoGrowth.lms(GrowthMeasure.HEAD, true, WhoGrowth.months(91))!!
        assertEquals(1.0, l, 1e-9); assertEquals(39.521, m, 1e-4); assertEquals(0.0314, s, 1e-5)
        // B22: a girl of 2.60 kg at one week is in the wide zone, not « sous les repères » as the month-to-month line said.
        val z = WhoGrowth.z(GrowthMeasure.WEIGHT, true, WhoGrowth.months(7), 2.60)!!
        assertEquals(-1.657, z, 0.01)
        assertEquals(GrowthZone.WIDE_LOW, WhoGrowth.zone(z))
    }

    @Test fun theWeeklyAndMonthlyTablesJoinWithoutAJump() {
        // Week 13 is day 91, month 3 is day 91.3: the median barely moves across the join, and keeps growing after it.
        GrowthMeasure.entries.forEach { measure -> listOf(true, false).forEach { female ->
            val before = WhoGrowth.value(measure, female, WhoGrowth.months(91), 0.0)!!
            val after = WhoGrowth.value(measure, female, 3.0, 0.0)!!
            val later = WhoGrowth.value(measure, female, WhoGrowth.months(100), 0.0)!!
            assertTrue(abs(after - before) / before < 0.002, "$measure $female: $before -> $after")
            assertTrue(later > after)
            // Every day of the first year has a reference that grows day by day.
            (1..365).fold(WhoGrowth.value(measure, female, 0.0, 0.0)!!) { prior, day ->
                WhoGrowth.value(measure, female, WhoGrowth.months(day.toLong()), 0.0)!!.also { assertTrue(it > prior, "$measure $female day $day") }
            }
        } }
    }
}
