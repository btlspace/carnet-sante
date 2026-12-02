package fr.carnetsante.health

import fr.carnetsante.core.*

/** Pure helpers behind the "select everything" gestures of the Health Connect settings and of the first-launch tour. */
object HealthChoices {
    /** Every Health Connect type the app exchanges: the types of [measures]. */
    val allTypes: Set<String> = measures.map { it.type }.toSet()
    /** [prior] linked to [profileId], reading and writing every type, with extended history when [history]. Other fields of [prior] are kept. */
    fun everything(prior: SyncConfig, profileId: String, history: Boolean): SyncConfig =
        prior.copy(profileId = profileId, readTypes = allTypes, writeTypes = allTypes, readHistory = history)
    /** Checks or unchecks every type of the read column ([read] true) or of the write column. */
    fun setAll(config: SyncConfig, read: Boolean, checked: Boolean): SyncConfig {
        val types = if (checked) allTypes else emptySet()
        return if (read) config.copy(readTypes = types) else config.copy(writeTypes = types)
    }
    fun allSelected(config: SyncConfig, read: Boolean): Boolean = (if (read) config.readTypes else config.writeTypes).containsAll(allTypes)
}
