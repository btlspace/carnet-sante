package fr.carnetsante.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import fr.carnetsante.core.ReminderAlarm
import fr.carnetsante.core.ReminderSchedule
import fr.carnetsante.core.Reminders
import fr.carnetsante.core.Snooze
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime

/**
 * One alarm per treatment (`carnet-reminder://<id>`) for the dose chosen by [Reminders.plan], and one more per dose put
 * off with « Plus tard » (`carnet-reminder://<id>/snooze/<epoch seconds of the dose>`), so that putting off one dose never
 * moves another dose of the same treatment; and one per dose shown and not answered for its follow-up
 * (`carnet-reminder://<id>/followup/<epoch seconds of the dose>`, rule 54). Exact when the user allows it, otherwise inexact (Android may then
 * deliver it late). An alarm set in the past fires at once: that is how a deferred or missed dose is shown late.
 */
class ReminderScheduler(context: Context, private val store: ReminderStore) {
    private val context = context.applicationContext
    private val alarms: AlarmManager? = this.context.getSystemService(AlarmManager::class.java)

    /**
     * Sets the alarm of every stored schedule, keeping a dose armed but not delivered yet, and cancels the alarms and
     * notifications of the treatments that are gone, and the notifications of doses a schedule no longer has.
     */
    fun apply(now: ZonedDateTime = ZonedDateTime.now()) {
        synchronized(LOCK) {
            val schedules = store.schedules(); val armed = store.alarms()
            val ids = schedules.map { it.id }.toSet()
            (armed.keys - ids).forEach { id ->
                cancel(intent(id, snooze = false)); cancel(legacySnoozeIntent(id)); cancelSnoozes(id, Reminders.snoozes(armed.getValue(id)))
                armed.getValue(id).followUps.forEach { cancel(followUpIntent(id, it.dose)) }
                ReminderNotifications.cancelAll(context, id)
            }
            // A notification on screen for a dose the schedule no longer has (its time changed) goes: its answer would be dropped.
            schedules.forEach { s -> Reminders.outdated(s, ReminderNotifications.shown(context, s.id), now.zone).forEach { ReminderNotifications.cancel(context, s.id, it) } }
            // A treatment without schedule keeps only its answers given in the app, for a reminder switched on afterwards.
            // Each « Plus tard » pending through a restart (which clears alarms) is set again, or shown if its time passed meanwhile.
            // A follow-up pending through a restart is set again too, or shown if its time passed meanwhile (rule 54).
            store.setAlarms(schedules.map { arm(it, armed[it.id]?.let { a -> restoreFollowUps(it, restoreSnoozes(it, a, now), now) }, now) } + (armed - ids).values.mapNotNull { Reminders.unscheduled(it, now) })
        }
    }

    /**
     * After the alarm of [delivered] went off: records it and sets the alarm of the following dose. False when that dose was
     * already delivered (a repeated alarm), which must then not be shown again.
     */
    fun scheduleNext(id: String, delivered: String): Boolean {
        synchronized(LOCK) {
            val stored = store.alarms()[id]
            val prior = stored ?: ReminderAlarm(id)
            // Never backwards: a late snooze or a stale intent does not bring back a dose already delivered.
            val now = ZonedDateTime.now()
            val fresh = Reminders.isNewDelivery(prior.delivered, delivered, now)
            val last = if (fresh) delivered else prior.delivered
            val schedule = store.schedules().find { it.id == id }
            if (schedule == null) { cancel(intent(id, snooze = false)); store.setAlarm(prior.copy(armed = "", delivered = last)); return fresh }
            // Not in the store yet (a stale alarm): stays unknown, so its doses count from now.
            store.setAlarm(arm(schedule, stored?.copy(armed = "", delivered = last), now))
            return fresh
        }
    }

    /**
     * A dose answered in the app: recorded (instant only) so that it is never armed or shown afterwards, whether it is the
     * dose armed now (due, or deferred by Android), a later one answered early or a late one; then the alarm is set again.
     * Also kept for a treatment without a stored schedule, so that a reminder switched on afterwards does not notify it.
     */
    fun answered(id: String, occurrence: String) {
        synchronized(LOCK) {
            val now = ZonedDateTime.now()
            val answered = Reminders.answer(store.alarms()[id] ?: ReminderAlarm(id), occurrence, now)
            // No schedule stored yet (reminder off, or the new schedule not written yet): the answer is kept all the same.
            val schedule = store.schedules().find { it.id == id }
            store.setAlarm(if (schedule == null) answered.copy(armed = "") else arm(schedule, answered, now))
        }
        cancelFollowUp(id, occurrence)
    }

    /**
     * The reminder of [occurrence] was just shown: its follow-up is set [Reminders.FOLLOW_UP_MINUTES] later, unless the
     * follow-up is switched off in Réglages (rule 54). A « Plus tard » shown again moves it.
     */
    fun followUp(id: String, occurrence: String) {
        if (!ReminderSettings(context).followUp.value) return
        val now = ZonedDateTime.now()
        val stored = synchronized(LOCK) { Reminders.followUp(store.alarms()[id] ?: ReminderAlarm(id), occurrence, now).also { store.setAlarm(it) } }
        Reminders.followUpOf(stored, occurrence)?.let { f -> instant(f.at)?.let { set(it.toEpochMilli(), followUpIntent(id, occurrence)) } }
    }

    /**
     * The follow-up of [occurrence] went off: forgotten, and true when it is to be shown, the dose being still a dose of the
     * schedule, unanswered, and the follow-up no more than [Reminders.LATE_HOURS] late.
     */
    fun followUpFired(id: String, occurrence: String): Boolean {
        synchronized(LOCK) {
            val stored = store.alarms()[id] ?: return false
            val f = Reminders.followUpOf(stored, occurrence) ?: return false
            val schedule = store.schedules().find { it.id == id }
            // A few seconds of slack: an alarm delivered right on time is not taken for an early one.
            val step = schedule?.let { Reminders.followUpStep(f, stored, it, store.pending(), ZonedDateTime.now().plusSeconds(30)) }
            // Delivered early (the clock was set back): kept, and set again for its time.
            step?.armAt?.let { at -> set(at.toEpochMilli(), followUpIntent(id, occurrence)); return false }
            store.setAlarm(Reminders.withoutFollowUp(stored, occurrence))
            return ReminderSettings(context).followUp.value && step?.show == true
        }
    }

    /** Cancels the follow-up of [occurrence], answered (in the app, a widget or a notification) or put off with « Plus tard ». */
    fun cancelFollowUp(id: String, occurrence: String) {
        synchronized(LOCK) {
            val stored = store.alarms()[id] ?: return
            if (Reminders.followUpOf(stored, occurrence) == null) return
            store.setAlarm(Reminders.withoutFollowUp(stored, occurrence))
        }
        cancel(followUpIntent(id, occurrence))
    }

    /**
     * Shows the dose [occurrence] again in [Reminders.SNOOZE_MINUTES] minutes, with its own alarm, and records which dose it
     * is (instant only) and when, so that [apply] can set it again after a restart. Another dose of the same treatment keeps
     * its own « Plus tard ».
     */
    fun snooze(id: String, occurrence: String) {
        val now = ZonedDateTime.now()
        synchronized(LOCK) {
            val before = store.alarms()[id] ?: ReminderAlarm(id)
            val after = Reminders.snooze(before, occurrence, now)
            // Over the bound, the oldest « Plus tard » dropped from the store loses its alarm too.
            val kept = Reminders.snoozes(after)
            cancelSnoozes(id, Reminders.snoozes(before).filter { old -> kept.none { Reminders.sameDose(it.dose, old.dose) } })
            store.setAlarm(after)
            // Its own alarm, one per dose: the other doses' alarms are left as they are.
            Reminders.snoozes(after).lastOrNull { Reminders.sameDose(it.dose, occurrence) }?.let { s -> instant(s.until)?.let { setSnooze(id, s, it) } }
        }
    }

    /** The « Plus tard » of [occurrence] went off: nothing left for [apply] to restore; those of other doses stay. */
    fun snoozeFired(id: String, occurrence: String) {
        synchronized(LOCK) { store.alarms()[id]?.let { stored -> Reminders.withoutSnooze(stored, occurrence).takeIf { it != stored }?.let(store::setAlarm) } }
    }

    /** Cancels the « Plus tard » of the dose [occurrence] once it is answered in the app; those of other doses stay. */
    fun cancelSnooze(id: String, occurrence: String) {
        synchronized(LOCK) {
            val stored = store.alarms()[id]
            if (stored == null || !Reminders.cancelsSnooze(stored, occurrence)) return
            cancelSnoozes(id, Reminders.snoozes(stored).filter { Reminders.sameDose(it.dose, occurrence) })
            if (Reminders.sameDose(stored.snoozed, occurrence)) cancel(legacySnoozeIntent(id))
            store.setAlarm(Reminders.withoutSnooze(stored, occurrence))
        }
    }

    fun canExact(): Boolean = alarms?.canScheduleExactAlarms() ?: false

    /**
     * Sets (or cancels) the alarm of [schedule] as [Reminders.plan] decides from the [stored] state (null: not in the store)
     * and returns the state to store.
     */
    private fun arm(schedule: ReminderSchedule, stored: ReminderAlarm?, now: ZonedDateTime): ReminderAlarm {
        val answered = store.pending().filter { it.treatmentId == schedule.id }.mapNotNull { instant(it.scheduled) }.toSet()
        val state = Reminders.plan(schedule, stored, now, answered)
        val at = instant(state.armed)
        if (at == null) cancel(intent(schedule.id, snooze = false))
        else set(at.toEpochMilli(), intent(schedule.id, snooze = false).putExtra(ReminderReceiver.EXTRA_OCCURRENCE, state.armed))
        return state
    }

    /**
     * Sets each pending « Plus tard » of [stored] again, or shows it now, as [Reminders.snoozeStep] decides; returns the state
     * to store, with only those still pending.
     */
    private fun restoreSnoozes(schedule: ReminderSchedule, stored: ReminderAlarm, now: ZonedDateTime): ReminderAlarm {
        // An older version's treatment-wide « Plus tard » alarm, if still set (it keeps working until then): its dose gets its own.
        cancel(legacySnoozeIntent(schedule.id))
        val snoozes = Reminders.snoozes(stored)
        if (snoozes.isEmpty() && stored.snoozed.isEmpty()) return stored
        val pending = store.pending()
        val shown = mutableListOf<String>()
        val kept = snoozes.filter { snooze ->
            val step = Reminders.snoozeStep(stored, snooze, schedule, pending, now)
            step.armAt?.let { setSnooze(schedule.id, snooze, it); return@filter true }
            cancelSnoozes(schedule.id, listOf(snooze))
            if (step.show) runCatching { OffsetDateTime.parse(snooze.dose).atZoneSameInstant(now.zone) }.getOrNull()?.let { ReminderNotifications.show(context, schedule, it); shown += snooze.dose }
            false
        }
        // Shown here rather than by its alarm: its follow-up is recorded here too, then set by [restoreFollowUps] (rule 54).
        return shown.fold(Reminders.withSnoozes(stored, kept)) { acc, dose -> Reminders.followUp(acc, dose, now) }
    }

    /**
     * Sets the follow-ups of [stored] again, or shows those whose time passed meanwhile, as [Reminders.followUpStep] decides;
     * returns the state to store, without the follow-ups shown or dropped.
     */
    private fun restoreFollowUps(schedule: ReminderSchedule, stored: ReminderAlarm, now: ZonedDateTime): ReminderAlarm {
        if (stored.followUps.isEmpty()) return stored
        val on = ReminderSettings(context).followUp.value
        val kept = stored.followUps.filter { f ->
            val step = if (on) Reminders.followUpStep(f, stored, schedule, store.pending(), now) else Reminders.SnoozeStep()
            step.armAt?.let { set(it.toEpochMilli(), followUpIntent(schedule.id, f.dose)); return@filter true }
            cancel(followUpIntent(schedule.id, f.dose))
            if (step.show) runCatching { OffsetDateTime.parse(f.dose).atZoneSameInstant(now.zone) }.getOrNull()?.let { ReminderNotifications.showFollowUp(context, schedule, it) }
            false
        }
        return stored.copy(followUps = kept)
    }

    private fun setSnooze(id: String, snooze: Snooze, at: Instant) {
        val intent = snoozeIntent(id, snooze.dose) ?: return
        set(at.toEpochMilli(), intent.putExtra(ReminderReceiver.EXTRA_OCCURRENCE, snooze.dose))
    }
    private fun cancelSnoozes(id: String, snoozes: List<Snooze>) { snoozes.forEach { s -> snoozeIntent(id, s.dose)?.let(::cancel) } }

    private fun instant(text: String): Instant? = runCatching { OffsetDateTime.parse(text.trim()).toInstant() }.getOrNull()

    private fun intent(id: String, snooze: Boolean): Intent = fire(id, "carnet-reminder://${Uri.encode(id)}${if (snooze) "/snooze" else ""}", snooze)
    /** The treatment-wide « Plus tard » alarm of older versions, cancelled once its dose has its own. */
    private fun legacySnoozeIntent(id: String): Intent = intent(id, snooze = true)
    /** The « Plus tard » alarm of one dose: one per instant, whatever offset [dose] is written with; null if unreadable. */
    private fun snoozeIntent(id: String, dose: String): Intent? =
        runCatching { OffsetDateTime.parse(dose.trim()).toEpochSecond() }.getOrNull()?.let { fire(id, "carnet-reminder://${Uri.encode(id)}/snooze/$it", snooze = true) }
    private fun fire(id: String, uri: String, snooze: Boolean): Intent =
        Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE).setData(Uri.parse(uri))
            .putExtra(ReminderReceiver.EXTRA_ID, id).putExtra(ReminderReceiver.EXTRA_SNOOZED, snooze)

    /** The follow-up alarm of one dose: its own data, so that two doses close together each keep theirs. */
    private fun followUpIntent(id: String, occurrence: String): Intent {
        val seconds = runCatching { OffsetDateTime.parse(occurrence.trim()).toEpochSecond() }.getOrDefault(0L)
        return Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FOLLOW_UP)
            .setData(Uri.parse("carnet-reminder://${Uri.encode(id)}/followup/$seconds"))
            .putExtra(ReminderReceiver.EXTRA_ID, id).putExtra(ReminderReceiver.EXTRA_OCCURRENCE, occurrence)
    }

    private fun set(at: Long, intent: Intent) {
        val alarms = alarms ?: return
        val operation = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            if (alarms.canScheduleExactAlarms()) { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation); return }
        } catch (e: SecurityException) { /* exact alarms revoked meanwhile: inexact below */ }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
    }

    private fun cancel(intent: Intent) {
        val operation = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE) ?: return
        alarms?.cancel(operation); operation.cancel()
    }

    private companion object { val LOCK = Any() }
}
