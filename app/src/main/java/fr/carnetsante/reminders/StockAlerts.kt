package fr.carnetsante.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.carnetsante.MainActivity
import fr.carnetsante.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The low-stock alert of the directory's medications. Outside the vault, only days are written (`AAAA-MM-JJ`, from
 * [fr.carnetsante.core.Directory.alertDays]) and the last day notified: no name, no quantity. One alarm, at 9:00 on the
 * next day to notify; the notification is discreet (« Pensez à renouveler un médicament ») and opens the app.
 */
object StockAlerts {
    const val CHANNEL = "stock-medicaments"
    private const val ACTION_FIRE = "fr.carnetsante.STOCK_ALERT"
    private val HOUR = LocalTime.of(9, 0)
    private val LOCK = Any()

    /** Stores the days to notify and sets the alarm again; does nothing when they did not change. */
    fun replace(context: Context, days: List<LocalDate>) {
        val text = days.distinct().sorted().joinToString(",")
        synchronized(LOCK) {
            val prefs = prefs(context)
            if (prefs.getString(KEY_DAYS, "") == text) return
            prefs.edit().putString(KEY_DAYS, text).commit()
        }
        apply(context)
    }

    /** Sets the alarm of the next day not notified yet, or cancels it when there is none. */
    fun apply(context: Context, now: ZonedDateTime = ZonedDateTime.now()) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val next = synchronized(LOCK) { nextDay(app, now.toLocalDate()) }
        val operation = PendingIntent.getBroadcast(app, 0, intent(app), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (next == null) { alarms.cancel(operation); return }
        // Today's alert, once 9:00 has passed (stock counted in the afternoon), comes a minute later.
        val at = maxOf(ZonedDateTime.of(next, HOUR, now.zone), now.plusMinutes(1))
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), operation)
    }

    /** The alarm went off: shows the alert once for today and sets the next one. */
    fun fire(context: Context) {
        val today = LocalDate.now(ZoneId.systemDefault())
        val due = synchronized(LOCK) {
            val day = nextDay(context, today)
            if (day != null && !day.isAfter(today)) { prefs(context).edit().putString(KEY_NOTIFIED, today.toString()).commit(); true } else false
        }
        if (due) show(context)
        apply(context)
    }

    /** The first stored day after the last one notified, not before today (an old day still due is shown today). */
    private fun nextDay(context: Context, today: LocalDate): LocalDate? {
        val prefs = prefs(context)
        val notified = prefs.getString(KEY_NOTIFIED, "").orEmpty().let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val days = prefs.getString(KEY_DAYS, "").orEmpty().split(",").mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.sorted()
        // A day already past but never notified (phone off) is notified today; never twice the same day.
        return days.filter { notified == null || it.isAfter(notified) }.map { maxOf(it, today) }.firstOrNull { notified == null || it.isAfter(notified) }
    }

    private fun show(context: Context) {
        if (!ReminderNotifications.enabled(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL, "Stock de médicaments", NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = "Alerte quand un médicament est bientôt épuisé"
        channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        manager.createNotificationChannel(channel)
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Pensez à renouveler un médicament")
            .setContentText("Ouvrez le carnet pour voir lequel.")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try { NotificationManagerCompat.from(context).notify(CHANNEL, 1, notification) } catch (e: SecurityException) { /* revoked meanwhile */ }
    }

    private fun intent(context: Context) = Intent(context, StockAlertReceiver::class.java).setAction(ACTION_FIRE).setData(Uri.parse("carnet-stock://alert"))
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("carnet_stock", Context.MODE_PRIVATE)
    private const val KEY_DAYS = "days"
    private const val KEY_NOTIFIED = "notified"
}

/** The low-stock alarm. Not exported: only [StockAlerts] sets it. */
class StockAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        Thread { try { StockAlerts.fire(context) } finally { result.finish() } }.start()
    }
}
