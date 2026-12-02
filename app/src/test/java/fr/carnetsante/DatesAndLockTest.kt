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

    @Test fun monthAndYearChoicesStartFromTheStoredDate() {
        val today = LocalDate.of(2026, 12, 1)
        // A vaccine of 12 March 2010 switched to « Mois » or « Année » keeps 2010 and March, not today's.
        assertEquals(java.time.YearMonth.of(2010, 3), Dates.monthYear("2010-03-12", today, paris))
        // A date-time is read in the device's zone: 23:30 UTC on 31 May is 1 June in Paris.
        assertEquals(java.time.YearMonth.of(2010, 6), Dates.monthYear("2010-05-31T23:30:00Z", today, paris))
        assertEquals(java.time.YearMonth.of(2010, 3), Dates.monthYear("2010-03", today, paris))
        // A year only has no month: January, the start of that year.
        assertEquals(java.time.YearMonth.of(2010, 1), Dates.monthYear("2010", today, paris))
        // A new entry, or an unreadable date: today.
        assertEquals(java.time.YearMonth.of(2026, 12), Dates.monthYear(null, today, paris))
        assertEquals(java.time.YearMonth.of(2026, 12), Dates.monthYear("un jour", today, paris))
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
    @Test fun aMeasureKeepsItsStoredDateUntilTheDateOrTimeIsChanged() {
        val today = LocalDate.of(2026, 12, 1); val now = LocalTime.of(10, 15)
        // A partial date from an earlier version: kept as stored while untouched, today's date-time once changed.
        for (partial in listOf("2020-05", "2020")) {
            assertEquals(partial, Dates.measureDate(partial, today, now, touched = false, zone = paris))
            assertEquals("2026-12-01T10:15:00+01:00", Dates.measureDate(partial, today, now, touched = true, zone = paris))
        }
        // A full date-time: kept with its seconds and offset while untouched, or when changed back to the same minute.
        val full = "2025-03-02T08:30:42Z"
        assertEquals(full, Dates.measureDate(full, today, now, touched = false, zone = paris))
        assertEquals(full, Dates.measureDate(full, LocalDate.of(2025, 3, 2), LocalTime.of(9, 30), touched = true, zone = paris))
        assertEquals("2025-03-02T09:45:00+01:00", Dates.measureDate(full, LocalDate.of(2025, 3, 2), LocalTime.of(9, 45), touched = true, zone = paris))
        // A new measure: the date-time chosen.
        assertEquals("2026-12-01T10:15:00+01:00", Dates.measureDate(null, today, now, touched = false, zone = paris))
        assertEquals("mai 2020", Dates.display("2020-05"))
    }
}
