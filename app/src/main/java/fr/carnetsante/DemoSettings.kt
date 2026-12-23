package fr.carnetsante

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the demo carnet is the one opened (mockup rule 29). Kept outside the vault, like [OnboardingSettings]: it says
 * nothing about health, and the unlock must know which vault to open before any is open.
 */
class DemoSettings(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getBoolean(KEY_ACTIVE, false))
    val active: StateFlow<Boolean> = state.asStateFlow()

    fun set(value: Boolean) {
        // Written at once: a crash right after must not open the other vault. A demo just turned on is not filled yet.
        prefs.edit().putBoolean(KEY_ACTIVE, value).putBoolean(KEY_SEEDED, false).commit()
        state.value = value
    }

    /**
     * Whether the sample carnet was written into the demo vault. Until then, an unlock that reopens the demo (the app was
     * locked or killed while it was being prepared) fills it again; after, what the visitor emptied stays empty.
     */
    val seeded: Boolean get() = prefs.getBoolean(KEY_SEEDED, false)
    fun markSeeded() { prefs.edit().putBoolean(KEY_SEEDED, true).commit() }

    private companion object { const val KEY_ACTIVE = "demo_active"; const val KEY_SEEDED = "demo_seeded" }
}

/** What the demo mode refuses, with the sentence that says why. */
object DemoLimits {
    const val EXPORT = "En démo, l'export et la sauvegarde sont désactivés : ces données fictives ne quittent pas l'application."
    const val IMPORT = "En démo, l'import est désactivé. Quittez la démo pour ajouter vos propres documents."
    const val HEALTH = "En démo, Health Connect est désactivé : rien n'est lu ni écrit."
    const val REMINDERS = "En démo, les réglages des rappels sont désactivés : ils sont ceux du vrai carnet."
    const val SHARE = "En démo, le partage est désactivé : ces données fictives ne quittent pas l'application."
}
