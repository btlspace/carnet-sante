package fr.carnetsante

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stores the lock delay and the screenshot choice. Not secret: they must be readable while the vault is locked. */
class LockSettings(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(LockPolicy.sanitize(prefs.getInt(KEY_DELAY, LockPolicy.DEFAULT_SECONDS)))
    val delaySeconds: StateFlow<Int> = state.asStateFlow()

    fun setDelay(seconds: Int) {
        val value = LockPolicy.sanitize(seconds)
        prefs.edit().putInt(KEY_DELAY, value).apply()
        state.value = value
    }

    /** Screenshots, screen recording and the preview in the recent apps: blocked unless the user allows them. */
    private val screenshots = MutableStateFlow(prefs.getBoolean(KEY_SCREENSHOTS, false))
    val allowScreenshots: StateFlow<Boolean> = screenshots.asStateFlow()

    fun setAllowScreenshots(allowed: Boolean) {
        prefs.edit().putBoolean(KEY_SCREENSHOTS, allowed).apply()
        screenshots.value = allowed
    }

    private companion object { const val KEY_DELAY = "lock_delay_seconds"; const val KEY_SCREENSHOTS = "allow_screenshots" }
}
