package fr.carnetsante.reminders

import android.content.Context

/**
 * Every alarm of the app set again from what is stored outside the vault: the medication reminders and their follow-ups,
 * the appointment reminders, the low-stock alert,
 * the vaccine booster alert and the widgets' midnight refresh; the notification of a breastfeeding being timed is shown again. A restart or a force stop (or a task killer) cancels them all, so this runs at boot, on a
 * clock or zone change, after an update, and each time the app is opened.
 */
object Alarms {
    fun restore(context: Context) {
        ReminderScheduler(context, ReminderStore(context)).apply()
        AppointmentAlarms.apply(context)
        StockAlerts.apply(context)
        VaccineAlerts.apply(context)
        // The widgets' day changes at midnight; a breastfeeding timed before a restart gets its notification back.
        fr.carnetsante.widget.MidnightRefresh.schedule(context)
        fr.carnetsante.nursing.NursingTimers.refreshNotification(context)
    }
}
