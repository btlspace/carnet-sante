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
import fr.carnetsante.R
import fr.carnetsante.core.AppointmentReminders
import fr.carnetsante.core.AppointmentSchedule
import fr.carnetsante.core.AppointmentSeen
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.quickIntent
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.ZonedDateTime

/**
 * What the appointment reminders need while the vault is locked, outside it (rule 54): the [AppointmentSchedule]s (ids,
 * dates, counts of points, and a label only with « Afficher le soignant et l'objet »), the [AppointmentSeen] rows and the
 * alarms set (« id|kind »). An unreadable value reads as empty. Writes use `commit()` under one lock.
 */
class AppointmentReminderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("carnet_appointment_reminders", Context.MODE_PRIVATE)

    fun schedules(): List<AppointmentSchedule> = synchronized(LOCK) { read(KEY_SCHEDULES, SCHEDULES) }
    /** Stores the schedules; true if they differ from the stored ones. */
    fun replace(schedules: List<AppointmentSchedule>): Boolean = synchronized(LOCK) {
        if (read(KEY_SCHEDULES, SCHEDULES) == schedules) false else { write(KEY_SCHEDULES, SCHEDULES, schedules); true }
    }
    fun seen(): List<AppointmentSeen> = synchronized(LOCK) { read(KEY_SEEN, SEEN) }
    fun setSeen(seen: List<AppointmentSeen>) { synchronized(LOCK) { write(KEY_SEEN, SEEN, seen) } }
    fun armed(): Set<String> = synchronized(LOCK) { read(KEY_ARMED, ARMED).toSet() }
    fun setArmed(keys: Set<String>) { synchronized(LOCK) { write(KEY_ARMED, ARMED, keys.sorted()) } }

    private fun <T> read(key: String, serializer: KSerializer<List<T>>): List<T> =
        runCatching { prefs.getString(key, null)?.let { json.decodeFromString(serializer, it) } }.getOrNull().orEmpty()
    private fun <T> write(key: String, serializer: KSerializer<List<T>>, value: List<T>) { prefs.edit().putString(key, json.encodeToString(serializer, value)).commit() }

    private companion object {
        val LOCK = Any()
        val json = Json { ignoreUnknownKeys = true }
        val SCHEDULES = ListSerializer(AppointmentSchedule.serializer())
        val SEEN = ListSerializer(AppointmentSeen.serializer())
        val ARMED = ListSerializer(String.serializer())
        const val KEY_SCHEDULES = "schedules"
        const val KEY_SEEN = "seen"
        const val KEY_ARMED = "armed"
    }
}

/**
 * The appointment reminders (mockup board RappelRendezVous, rule 54): one alarm per reminder due
 * (`carnet-appointment://<id>/<kind>`), set again from the store at each change, restart or opening of the app
 * ([Alarms.restore]). Exact when allowed, otherwise inexact. The notification is discreet unless the label was stored,
 * and says only « Rappel de rendez-vous » on the lock screen; a tap opens the appointment once the vault is open.
 */
object AppointmentAlarms {
    const val CHANNEL = "rappels-rendez-vous"
    private val LOCK = Any()

    /** Stores the schedules written from the vault and sets the alarms again when they changed. */
    fun replace(context: Context, schedules: List<AppointmentSchedule>) {
        if (AppointmentReminderStore(context).replace(schedules)) apply(context)
    }

    /** « Afficher le soignant et l'objet » switched off: the labels go from outside the vault at once, whichever carnet is open. */
    fun dropLabels(context: Context) {
        val store = AppointmentReminderStore(context)
        synchronized(LOCK) { store.replace(store.schedules().map { it.copy(label = "") }) }
    }

    /** Sets the alarm of every reminder due, cancels the others, and removes the notifications of appointments gone. */
    fun apply(context: Context, now: ZonedDateTime = ZonedDateTime.now()) {
        val app = context.applicationContext
        val store = AppointmentReminderStore(app)
        synchronized(LOCK) {
            val schedules = store.schedules()
            val before = store.seen()
            val seen = AppointmentReminders.seen(schedules, before, now)
            store.setSeen(seen)
            val due = AppointmentReminders.due(schedules, seen, ReminderSettings(app).appointments.value, now)
            val keys = due.map { key(it.id, it.kind) }.toSet()
            (store.armed() - keys).forEach { k -> k.split('|').takeIf { it.size == 2 }?.let { (id, kind) -> AppointmentReminders.Kind.of(kind)?.let { cancel(app, id, it) } } }
            due.forEach { d -> set(app, maxOf(d.at.toInstant().toEpochMilli(), now.toInstant().toEpochMilli()), intent(app, d.id, d.kind, schedules.first { it.id == d.id }.date)) }
            store.setArmed(keys)
            // A notification still on screen for an appointment deleted, moved or no longer reminded goes.
            val kept = seen.map { it.id to it.date }.toSet()
            before.filter { (it.id to it.date) !in kept }.forEach { NotificationManagerCompat.from(app).cancel(TAG + it.id, NOTIFICATION) }
        }
    }

    /** The alarm of reminder [kind] of [id] went off, for the appointment dated [date]: shown if still due now, once. */
    fun fire(context: Context, id: String, kind: AppointmentReminders.Kind, date: String, now: ZonedDateTime = ZonedDateTime.now()) {
        val app = context.applicationContext
        val store = AppointmentReminderStore(app)
        val schedule = synchronized(LOCK) {
            val schedule = store.schedules().find { it.id == id && it.date == date } ?: return
            val seen = store.seen()
            val due = AppointmentReminders.due(listOf(schedule), seen, ReminderSettings(app).appointments.value, now).find { it.kind == kind } ?: return
            // Delivered early (a stale alarm of an earlier time): set again by apply().
            if (due.at.isAfter(now.plusMinutes(1))) return
            store.setSeen(AppointmentReminders.delivered(seen, id, kind, date))
            store.setArmed(store.armed() - key(id, kind))
            schedule
        }
        // An appointment already started is not announced.
        if (kind == AppointmentReminders.Kind.BEFORE && AppointmentReminders.at(schedule, kind, now.zone)?.plusHours(AppointmentReminders.BEFORE_HOURS)?.isAfter(now) != true) return
        show(app, schedule, kind, now)
    }

    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, "Rappels de rendez-vous", NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = "La veille et 2 h avant un rendez-vous pris"
        channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun show(context: Context, schedule: AppointmentSchedule, kind: AppointmentReminders.Kind, now: ZonedDateTime) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(context)
        // A label left behind is never shown once the setting is off.
        val labelled = if (ReminderSettings(context).appointments.value.details) schedule else schedule.copy(label = "")
        val words = AppointmentReminders.words(labelled, kind, now)
        val open = quickIntent(context, QuickAction.APPOINTMENT, schedule.id)
        val lockScreen = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Carnet Santé · Rappel de rendez-vous").build()
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(words.title)
            .apply { words.text?.let { setContentText(it) } }
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(lockScreen)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        // One notification per appointment: the one of 2 h before replaces that of the day before.
        try { NotificationManagerCompat.from(context).notify(TAG + schedule.id, NOTIFICATION, notification) } catch (e: SecurityException) { /* revoked meanwhile */ }
    }

    private const val TAG = "rendez-vous:"
    private const val NOTIFICATION = 1
    private fun key(id: String, kind: AppointmentReminders.Kind) = "$id|${kind.code}"

    private fun intent(context: Context, id: String, kind: AppointmentReminders.Kind, date: String): Intent =
        Intent(context, AppointmentReminderReceiver::class.java).setAction(AppointmentReminderReceiver.ACTION_FIRE)
            .setData(Uri.parse("carnet-appointment://${Uri.encode(id)}/${kind.code}"))
            .putExtra(AppointmentReminderReceiver.EXTRA_ID, id).putExtra(AppointmentReminderReceiver.EXTRA_KIND, kind.code)
            .putExtra(AppointmentReminderReceiver.EXTRA_DATE, date)

    private fun set(context: Context, at: Long, intent: Intent) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            if (alarms.canScheduleExactAlarms()) { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation); return }
        } catch (e: SecurityException) { /* exact alarms revoked meanwhile: inexact below */ }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
    }

    private fun cancel(context: Context, id: String, kind: AppointmentReminders.Kind) {
        val probe = Intent(context, AppointmentReminderReceiver::class.java).setAction(AppointmentReminderReceiver.ACTION_FIRE)
            .setData(Uri.parse("carnet-appointment://${Uri.encode(id)}/${kind.code}"))
        val operation = PendingIntent.getBroadcast(context, 0, probe, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE) ?: return
        context.getSystemService(AlarmManager::class.java)?.cancel(operation); operation.cancel()
    }
}

/** The alarm of an appointment reminder. Not exported; a few small synchronous writes, then the notification. */
class AppointmentReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val kind = AppointmentReminders.Kind.of(intent.getStringExtra(EXTRA_KIND).orEmpty()) ?: return
        val date = intent.getStringExtra(EXTRA_DATE) ?: return
        AppointmentAlarms.fire(context, id, kind, date)
    }

    companion object {
        const val ACTION_FIRE = "fr.carnetsante.appointment.FIRE"
        const val EXTRA_ID = "id"
        const val EXTRA_KIND = "kind"
        const val EXTRA_DATE = "date"
    }
}
