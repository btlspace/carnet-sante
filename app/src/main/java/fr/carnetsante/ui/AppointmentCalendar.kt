package fr.carnetsante.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import fr.carnetsante.core.Appointments
import fr.carnetsante.core.Clinical
import fr.carnetsante.core.Entry
import fr.carnetsante.core.Vocabulary
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The event offered to the phone's calendar for an appointment (mockup « Ajouter un rendez-vous à l'agenda »). [allDay]
 * when the appointment has no time: [begin] and [end] are then UTC midnights, as Android's calendar expects.
 */
data class CalendarEvent(val title: String, val begin: Long, val end: Long, val allDay: Boolean, val location: String, val description: String)

/**
 * Builds the event and opens the calendar app with it, already filled in: the person checks and saves it there. No calendar
 * permission is needed, and Carnet santé never reads the calendar. A calendar is often synchronised online, so the event
 * carries only the practitioner, the date and the address, unless the reason and the list are asked for ([withDetails]).
 */
object AppointmentCalendar {
    /** Length of an appointment with a time. */
    const val MINUTES = 30L

    /** « Rendez-vous Dr Martin », else « Rendez-vous médical »; with details, the title of the consultation is added. */
    fun title(entry: Entry, withDetails: Boolean): String {
        val who = entry.practitioner.trim()
        val base = if (who.isEmpty()) "Rendez-vous médical" else "Rendez-vous $who"
        val what = entry.title.trim().takeIf { withDetails && it.isNotEmpty() && Vocabulary.key(it) != Vocabulary.key(who) }
        return if (what == null) base else "$base · $what"
    }

    /** « Téléconsultation » or « Visite à domicile » when that is the place, else the address of the practitioner's card. */
    fun location(entry: Entry, address: String): String = when (Clinical.details(entry)["setting"]) {
        "VR" -> "Téléconsultation"
        "HH" -> "Visite à domicile"
        else -> address.trim()
    }

    /** The reason and the « À préparer » list, one point per line; empty without [withDetails]. */
    fun description(entry: Entry, withDetails: Boolean): String {
        if (!withDetails) return ""
        val reason = Clinical.details(entry)["reason"].orEmpty().trim()
        val items = Appointments.items(entry)
        return buildList {
            if (reason.isNotEmpty()) add("Motif : $reason")
            if (items.isNotEmpty()) { add("À préparer :"); items.forEach { add("- ${it.text}") } }
        }.joinToString("\n")
    }

    /** The event of [entry]; null when it has no day. */
    fun event(entry: Entry, address: String, withDetails: Boolean, zone: ZoneId = ZoneId.systemDefault()): CalendarEvent? {
        val day: LocalDate = Appointments.day(entry.date, zone) ?: return null
        val time = Appointments.time(entry.date, zone)
        val (begin, end) = if (time == null) day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli().let { it to it + 86_400_000L }
            else day.atTime(time).atZone(zone).toInstant().toEpochMilli().let { it to it + MINUTES * 60_000L }
        return CalendarEvent(title(entry, withDetails), begin, end, time == null, location(entry, address), description(entry, withDetails))
    }

    /** Opens the calendar app on a new event; false when the phone has none. */
    fun open(context: Context, event: CalendarEvent): Boolean {
        val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, event.title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, event.allDay)
        if (event.location.isNotEmpty()) intent.putExtra(CalendarContract.Events.EVENT_LOCATION, event.location)
        if (event.description.isNotEmpty()) intent.putExtra(CalendarContract.Events.DESCRIPTION, event.description)
        return try { context.startActivity(intent); true } catch (_: ActivityNotFoundException) { false }
    }
}
