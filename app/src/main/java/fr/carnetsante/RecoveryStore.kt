package fr.carnetsante

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * When the recovery key of the carnet was last put away (rule 51, « J'ai rangé ma clé de secours »), and which profiles it opens.
 * Never the key itself: it holds the keys of the shares, and is shown, printed or copied, never kept on the phone.
 */
data class RecoveryState(val madeAt: Long? = null, val profileIds: Set<String> = emptySet()) {
    /** True when the key put away opens every profile in [protectedIds]: none was protected since. */
    fun covers(protectedIds: Set<String>): Boolean = madeAt != null && protectedIds.all { it in profileIds }
}

class RecoveryStore(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(
        RecoveryState(
            madeAt = if (prefs.contains(KEY_MADE)) prefs.getLong(KEY_MADE, 0L) else null,
            profileIds = prefs.getStringSet(KEY_PROFILES, emptySet()).orEmpty().toSet(),
        ),
    )
    val state: StateFlow<RecoveryState> = current.asStateFlow()

    /** The key made at [madeAt] for [profileIds] was put away. */
    fun saved(madeAt: Long, profileIds: Set<String>) = synchronized(this) {
        prefs.edit().putLong(KEY_MADE, madeAt).putStringSet(KEY_PROFILES, profileIds).apply()
        current.value = RecoveryState(madeAt, profileIds)
    }

    private companion object { const val KEY_MADE = "recovery_made"; const val KEY_PROFILES = "recovery_profiles" }
}
