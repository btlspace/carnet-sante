package fr.carnetsante

/**
 * When the vault locks after the app leaves the screen.
 * The delay is a preference, not a secret: it must be readable while the vault is locked.
 */
object LockPolicy {
    val choices = listOf(
        0 to "Immédiatement",
        60 to "Après 1 minute",
        300 to "Après 5 minutes",
        900 to "Après 15 minutes",
    )
    const val DEFAULT_SECONDS = 300

    /** File pickers, Health Connect permissions and in-app screens always get at least this long. */
    const val SYSTEM_FLOW_SECONDS = 300

    fun graceMillis(settingSeconds: Int, systemFlow: Boolean): Long =
        (if (systemFlow) maxOf(settingSeconds, SYSTEM_FLOW_SECONDS) else settingSeconds) * 1000L

    /**
     * Grace before the vault locks once the app has left the screen, or null when nothing is open. An unlock still
     * opening the vault counts as open: left alone, it would finish in the background and stay unlocked.
     */
    fun onBackground(unlocked: Boolean, opening: Boolean, settingSeconds: Int, systemFlow: Boolean): Long? =
        if (unlocked || opening) graceMillis(settingSeconds, systemFlow) else null

    fun expired(backgroundAt: Long, now: Long, graceMillis: Long): Boolean =
        backgroundAt > 0L && now - backgroundAt >= graceMillis

    fun label(seconds: Int): String = choices.firstOrNull { it.first == seconds }?.second ?: "Après ${seconds / 60} minutes"

    fun sanitize(seconds: Int): Int = if (choices.any { it.first == seconds }) seconds else DEFAULT_SECONDS
}
