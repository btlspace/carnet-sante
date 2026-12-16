package fr.carnetsante

import androidx.biometric.BiometricPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockFailuresTest {
    @Test fun closingThePromptIsNoFailure() {
        listOf(BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED)
            .forEach { assertNull(LockFailures.sentence(it)) }
    }
    @Test fun closingAfterARefusedFingerprintSaysSo() {
        assertEquals("L'empreinte n'a pas été reconnue. Vos données sont intactes.", LockFailures.sentence(BiometricPrompt.ERROR_USER_CANCELED, rejected = true))
        assertEquals("L'empreinte n'a pas été reconnue. Vos données sont intactes.", LockFailures.sentence(BiometricPrompt.ERROR_NEGATIVE_BUTTON, rejected = true))
    }
    @Test fun lockoutPointsToThePhoneCode() {
        assertTrue(LockFailures.sentence(BiometricPrompt.ERROR_LOCKOUT)!!.contains("code du téléphone"))
        assertTrue(LockFailures.sentence(BiometricPrompt.ERROR_LOCKOUT_PERMANENT)!!.contains("code du téléphone"))
    }
    @Test fun everyFailureSaysTheDataIsIntact() {
        listOf(BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_TIMEOUT, BiometricPrompt.ERROR_NO_BIOMETRICS, BiometricPrompt.ERROR_HW_UNAVAILABLE)
            .forEach { assertTrue(LockFailures.sentence(it)!!.endsWith("Vos données sont intactes.")) }
        assertEquals("L'empreinte n'a pas été reconnue. Vos données sont intactes.", LockFailures.sentence(BiometricPrompt.ERROR_HW_UNAVAILABLE))
    }
}
