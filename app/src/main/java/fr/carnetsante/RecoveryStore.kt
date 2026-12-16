package fr.carnetsante

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * When the recovery key of the carnet was last put away (rule 51, « J'ai rangé ma clé de secours »), and which shares it opens.
 * Never the key itself: it holds the keys of the shares, and is shown, printed or copied, never kept on the phone.
 */
data class RecoveryState(val madeAt: Long? = null, val spaces: Set<String> = emptySet()) {
    /**
     * True when the key put away opens every protected profile of [protectedSpaces] (profile id to share space): none was protected
     * since, and none protected again in a new space (its old key opens nothing).
     */
    fun covers(protectedSpaces: Map<String, String>): Boolean = madeAt != null && protectedSpaces.all { (id, space) -> "$id/$space" in spaces }
}

class RecoveryStore(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(
        RecoveryState(
            madeAt = if (prefs.contains(KEY_MADE)) prefs.getLong(KEY_MADE, 0L) else null,
            spaces = prefs.getStringSet(KEY_SPACES, emptySet()).orEmpty().toSet(),
        ),
    )
    val state: StateFlow<RecoveryState> = current.asStateFlow()

    /** The key made at [madeAt] for the shares [spaces] (`profileId/space`, not secret) was put away. */
    fun saved(madeAt: Long, spaces: Set<String>) = synchronized(this) {
        prefs.edit().putLong(KEY_MADE, madeAt).putStringSet(KEY_SPACES, spaces).apply()
        current.value = RecoveryState(madeAt, spaces)
    }

    private companion object { const val KEY_MADE = "recovery_made"; const val KEY_SPACES = "recovery_spaces" }
}
