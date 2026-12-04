package fr.carnetsante.reminders

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.carnetsante.widget.Widgets

/** Exported for system broadcasts only (restart, clock or time zone change, app update, exact alarms allowed); it only reschedules and refreshes the widgets. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> { ReminderScheduler(context, ReminderStore(context)).apply(); StockAlerts.apply(context); VaccineAlerts.apply(context)
                // The day's doses move with the clock and the zone.
                val pending = goAsync()
                Widgets.refresh(context) { pending.finish() }
            }
        }
    }
}
