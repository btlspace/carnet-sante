package fr.carnetsante

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stores the lock delay. Not secret: it must be readable while the vault is locked. */
class LockSettings(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(LockPolicy.sanitize(prefs.getInt(KEY_DELAY, LockPolicy.DEFAULT_SECONDS)))
    val delaySeconds: StateFlow<Int> = state.asStateFlow()

    fun setDelay(seconds: Int) {
        val value = LockPolicy.sanitize(seconds)
        prefs.edit().putInt(KEY_DELAY, value).apply()
        state.value = value
    }

    private companion object { const val KEY_DELAY = "lock_delay_seconds" }
}
