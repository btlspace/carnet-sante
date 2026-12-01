package fr.carnetsante

import fr.carnetsante.OnboardingStep.*
import org.junit.Assert.*
import org.junit.Test

class OnboardingFlowTest {
    @Test fun firstLaunchHasFourSteps() { assertEquals(listOf(WELCOME, PROFILE, REMINDERS, HEALTH), OnboardingFlow.steps(hasProfile = false, healthAvailable = true)) }
    @Test fun existingVaultSkipsTheProfileStep() { assertEquals(listOf(WELCOME, REMINDERS, HEALTH), OnboardingFlow.steps(true, true)) }
    @Test fun noHealthStepWithoutHealthConnect() { assertEquals(listOf(WELCOME, PROFILE, REMINDERS), OnboardingFlow.steps(false, false)) }
    @Test fun nextWalksTheStepsThenEnds() {
        val steps = OnboardingFlow.steps(false, true)
        assertEquals(PROFILE, OnboardingFlow.next(steps, WELCOME, hasProfile = false))
        assertEquals(REMINDERS, OnboardingFlow.next(steps, PROFILE, hasProfile = true))
        assertEquals(HEALTH, OnboardingFlow.next(steps, REMINDERS, hasProfile = true))
        assertNull(OnboardingFlow.next(steps, HEALTH, hasProfile = true))
    }
    @Test fun healthIsSkippedWithoutAProfile() { assertNull(OnboardingFlow.next(OnboardingFlow.steps(false, true), REMINDERS, hasProfile = false)) }
    @Test fun previousStopsAtTheFirstStep() {
        val steps = OnboardingFlow.steps(false, true)
        assertEquals(REMINDERS, OnboardingFlow.previous(steps, HEALTH, hasProfile = true))
        assertNull(OnboardingFlow.previous(steps, WELCOME, hasProfile = false))
    }
    @Test fun profileStepIsSkippedOnceAProfileExists() { assertEquals(REMINDERS, OnboardingFlow.next(OnboardingFlow.steps(false, true), WELCOME, hasProfile = true)) }
    @Test fun backSkipsTheProfileStepOnceAProfileExists() {
        val steps = OnboardingFlow.steps(false, true)
        assertEquals(WELCOME, OnboardingFlow.previous(steps, REMINDERS, hasProfile = true))
        assertEquals(PROFILE, OnboardingFlow.previous(steps, REMINDERS, hasProfile = false))
    }
}
