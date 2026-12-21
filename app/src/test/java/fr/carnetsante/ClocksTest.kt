package fr.carnetsante

import fr.carnetsante.ui.Clocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ClocksTest {
    private val paris = ZoneId.of("Europe/Paris")

    @Test fun theClockWakesJustAfterEachMinuteNeverLaterThanAMinute() {
        // 18:11:55.5: half a second after the next minute starts, plus a few ms, so that it never wakes early.
        val t = ZonedDateTime.of(2026, 12, 21, 18, 11, 55, 500_000_000, paris)
        assertEquals(4_550L, Clocks.untilNextMinute(t))
        assertEquals(ZonedDateTime.of(2026, 12, 21, 18, 11, 0, 0, paris), Clocks.minute(t))
        // On the minute: the whole next minute, never more. The day after midnight is reached within a minute of waking up,
        // where one wait until midnight would be counted only while the phone is awake.
        assertEquals(60_050L, Clocks.untilNextMinute(ZonedDateTime.of(2026, 12, 21, 23, 59, 0, 0, paris)))
        assertTrue(Clocks.untilNextMinute(ZonedDateTime.of(2026, 12, 21, 23, 59, 59, 999_999_999, paris)) in 50L..60_050L)
        assertEquals(ZonedDateTime.of(2026, 12, 22, 0, 0, 0, 0, paris).toLocalDate(),
            Clocks.minute(ZonedDateTime.of(2026, 12, 21, 23, 59, 30, 0, paris)).plusMinutes(1).toLocalDate())
    }
}
