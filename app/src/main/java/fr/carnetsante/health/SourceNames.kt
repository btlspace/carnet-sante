package fr.carnetsante.health

import fr.carnetsante.core.*

object SourceNames {
    val known: Map<String, String> = mapOf(
        "com.google.android.apps.healthdata" to "Health Connect", "com.google.android.healthconnect.controller" to "Health Connect",
        "com.sec.android.app.shealth" to "Samsung Health", "com.samsung.android.wear.shealth" to "Samsung Health",
        "com.google.android.apps.fitness" to "Google Fit", "com.fitbit.FitbitMobile" to "Fitbit", "com.withings.wiscale2" to "Withings",
        "com.garmin.android.apps.connectmobile" to "Garmin Connect", "com.xiaomi.wearable" to "Mi Fitness", "com.xiaomi.hm.health" to "Zepp Life",
        "com.huami.watch.hmwatchmanager" to "Zepp", "com.huawei.health" to "Huawei Health", "com.ouraring.oura" to "Oura",
        "fi.polar.polarflow" to "Polar Flow", "com.strava" to "Strava", "com.urbandroid.sleep" to "Sleep as Android",
        "com.myfitnesspal.android" to "MyFitnessPal", "com.whoop.android" to "WHOOP", "com.omronhealthcare.omronconnect" to "OMRON connect"
    )
    private val packageShape = Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")
    /** Display name of the app [packageName]: [installed]'s answer when not blank, else [known], else the package name itself. */
    fun label(packageName: String, installed: (String) -> String?): String = installed(packageName)?.takeIf { it.isNotBlank() } ?: known[packageName] ?: packageName
    /** True for text shaped like an Android package name: dot-separated identifiers, at least two, no space. */
    fun looksLikePackage(text: String): Boolean = packageShape.matches(text)
    /** Health Connect entries still labelled with a package name get its display name. Returns [state] itself when nothing changes; untouched entries keep their instance. */
    fun relabel(state: Snapshot, installed: (String) -> String?): Snapshot {
        var changed = false
        val entries = state.entries.map { e ->
            if (e.source != Source.HEALTH_CONNECT || !looksLikePackage(e.sourceLabel)) return@map e
            val name = label(e.sourceLabel, installed)
            if (name == e.sourceLabel) e else { changed = true; e.copy(sourceLabel = name) }
        }
        return if (changed) state.copy(entries = entries) else state
    }
}
