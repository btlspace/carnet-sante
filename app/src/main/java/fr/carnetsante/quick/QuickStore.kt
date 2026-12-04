package fr.carnetsante.quick

import android.content.Context
import fr.carnetsante.core.DoneDose
import fr.carnetsante.core.PendingMood
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * What the widgets need outside the vault, besides the reminders' own store: the moods noted from the widget until the
 * next unlock merges them ([pendingMoods]), the last one noted, shown for a while on the widget ([shownMood]), and the doses
 * of the day already answered in the vault ([doneDoses]: treatment id, planned time, status; no name). An unreadable value
 * reads as empty. Writes use `commit()` under one lock, as [fr.carnetsante.reminders.ReminderStore] does.
 */
class QuickStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("carnet_quick", Context.MODE_PRIVATE)

    fun pendingMoods(): List<PendingMood> = synchronized(LOCK) { read(KEY_MOODS, MOODS) }
    /** Queues [mood] and shows it on the widget. */
    fun addMood(mood: PendingMood) { synchronized(LOCK) { write(KEY_MOODS, MOODS, read(KEY_MOODS, MOODS) + mood); write(KEY_SHOWN, MOODS, listOf(mood)) } }
    /** Removes [done] (each one once), keeping the moods noted since they were read. */
    fun removeMoods(done: List<PendingMood>) {
        if (done.isEmpty()) return
        synchronized(LOCK) { val left = done.toMutableList(); write(KEY_MOODS, MOODS, read(KEY_MOODS, MOODS).filterNot { left.remove(it) }) }
    }
    fun shownMood(): PendingMood? = synchronized(LOCK) { read(KEY_SHOWN, MOODS).lastOrNull() }
    fun clearShownMood() { synchronized(LOCK) { write(KEY_SHOWN, MOODS, emptyList()) } }

    /**
     * The doses of [day] answered in the vault; those of another day (the vault stayed locked since) are erased here, so
     * that nothing is kept past its day.
     */
    fun doneDoses(day: LocalDate, zone: ZoneId): List<DoneDose> = synchronized(LOCK) {
        val all = read(KEY_DONE, DONE)
        val kept = all.filter { d -> runCatching { OffsetDateTime.parse(d.scheduled).atZoneSameInstant(zone).toLocalDate() == day }.getOrDefault(false) }
        if (kept.size != all.size) write(KEY_DONE, DONE, kept)
        kept
    }
    /** True if [doses] differ from the stored ones. */
    fun setDoneDoses(doses: List<DoneDose>): Boolean = synchronized(LOCK) {
        if (read(KEY_DONE, DONE) == doses) false else { write(KEY_DONE, DONE, doses); true }
    }

    private fun <T> read(key: String, serializer: KSerializer<List<T>>): List<T> =
        runCatching { prefs.getString(key, null)?.let { json.decodeFromString(serializer, it) } }.getOrNull().orEmpty()
    private fun <T> write(key: String, serializer: KSerializer<List<T>>, value: List<T>): Boolean = prefs.edit().putString(key, json.encodeToString(serializer, value)).commit()

    private companion object {
        val LOCK = Any()
        val json = Json { ignoreUnknownKeys = true }
        val MOODS = ListSerializer(PendingMood.serializer())
        val DONE = ListSerializer(DoneDose.serializer())
        const val KEY_MOODS = "moods"
        const val KEY_SHOWN = "shown_mood"
        const val KEY_DONE = "done_doses"
    }
}
