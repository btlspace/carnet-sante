package fr.carnetsante.reminders

import android.content.Context
import fr.carnetsante.core.AppointmentReminderSettings
import fr.carnetsante.core.fhirDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.OffsetDateTime

/**
 * Réglages › Rappels (rule 54), outside the vault since the alarms read them while it is locked: the follow-up of a dose
 * left unanswered (on by default), and the appointment reminders, the day before and 2 h before (on) and « Afficher le
 * soignant et l'objet » (off). Each instance reads the stored values when it is made; the receivers make their own.
 */
class ReminderSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("carnet_reminder_settings", Context.MODE_PRIVATE)
    private val followUpState = MutableStateFlow(prefs.getBoolean(KEY_FOLLOW_UP, true))
    private val appointmentState = MutableStateFlow(readAppointments())
    /** « Relancer une prise sans réponse ». */
    val followUp: StateFlow<Boolean> = followUpState.asStateFlow()
    val appointments: StateFlow<AppointmentReminderSettings> = appointmentState.asStateFlow()

    fun setFollowUp(on: Boolean) { prefs.edit().putBoolean(KEY_FOLLOW_UP, on).commit(); followUpState.value = on }

    /**
     * Stores the appointment settings. A reminder switched on counts from now: one whose time passed while it was off is not
     * sent late.
     */
    fun setAppointments(value: AppointmentReminderSettings) {
        val prior = appointmentState.value
        val now = fhirDateTime(OffsetDateTime.now())
        val next = value.copy(eveSince = if (value.eve && !prior.eve) now else prior.eveSince, beforeSince = if (value.before && !prior.before) now else prior.beforeSince)
        prefs.edit().putBoolean(KEY_EVE, next.eve).putBoolean(KEY_BEFORE, next.before).putBoolean(KEY_DETAILS, next.details)
            .putString(KEY_EVE_SINCE, next.eveSince).putString(KEY_BEFORE_SINCE, next.beforeSince).commit()
        appointmentState.value = next
    }

    private fun readAppointments() = AppointmentReminderSettings(prefs.getBoolean(KEY_EVE, true), prefs.getBoolean(KEY_BEFORE, true), prefs.getBoolean(KEY_DETAILS, false),
        prefs.getString(KEY_EVE_SINCE, "").orEmpty(), prefs.getString(KEY_BEFORE_SINCE, "").orEmpty())

    private companion object {
        const val KEY_FOLLOW_UP = "follow_up"
        const val KEY_EVE = "appointment_eve"
        const val KEY_BEFORE = "appointment_before"
        const val KEY_DETAILS = "appointment_details"
        const val KEY_EVE_SINCE = "appointment_eve_since"
        const val KEY_BEFORE_SINCE = "appointment_before_since"
    }
}
