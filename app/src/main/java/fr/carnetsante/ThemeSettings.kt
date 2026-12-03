package fr.carnetsante

import android.content.Context
import fr.carnetsante.ui.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The theme chosen in the settings. Not secret: the lock screen is drawn with it, before the vault opens. */
class ThemeSettings(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(parse(prefs.getString(KEY_THEME, null)))
    val mode: StateFlow<ThemeMode> = state.asStateFlow()

    fun set(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        state.value = mode
    }

    companion object {
        private const val KEY_THEME = "theme_mode"
        /** An unknown or missing value follows the phone. */
        fun parse(value: String?): ThemeMode = ThemeMode.entries.find { it.name == value } ?: ThemeMode.SYSTEM
    }
}
