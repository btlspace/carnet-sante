package fr.carnetsante

import fr.carnetsante.BackupPolicy.advice
import fr.carnetsante.BackupPolicy.afterOutput
import fr.carnetsante.BackupPolicy.lastLabel
import fr.carnetsante.BackupPolicy.snoozed
import fr.carnetsante.BackupPolicy.text
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class BackupPolicyTest {
    private val today = LocalDate.of(2026, 12, 1)
    private fun d(n: Long) = today.minusDays(n).toEpochDay()

    @Test fun noProfileNoCard() { assertEquals(BackupAdvice.NONE, advice(BackupState(changes = 50), today, hasProfile = false)) }
    @Test fun neverBackedUpSuggestsThenUrges() {
        assertEquals(BackupAdvice.SUGGEST, advice(BackupState(changes = 0), today, true))
        assertEquals(BackupAdvice.SUGGEST, advice(BackupState(changes = 19), today, true))
        assertEquals(BackupAdvice.URGE, advice(BackupState(changes = 20), today, true))
    }
    @Test fun upToDateBackupStaysQuiet() { assertEquals(BackupAdvice.NONE, advice(BackupState(d(400), changes = 0), today, true)) }
    @Test fun oldBackupWithChangesUrges() {
        assertEquals(BackupAdvice.NONE, advice(BackupState(d(29), changes = 1), today, true))
        assertEquals(BackupAdvice.URGE, advice(BackupState(d(30), changes = 1), today, true))
        assertEquals(BackupAdvice.URGE, advice(BackupState(d(2), changes = 20), today, true))
    }
    @Test fun laterHidesTheCardForSevenDays() {
        val s = snoozed(BackupState(changes = 25), today)
        assertEquals(BackupAdvice.NONE, advice(s, today.plusDays(6), true)); assertEquals(BackupAdvice.URGE, advice(s, today.plusDays(7), true))
    }
    @Test fun cancelledExportDoesNotCountAsBackup() {
        val s = BackupState(d(40), changes = 3)
        assertEquals(s, afterOutput(s, backup = true, saved = false, today)); assertEquals(s, afterOutput(s, backup = false, saved = true, today))
        assertEquals(BackupState(d(0), 0, null), afterOutput(s.copy(snoozedUntilDay = d(-3)), backup = true, saved = true, today))
    }
    @Test fun changesMadeWhileTheBackupIsSavedStayCounted() {
        // Generated at 5 changes, 2 more before the copy to the chosen file ends.
        assertEquals(BackupState(d(0), 2, null), afterOutput(BackupState(d(40), changes = 7, snoozedUntilDay = d(-3)), backup = true, saved = true, today, captured = 5))
        assertEquals(BackupState(d(0), 0, null), afterOutput(BackupState(d(40), changes = 3), backup = true, saved = true, today, captured = 5))
        assertEquals(BackupState(d(40), changes = 7), afterOutput(BackupState(d(40), changes = 7), backup = true, saved = false, today, captured = 5))
    }
    @Test fun labels() {
        assertEquals("Aucune sauvegarde", lastLabel(BackupState(), today)); assertEquals("Dernière sauvegarde aujourd'hui", lastLabel(BackupState(d(0)), today))
        assertEquals("Dernière sauvegarde hier", lastLabel(BackupState(d(1)), today)); assertEquals("Dernière sauvegarde il y a 47 jours", lastLabel(BackupState(d(47)), today))
        assertEquals("Dernière sauvegarde aujourd'hui", lastLabel(BackupState(d(-2)), today))
        assertEquals("1 modification depuis.", text(BackupState(d(31), 1), BackupAdvice.URGE)); assertEquals("3 modifications depuis.", text(BackupState(d(31), 3), BackupAdvice.URGE))
        assertEquals("20 modifications ne sont protégées par aucune sauvegarde.", text(BackupState(changes = 20), BackupAdvice.URGE))
    }

    @Test fun aFailedBackupStaysSaidUntilOneSucceeds() {
        val failed = BackupPolicy.failed(BackupState(d(32), changes = 4))
        assertEquals(true, failed.failed)
        assertEquals("Dernière sauvegarde réussie il y a 32 jours", BackupPolicy.lastSuccessLabel(failed, today))
        assertEquals(true, snoozed(failed, today).failed)
        assertEquals(true, afterOutput(failed, backup = true, saved = false, today).failed)
        assertEquals(false, afterOutput(failed, backup = true, saved = true, today).failed)
        assertEquals("Aucune sauvegarde réussie pour l'instant", BackupPolicy.lastSuccessLabel(BackupPolicy.failed(BackupState()), today))
    }
}
