package fr.carnetsante

import androidx.biometric.BiometricPrompt

/**
 * What the lock screen says when Android did not open the carnet (mockup board VerrouillageEchec, rule 48): what happened
 * and that the data is intact. Null when the person closed the prompt themselves without a rejected attempt: nothing failed,
 * the screen stays as it was. [rejected]: a fingerprint was refused during this prompt (Android's onAuthenticationFailed).
 */
object LockFailures {
    const val TITLE = "Le carnet est resté fermé"
    private const val INTACT = "Vos données sont intactes."

    fun sentence(code: Int, rejected: Boolean = false): String? = when (code) {
        BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED ->
            if (rejected) "L'empreinte n'a pas été reconnue. $INTACT" else null
        BiometricPrompt.ERROR_LOCKOUT -> "Trop d'essais avec l'empreinte : utilisez le code du téléphone, ou réessayez dans 30 secondes. $INTACT"
        BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> "L'empreinte est bloquée après trop d'essais : utilisez le code du téléphone. $INTACT"
        BiometricPrompt.ERROR_TIMEOUT -> "Le délai est passé avant le déverrouillage. $INTACT"
        BiometricPrompt.ERROR_NO_BIOMETRICS, BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL ->
            "Aucune empreinte ni code n'est réglé sur ce téléphone : réglez-en un dans les réglages Android. $INTACT"
        else -> "L'empreinte n'a pas été reconnue. $INTACT"
    }
}
