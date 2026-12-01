package fr.carnetsante.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.carnetsante.core.PendingIntake
import fr.carnetsante.core.fhirDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Alarms and notification answers. An answer never opens the vault: it is queued in [ReminderStore] and merged at the
 * next unlock. Not exported; all the work is a few small synchronous writes.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val occurrence = intent.getStringExtra(EXTRA_OCCURRENCE) ?: return
        val store = ReminderStore(context)
        when (intent.action) {
            ACTION_FIRE -> {
                val now = ZonedDateTime.now()
                val at = runCatching { OffsetDateTime.parse(occurrence).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()
                val schedule = store.schedules().find { it.id == id }
                if (schedule != null && at != null) ReminderNotifications.show(context, schedule, at)
                // From the later of the dose and now: an inexact alarm may come late, and must not fire again at once.
                if (!intent.getBooleanExtra(EXTRA_SNOOZED, false)) ReminderScheduler(context, store).scheduleNext(id, if (at != null && at.isAfter(now)) at else now)
            }
            ACTION_TAKEN, ACTION_SKIPPED -> {
                store.addPending(PendingIntake(id, occurrence, if (intent.action == ACTION_TAKEN) "completed" else "not-done", fhirDateTime(OffsetDateTime.now())))
                ReminderNotifications.cancel(context, id, occurrence)
            }
            ACTION_SNOOZE -> {
                ReminderScheduler(context, store).snooze(id, occurrence)
                ReminderNotifications.cancel(context, id, occurrence)
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "fr.carnetsante.reminder.FIRE"
        const val ACTION_TAKEN = "fr.carnetsante.reminder.TAKEN"
        const val ACTION_SKIPPED = "fr.carnetsante.reminder.SKIPPED"
        const val ACTION_SNOOZE = "fr.carnetsante.reminder.SNOOZE"
        const val EXTRA_ID = "id"
        const val EXTRA_OCCURRENCE = "occurrence"
        const val EXTRA_SNOOZED = "snoozed"
    }
}
