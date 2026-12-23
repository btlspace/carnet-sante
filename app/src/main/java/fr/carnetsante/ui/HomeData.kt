package fr.carnetsante.ui

import fr.carnetsante.BackupAdvice
import fr.carnetsante.core.*
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

/** The low stocks of a profile, unsorted: [StockAlert.of] orders them for Accueil. */
fun lowStocks(snapshot: Snapshot, profileId: String, today: LocalDate = LocalDate.now()): List<Pair<DirectoryCard, StockStatus>> =
    Directory.cards(snapshot, DirectoryKind.MEDICATION, profileId).mapNotNull { c -> Directory.stock(c, today)?.takeIf { it.low }?.let { c to it } }

/** One row of « À surveiller ». */
sealed interface HomeAlert {
    /** A medication of [StockAlert.of]. */
    data class LowStock(val card: DirectoryCard, val stock: StockStatus) : HomeAlert
    data class AbnormalReport(val report: Entry, val count: Int) : HomeAlert
    data class Booster(val due: VaccineDue) : HomeAlert
    data object NotificationsOff : HomeAlert
    data class Backup(val advice: BackupAdvice) : HomeAlert
    /** A planned dose of yesterday left « Sans réponse » (rule 54): answered from its row, without time limit. */
    data class UnansweredDose(val dose: Dose) : HomeAlert
    /** A pale stool not marked « C'est vu » (rule 40). */
    data class PaleStool(val entry: Entry, val diaper: BabyLog.Diaper) : HomeAlert
}

/** A tile of « En un coup d'œil ». [points] are the last 30 days, as `HealthData.chartPoints` returns them. */
data class HomeTile(val type: String, val value: String, val date: String, val points: List<Pair<LocalDate, List<Double>>>)

/**
 * Planned doses answered « completed » over planned doses, or the number of intakes noted when nothing is planned. [extra]
 * counts the intakes taken outside any planned dose: they never enter [taken]. [days] gives taken and planned for each day.
 */
data class IntakeWeek(val taken: Int, val planned: Int, val noted: Int, val extra: Int = 0, val days: List<Pair<Int, Int>> = emptyList())

/** What the home page shows, computed from the vault: pure functions, nothing reads the clock. */
object HomeData {
    const val ALERT_ROWS = 4
    const val TILES = 4
    const val REPORT_DAYS = 30L
    const val TILE_DAYS = 30L
    private const val WEEK_DAYS = 7L

    /** « Bonjour Sam »: the first word of the profile name, or just « Bonjour » when it is blank. */
    fun greeting(name: String): String = name.trim().split(Regex("\\s+")).firstOrNull { it.isNotEmpty() }?.let { "Bonjour $it" } ?: "Bonjour"

    /** « Mercredi 2 décembre », « Dimanche 1er mars »: weekday, day and month of [today], without the year. */
    fun dateLine(today: LocalDate): String {
        val weekday = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) }
        val day = if (today.dayOfMonth == 1) "1er" else today.dayOfMonth.toString()
        return "$weekday $day ${today.month.getDisplayName(TextStyle.FULL, Locale.FRENCH)}"
    }

    /** Whether [profileId] keeps a mood and sleep diary (on Accueil and in Suivi): a person does, an animal does not. */
    fun daily(snapshot: Snapshot, profileId: String): Boolean = !snapshot.isAnimal(profileId)

    /** The rows of « À surveiller », all of them in display order: pale stools, yesterday's doses without answer, low stocks (as [StockAlert.of] sorts them), abnormal report, boosters, notifications, backup. */
    fun alerts(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId, notificationsOn: Boolean, backup: BackupAdvice,
               now: ZonedDateTime = today.atStartOfDay(zone).plusHours(Reminders.LATE_HOURS)): List<HomeAlert> {
        val out = mutableListOf<HomeAlert>()
        // First: the one the carnet de santé asks to show a doctor.
        BabyLog.paleAlerts(snapshot, profileId).forEach { (entry, diaper) -> out += HomeAlert.PaleStool(entry, diaper) }
        // Rule 54: yesterday's doses never answered; older ones stay in Suivi › Prises and on the medication's page.
        Reminders.dueOn(snapshot, profileId, today.minusDays(1), zone).filter { Reminders.unanswered(it, now) }.forEach { out += HomeAlert.UnansweredDose(it) }
        StockAlert.of(snapshot, profileId, today).forEach { (card, stock) -> out += HomeAlert.LowStock(card, stock) }
        HealthData.latestAbnormalReport(snapshot, profileId)?.let { (report, count) ->
            val day = localDay(report.date, zone)
            if (day != null && !day.isBefore(today.minusDays(REPORT_DAYS))) out += HomeAlert.AbnormalReport(report, count)
        }
        Vaccines.soon(snapshot, profileId, today).forEach { out += HomeAlert.Booster(it) }
        if (!notificationsOn && Reminders.schedules(snapshot).any { it.profileId == profileId }) out += HomeAlert.NotificationsOff
        if (backup != BackupAdvice.NONE) out += HomeAlert.Backup(backup)
        return out
    }

    /** The tiles of « En un coup d'œil »: measure types read in the last [TILE_DAYS] days, most recent first, at most [TILES]. */
    fun tiles(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId): List<HomeTile> {
        val from = today.minusDays(TILE_DAYS)
        val candidates = (HealthData.vitalTypes + listOf("Steps", "ExerciseSession")).mapNotNull { type ->
            val list = HealthData.series(snapshot, profileId, type)
            val last = list.firstOrNull() ?: return@mapNotNull null
            if (list.none { e -> HealthData.day(e, zone)?.let { !it.isBefore(from) } == true }) return@mapNotNull null
            val all = HealthData.chartPoints(list.take(2000), zone, sum = HealthData.summed(type))
            val (value, day) = if (type == "ExerciseSession") {
                listOfNotNull(HealthData.exerciseName(last), HealthData.exerciseMinutes(last)?.let { HealthData.display(type, it) }).joinToString(" · ") to HealthData.day(last, zone)
            } else if (type == "Steps") {
                all.lastOrNull()?.let { (d, v) -> HealthData.display(type, v.first()) to d } ?: return@mapNotNull null
            } else HealthData.summary(last) to HealthData.day(last, zone)
            if (day == null) return@mapNotNull null
            (HealthData.instant(last) ?: Instant.EPOCH) to HomeTile(type, value, if (day == today) "Aujourd'hui" else Dates.display(day.toString(), short = true), all.filter { !it.first.isBefore(from) })
        }
        return candidates.sortedByDescending { it.first }.take(TILES).map { it.second }
    }

    /**
     * The 7 local days ending on the day of [now], in its zone: doses answered « completed » over doses planned, and the intakes
     * noted. A dose of today not due yet at [now] is not planned, unless it is already answered.
     */
    fun intakeWeek(snapshot: Snapshot, profileId: String, now: ZonedDateTime): IntakeWeek {
        val zone = now.zone
        val today = now.toLocalDate()
        val days = (WEEK_DAYS - 1 downTo 0L).map { today.minusDays(it) }
        fun done(intake: Entry?) = intake?.let { Journal.details(it)["intakeStatus"] } == "completed"
        val byDay = days.map { day -> Reminders.dueOn(snapshot, profileId, day, zone).filter { it.intake != null || !it.scheduled.isAfter(now) } }
        val doses = byDay.flatten()
        val taken = doses.count { done(it.intake) }
        val window = days.toSet()
        val intakes = snapshot.entries.filter { it.active && it.profileId == profileId && it.category == Category.INTAKE && localDay(it.date, zone) in window }
        val answers = doses.mapNotNull { it.intake?.id }.toSet()
        return IntakeWeek(taken, doses.size, intakes.size, intakes.count { it.id !in answers && done(it) }, byDay.map { list -> list.count { done(it.intake) } to list.size })
    }

    /**
     * The local day of a stored date: an instant is read in [zone], a bare day is that day; null when unreadable. Not
     * `HealthData.day`, which reads a bare day as midnight of the system zone and so can shift it by a day in another [zone].
     */
    private fun localDay(value: String, zone: ZoneId): LocalDate? =
        runCatching { OffsetDateTime.parse(value).atZoneSameInstant(zone).toLocalDate() }.getOrNull() ?: Dates.parseDay(value)
}
