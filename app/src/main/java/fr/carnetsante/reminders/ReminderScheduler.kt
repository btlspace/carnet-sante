package fr.carnetsante.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import fr.carnetsante.core.Reminders
import fr.carnetsante.core.fhirDateTime
import java.time.ZonedDateTime

/**
 * One alarm per treatment (`carnet-reminder://<id>`) for its next reminder, and one more for a « Plus tard »
 * (`carnet-reminder://<id>/snooze`). Exact when the user allows it, otherwise inexact (a few minutes late at most).
 */
class ReminderScheduler(context: Context, private val store: ReminderStore) {
    private val context = context.applicationContext
    private val alarms: AlarmManager? = this.context.getSystemService(AlarmManager::class.java)

    /** Sets the next alarm of every stored schedule from [now] and cancels the alarms and notifications of the others. */
    fun apply(now: ZonedDateTime = ZonedDateTime.now()) {
        synchronized(LOCK) {
            val schedules = store.schedules()
            val ids = schedules.map { it.id }
            (store.armed() - ids.toSet()).forEach { id ->
                cancel(intent(id, snooze = false)); cancel(intent(id, snooze = true))
                ReminderNotifications.cancelAll(context, id)
            }
            ids.forEach { scheduleNext(it, now) }
            store.setArmed(ids)
        }
    }

    /** Sets the alarm of the first reminder strictly after [after], or cancels it once the schedule has ended or is gone. */
    fun scheduleNext(id: String, after: ZonedDateTime) {
        synchronized(LOCK) {
            val next = store.schedules().find { it.id == id }?.let { Reminders.next(it, after) }
            if (next == null) { cancel(intent(id, snooze = false)); return }
            set(next.toInstant().toEpochMilli(), intent(id, snooze = false).putExtra(ReminderReceiver.EXTRA_OCCURRENCE, fhirDateTime(next.toOffsetDateTime())))
        }
    }

    /** Shows the dose [occurrence] again in [Reminders.SNOOZE_MINUTES] minutes. */
    fun snooze(id: String, occurrence: String) {
        val at = System.currentTimeMillis() + Reminders.SNOOZE_MINUTES * 60_000L
        set(at, intent(id, snooze = true).putExtra(ReminderReceiver.EXTRA_OCCURRENCE, occurrence))
    }

    fun canExact(): Boolean = alarms?.canScheduleExactAlarms() ?: false

    private fun intent(id: String, snooze: Boolean): Intent =
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE)
            .setData(Uri.parse("carnet-reminder://${Uri.encode(id)}${if (snooze) "/snooze" else ""}"))
            .putExtra(ReminderReceiver.EXTRA_ID, id).putExtra(ReminderReceiver.EXTRA_SNOOZED, snooze)

    private fun set(at: Long, intent: Intent) {
        val alarms = alarms ?: return
        val operation = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            if (alarms.canScheduleExactAlarms()) { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation); return }
        } catch (e: SecurityException) { /* exact alarms revoked meanwhile: inexact below */ }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
    }

    private fun cancel(intent: Intent) {
        val operation = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE) ?: return
        alarms?.cancel(operation); operation.cancel()
    }

    private companion object { val LOCK = Any() }
}
