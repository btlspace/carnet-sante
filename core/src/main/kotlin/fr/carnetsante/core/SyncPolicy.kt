package fr.carnetsante.core

object SyncPolicy {
    fun canPublish(entry: Entry, type: String, config: SyncConfig): Boolean = entry.active && entry.profileId == config.profileId && entry.source == Source.MANUAL && type in config.writeTypes
    /**
     * Health Connect ignores an upsert whose `clientRecordVersion` is not higher than the stored one, and a received revision can carry the
     * same or a lower [Entry.version] than what this phone already published: the wall clock keeps every publish above the earlier ones,
     * and [lastEmitted] (the last version this phone published, kept on this phone only) keeps it so when the clock is set back.
     */
    fun clientVersion(entry: Entry, nowMillis: Long, lastEmitted: Long): Long = maxOf(nowMillis, entry.version, lastEmitted + 1)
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
    /**
     * The Health Connect records this phone takes as imported by itself ([sweep]'s `imported`), as (profile id, source key), when it
     * cannot know: after a restore, or for a vault older than that mark. Those of the profiles not in [shared] (an unshared profile
     * only ever held this phone's imports); `daily:` summaries are never swept and are left out.
     */
    fun ownImports(state: Snapshot, shared: Set<String>): List<Pair<String, String>> = state.entries.mapNotNull { e ->
        if (e.source != Source.HEALTH_CONNECT || e.sourceKey.isEmpty() || e.sourceKey.startsWith("daily:") || e.profileId in shared) null
        else e.profileId to e.sourceKey
    }.distinct()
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
        val prior = HashMap<String, Entry>()
        state.entries.forEach { if (it.profileId == profile && it.source == Source.HEALTH_CONNECT) prior.putIfAbsent(it.sourceKey, it) }
        val merged = LinkedHashMap<String, Entry>()
        incoming.forEach { e ->
            val held = merged[e.sourceKey] ?: prior[e.sourceKey]
            // A PDF the user added to the stored entry is kept: Health Connect knows nothing of it, and a PDF left unattached would
            // be deleted with the next record removed (review B2). Links never involve a Health Connect entry ([relatable]).
            merged[e.sourceKey] = if (held == null) e else e.copy(id = held.id, attachmentIds = (e.attachmentIds + held.attachmentIds).distinct())
        }
        val replaced = merged.values.mapTo(HashSet()) { it.id }
        return state.copy(entries = state.entries.filterNot { it.id in replaced } + merged.values)
    }
    /**
     * Marks [current] as published after [sent] went to Health Connect as record [recordId]. Only when [current] still is the content
     * that was sent: a revision received from a shared profile (or a local edit) during the insert keeps its unpublished state, so the
     * next sync sends it; the record id is kept either way, since the record now exists.
     */
    fun acknowledge(current: Entry, sent: Entry, recordId: String): Entry =
        if (current.copy(publishedId = "", publishedVersion = 0) == sent.copy(publishedId = "", publishedVersion = 0)) current.copy(publishedId = recordId, publishedVersion = sent.version)
        else current.copy(publishedId = recordId)
    fun afterRestore(state: Snapshot): Snapshot = state.copy(sync = SyncConfig(), pendingDeletes = emptyList(), entries = state.entries.map { it.copy(publishedId = "", publishedVersion = it.version) })
}
