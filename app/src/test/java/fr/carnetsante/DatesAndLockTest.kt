package fr.carnetsante

import fr.carnetsante.core.validDate
import fr.carnetsante.ui.Dates
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class DatesAndLockTest {
    private val paris = ZoneId.of("Europe/Paris")

    @Test fun pickerMillisRoundTripIsTimezoneIndependent() {
        val date = LocalDate.of(1987, 3, 31)
        assertEquals(date, Dates.fromPickerMillis(Dates.toPickerMillis(date)))
        assertEquals(0L, Dates.toPickerMillis(LocalDate.of(1970, 1, 1)))
    }

    @Test fun measureDateTimeUsesLocalOffsetAndIsValidFhir() {
        val winter = Dates.dateTime(LocalDate.of(2026, 11, 17), LocalTime.of(9, 30, 42), paris)
        assertEquals("2026-11-17T09:30:00+01:00", winter)
        assertTrue(validDate(winter))
        assertEquals("2026-07-01T08:00:00+02:00", Dates.dateTime(LocalDate.of(2026, 7, 1), LocalTime.of(8, 0), paris))
        assertEquals(LocalTime.of(9, 30), Dates.localDateTime(winter, paris)!!.toLocalTime())
    }

    @Test fun displayFollowsPrecisionInFrench() {
        assertEquals("17 novembre 2026", Dates.display("2026-11-17"))
        assertEquals("novembre 2026", Dates.display("2026-11"))
        assertEquals("2026", Dates.display("2026"))
        assertEquals("17 nov. 2026 · 09:30", Dates.display("2026-11-17T09:30:00+01:00", short = true, zone = paris))
        assertEquals("Date non renseignée", Dates.display(""))
        assertEquals("pas une date", Dates.display("pas une date"))
        assertEquals("Novembre 2026", Dates.monthHeading("2026-11-17T09:30:00+01:00"))
    }

    @Test fun ageIsReadable() {
        val today = LocalDate.of(2026, 11, 18)
        assertEquals("39 ans", Dates.age("1987-03-31", today))
        assertEquals("1 an et 2 mois", Dates.age("2025-09-10", today))
        assertEquals("3 mois", Dates.age("2026-08-01", today))
        assertEquals("", Dates.age("", today))
        assertEquals("", Dates.age("2027-01-01", today))
    }

    @Test fun lockGraceDependsOnSettingAndSystemFlows() {
        assertEquals(0L, LockPolicy.graceMillis(0, systemFlow = false))
        assertEquals(LockPolicy.SYSTEM_FLOW_SECONDS * 1000L, LockPolicy.graceMillis(0, systemFlow = true))
        assertEquals(900_000L, LockPolicy.graceMillis(900, systemFlow = true))
        assertFalse(LockPolicy.expired(0L, 1_000_000L, 0L))
        assertFalse(LockPolicy.expired(1_000L, 60_999L, 60_000L))
        assertTrue(LockPolicy.expired(1_000L, 61_000L, 60_000L))
        assertEquals(LockPolicy.DEFAULT_SECONDS, LockPolicy.sanitize(42))
    }

    @Test fun anUnlockStillOpeningTheVaultFollowsTheBackgroundPolicy() {
        assertNull(LockPolicy.onBackground(unlocked = false, opening = false, settingSeconds = 0, systemFlow = false))
        assertEquals(0L, LockPolicy.onBackground(unlocked = false, opening = true, settingSeconds = 0, systemFlow = false))
        assertEquals(60_000L, LockPolicy.onBackground(unlocked = false, opening = true, settingSeconds = 60, systemFlow = false))
        assertEquals(LockPolicy.SYSTEM_FLOW_SECONDS * 1000L, LockPolicy.onBackground(unlocked = true, opening = false, settingSeconds = 0, systemFlow = true))
    }
}
