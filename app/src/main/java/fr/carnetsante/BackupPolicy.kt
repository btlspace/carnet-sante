package fr.carnetsante

import java.time.LocalDate

/** Days are epoch days of the local date. Nothing here comes from the vault. */
/** [failed]: the last backup could not be written (cleared by the next one that is). */
data class BackupState(val lastDay: Long? = null, val changes: Int = 0, val snoozedUntilDay: Long? = null, val failed: Boolean = false)
enum class BackupAdvice { NONE, SUGGEST, URGE }

/** When to remind the user to back up, and what to tell them. Pure: the clock is passed in. */
object BackupPolicy {
    const val MAX_DAYS = 30; const val MAX_CHANGES = 20; const val SNOOZE_DAYS = 7

    fun advice(state: BackupState, today: LocalDate, hasProfile: Boolean): BackupAdvice {
        val now = today.toEpochDay()
        if (!hasProfile || (state.snoozedUntilDay != null && now < state.snoozedUntilDay)) return BackupAdvice.NONE
        val last = state.lastDay ?: return if (state.changes < MAX_CHANGES) BackupAdvice.SUGGEST else BackupAdvice.URGE
        if (state.changes == 0) return BackupAdvice.NONE
        return if (now - last >= MAX_DAYS || state.changes >= MAX_CHANGES) BackupAdvice.URGE else BackupAdvice.NONE
    }
    fun changed(state: BackupState): BackupState = state.copy(changes = state.changes + 1)
    fun snoozed(state: BackupState, today: LocalDate): BackupState = state.copy(snoozedUntilDay = today.toEpochDay() + SNOOZE_DAYS)
    /**
     * Only a backup that was really written counts: a cancelled or failed save, or any other export, leaves the state as it is.
     * [captured] is the change count when the backup was generated: changes made since are not in it and stay counted.
     */
    fun afterOutput(state: BackupState, backup: Boolean, saved: Boolean, today: LocalDate, captured: Int = state.changes): BackupState =
        if (backup && saved) BackupState(lastDay = today.toEpochDay(), changes = (state.changes - captured).coerceAtLeast(0), snoozedUntilDay = null) else state

    fun failed(state: BackupState): BackupState = state.copy(failed = true)

    /** Under a failed backup: « Dernière sauvegarde réussie il y a 32 jours », or that none ever succeeded. */
    fun lastSuccessLabel(state: BackupState, today: LocalDate): String =
        if (state.lastDay == null) "Aucune sauvegarde réussie pour l'instant" else lastLabel(state, today).replace("Dernière sauvegarde", "Dernière sauvegarde réussie")

    fun lastLabel(state: BackupState, today: LocalDate): String {
        val last = state.lastDay ?: return "Aucune sauvegarde"
        // A clock set back since the backup would give a negative count: it reads as today.
        return when (val days = (today.toEpochDay() - last).coerceAtLeast(0L)) {
            0L -> "Dernière sauvegarde aujourd'hui"
            1L -> "Dernière sauvegarde hier"
            else -> "Dernière sauvegarde il y a $days jours"
        }
    }
    fun title(state: BackupState, advice: BackupAdvice, today: LocalDate): String = when {
        advice == BackupAdvice.SUGGEST -> "Protégez votre carnet"
        else -> lastLabel(state, today)
    }
    fun text(state: BackupState, advice: BackupAdvice): String = when {
        advice == BackupAdvice.SUGGEST -> "Vos données n'existent que sur ce téléphone. Une sauvegarde chiffrée permet de les retrouver s'il est perdu, cassé ou réinitialisé."
        advice == BackupAdvice.NONE -> ""
        state.lastDay == null -> "${state.changes} modifications ne sont protégées par aucune sauvegarde."
        else -> "${state.changes} modification${if (state.changes > 1) "s" else ""} depuis."
    }
}
