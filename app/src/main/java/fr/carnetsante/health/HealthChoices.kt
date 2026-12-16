package fr.carnetsante.health

import fr.carnetsante.core.*

/** Pure helpers behind the "select everything" gestures of the Health Connect settings and of the first-launch tour. */
object HealthChoices {
    /** Every Health Connect type the app exchanges: the types of [measures] that Health Connect knows. */
    val allTypes: Set<String> = measures.filter { it.healthConnect }.map { it.type }.toSet()
    /** [prior] linked to [profileId], reading and writing every type, with extended history when [history]. Other fields of [prior] are kept. */
    fun everything(prior: SyncConfig, profileId: String, history: Boolean): SyncConfig =
        prior.copy(profileId = profileId, readTypes = allTypes, writeTypes = allTypes, readHistory = history)
    /** Checks or unchecks every type of the read column ([read] true) or of the write column. */
    fun setAll(config: SyncConfig, read: Boolean, checked: Boolean): SyncConfig {
        val types = if (checked) allTypes else emptySet()
        return if (read) config.copy(readTypes = types) else config.copy(writeTypes = types)
    }
    /**
     * Diagnostic of the last sync, one line per type read, in [measures] order: what the last sync read new, then how many entries
     * of that type the linked profile has in the carnet ("SpO₂ : 0 nouvelle mesure · 42 dans le carnet", "Sommeil : non autorisé").
     * Days for steps and heart rate (one summary per day), entries otherwise. Calories and distance of the sessions follow the sessions.
     */
    fun countLines(snapshot: Snapshot): List<String> {
        val sync = snapshot.sync
        val own = snapshot.entries.filter { it.active && it.profileId == sync.profileId }
        return measures.filter { it.healthConnect }.flatMap { m ->
            val n = sync.lastCounts[m.type] ?: return@flatMap emptyList()
            val ofType = own.filter { Readings.measureType(it) == m.type }
            val daily = m.type in DailySummary.types
            val stored = if (daily) ofType.map { it.date.take(10) }.toSet().size else ofType.size
            val (noun, feminine) = when {
                daily -> "jour" to false
                m.type == "ExerciseSession" -> "séance" to true
                m.type == "SleepSession" -> "session" to true
                else -> "mesure" to true
            }
            val adjective = if (feminine) (if (n <= 1) "nouvelle" else "nouvelles") else (if (n <= 1) "nouveau" else "nouveaux")
            val line = "${m.label} : " + if (n < 0) "non autorisé" else "$n $adjective $noun${if (n <= 1) "" else "s"} · $stored dans le carnet"
            if (m.type != "ExerciseSession") return@flatMap listOf(line)
            val metrics = sync.lastCounts["SessionMetrics"] ?: return@flatMap listOf(line)
            listOf(line, "Calories et distance : " + if (metrics < 0) "non autorisé" else "$metrics séance${if (metrics <= 1) "" else "s"} mesurée${if (metrics <= 1) "" else "s"}")
        }
    }
    /** What the Health Connect page lets one choose (B19), apart from what a sync writes (tokens, last sync, counts). */
    data class Choices(val profileId: String, val readTypes: Set<String>, val writeTypes: Set<String>, val readHistory: Boolean)
    fun choices(config: SyncConfig) = Choices(config.profileId, config.readTypes, config.writeTypes, config.readHistory)
    /** [current] with the choices of [chosen]: what a sync wrote since the page was opened is kept. */
    fun applied(current: SyncConfig, chosen: SyncConfig): SyncConfig =
        current.copy(profileId = chosen.profileId, readTypes = chosen.readTypes, writeTypes = chosen.writeTypes, readHistory = chosen.readHistory)
    fun allSelected(config: SyncConfig, read: Boolean): Boolean = (if (read) config.readTypes else config.writeTypes).containsAll(allTypes)
}
