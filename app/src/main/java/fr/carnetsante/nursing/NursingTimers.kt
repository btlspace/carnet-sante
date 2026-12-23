package fr.carnetsante.nursing

import android.Manifest
import android.app.AlarmManager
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
import fr.carnetsante.core.BabyLog
import fr.carnetsante.core.Hours
import fr.carnetsante.core.NursingTimer
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.quickIntent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A breastfeeding or a bottle being timed: its [timer], the profile it is for (an id, never a name), whether it was started in
 * the demo carnet, [finishedAt], when « Terminer » stopped it (from the notification, before the unlock), and for a bottle its
 * [content] (a tile of the form: « breast-milk », « formula », « water », « other »; never a milk's name) and the [volumes] typed
 * before its timer started ([BabyLog.VOLUME], [BabyLog.PREPARED]: numbers of millilitres, nothing that names anyone).
 */
data class RunningNursing(val timer: NursingTimer, val profileId: String, val demo: Boolean, val finishedAt: Long? = null, val content: String? = null,
    val volumes: Map<String, String> = emptyMap()) {
    /** When the breastfeeding ends: when « Terminer » was touched, else [now]. */
    fun endAt(now: Long): Long = finishedAt ?: now
}

/**
 * What was typed in a bottle's form before its timer started ([details]: volume, prepared volume, milk name; and the [note]),
 * for the timer that started at [startedAt]. Kept in memory only, never written outside the vault: if Android closes the app,
 * the volumes come back from the timer ([RunningNursing.volumes]), the milk name and the note are lost (review B31).
 */
data class BottleDraft(val startedAt: Long, val details: Map<String, String>, val note: String)

/**
 * The running meal timer (mockup boards TeteeEnCours and BiberonEnCours, rule 40): a breastfeeding or a bottle, one at a time. It lives outside the vault, in plain preferences, like
 * the widgets' data (rule 27 spirit): the notification's buttons work while the vault is locked. It holds times, a breast and a
 * profile id, never a name; it becomes a meal only through the form, once the vault is open.
 */
object NursingTimers {
    private const val PREFS = "nursing"
    private const val TIMER = "timer"
    private const val PROFILE = "profile"
    private const val DEMO = "demo"
    private const val FINISHED = "finished"
    private const val CONTENT = "content"
    private const val VOLUME = "volume"
    private const val PREPARED = "prepared"
    /** The [RunningNursing.volumes] keys written with the timer, and their pref key. */
    private val volumeKeys = mapOf(BabyLog.VOLUME to VOLUME, BabyLog.PREPARED to PREPARED)
    private const val TOKEN_PREFS = "nursing_token"
    private const val TOKEN = "token"
    private val mutable = MutableStateFlow<RunningNursing?>(null)
    /** The form typed before the bottle timer started; read with [bottleDraftOf]. */
    @Volatile var bottleDraft: BottleDraft? = null
    /**
     * The draft of the timer started at [startedAt]: the one in memory, or after Android closed the app, the volumes kept with
     * the timer ([running], when it is that timer).
     */
    fun bottleDraftOf(startedAt: Long, running: RunningNursing? = null): BottleDraft? = bottleDraft?.takeIf { it.startedAt == startedAt }
        ?: running?.takeIf { it.timer.startedAt == startedAt && it.volumes.isNotEmpty() }?.let { BottleDraft(startedAt, it.volumes, "") }
    private var loaded = false

    /** The timer, read once from the preferences, then kept up to date by every change here. */
    fun state(context: Context): StateFlow<RunningNursing?> { load(context); return mutable.asStateFlow() }
    fun current(context: Context): RunningNursing? { load(context); return mutable.value }

    @Synchronized private fun load(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mutable.value = prefs.getString(TIMER, null)?.let(NursingTimer::decode)?.let { RunningNursing(it, prefs.getString(PROFILE, "").orEmpty(), prefs.getBoolean(DEMO, false), prefs.getLong(FINISHED, 0L).takeIf { t -> t > 0 }, prefs.getString(CONTENT, null),
            volumeKeys.mapNotNull { (key, pref) -> prefs.getString(pref, null)?.let { key to it } }.toMap()) }
        loaded = true
    }

    @Synchronized private fun write(context: Context, running: RunningNursing?) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (running == null) prefs.edit().clear().apply()
        else prefs.edit().putString(TIMER, running.timer.encode()).putString(PROFILE, running.profileId).putBoolean(DEMO, running.demo)
            .apply { if (running.finishedAt != null) putLong(FINISHED, running.finishedAt) else remove(FINISHED) }
            .apply { if (running.content != null) putString(CONTENT, running.content) else remove(CONTENT) }
            .apply { volumeKeys.forEach { (key, pref) -> running.volumes[key]?.let { putString(pref, it) } ?: remove(pref) } }.apply()
        loaded = true
        mutable.value = running
        NursingNotification.update(context, running)
    }

    /**
     * Whether [start] would start a timer now in this carnet ([demo]): false while another one runs there, or a real one runs
     * and this is the demo. Rule 40: one timer at a time, breastfeeding or bottle.
     */
    fun free(context: Context, demo: Boolean, profiles: Set<String>): Boolean {
        val running = current(context) ?: return true
        val orphan = running.demo == demo && running.profileId !in profiles
        return orphan || (running.demo != demo && running.demo)
    }

    /**
     * Starts timing on [side] (a breast, or [NursingTimer.BOTTLE] with its [content]); a timer already running in the same carnet is kept. One left by the demo carnet gives way to the
     * real carnet (and is dropped anyway on leaving the demo); a real one is never replaced from the demo. One of this carnet whose
     * profile is no longer among [profiles] (deleted, or a restored backup) is an orphan nobody can finish: it gives way too.
     */
    fun start(context: Context, profileId: String, demo: Boolean, side: String, profiles: Set<String>, content: String? = null, volumes: Map<String, String> = emptyMap()): Boolean {
        if (!free(context, demo, profiles)) return false
        val bottle = side == NursingTimer.BOTTLE
        write(context, RunningNursing(NursingTimer.begin(side, System.currentTimeMillis()), profileId, demo, content = content.takeIf { bottle },
            volumes = if (bottle) bottleVolumes(volumes) else emptyMap()))
        return true
    }
    /** The volumes of a bottle's form that may be kept with its timer: [BabyLog.VOLUME] and [BabyLog.PREPARED], whole millilitres. */
    fun bottleVolumes(details: Map<String, String>): Map<String, String> = details.filterKeys { it in volumeKeys }
        .filterValues { v -> v.toIntOrNull()?.let { it in 1..BabyLog.MAX_VOLUME_ML } == true }

    /** « Terminer »: the timer stops now and keeps this end time until the meal is saved (or the timer started again). */
    fun finish(context: Context) {
        val running = current(context) ?: return
        if (running.finishedAt != null) return
        val now = System.currentTimeMillis()
        write(context, running.copy(timer = running.timer.pause(now), finishedAt = running.timer.endedAt(now)))
    }
    fun switch(context: Context) = change(context) { it.switch(System.currentTimeMillis()) }
    fun pause(context: Context) = change(context) { it.pause(System.currentTimeMillis()) }
    fun resume(context: Context) = change(context) { it.resume(System.currentTimeMillis()) }
    /** Forgets the timer: « Annuler cette tétée » or « Annuler ce chrono », or (with [startedAt], that timer only) the meal it became was saved. */
    fun clear(context: Context, startedAt: Long? = null) {
        val running = current(context) ?: return
        if (startedAt == null || running.timer.startedAt == startedAt) write(context, null)
    }
    /** Past the longest breastfeeding ([NursingNotification]'s alarm): a timer still counting stops and waits for « Terminer ». */
    fun expire(context: Context) {
        val running = current(context) ?: return
        val now = System.currentTimeMillis()
        // Stopped as « Terminer » would: the meal ends when the limit was reached, not when it is saved hours later.
        if (!running.timer.paused && running.timer.expired(now)) write(context, running.copy(timer = running.timer.pause(now), finishedAt = running.timer.endedAt(now)))
    }

    /** Shows the notification of the timer again (after a restart), read and posted under the lock of [write]: never a stale one. */
    @Synchronized fun refreshNotification(context: Context) { NursingNotification.update(context, current(context)) }

    /** The extra of the notification's « Terminer »: only an intent that carries [token] may stop the timer before the unlock. */
    const val EXTRA_TOKEN = "fr.carnetsante.nursing.TOKEN"

    /**
     * A random value kept on this phone, put in the « Terminer » of the notification: the activity is exported (widgets,
     * shortcuts), so another app could send it the same action; without the value, it only opens the timer's profile.
     */
    @Synchronized fun token(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(TOKEN_PREFS, Context.MODE_PRIVATE)
        prefs.getString(TOKEN, null)?.let { return it }
        val fresh = java.security.SecureRandom().let { r -> ByteArray(16).also(r::nextBytes) }.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(TOKEN, fresh).apply()
        return fresh
    }

    /** Whether [given] is this phone's [token]. */
    fun trusted(context: Context, given: String?): Boolean =
        given != null && java.security.MessageDigest.isEqual(given.toByteArray(), token(context).toByteArray())

    /** A profile deleted: its timer goes with it. */
    fun clearProfile(context: Context, profileId: String, demo: Boolean) { current(context)?.let { if (it.profileId == profileId && it.demo == demo) write(context, null) } }
    /** Leaving or entering the demo: the demo carnet's timer goes with it. */
    fun clearDemo(context: Context) { if (current(context)?.demo == true) write(context, null) }

    private fun change(context: Context, step: (NursingTimer) -> NursingTimer) {
        val running = current(context) ?: return
        // Past the longest breastfeeding, the timer stops counting: it waits for « Terminer ».
        val now = System.currentTimeMillis()
        val next = if (running.timer.expired(now)) running.timer.pause(now) else step(running.timer)
        // Started again after « Terminer »: the end time chosen then no longer holds.
        write(context, running.copy(timer = next, finishedAt = running.finishedAt?.takeIf { next.paused }))
    }
}

/**
 * The notification of a running breastfeeding: « Tétée en cours » with the minutes counting, the active breast, and its three
 * buttons (switch breast, pause or resume, finish); of a bottle: « Biberon en cours », its start, Pause and Terminer (board
 * BiberonEnCours). No name on it, on the lock screen either (rule 40).
 */
object NursingNotification {
    private const val CHANNEL = "tetee-en-cours"
    private const val ID = 4040

    fun update(context: Context, running: RunningNursing?) {
        val manager = NotificationManagerCompat.from(context)
        expiry(context, running?.takeIf { !it.timer.paused })
        if (running == null) { manager.cancel(ID); return }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val channel = NotificationChannel(CHANNEL, "Chrono d'un repas", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Le chrono d'une tétée ou d'un biberon, sans nom"
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        val now = System.currentTimeMillis()
        val timer = running.timer
        val total = timer.total(now)
        val other = if (timer.side == "left") "droite" else "gauche"
        val what = if (timer.bottle) "Biberon" else "Tétée"
        val started = java.time.Instant.ofEpochMilli(timer.startedAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentText(when { timer.bottle -> "Commencé à ${Hours.text(started.hour, started.minute)}"; timer.side == "left" -> "Sein gauche"; else -> "Sein droit" })
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(PendingIntent.getActivity(context, 1, quickIntent(context, QuickAction.NURSING), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if (!timer.bottle) builder.addAction(0, "Passer à $other", broadcast(context, NursingReceiver.SWITCH))
        if (timer.paused) builder.setContentTitle(if (running.finishedAt != null) "$what terminé${if (timer.bottle) "" else "e"} · ${total / 60_000} min, à enregistrer" else "$what en pause · ${total / 60_000} min").setShowWhen(false)
            .addAction(0, "Reprendre", broadcast(context, NursingReceiver.RESUME))
        // Past the longest breastfeeding, an alarm stops the count: the notification stays, « en pause », with « Terminer ».
        else builder.setContentTitle("$what en cours").setUsesChronometer(true).setWhen(now - total).setShowWhen(true)
            .addAction(0, "Pause", broadcast(context, NursingReceiver.PAUSE))
        builder.addAction(0, "Terminer", PendingIntent.getActivity(context, 2,
            quickIntent(context, QuickAction.NURSING_DONE).putExtra(NursingTimers.EXTRA_TOKEN, NursingTimers.token(context)), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        try { manager.notify(ID, builder.build()) } catch (e: SecurityException) { /* revoked meanwhile */ }
    }

    /** Sets the alarm that stops a [running] timer at the longest breastfeeding, or cancels it (paused or no timer). */
    private fun expiry(context: Context, running: RunningNursing?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = broadcast(context, NursingReceiver.EXPIRE)
        if (running == null) { alarms.cancel(operation); return }
        val now = System.currentTimeMillis()
        val at = now + (BabyLog.MAX_FEED_MINUTES * 60_000L - running.timer.total(now)).coerceAtLeast(0L)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
    }

    private fun broadcast(context: Context, action: String): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, NursingReceiver::class.java).setAction(action).setData(Uri.parse("carnet-nursing://$action")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** The notification's « Passer à … », « Pause » and « Reprendre »: they change the timer only, never the vault. Not exported. */
class NursingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            SWITCH -> NursingTimers.switch(context)
            PAUSE -> NursingTimers.pause(context)
            RESUME -> NursingTimers.resume(context)
            EXPIRE -> NursingTimers.expire(context)
        }
    }

    companion object {
        const val SWITCH = "fr.carnetsante.nursing.SWITCH"
        const val PAUSE = "fr.carnetsante.nursing.PAUSE"
        const val RESUME = "fr.carnetsante.nursing.RESUME"
        const val EXPIRE = "fr.carnetsante.nursing.EXPIRE"
    }
}
