package fr.carnetsante

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stores when the vault was last backed up and how much changed since. Dates and counters only, not secret: nothing from the vault. */
class BackupStore(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val lock = Any()
    private val current = MutableStateFlow(
        BackupState(
            lastDay = if (prefs.contains(KEY_LAST)) prefs.getLong(KEY_LAST, 0L) else null,
            changes = prefs.getInt(KEY_CHANGES, 0).coerceAtLeast(0),
            snoozedUntilDay = if (prefs.contains(KEY_SNOOZE)) prefs.getLong(KEY_SNOOZE, 0L) else null,
            failed = prefs.getBoolean(KEY_FAILED, false),
        ),
    )
    val state: StateFlow<BackupState> = current.asStateFlow()

    fun update(transform: (BackupState) -> BackupState) = synchronized(lock) {
        val next = transform(current.value)
        prefs.edit().apply {
            next.lastDay?.let { putLong(KEY_LAST, it) } ?: remove(KEY_LAST)
            putInt(KEY_CHANGES, next.changes)
            next.snoozedUntilDay?.let { putLong(KEY_SNOOZE, it) } ?: remove(KEY_SNOOZE)
            putBoolean(KEY_FAILED, next.failed)
        }.apply()
        current.value = next
    }

    private companion object { const val KEY_LAST = "backup_last_day"; const val KEY_CHANGES = "backup_changes"; const val KEY_SNOOZE = "backup_snooze_day"; const val KEY_FAILED = "backup_failed" }
}
