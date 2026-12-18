package fr.carnetsante.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Refreshes the widgets that read the stores outside the vault. Each refresh bumps [TICK] in the widget's state, so that a
 * session still running reads the stores again instead of recomposing what it had.
 */
object Widgets {
    val TICK = longPreferencesKey("tick")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Refreshes in the background; [done] runs once finished, even on failure (a receiver's goAsync). */
    fun refresh(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        scope.launch { try { refreshNow(app) } finally { done() } }
    }

    suspend fun refreshNow(context: Context) {
        for (widget in listOf<GlanceAppWidget>(DosesWidget(), MoodWidget(), AllInOneWidget())) {
            runCatching {
                GlanceAppWidgetManager(context).getGlanceIds(widget.javaClass).forEach { id ->
                    updateAppWidgetState(context, id) { it[TICK] = System.currentTimeMillis() }
                    widget.update(context, id)
                }
            }
        }
    }
}

/**
 * Refreshes the widgets just after midnight: the doses of the day before do not stay on them until the next periodic update
 * (up to 30 min). One inexact alarm, set again at each run; a restart or a force stop clears it, so [Alarms] sets it again.
 */
object MidnightRefresh {
    fun schedule(context: Context, now: ZonedDateTime = ZonedDateTime.now()) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val at = nextRun(now)
        val operation = PendingIntent.getBroadcast(app, 0, Intent(app, WidgetMidnightReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC, at.toInstant().toEpochMilli(), operation)
    }

    /** One minute past the next midnight of [now]'s zone (the start of the day, a day of a clock change included). */
    fun nextRun(now: ZonedDateTime): ZonedDateTime = LocalDate.from(now).plusDays(1).atStartOfDay(now.zone).plusMinutes(1)
}

/** The midnight alarm of [MidnightRefresh]. Not exported: only the app sets it. */
class WidgetMidnightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MidnightRefresh.schedule(context)
        val pending = goAsync()
        Widgets.refresh(context) { pending.finish() }
    }
}
