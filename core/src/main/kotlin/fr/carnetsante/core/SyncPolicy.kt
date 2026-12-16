package fr.carnetsante.core

object SyncPolicy {
    fun canPublish(entry: Entry, type: String, config: SyncConfig): Boolean = entry.active && entry.profileId == config.profileId && entry.source == Source.MANUAL && type in config.writeTypes
    /**
     * Health Connect ignores an upsert whose `clientRecordVersion` is not higher than the stored one, and a received revision can carry the
     * same or a lower [Entry.version] than what this phone already published: the wall clock keeps every publish above the earlier ones.
     */
    fun clientVersion(entry: Entry, nowMillis: Long): Long = maxOf(nowMillis, entry.version)
    /**
     * After a complete read of [type] over [from]..[to] (end excluded): deactivates the Health Connect entries of [profile] of that
     * type and period that this phone imported itself ([imported], source keys kept on this phone only) and that the read did not
     * return ([seen]). An entry another phone of a shared profile imported is left as it is: this phone's Health Connect never held
     * it, and its own phone deactivates it (the share then brings that change here).
     */
    fun sweep(state: Snapshot, profile: String, type: String, from: java.time.Instant, to: java.time.Instant, seen: Set<String>, imported: Set<String>): Snapshot =
        state.copy(entries = state.entries.map { e ->
            if (e.profileId != profile || e.source != Source.HEALTH_CONNECT || e.healthType != type || e.sourceKey in seen || e.sourceKey !in imported) return@map e
            val time = runCatching { java.time.Instant.parse(e.date) }.getOrNull()
            if (time != null && !time.isBefore(from) && time.isBefore(to)) e.copy(active = false) else e
        })
    fun sourceDeleted(state: Snapshot, profile: String, sourceKey: String): Snapshot = state.copy(entries = state.entries.map {
        if (it.profileId == profile && it.source == Source.HEALTH_CONNECT && it.sourceKey == sourceKey) it.copy(active = false) else it
    })
    /**
     * Merges the [incoming] Health Connect entries of [profile] in one pass: an entry whose source key the profile already holds takes
     * that entry's id and place among the updated ones, a key seen twice keeps one entry with the last value. Same result as merging
     * them one at a time, but linear: a first sync of years of history no longer spends minutes rebuilding the list per record.
     */
    fun upsertAll(state: Snapshot, profile: String, incoming: List<Entry>): Snapshot {
        if (incoming.isEmpty()) return state
        val prior = HashMap<String, String>()
        state.entries.forEach { if (it.profileId == profile && it.source == Source.HEALTH_CONNECT) prior.putIfAbsent(it.sourceKey, it.id) }
        val merged = LinkedHashMap<String, Entry>()
        incoming.forEach { e ->
            val id = merged[e.sourceKey]?.id ?: prior[e.sourceKey] ?: e.id
            merged[e.sourceKey] = e.copy(id = id)
        }
        val replaced = merged.values.mapTo(HashSet()) { it.id }
        return state.copy(entries = state.entries.filterNot { it.id in replaced } + merged.values)
    }
    fun afterRestore(state: Snapshot): Snapshot = state.copy(sync = SyncConfig(), pendingDeletes = emptyList(), entries = state.entries.map { it.copy(publishedId = "", publishedVersion = it.version) })
}
