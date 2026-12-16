package fr.carnetsante.core

import org.junit.Test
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
}
