package fr.carnetsante

import fr.carnetsante.widget.MidnightRefresh
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MidnightRefreshTest {
    private val paris = ZoneId.of("Europe/Paris")

    @Test fun theWidgetsRefreshJustAfterTheNextMidnight() {
        assertEquals(ZonedDateTime.of(2026, 12, 19, 0, 1, 0, 0, paris), MidnightRefresh.nextRun(ZonedDateTime.of(2026, 12, 18, 22, 15, 0, 0, paris)))
        // Already past midnight by a few seconds: the next one, not this one.
        assertEquals(ZonedDateTime.of(2026, 12, 20, 0, 1, 0, 0, paris), MidnightRefresh.nextRun(ZonedDateTime.of(2026, 12, 19, 0, 0, 30, 0, paris)))
        // The night of a clock change still has a midnight.
        assertEquals(ZonedDateTime.of(2027, 3, 28, 0, 1, 0, 0, paris), MidnightRefresh.nextRun(ZonedDateTime.of(2027, 3, 27, 23, 0, 0, 0, paris)))
    }
}
