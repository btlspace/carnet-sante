package fr.carnetsante.widget

import android.content.Context
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
