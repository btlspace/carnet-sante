package fr.carnetsante.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.*
import androidx.health.connect.client.changes.*
import androidx.health.connect.client.aggregate.AggregationResultGroupedByPeriod
import androidx.health.connect.client.time.TimeRangeFilter
import fr.carnetsante.core.*
import fr.carnetsante.storage.VaultRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.*

class HealthSync(private val context: Context) {
    fun available() = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    private fun client(): HealthConnectClient {
        check(available()) { "Installez ou mettez à jour Health Connect pour activer les échanges." }
        return HealthConnectClient.getOrCreate(context)
    }
    fun historyAvailable(): Boolean = available() && client().features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    fun permissions(config: SyncConfig): Set<String> = buildSet {
        config.readTypes.forEach { HealthMapper.types[it]?.let { type -> add(HealthPermission.getReadPermission(type)) } }
        config.writeTypes.forEach { HealthMapper.types[it]?.let { type -> add(HealthPermission.getWritePermission(type)) } }
        if (config.readHistory && historyAvailable()) add(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
    }
    suspend fun sync(repo: VaultRepository): String {
        val client = client(); val config = repo.state.value.sync
        require(config.profileId.isNotEmpty()) { "Associez d'abord un profil à Health Connect." }
        val granted = client.permissionController.getGrantedPermissions()
        val denied = permissions(config) - granted
        val now = Instant.now()
        val history = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted
        val start = if (history) Instant.EPOCH else runCatching { Instant.parse(config.historyStart) }.getOrDefault(now.minus(Duration.ofDays(29)))
        for (type in config.readTypes) {
            currentCoroutineContext().ensureActive()
            val recordType = HealthMapper.types[type] ?: continue
            if (HealthPermission.getReadPermission(recordType) !in granted) continue
            if (type in DailySummary.types) { readDaily(client, repo, config, type, history, start, now); continue }
            var token = repo.state.value.sync.tokens[type]
            var fullRead = token == null
            if (token != null) {
                do {
                    val changes = client.getChanges(token!!)
                    if (changes.changesTokenExpired) { fullRead = true; break }
                    repo.update { initial ->
                        require(initial.sync.profileId == config.profileId)
                        var next = initial
                        changes.changes.forEach { change ->
                            next = when (change) {
                                is UpsertionChange -> upsert(next, change.record, config.profileId)
                                is DeletionChange -> SyncPolicy.sourceDeleted(next, config.profileId, change.recordId)
                                else -> next
                            }
                        }
                        next.copy(sync = next.sync.copy(tokens = next.sync.tokens + (type to changes.nextChangesToken)))
                    }
                    token = changes.nextChangesToken
                } while (changes.hasMore)
            }
            if (fullRead) {
                // Capture the cursor BEFORE reading; subsequent changes repair the read window race.
                val nextToken = client.getChangesToken(ChangesTokenRequest(setOf(recordType)))
                val records = mutableListOf<Record>(); var page: String? = null
                var accessibleStart = start
                do {
                    val result = try { client.readRecords(ReadRecordsRequest(recordType, TimeRangeFilter.between(accessibleStart, now), pageSize = 500, pageToken = page)) }
                    catch (e: SecurityException) {
                        if (page != null || history || accessibleStart >= now.minus(Duration.ofDays(29))) throw e
                        accessibleStart = now.minus(Duration.ofDays(29))
                        client.readRecords(ReadRecordsRequest(recordType, TimeRangeFilter.between(accessibleStart, now), pageSize = 500))
                    }
                    records += result.records; page = result.pageToken; currentCoroutineContext().ensureActive()
                    require(records.size <= 100000) { "Historique trop volumineux ; réduisez les types sélectionnés." }
                } while (page != null)
                val seen = records.map { it.metadata.id }.toSet()
                repo.update { initial ->
                    require(initial.sync.profileId == config.profileId)
                    var next = initial.copy(entries = initial.entries.map { e ->
                        val time = runCatching { Instant.parse(e.date) }.getOrNull()
                        if (e.profileId == config.profileId && e.source == Source.HEALTH_CONNECT && e.healthType == type && time != null && !time.isBefore(accessibleStart) && time.isBefore(now) && e.sourceKey !in seen) e.copy(active = false) else e
                    })
                    records.forEach { next = upsert(next, it, config.profileId) }
                    next.copy(sync = next.sync.copy(tokens = next.sync.tokens + (type to nextToken), historyStart = accessibleStart.toString()))
                }
            }
        }
        val writeErrors = mutableListOf<String>()
        for (entry in repo.state.value.entries) {
            if (!SyncPolicy.canPublish(entry, entry.healthType, config) || entry.version <= entry.publishedVersion) continue
            val type = HealthMapper.types[entry.healthType] ?: continue
            if (HealthPermission.getWritePermission(type) !in granted) continue
            val record = try { HealthMapper.toRecord(entry) } catch (e: IllegalArgumentException) { writeErrors += "${entry.title} : vérifiez heure, durée et valeurs."; continue }
            val result = client.insertRecords(listOf(record))
            repo.update { state -> state.copy(entries = state.entries.map { if (it.id == entry.id) it.copy(publishedId = result.recordIdsList.first(), publishedVersion = entry.version) else it }) }
        }
        for (pending in repo.state.value.pendingDeletes) {
            val type = HealthMapper.types[pending.type] ?: continue
            if (pending.profileId != config.profileId || HealthPermission.getWritePermission(type) !in granted) continue
            client.deleteRecords(type, emptyList(), listOf(pending.clientId))
            repo.update { it.copy(pendingDeletes = it.pendingDeletes - pending) }
        }
        val aggregates = mutableMapOf<String, Double>()
        val today = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant()
        for ((label, dayCount) in listOf("day" to 0L, "week" to 6L, "month" to 29L)) {
            val range = TimeRangeFilter.between(maxOf(today.minus(Duration.ofDays(dayCount)), start), now)
            if ("Steps" in config.readTypes && HealthPermission.getReadPermission(StepsRecord::class) in granted) {
                val result = client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), range))
                aggregates["steps_$label"] = (result[StepsRecord.COUNT_TOTAL] ?: 0L).toDouble()
            }
            if ("SleepSession" in config.readTypes && HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) {
                val result = client.aggregate(AggregateRequest(setOf(SleepSessionRecord.SLEEP_DURATION_TOTAL), range))
                aggregates["sleep_$label"] = (result[SleepSessionRecord.SLEEP_DURATION_TOTAL]?.toMinutes() ?: 0L).toDouble()
            }
        }
        repo.update { it.copy(sync = it.sync.copy(lastSync = now.toString(), aggregates = aggregates)) }
        return buildList {
            add("Synchronisation terminée.")
            if (denied.isNotEmpty()) add("Certains types ne sont pas autorisés ; leurs échanges ont été ignorés.")
            if (!history) add("Historique limité à la période autorisée par Health Connect.")
            addAll(writeErrors.take(3))
        }.joinToString("\n")
    }
    private fun upsert(state: Snapshot, record: Record, profile: String): Snapshot {
        if (record.metadata.dataOrigin.packageName == context.packageName) return state
        val prior = state.entries.find { it.profileId == profile && it.source == Source.HEALTH_CONNECT && it.sourceKey == record.metadata.id }
        val entry = HealthMapper.fromRecord(record, profile).copy(id = prior?.id ?: newId())
        return state.copy(entries = state.entries.filterNot { it.id == entry.id } + entry)
    }
    /**
     * Steps and heart rate: one summary per local day, aggregated by Health Connect, instead of every record and sample.
     * Steps written by this app are subtracted; the heart rate average, minimum and maximum include the records this app published.
     */
    private suspend fun readDaily(client: HealthConnectClient, repo: VaultRepository, config: SyncConfig, type: String, history: Boolean, start: Instant, now: Instant) {
        val zone = ZoneId.systemDefault()
        val lastSync = if (DailySummary.needsFullRead(repo.state.value, config.profileId, type)) "" else config.lastSync
        var from = DailySummary.firstDay(lastSync, start, now, zone)
        val to = now.atZone(zone).toLocalDate()
        if (!from.atStartOfDay(zone).toInstant().isBefore(now)) return
        val steps = type == "Steps"
        val metrics = if (steps) setOf(StepsRecord.COUNT_TOTAL) else setOf(HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_MAX)
        fun request(day: LocalDate, origins: Set<DataOrigin> = emptySet()) =
            AggregateGroupByPeriodRequest(metrics, TimeRangeFilter.between(day.atStartOfDay(), LocalDateTime.ofInstant(now, zone)), java.time.Period.ofDays(1), origins)
        val groups = try { client.aggregateGroupByPeriod(request(from)) }
        catch (e: SecurityException) {
            val allowed = now.minus(Duration.ofDays(29)).atZone(zone).toLocalDate()
            if (history || !from.isBefore(allowed)) throw e
            from = allowed
            client.aggregateGroupByPeriod(request(from))
        }
        currentCoroutineContext().ensureActive()
        fun stepsOf(list: List<AggregationResultGroupedByPeriod>) = list.mapNotNull { group -> group.result[StepsRecord.COUNT_TOTAL]?.let { DailyValue(type, group.startTime.toLocalDate(), it.toDouble()) } }
        val all = if (steps) stepsOf(groups) else emptyList<DailyValue>()
        val values = if (steps) DailySummary.withoutOwn(all, stepsOf(client.aggregateGroupByPeriod(request(from, setOf(DataOrigin(context.packageName))))))
        else groups.mapNotNull { group ->
            group.result[HeartRateRecord.BPM_AVG]?.let { DailyValue(type, group.startTime.toLocalDate(), it.toDouble(), group.result[HeartRateRecord.BPM_MIN]?.toDouble(), group.result[HeartRateRecord.BPM_MAX]?.toDouble()) }
        }
        // Days that this app's own steps alone made: their summary goes. A day Health Connect returned nothing for keeps its entries.
        val cleared = all.map { it.day }.toSet() - values.map { it.day }.toSet()
        val first = from
        repo.update { initial ->
            require(initial.sync.profileId == config.profileId)
            val next = DailySummary.merge(initial, config.profileId, type, first, to, values, cleared, zone, now)
            next.copy(sync = next.sync.copy(tokens = next.sync.tokens - type))
        }
    }
}
