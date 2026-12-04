package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.test.*

/** What the user test of December 2026 found in the core: search, dates, and doses planned before their reminder existed. */
class UserTestFixesTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun treatment(details: Map<String, String> = emptyMap(), title: String = "Lévothyrox 75 µg") = ClinicalInput(Category.TREATMENT, title, "2026-11-01",
        details = mapOf("status" to "active", "dose" to "1 comprimé", "times" to "08:00,20:00", "reminder" to "on") + details)

    @Test fun searchIgnoresAccentsAndCaseAndWantsEveryWord() {
        val e = Clinical.create("p", treatment())
        val other = Clinical.create("p", treatment(title = "Pénicilline V"))
        val state = Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(e, other))
        assertEquals(listOf(e), state.select(Selection("p", query = "levothyrox")))
        assertEquals(listOf(e), state.select(Selection("p", query = "LÉVOTHYROX 75")))
        assertEquals(listOf(other), state.select(Selection("p", query = "penicilline")))
        assertEquals(emptyList(), state.select(Selection("p", query = "levothyrox 100")))
    }

    @Test fun storedDatesAreReadInFrench() {
        assertEquals("16 déc. 2026", frenchDate("2026-12-16"))
        assertEquals("1er janv. 2019", frenchDate("2019-01-01"))
        assertEquals("décembre 2026", frenchDate("2026-12"))
        assertEquals("2026", frenchDate("2026"))
        assertEquals("bientôt", frenchDate("bientôt"))
    }

    @Test fun aReminderCountsItsDosesFromTheMomentItIsSwitchedOn() {
        val evening = OffsetDateTime.parse("2026-12-04T20:10:00+01:00")
        val input = Reminders.stamped(null, treatment(), evening)
        assertEquals("2026-12-04T20:10:00+01:00", input.details[Reminders.SINCE])
        val e = Clinical.create("p", input)
        assertEquals("2026-12-04T20:10:00+01:00", Clinical.details(e)[Reminders.SINCE])
        val state = Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(e))
        // Neither the 08:00 and 20:00 of the day it was created, nor the days before: the first dose is the next morning.
        assertEquals(emptyList(), Reminders.dueOn(state, "p", LocalDate.parse("2026-12-03"), paris))
        assertEquals(emptyList(), Reminders.dueOn(state, "p", LocalDate.parse("2026-12-04"), paris))
        assertEquals(listOf("08:00", "20:00"), Reminders.dueOn(state, "p", LocalDate.parse("2026-12-05"), paris).map { it.scheduled.toLocalTime().toString() })
    }

    @Test fun theInstantIsKeptUntilTheReminderChanges() {
        val first = OffsetDateTime.parse("2026-12-04T20:10:00+01:00"); val later = OffsetDateTime.parse("2026-12-10T09:00:00+01:00")
        val e = Clinical.create("p", Reminders.stamped(null, treatment(), first))
        // The dose changes, not the times: the instant stays.
        val sameTimes = Reminders.stamped(e, treatment(mapOf("dose" to "2 comprimés")), later)
        assertEquals("2026-12-04T20:10:00+01:00", sameTimes.details[Reminders.SINCE])
        // New times: the doses count from now.
        val newTimes = Reminders.stamped(e, treatment(mapOf("times" to "07:00")), later)
        assertEquals("2026-12-10T09:00:00+01:00", newTimes.details[Reminders.SINCE])
        // Switched off: nothing is kept.
        assertNull(Reminders.stamped(e, treatment(mapOf("reminder" to "off")), later).details[Reminders.SINCE])
        // A treatment saved before this existed keeps counting from its first day.
        val old = Clinical.create("p", treatment())
        assertNull(Reminders.stamped(old, treatment(mapOf("dose" to "2 comprimés")), later).details[Reminders.SINCE])
        assertEquals(2, Reminders.dueOn(Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(old)), "p", LocalDate.parse("2026-11-02"), paris).size)
    }
}
