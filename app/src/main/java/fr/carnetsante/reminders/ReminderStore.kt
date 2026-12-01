package fr.carnetsante.reminders

import android.content.Context
import fr.carnetsante.core.PendingIntake
import fr.carnetsante.core.ReminderSchedule
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * What the alarms need while the vault is locked, outside the vault: the [ReminderSchedule]s, the answers given from a
 * notification ([PendingIntake]) and the treatment ids that have an alarm. Nothing else is written here. What is read may
 * be stale or altered: an unreadable value reads as empty. Writes use `commit()` under one lock for the whole process,
 * since the receivers and the view model write from different threads.
 */
class ReminderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("carnet_reminders", Context.MODE_PRIVATE)

    fun schedules(): List<ReminderSchedule> = synchronized(LOCK) { read(KEY_SCHEDULES, SCHEDULES) }
    /** Stores the schedules; true if they differ from the stored ones. */
    fun replace(schedules: List<ReminderSchedule>): Boolean {
        synchronized(LOCK) {
            if (read(KEY_SCHEDULES, SCHEDULES) == schedules) return false
            write(KEY_SCHEDULES, SCHEDULES, schedules)
            return true
        }
    }
    fun pending(): List<PendingIntake> = synchronized(LOCK) { read(KEY_PENDING, PENDING) }
    fun addPending(p: PendingIntake) { synchronized(LOCK) { write(KEY_PENDING, PENDING, read(KEY_PENDING, PENDING) + p) } }
    /** Removes [done] (each one once), keeping the answers added since they were read. */
    fun removePending(done: List<PendingIntake>) {
        if (done.isEmpty()) return
        synchronized(LOCK) {
            val left = done.toMutableList()
            write(KEY_PENDING, PENDING, read(KEY_PENDING, PENDING).filterNot { left.remove(it) })
        }
    }
    /** The treatment ids that have an alarm, so that [ReminderScheduler.apply] can cancel those that are gone. */
    fun armed(): List<String> = synchronized(LOCK) { read(KEY_ARMED, ARMED) }
    fun setArmed(ids: List<String>) { synchronized(LOCK) { write(KEY_ARMED, ARMED, ids) } }

    private fun <T> read(key: String, serializer: KSerializer<List<T>>): List<T> =
        runCatching { prefs.getString(key, null)?.let { json.decodeFromString(serializer, it) } }.getOrNull().orEmpty()
    /** Synchronous on purpose: a receiver's process may be killed right after it returns. */
    private fun <T> write(key: String, serializer: KSerializer<List<T>>, value: List<T>): Boolean = prefs.edit().putString(key, json.encodeToString(serializer, value)).commit()

    private companion object {
        val LOCK = Any()
        val json = Json { ignoreUnknownKeys = true }
        val SCHEDULES = ListSerializer(ReminderSchedule.serializer())
        val PENDING = ListSerializer(PendingIntake.serializer())
        val ARMED = ListSerializer(String.serializer())
        const val KEY_SCHEDULES = "schedules"
        const val KEY_PENDING = "pending"
        const val KEY_ARMED = "armed"
    }
}
