package fr.carnetsante

/** Pages of the first-launch tour, in order. */
enum class OnboardingStep { WELCOME, PROFILE, REMINDERS, HEALTH }

/** Order of the first-launch tour. Pure: the screen owns the current step. */
object OnboardingFlow {
    /** Steps of a run, fixed when it starts: PROFILE only without a profile, HEALTH only when Health Connect is available. */
    fun steps(hasProfile: Boolean, healthAvailable: Boolean): List<OnboardingStep> =
        OnboardingStep.entries.filter { (it != OnboardingStep.PROFILE || !hasProfile) && (it != OnboardingStep.HEALTH || healthAvailable) }

    /** The step after [current], or null when the run is over. HEALTH is skipped while there is no profile to link, PROFILE once a profile exists. */
    fun next(steps: List<OnboardingStep>, current: OnboardingStep, hasProfile: Boolean): OnboardingStep? =
        steps.drop(steps.indexOf(current) + 1).firstOrNull { reachable(it, hasProfile) }

    /** The step before [current], or null on the first one. PROFILE is skipped once a profile exists. */
    fun previous(steps: List<OnboardingStep>, current: OnboardingStep, hasProfile: Boolean): OnboardingStep? =
        steps.take(steps.indexOf(current).coerceAtLeast(0)).lastOrNull { reachable(it, hasProfile) }

    private fun reachable(step: OnboardingStep, hasProfile: Boolean) = when (step) {
        OnboardingStep.PROFILE -> !hasProfile
        OnboardingStep.HEALTH -> hasProfile
        else -> true
    }
}
