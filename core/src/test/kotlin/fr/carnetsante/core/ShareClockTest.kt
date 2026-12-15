package fr.carnetsante.core

import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ShareClockTest {
    private val a = "aaaaaaaaaaaaaaaa"

    @Test fun textOrderIsClockOrder() {
        val x = Hlc(1_000, 0, "aaaaaaaaaaaaaaaa"); val b = Hlc(1_000, 1, "0000000000000000"); val c = Hlc(1_001, 0, "0000000000000000")
        assertTrue(x < b && b < c); assertTrue(x.toString() < b.toString() && b.toString() < c.toString())
        assertEquals(b, Hlc.parse(b.toString()))
    }

    @Test fun deviceBreaksTies() {
        assertTrue(Hlc(1, 1, "0000000000000000") < Hlc(1, 1, "0000000000000001"))
    }

    @Test fun toStringPads() {
        assertEquals("0000000005000.00001.aaaaaaaaaaaaaaaa", Hlc(5_000, 1, a).toString())
    }

    @Test fun tickIsStrictlyIncreasingWhenTheWallClockStalls() {
        val clock = ShareClock(a, now = { 5_000 })
        val t1 = clock.tick(); val t2 = clock.tick()
        assertEquals(Hlc(5_000, 0, a), t1); assertEquals(Hlc(5_000, 1, a), t2)
        assertEquals(t2, clock.latest)
    }

    @Test fun tickResetsCounterWhenWallClockAdvances() {
        var t = 5_000L
        val clock = ShareClock(a, now = { t })
        clock.tick(); clock.tick(); t = 6_000
        assertEquals(Hlc(6_000, 0, a), clock.tick())
    }

    @Test fun tickRollsOverAtMaxCounter() {
        val clock = ShareClock(a, now = { 1_000 })
        clock.observe(Hlc(5_000, 99_999, "bbbbbbbbbbbbbbbb"))   // a remote stamp at the counter's ceiling
        assertEquals(Hlc(5_001, 0, a), clock.tick())
        assertEquals(Hlc(5_001, 1, a), clock.tick())
    }

    @Test fun observeNeverGoesBackwards() {
        val clock = ShareClock(a, now = { 1_000 })
        clock.observe(Hlc(9_000_000, 4, "bbbbbbbbbbbbbbbb"))   // remote phone two hours ahead
        assertEquals(Hlc(9_000_000, 5, a), clock.tick())
        clock.observe(Hlc(1, 0, "bbbbbbbbbbbbbbbb"))           // older remote changes nothing
        assertEquals(Hlc(9_000_000, 6, a), clock.tick())
    }

    @Test fun resumesFromPersistedLatest() {
        val clock = ShareClock(a, last = Hlc(7_000, 3, a), now = { 1_000 })
        assertEquals(Hlc(7_000, 4, a), clock.tick())
    }

    @Test fun textIsAsciiUnderArabicLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            val stamp = Hlc(1_234_567_890_123, 42, a)
            val text = stamp.toString()
            assertTrue(text.all { it in '0'..'9' || it == '.' || it in 'a'..'f' }, text)
            assertEquals(stamp, Hlc.parse(text))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test fun parseRefusesGarbage() {
        for (bad in listOf("12.3", "", "0000000005000.00001.AAAAAAAAAAAAAAAA", "0000000005000.00001.aaaa", "-000000005000.00001.aaaaaaaaaaaaaaaa",
            "0000000005000.-0001.aaaaaaaaaaaaaaaa", "00000000x5000.00001.aaaaaaaaaaaaaaaa", "0000000005000.00001.aaaaaaaaaaaaaaaag", "1.2.aaaaaaaaaaaaaaaa.x"))
            assertFailsWith<IllegalArgumentException>(bad) { Hlc.parse(bad) }
    }
}
