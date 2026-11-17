package fr.carnetsante.core

object SyncPolicy {
    fun canPublish(entry: Entry, type: String, config: SyncConfig): Boolean = entry.active && entry.profileId == config.profileId && entry.source == Source.MANUAL && type in config.writeTypes
    fun sourceDeleted(state: Snapshot, profile: String, sourceKey: String): Snapshot = state.copy(entries = state.entries.map {
        if (it.profileId == profile && it.source == Source.HEALTH_CONNECT && it.sourceKey == sourceKey) it.copy(active = false) else it
    })
    fun afterRestore(state: Snapshot): Snapshot = state.copy(sync = SyncConfig(), pendingDeletes = emptyList(), entries = state.entries.map { it.copy(publishedId = "", publishedVersion = it.version) })
}
