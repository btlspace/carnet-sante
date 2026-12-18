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
 * A discreet alert on given days, written outside the vault: only days (`AAAA-MM-JJ`) and the last day notified, no name,
 * no quantity. One alarm, at 9:00 on the next day to notify; the notification says what kind of thing to look at and opens
 * the app. [StockAlerts] warns of medications running out, [VaccineAlerts] of vaccine boosters.
 */
class DayAlerts(
    private val prefsName: String, val channel: String, private val channelName: String, private val channelDescription: String,
    private val title: String, private val text: String, private val receiver: Class<out BroadcastReceiver>,
    /** The alarm's intent: kept as they were for the stock alert, so that an alarm set before this class still matches. */
    private val action: String, private val uri: String, private val alarmCode: Int, private val openCode: Int,
) {
    private val hour = LocalTime.of(9, 0)
    private val lock = Any()

    /** Stores the days to notify and sets the alarm again; does nothing when they did not change. */
    fun replace(context: Context, days: List<LocalDate>) {
        val text = days.distinct().sorted().joinToString(",")
        synchronized(lock) {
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
        val next = synchronized(lock) { nextDay(app, now.toLocalDate()) }
        val operation = PendingIntent.getBroadcast(app, alarmCode, intent(app), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (next == null) { alarms.cancel(operation); return }
        // Today's alert, once 9:00 has passed, comes a minute later; held back today (notifications off), it tries again tomorrow.
        val held = synchronized(lock) { prefs(app).getString(KEY_HELD, "") } == now.toLocalDate().toString()
        val day = if (held && !next.isAfter(now.toLocalDate())) now.toLocalDate().plusDays(1) else next
        val at = maxOf(ZonedDateTime.of(day, hour, now.zone), now.plusMinutes(1))
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), operation)
    }

    /**
     * The alarm went off: shows the alert once for today and sets the next one. An alert that could not be shown
     * (notifications off) is not counted as given: it is held for today and comes back from tomorrow, once allowed again.
     */
    fun fire(context: Context) {
        val today = LocalDate.now(ZoneId.systemDefault())
        val due = synchronized(lock) { nextDay(context, today)?.let { !it.isAfter(today) } == true }
        if (due) {
            val shown = show(context)
            synchronized(lock) { prefs(context).edit().putString(if (shown) KEY_NOTIFIED else KEY_HELD, today.toString()).commit() }
        }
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

    /** Shows the alert; false when the app's notifications, this channel or the permission are off. */
    private fun show(context: Context): Boolean {
        // The app's notifications and this alert's own channel: not the medication reminders' channel, which may be off alone.
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        val notificationChannel = NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_DEFAULT)
        notificationChannel.description = channelDescription
        notificationChannel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        manager.createNotificationChannel(notificationChannel)
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, openCode, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return try { NotificationManagerCompat.from(context).notify(channel, 1, notification); true } catch (e: SecurityException) { false /* revoked meanwhile */ }
    }

    private fun intent(context: Context) = Intent(context, receiver).setAction(action).setData(Uri.parse(uri))
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private companion object {
        const val KEY_DAYS = "days"
        const val KEY_NOTIFIED = "notified"
        /** The day an alert due could not be shown: not tried again that day. */
        const val KEY_HELD = "held"
    }
}

/** Medications of the directory running out ([fr.carnetsante.core.Directory.alertDays]). */
val StockAlerts = DayAlerts(
    prefsName = "carnet_stock", channel = "stock-medicaments", channelName = "Stock de médicaments",
    channelDescription = "Alerte quand un médicament est bientôt épuisé",
    title = "Pensez à renouveler un médicament", text = "Ouvrez le carnet pour voir lequel.", receiver = StockAlertReceiver::class.java,
    action = "fr.carnetsante.STOCK_ALERT", uri = "carnet-stock://alert", alarmCode = 0, openCode = 1,
)

/** Vaccine boosters ([fr.carnetsante.core.Vaccines.alertDays]): a month before, then on the day. */
val VaccineAlerts = DayAlerts(
    prefsName = "carnet_vaccines", channel = "rappels-vaccins", channelName = "Rappels de vaccins",
    channelDescription = "Alerte un mois avant un rappel de vaccin, puis le jour prévu",
    title = "Un rappel de vaccin approche", text = "Ouvrez le carnet pour voir lequel.", receiver = VaccineAlertReceiver::class.java,
    action = "fr.carnetsante.VACCINE_ALERT", uri = "carnet-vaccine://alert", alarmCode = 0, openCode = 2,
)

/** The low-stock alarm. Not exported: only [StockAlerts] sets it. */
class StockAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        Thread { try { StockAlerts.fire(context) } finally { result.finish() } }.start()
    }
}

/** The vaccine booster alarm. Not exported: only [VaccineAlerts] sets it. */
class VaccineAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        Thread { try { VaccineAlerts.fire(context) } finally { result.finish() } }.start()
    }
}
