package fr.carnetsante.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class Granularity(val label: String) { DAY("Jour"), WEEK("Semaine"), MONTH("Mois") }

/** A day, a Monday-to-Sunday week or a calendar month; both bounds are included. */
data class Period(val start: LocalDate, val end: LocalDate, val label: String)

object Periods {
    private val dayFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    fun format(day: LocalDate): String = day.format(dayFormat)

    fun of(day: LocalDate, granularity: Granularity): Period = when (granularity) {
        Granularity.DAY -> Period(day, day, format(day))
        Granularity.WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { Period(it, it.plusDays(6), "Semaine du ${format(it)}") }
        Granularity.MONTH -> day.withDayOfMonth(1).let { Period(it, it.with(TemporalAdjusters.lastDayOfMonth()), "${it.month.getDisplayName(TextStyle.FULL, Locale.FRENCH).replaceFirstChar(Char::titlecase)} ${it.year}") }
    }

    /** A plain `YYYY-MM-DD` is read as is; a date-time with offset is read on the calendar of [zone]. Null otherwise. */
    fun localDay(date: String, zone: ZoneId): LocalDate? =
        runCatching { LocalDate.parse(date) }.getOrNull() ?: runCatching { OffsetDateTime.parse(date).atZoneSameInstant(zone).toLocalDate() }.getOrNull()
}
