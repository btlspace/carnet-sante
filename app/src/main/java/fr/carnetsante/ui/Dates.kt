package fr.carnetsante.ui

import fr.carnetsante.core.Category
import fr.carnetsante.core.fhirDateTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.Period
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Conversions between FHIR date strings, picker values and French display text. Pure java.time: unit tested on the JVM. */
object Dates {
    private val french = Locale.FRENCH

    /**
     * Whether the date field [key] of a [category] record may be in the future: only a treatment's end date (a course
     * that ends next week; its reminders stop then). Every other date records something that already happened.
     */
    fun futureAllowed(category: Category, key: String): Boolean = (category == Category.TREATMENT && key == "endDate") || (category == Category.VACCINE && key == "nextDose")
    private val day = DateTimeFormatter.ofPattern("d MMMM yyyy", french)
    private val shortDay = DateTimeFormatter.ofPattern("d MMM yyyy", french)
    private val month = DateTimeFormatter.ofPattern("MMMM yyyy", french)
    // Rule 45: « 8:00 », the hour without a leading zero.
    private val time = DateTimeFormatter.ofPattern("H:mm", french)

    /** Material date pickers work with UTC midnight milliseconds. */
    fun toPickerMillis(date: LocalDate): Long = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun fromPickerMillis(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

    fun parseDay(value: String): LocalDate? = runCatching { LocalDate.parse(value.take(10)) }.getOrNull()?.takeIf { value.length >= 10 }

    /** FHIR dateTime for a measure taken at this local date and time, with the device's offset at that moment. */
    fun dateTime(date: LocalDate, time: LocalTime, zone: ZoneId = ZoneId.systemDefault()): String =
        LocalDateTime.of(date, time.withSecond(0).withNano(0)).atZone(zone).toOffsetDateTime().let(::fhirDateTime)

    /**
     * The date a measure is saved with: its stored [prior] date while the date and time fields were not changed ([touched]),
     * so that a partial date ("2020-05", from earlier versions) or seconds and offset are kept; also when they were changed
     * back to the stored minute. Otherwise the [day] and [time] chosen.
     */
    fun measureDate(prior: String?, day: LocalDate, time: LocalTime, touched: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
        if (prior == null) return dateTime(day, time, zone)
        if (!touched) return prior
        val local = if (prior.length > 10) localDateTime(prior, zone) else null
        return if (local != null && day == local.toLocalDate() && time.withSecond(0).withNano(0) == local.toLocalTime().withSecond(0).withNano(0)) prior else dateTime(day, time, zone)
    }

    /**
     * The month and year a form's « Mois » and « Année » choices start from: those of the stored date [prior], whatever its
     * precision (a date-time read in [zone]); January of that year for a year only; [today] for a new entry or an
     * unreadable date.
     */
    fun monthYear(prior: String?, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): YearMonth {
        val text = prior?.trim().orEmpty()
        return when (text.length) {
            4 -> runCatching { Year.parse(text).atMonth(1) }.getOrNull()
            7 -> runCatching { YearMonth.parse(text) }.getOrNull()
            else -> localDateTime(text, zone)?.let { YearMonth.from(it) }
        } ?: YearMonth.from(today)
    }

    /** Local date and time of a FHIR dateTime, as the user would read it on this device. */
    fun localDateTime(value: String, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime? =
        runCatching { OffsetDateTime.parse(value).atZoneSameInstant(zone).toLocalDateTime() }.getOrNull()
            ?: parseDay(value)?.atStartOfDay()

    /** "17 novembre 2026", "novembre 2026", "2026" or "17 nov. 2026 · 9:30", depending on precision. */
    fun display(value: String, short: Boolean = false, zone: ZoneId = ZoneId.systemDefault()): String {
        if (value.isBlank()) return "Date non renseignée"
        val dayFormat = if (short) shortDay else day
        return runCatching {
            when (value.length) {
                4 -> Year.parse(value).toString()
                7 -> YearMonth.parse(value).format(month)
                10 -> LocalDate.parse(value).let { first(it.format(dayFormat), it.dayOfMonth) }
                else -> OffsetDateTime.parse(value).atZoneSameInstant(zone).let { "${first(it.format(dayFormat), it.dayOfMonth)} · ${it.format(time)}" }
            }
        }.getOrElse { value }
    }

    /** « 1er déc. 2026 »: the first of the month is written as it is said. */
    private fun first(text: String, dayOfMonth: Int): String = if (dayOfMonth == 1 && text.startsWith("1 ")) "1er" + text.drop(1) else text

    /** Month heading for the journal, e.g. "Novembre 2026"; partial dates fall back to their year. */
    fun monthHeading(value: String): String = runCatching {
        when {
            value.length >= 7 -> YearMonth.parse(value.take(7)).format(month).replaceFirstChar { it.titlecase(french) }
            value.length == 4 -> value
            else -> "Sans date"
        }
    }.getOrElse { "Sans date" }

    fun age(birthDate: String, today: LocalDate = LocalDate.now()): String {
        val birth = parseDay(birthDate) ?: return ""
        if (birth.isAfter(today)) return ""
        val period = Period.between(birth, today)
        return when {
            period.years >= 2 -> "${period.years} ans"
            period.years == 1 -> if (period.months == 0) "1 an" else "1 an et ${period.months} mois"
            period.months >= 1 -> "${period.months} mois"
            else -> "${period.days} jour${if (period.days > 1) "s" else ""}"
        }
    }

    fun time(value: LocalTime): String = value.format(time)
}
