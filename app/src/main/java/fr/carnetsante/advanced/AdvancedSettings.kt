package fr.carnetsante.advanced

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Les réglages de la lecture avancée (préférences « carnet_settings », comme [fr.carnetsante.ThemeSettings]) : rien de
 * secret, rien de santé. « En Wi-Fi uniquement » et « Analyser les ordonnances » sont vrais par défaut ; la carte de
 * proposition, refusée une fois (« Non merci »), ne revient jamais.
 */
class AdvancedSettings(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
    private val wifi = MutableStateFlow(prefs.getBoolean(KEY_WIFI, true))
    private val analysing = MutableStateFlow(prefs.getBoolean(KEY_ANALYSE, true))
    private val dismissed = MutableStateFlow(prefs.getBoolean(KEY_DISMISSED, false))
    val wifiOnly: StateFlow<Boolean> = wifi.asStateFlow()
    val analyse: StateFlow<Boolean> = analysing.asStateFlow()
    val offerDismissed: StateFlow<Boolean> = dismissed.asStateFlow()
    /** Un téléchargement voulu (lancé, ni en pause ni fini) : il reprend à l'ouverture suivante de l'app. */
    var downloading: Boolean
        get() = prefs.getBoolean(KEY_DOWNLOADING, false)
        set(value) { prefs.edit().putBoolean(KEY_DOWNLOADING, value).apply() }

    fun setWifiOnly(on: Boolean) { prefs.edit().putBoolean(KEY_WIFI, on).apply(); wifi.value = on }
    fun setAnalyse(on: Boolean) { prefs.edit().putBoolean(KEY_ANALYSE, on).apply(); analysing.value = on }
    fun dismissOffer() { prefs.edit().putBoolean(KEY_DISMISSED, true).apply(); dismissed.value = true }

    companion object {
        private const val KEY_WIFI = "advanced_wifi_only"
        private const val KEY_ANALYSE = "advanced_analyse"
        private const val KEY_DISMISSED = "advanced_offer_dismissed"
        private const val KEY_DOWNLOADING = "advanced_downloading"
        /** 6 Go de mémoire vive annoncés : Android en rapporte un peu moins. */
        private const val MIN_MEMORY = 5_500_000_000L

        /** L'option n'existe que sur arm64 avec au moins 6 Go de mémoire vive ; ailleurs, ni ligne de réglage ni carte. */
        fun eligible(context: Context): Boolean {
            if ("arm64-v8a" !in Build.SUPPORTED_64_BIT_ABIS) return false
            val manager = context.getSystemService(ActivityManager::class.java) ?: return false
            val info = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
            return info.totalMem >= MIN_MEMORY
        }
    }
}
