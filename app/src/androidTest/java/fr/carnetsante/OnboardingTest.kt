package fr.carnetsante

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import fr.carnetsante.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class OnboardingTest {
    @get:Rule val compose = createComposeRule()

    private fun show(
        step: OnboardingStep, access: ReminderAccess = ReminderAccess(), healthAsked: Boolean = false, profileName: String = "",
        onNext: () -> Unit = {}, onSkip: () -> Unit = {}, onAllowAllHealth: () -> Unit = {}, onTryDemo: () -> Unit = {},
    ) = compose.setContent {
        CarnetTheme {
            OnboardingScreen(step, 0, 4, profileName, access, healthAsked, busy = false, message = null, onNext = onNext, onSkip = onSkip, onCreateProfile = {}, onRestore = {},
                onAllowNotifications = {}, onAllowExactAlarms = {}, onAllowAllHealth = onAllowAllHealth, onTryDemo = onTryDemo)
        }
    }

    @Test fun welcomeStartsOrSkips() {
        var next = 0; var skip = 0
        show(OnboardingStep.WELCOME, onNext = { next++ }, onSkip = { skip++ })
        compose.onNodeWithText("Commencer").performScrollTo().performClick()
        compose.onNodeWithText("Passer").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, next); assertEquals(1, skip) }
    }
    @Test fun welcomeOffersTheDemo() {
        var demo = 0
        show(OnboardingStep.WELCOME, onTryDemo = { demo++ })
        compose.onNodeWithText("Essayer avec des données fictives").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, demo) }
    }
    @Test fun onlyTheFirstStepOffersTheDemo() {
        show(OnboardingStep.REMINDERS)
        compose.onNodeWithText("Essayer avec des données fictives").assertDoesNotExist()
    }
    @Test fun healthStepOffersEverythingAtOnce() {
        var asked = 0
        show(OnboardingStep.HEALTH, profileName = "Sam", onAllowAllHealth = { asked++ })
        compose.onNodeWithText("au profil « Sam »", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Tout autoriser").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, asked) }
    }
    @Test fun healthStepEndsOnceAsked() {
        show(OnboardingStep.HEALTH, healthAsked = true, profileName = "Sam")
        compose.onNodeWithText("Terminer").assertExists()
        compose.onNodeWithText("Tout autoriser").assertDoesNotExist()
    }
    @Test fun remindersStepShowsWhatIsGranted() {
        show(OnboardingStep.REMINDERS, access = ReminderAccess(notifications = true, exactAlarms = false))
        compose.onNodeWithText("Continuer").assertExists()
        compose.onAllNodesWithText("Autoriser").assertCountEquals(1)
    }
}
