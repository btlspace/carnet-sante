package fr.carnetsante.reminders

import android.content.Context

/**
 * Every alarm of the app set again from what is stored outside the vault: the medication reminders, the low-stock alert
 * and the vaccine booster alert. A restart or a force stop (or a task killer) cancels them all, so this runs at boot, on a
 * clock or zone change, after an update, and each time the app is opened.
 */
object Alarms {
    fun restore(context: Context) {
        ReminderScheduler(context, ReminderStore(context)).apply()
        StockAlerts.apply(context)
        VaccineAlerts.apply(context)
    }
}
