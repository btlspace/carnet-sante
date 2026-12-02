package fr.carnetsante

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the first-launch tour was seen. Kept outside the vault, like [LockSettings]: it says nothing about health. */
class OnboardingSettings(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getBoolean(KEY_DONE, false))
    val done: StateFlow<Boolean> = state.asStateFlow()

    fun finish() = set(true)
    /** Shows the tour again on the next composition, from its first step. */
    fun restart() = set(false)

    private fun set(value: Boolean) {
        prefs.edit().putBoolean(KEY_DONE, value).apply()
        state.value = value
    }

    private companion object { const val KEY_DONE = "onboarding_done" }
}
