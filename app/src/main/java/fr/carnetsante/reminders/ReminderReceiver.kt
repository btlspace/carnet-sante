package fr.carnetsante.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.carnetsante.core.PendingIntake
import fr.carnetsante.core.Reminders
import fr.carnetsante.core.fhirDateTime
import fr.carnetsante.widget.Widgets
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Alarms and notification answers. An answer never opens the vault: it is queued in [ReminderStore] and merged at the
 * next unlock. Not exported; the work is a few small synchronous writes, then a refresh of the widgets.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val occurrence = intent.getStringExtra(EXTRA_OCCURRENCE) ?: return
        val store = ReminderStore(context)
        when (intent.action) {
            ACTION_FIRE -> {
                // Read before scheduleNext, which prunes: an alarm already on its way for a dose answered meanwhile shows nothing.
                val answered = Reminders.alreadyAnswered(store.alarms()[id], store.pending(), id, occurrence)
                // Recorded as delivered first, so that an apply() meanwhile cannot set this dose again; a repeated alarm shows nothing.
                val snoozed = intent.getBooleanExtra(EXTRA_SNOOZED, false)
                // When this « Plus tard » was due, read before snoozeFired clears it: the late bound counts from it.
                val snoozeUntil = if (snoozed) store.alarms()[id]?.takeIf { Reminders.sameDose(it.snoozed, occurrence) }?.snoozeUntil.orEmpty() else ""
                if (snoozed) ReminderScheduler(context, store).snoozeFired(id)
                val fresh = snoozed || ReminderScheduler(context, store).scheduleNext(id, occurrence)
                val at = runCatching { OffsetDateTime.parse(occurrence).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()
                val schedule = store.schedules().find { it.id == id }
                // An alarm delivered long after its dose (the phone was off, Doze) shows nothing, as apply() would not set it;
                // a « Plus tard » counts from when it was due, so that one asked near the bound still comes back.
                val recent = at != null && Reminders.showsDelivered(occurrence, snoozeUntil, ZonedDateTime.now())
                // A dose no longer in the schedule (a « Plus tard » whose time was changed meanwhile) shows nothing: its answer would be dropped.
                val current = schedule?.let { Reminders.isDose(it, occurrence, ZoneId.systemDefault()) } == true
                if (fresh && !answered && recent && current && schedule != null && at != null) {
                    ReminderNotifications.show(context, schedule, at)
                    // Rule 54: one follow-up, an hour after it was last shown, if it stays unanswered.
                    ReminderScheduler(context, store).followUp(id, occurrence)
                }
            }
            ACTION_FOLLOW_UP -> {
                val at = runCatching { OffsetDateTime.parse(occurrence).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()
                val schedule = store.schedules().find { it.id == id }
                // Read before followUpFired, which forgets it: an answer given meanwhile (widget, app) shows nothing.
                val answered = Reminders.alreadyAnswered(store.alarms()[id], store.pending(), id, occurrence)
                if (ReminderScheduler(context, store).followUpFired(id, occurrence) && !answered && schedule != null && at != null)
                    ReminderNotifications.showFollowUp(context, schedule, at)
            }
            ACTION_TAKEN, ACTION_SKIPPED -> {
                store.addPending(PendingIntake(id, occurrence, if (intent.action == ACTION_TAKEN) "completed" else "not-done", fhirDateTime(OffsetDateTime.now())))
                ReminderNotifications.cancel(context, id, occurrence)
                ReminderScheduler(context, store).cancelFollowUp(id, occurrence)
            }
            ACTION_SNOOZE -> {
                // The follow-up counts from when the reminder comes back.
                ReminderScheduler(context, store).cancelFollowUp(id, occurrence)
                ReminderScheduler(context, store).snooze(id, occurrence)
                ReminderNotifications.cancel(context, id, occurrence)
            }
        }
        // A dose that comes due, or an answer: « Prises du jour » shows it. Kept alive until the widgets are refreshed.
        val pending = goAsync()
        Widgets.refresh(context) { pending.finish() }
    }

    companion object {
        const val ACTION_FIRE = "fr.carnetsante.reminder.FIRE"
        const val ACTION_TAKEN = "fr.carnetsante.reminder.TAKEN"
        const val ACTION_SKIPPED = "fr.carnetsante.reminder.SKIPPED"
        const val ACTION_SNOOZE = "fr.carnetsante.reminder.SNOOZE"
        const val ACTION_FOLLOW_UP = "fr.carnetsante.reminder.FOLLOW_UP"
        const val EXTRA_ID = "id"
        const val EXTRA_OCCURRENCE = "occurrence"
        const val EXTRA_SNOOZED = "snoozed"
    }
}
