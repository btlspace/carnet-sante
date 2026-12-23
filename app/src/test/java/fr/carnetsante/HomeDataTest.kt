package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.Dates
import fr.carnetsante.ui.HealthData
import fr.carnetsante.ui.HomeAlert
import fr.carnetsante.ui.HomeData
import fr.carnetsante.ui.IntakeWeek
import fr.carnetsante.ui.JournalData
import fr.carnetsante.ui.StockAlert
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class HomeDataTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val today = LocalDate.parse("2026-12-02")
    /** The end of [today] in Paris: every dose of the day is due. */
    private val evening = ZonedDateTime.of(today.atTime(23, 59), paris)
    private val profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou"))

    private fun treatment(title: String, profile: String = "p1", times: String = "08:00,20:00", reminder: String = "on") =
        Clinical.create(profile, ClinicalInput(Category.TREATMENT, title, "2026-11-01",
            details = mapOf("status" to "active", "dose" to "1 comprimé", "times" to times, "reminder" to reminder)))
    // Counted at 7:00 before the day's two intakes: 6 - 2 that day - 2 the next = 2 left, low but not empty.
    private fun lowStock(title: String) = DirectoryItem(kind = DirectoryKind.MEDICATION, name = title, profileId = "p1", form = "comprimé",
        stock = listOf(StockEvent(date = "2026-12-01T07:00:00+01:00", quantity = 6.0)))
    private fun report(date: String) = Clinical.create("p1", ClinicalInput(Category.LAB, "Bilan", date, results = listOf(ResultInput("TSH", "9", "mUI/L", high = "5"))))
    private fun booster() = Clinical.create("p1", ClinicalInput(Category.VACCINE, "Tétanos", "2016-01-10", details = mapOf("nextDose" to "2026-06-01")))
    private fun measure(type: String, at: String, value: String, second: String = "") =
        Clinical.create("p1", ClinicalInput(if (type in HealthData.activityTypes) Category.ACTIVITY else Category.MEASURE, HealthData.label(type), at, measure = type, value = value, secondValue = if (type == "Steps") "60" else second))

    private fun snapshot(vararg entries: Entry, items: List<DirectoryItem> = emptyList()): Snapshot =
        items.fold(Snapshot(profiles = profiles, entries = entries.toList()).validate()) { s, i -> Directory.save(s, i) }
    private fun alerts(s: Snapshot, notificationsOn: Boolean = true, backup: BackupAdvice = BackupAdvice.NONE, on: LocalDate = today) =
        HomeData.alerts(s, "p1", on, paris, notificationsOn, backup)

    @Test fun greetingName() {
        assertEquals("Bonjour Sam", HomeData.greeting("Sam"))
        assertEquals("Bonjour Jean-Marc", HomeData.greeting("Jean-Marc Dupont"))
        assertEquals("Bonjour", HomeData.greeting("  "))
    }

    @Test fun dateLineHasTheWeekdayAndNoYear() {
        assertEquals("Mercredi 2 décembre", HomeData.dateLine(LocalDate.parse("2026-12-02")))
        assertEquals("Dimanche 1er mars", HomeData.dateLine(LocalDate.parse("2026-03-01")))
    }

    @Test fun dailyNotesAreForPeopleOnly() {
        val s = Snapshot(profiles = profiles + Profile("a1", "Rex", kind = ProfileKind.ANIMAL, species = "chien")).validate()
        assertTrue(HomeData.daily(s, "p1"))
        assertFalse(HomeData.daily(s, "a1"))
    }

    @Test fun emptyProfile() {
        val s = snapshot()
        assertTrue(alerts(s, notificationsOn = false).isEmpty())
        assertTrue(HomeData.tiles(s, "p1", today, paris).isEmpty())
        assertEquals(IntakeWeek(0, 0, 0), HomeData.intakeWeek(s, "p1", evening).copy(days = emptyList()))
    }

    @Test fun alertsAreOrderedAndCapped() {
        val s = snapshot(treatment("Lévothyroxine 75 µg"), treatment("Metformine 500 mg"), report("2026-11-20"), booster(),
            items = listOf(lowStock("Lévothyroxine 75 µg"), lowStock("Metformine 500 mg")))
        // Yesterday's four doses come first, never answered (rule 54); the rest follows.
        val all = alerts(s, notificationsOn = false, backup = BackupAdvice.URGE)
        assertEquals(4, all.takeWhile { it is HomeAlert.UnansweredDose }.size)
        val list = all.drop(4)
        assertEquals(listOf("LowStock", "LowStock", "AbnormalReport", "Booster", "NotificationsOff", "Backup"), list.map { it::class.simpleName })
        assertEquals(1, (list[2] as HomeAlert.AbnormalReport).count)
        assertEquals(BackupAdvice.URGE, (list[5] as HomeAlert.Backup).advice)
    }

    @Test fun yesterdaysUnansweredDosesAreWatchedUntilAnswered() {
        val t = treatment("Lévothyroxine 75 µg", times = "08:00")
        val answered = Clinical.create("p1", ClinicalInput(Category.INTAKE, t.title, "2026-12-01T08:05:00+01:00",
            details = mapOf("intakeStatus" to "completed", "treatment" to t.id, "scheduled" to "2026-12-01T08:00:00+01:00")))
        val open = alerts(snapshot(t)).filterIsInstance<HomeAlert.UnansweredDose>()
        assertEquals(listOf(ZonedDateTime.of(LocalDate.parse("2026-12-01").atTime(8, 0), paris)), open.map { it.dose.scheduled })
        assertTrue(alerts(snapshot(t, answered)).none { it is HomeAlert.UnansweredDose })
        // The day before yesterday is left to Suivi › Prises.
        assertEquals(listOf(ZonedDateTime.of(LocalDate.parse("2026-12-02").atTime(8, 0), paris)),
            alerts(snapshot(t), on = today.plusDays(1)).filterIsInstance<HomeAlert.UnansweredDose>().map { it.dose.scheduled })
    }

    @Test fun lowStocksFollowTheStockAlertEmptyFirst() {
        val empty = lowStock("Metformine 500 mg").copy(stock = listOf(StockEvent(date = "2026-12-01T07:00:00+01:00", quantity = 0.0)))
        val s = snapshot(treatment("Lévothyroxine 75 µg"), treatment("Metformine 500 mg"), items = listOf(lowStock("Lévothyroxine 75 µg"), empty))
        val low = alerts(s).filterIsInstance<HomeAlert.LowStock>()
        assertEquals(listOf("Metformine 500 mg", "Lévothyroxine 75 µg"), low.map { it.card.name })
        assertEquals(StockAlert.of(s, "p1", today), low.map { it.card to it.stock })
    }

    @Test fun oldReportIsNoLongerAnAlert() {
        fun reports(date: String) = alerts(snapshot(report(date))).filterIsInstance<HomeAlert.AbnormalReport>()
        assertTrue(reports("2026-10-20").isEmpty())
        assertEquals(1, reports("2026-11-02").size)
        assertEquals("a future-dated report is shown", 1, reports("2026-12-05").size)
    }

    @Test fun notificationsAlertNeedsAReminderOfThisProfile() {
        val other = snapshot(treatment("Lévothyroxine 75 µg", profile = "p2"))
        assertTrue(alerts(other, notificationsOn = false).none { it is HomeAlert.NotificationsOff })
        val own = snapshot(treatment("Lévothyroxine 75 µg"))
        assertTrue(alerts(own, notificationsOn = false).any { it is HomeAlert.NotificationsOff })
        assertTrue(alerts(own, notificationsOn = true).none { it is HomeAlert.NotificationsOff })
    }

    @Test fun tilesKeepRecentTypesMostRecentFirst() {
        val s = snapshot(measure("BloodPressure", "2026-12-01T08:00:00+01:00", "120", "80"), measure("Steps", "2026-12-02T09:00:00+01:00", "5000"),
            measure("BloodGlucose", "2026-10-01T08:00:00+02:00", "95"), measure("SleepSession", "2026-12-02T07:00:00+01:00", "480"))
        val tiles = HomeData.tiles(s, "p1", today, paris)
        assertEquals(listOf("Steps", "BloodPressure"), tiles.map { it.type })
        assertEquals("Aujourd'hui", tiles[0].date)
        assertEquals(HealthData.display("Steps", 5000.0), tiles[0].value)
        assertEquals(Dates.display("2026-12-01", short = true), tiles[1].date)
        assertEquals(listOf(LocalDate.parse("2026-12-01") to listOf(120.0, 80.0)), tiles[1].points)
        val six = snapshot(measure("BloodPressure", "2026-12-01T08:00:00+01:00", "120", "80"), measure("HeartRate", "2026-12-01T09:00:00+01:00", "70"),
            measure("BloodGlucose", "2026-12-01T10:00:00+01:00", "95"), measure("OxygenSaturation", "2026-12-01T11:00:00+01:00", "98"),
            measure("BodyTemperature", "2026-12-01T12:00:00+01:00", "37"), measure("Steps", "2026-12-02T09:00:00+01:00", "5000"))
        assertEquals(4, HomeData.tiles(six, "p1", today, paris).size)
    }

    @Test fun intakeWeekCountsAnsweredDoses() {
        val t = treatment("Lévothyroxine 75 µg")
        val bare = snapshot(t)
        fun dose(day: String, time: String) = Reminders.dueOn(bare, "p1", LocalDate.parse(day), paris).single { it.scheduled.toLocalTime().toString() == time }
        fun answer(day: String, time: String, status: String) = Clinical.create("p1", JournalData.doseInput(dose(day, time), status, "${day}T${time}:05+01:00"))
        val manual = Clinical.create("p1", ClinicalInput(Category.INTAKE, "Paracétamol 1 g", "2026-11-30T12:00:00+01:00", details = mapOf("dose" to "1 g", "intakeStatus" to "completed")))
        val s = snapshot(t, answer("2026-11-27", "08:00", "completed"), answer("2026-11-30", "20:00", "completed"), answer("2026-12-02", "08:00", "completed"),
            answer("2026-12-01", "08:00", "not-done"), manual)
        val week = HomeData.intakeWeek(s, "p1", evening)
        // The intake noted outside the plan is counted apart: it never enters « 3 sur 14 ».
        assertEquals(IntakeWeek(taken = 3, planned = 14, noted = 5, extra = 1), week.copy(days = emptyList()))
        assertEquals(7, week.days.size); assertEquals(3, week.days.sumOf { it.first }); assertEquals(14, week.days.sumOf { it.second })
    }

    @Test fun aDoseLaterTodayIsNotPlannedYetUnlessAnswered() {
        val t = treatment("Lévothyroxine 75 µg")
        val bare = snapshot(t)
        val noon = ZonedDateTime.of(today.atTime(12, 0), paris)
        // Six full days of two doses, then today's 08:00: the 20:00 dose is not due yet.
        assertEquals(IntakeWeek(taken = 0, planned = 13, noted = 0), HomeData.intakeWeek(bare, "p1", noon).copy(days = emptyList()))
        val evening20 = Reminders.dueOn(bare, "p1", today, paris).single { it.scheduled.toLocalTime().toString() == "20:00" }
        val early = snapshot(t, Clinical.create("p1", JournalData.doseInput(evening20, "completed", "2026-12-02T11:30:00+01:00")))
        assertEquals(IntakeWeek(taken = 1, planned = 14, noted = 1), HomeData.intakeWeek(early, "p1", noon).copy(days = emptyList()))
    }

    @Test fun todayFollowsTheClock() {
        val s = snapshot(treatment("Lévothyroxine 75 µg"), measure("BloodPressure", "2026-12-02T08:00:00+01:00", "120", "80"),
            Clinical.create("p1", ClinicalInput(Category.INTAKE, "Paracétamol 1 g", "2026-11-26T12:00:00+01:00", details = mapOf("dose" to "1 g", "intakeStatus" to "completed"))))
        assertEquals("Aujourd'hui", HomeData.tiles(s, "p1", today, paris).single().date)
        val next = LocalDate.parse("2026-12-03")
        assertEquals(Dates.display("2026-12-02", short = true), HomeData.tiles(s, "p1", next, paris).single().date)
        // 2026-11-26 is the first day of the window ending on the 2nd, and falls out of the one ending on the 3rd.
        assertEquals(1, HomeData.intakeWeek(s, "p1", evening).noted)
        assertEquals(0, HomeData.intakeWeek(s, "p1", ZonedDateTime.of(next.atTime(23, 59), paris)).noted)
    }
}
