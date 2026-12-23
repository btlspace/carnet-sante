package fr.carnetsante.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.carnetsante.MainActivity
import fr.carnetsante.R
import fr.carnetsante.core.ReminderSchedule
import fr.carnetsante.core.fhirDateTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Activity intent of a reminder notification: opens the app on that dose (extras [ReminderReceiver.EXTRA_ID], [ReminderReceiver.EXTRA_OCCURRENCE]). */
const val ACTION_OPEN_REMINDER = "fr.carnetsante.OPEN_REMINDER"

/**
 * The reminder notification. Discreet unless the schedule has a label (mode `named`): « Rappel de prise », « Prévue à
 * 08:00 », and a lock-screen version without any name. Tagged with the treatment id, numbered by the planned instant.
 */
object ReminderNotifications {
    const val CHANNEL = "rappels-medicaments"
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, "Rappels de médicaments", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "Rappels de prise des traitements en cours"
        channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    fun show(context: Context, schedule: ReminderSchedule, occurrence: ZonedDateTime) = post(context, schedule, occurrence, followUp = false)

    /**
     * The one follow-up of a dose left unanswered (mockup board RappelPrise, rule 54): it replaces the reminder (same tag and
     * number), silently, « Prise de 8:00 sans réponse » and « L'avez-vous prise ? » (with a label, the label then « Prise de
     * 8:00 sans réponse »), and offers only « Pris » and « Pas pris ».
     */
    fun showFollowUp(context: Context, schedule: ReminderSchedule, occurrence: ZonedDateTime) = post(context, schedule, occurrence, followUp = true)

    private fun post(context: Context, schedule: ReminderSchedule, occurrence: ZonedDateTime, followUp: Boolean) {
        if (!enabled(context)) return
        ensureChannel(context)
        val id = schedule.id
        val at = fhirDateTime(occurrence.toOffsetDateTime())
        val seconds = occurrence.toEpochSecond()
        val open = Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_REMINDER).setData(uri(id, "open", seconds))
            .putExtra(ReminderReceiver.EXTRA_ID, id).putExtra(ReminderReceiver.EXTRA_OCCURRENCE, at)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val lockScreen = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Carnet Santé · Rappel de médicament").build()
        val time = occurrence.format(TIME)
        val (title, text) = when {
            !followUp -> schedule.label.ifEmpty { "Rappel de prise" } to "Prévue à $time"
            schedule.label.isNotEmpty() -> schedule.label to "Prise de $time sans réponse"
            else -> "Prise de $time sans réponse" to "L'avez-vous prise ?"
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            // The follow-up comes without sound or vibration (rule 54).
            .setSilent(followUp)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(lockScreen)
            .setWhen(occurrence.toInstant().toEpochMilli()).setShowWhen(true)
            .setAutoCancel(true)
            // The dose as written, offset included, read back by [shown].
            .addExtras(Bundle().apply { putString(ReminderReceiver.EXTRA_OCCURRENCE, at) })
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(0, "Pris", answer(context, ReminderReceiver.ACTION_TAKEN, "taken", id, at, seconds))
            // No « Plus tard » on the follow-up: it never comes back (rule 54).
            .apply { if (!followUp) addAction(0, "Plus tard", answer(context, ReminderReceiver.ACTION_SNOOZE, "snooze", id, at, seconds)) }
            .addAction(0, "Pas pris", answer(context, ReminderReceiver.ACTION_SKIPPED, "skipped", id, at, seconds))
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try { NotificationManagerCompat.from(context).notify(id, notificationId(id, seconds), notification) } catch (e: SecurityException) { /* revoked meanwhile */ }
    }

    /** Removes the notification of that dose, if shown; [occurrence] is an ISO date-time with offset. */
    fun cancel(context: Context, id: String, occurrence: String) {
        val seconds = runCatching { OffsetDateTime.parse(occurrence.trim()).toEpochSecond() }.getOrNull() ?: return
        NotificationManagerCompat.from(context).cancel(id, notificationId(id, seconds))
    }

    /** The doses (ISO date-times with offset) of the notifications of a treatment on screen now. */
    fun shown(context: Context, id: String): List<String> {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return emptyList()
        return manager.activeNotifications.filter { it.tag == id }.mapNotNull { it.notification.extras.getString(ReminderReceiver.EXTRA_OCCURRENCE) }
    }

    /** Removes every notification of a treatment that no longer has reminders. */
    fun cancelAll(context: Context, id: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.activeNotifications.filter { it.tag == id }.forEach { manager.cancel(it.tag, it.id) }
    }

    /** Whether a reminder can be shown: notifications allowed for the app (Android 13+: the permission) and the channel not blocked. */
    fun enabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** The same dose written with another offset or format gives the same number. */
    private fun notificationId(id: String, epochSeconds: Long): Int = (id + epochSeconds).hashCode()
    private fun uri(id: String, action: String, epochSeconds: Long): Uri = Uri.parse("carnet-reminder://${Uri.encode(id)}/$action/$epochSeconds")
    private fun answer(context: Context, action: String, path: String, id: String, at: String, seconds: Long): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(action).setData(uri(id, path, seconds))
            .putExtra(ReminderReceiver.EXTRA_ID, id).putExtra(ReminderReceiver.EXTRA_OCCURRENCE, at)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
