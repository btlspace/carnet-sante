package fr.carnetsante.health

import android.content.Context
import android.content.pm.PackageManager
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

private const val MAX_RECORDS = 100000
private class HistoryTooLarge : RuntimeException()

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
    /** [onStep] receives the name of the type being read, then of the writing step, for the background banner. */
    suspend fun sync(repo: VaultRepository, onStep: (String) -> Unit = {}): String {
        val client = client(); val config = repo.state.value.sync
        require(config.profileId.isNotEmpty()) { "Associez d'abord un profil à Health Connect." }
        val granted = client.permissionController.getGrantedPermissions()
        val denied = permissions(config) - granted
        // Nothing granted at all (refused or never asked): say so rather than report a finished sync.
        if (permissions(config).isNotEmpty() && denied.size == permissions(config).size) return "Aucune autorisation Health Connect accordée. Vous pouvez les accorder dans Profil et réglages."
        val skippedTypes = mutableListOf<String>(); val partialTypes = mutableListOf<String>()
        var failureBudget = TolerantRead.MAX_FAILURES // failed reads allowed for the whole sync
        val now = Instant.now()
        val history = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted
        val start = if (history) Instant.EPOCH else runCatching { Instant.parse(config.historyStart) }.getOrDefault(now.minus(Duration.ofDays(29)))
        for (type in config.readTypes) {
            currentCoroutineContext().ensureActive()
            val recordType = HealthMapper.types[type] ?: continue
            if (HealthPermission.getReadPermission(recordType) !in granted) continue
            onStep(measures.firstOrNull { it.type == type }?.label ?: type)
            if (type in DailySummary.types) { readDaily(client, repo, config, type, history, start, now); continue }
            var token = repo.state.value.sync.tokens[type]
            var fullRead = token == null; var recentOnly = false
            if (token != null) {
                do {
                    val changes = try { client.getChanges(token!!) } catch (e: IllegalArgumentException) { fullRead = true; recentOnly = true; break } // unreadable record written by another app
                    if (changes.changesTokenExpired) { fullRead = true; break }
                    repo.update { initial ->
                        require(initial.sync.profileId == config.profileId)
                        var next = initial
                        // Upserts are merged in batches; a deletion first flushes the upserts before it, so that the order is kept.
                        val batch = mutableListOf<Record>()
                        changes.changes.forEach { change ->
                            when (change) {
                                is UpsertionChange -> batch += change.record
                                is DeletionChange -> { next = upsertAll(next, batch, config.profileId); batch.clear(); next = SyncPolicy.sourceDeleted(next, config.profileId, change.recordId) }
                            }
                        }
                        next = upsertAll(next, batch, config.profileId)
                        next.copy(sync = next.sync.copy(tokens = next.sync.tokens + (type to changes.nextChangesToken)))
                    }
                    token = changes.nextChangesToken
                } while (changes.hasMore)
            }
            if (fullRead) {
                // Capture the cursor BEFORE reading; subsequent changes repair the read window race.
                val nextToken = client.getChangesToken(ChangesTokenRequest(setOf(recordType)))
                // After a getChanges failure only a recent window is re-read: a new unreadable record must not cost a full-history bisect at every sync.
                var accessibleStart = if (recentOnly) maxOf(start, (runCatching { Instant.parse(config.lastSync) }.getOrNull() ?: now).minus(Duration.ofDays(7))) else start
                var collected = 0 // records kept so far, to stop a huge history page by page rather than once it is all in memory
                suspend fun window(from: Instant, to: Instant): List<Record> {
                    val out = mutableListOf<Record>(); var page: String? = null
                    do {
                        val read = client.readRecords(ReadRecordsRequest(recordType, TimeRangeFilter.between(from, to), pageSize = 500, pageToken = page))
                        out += read.records; page = read.pageToken; currentCoroutineContext().ensureActive()
                        if (collected + out.size > MAX_RECORDS) throw HistoryTooLarge()
                    } while (page != null)
                    collected += out.size
                    return out
                }
                // Not an IllegalArgumentException inside the tolerant read, which would take it for an unreadable record.
                suspend fun tolerant(from: Instant) = try { collected = 0; TolerantRead.read(from, now, maxFailures = failureBudget, read = { a, b -> window(a, b) }) }
                    catch (e: HistoryTooLarge) { throw IllegalArgumentException("Historique trop volumineux ; réduisez les types sélectionnés.") }
                val result = try { tolerant(accessibleStart) }
                catch (e: SecurityException) {
                    if (history || !accessibleStart.isBefore(now.minus(Duration.ofDays(29)))) throw e
                    accessibleStart = now.minus(Duration.ofDays(29))
                    tolerant(accessibleStart)
                }
                failureBudget = (failureBudget - result.failures).coerceAtLeast(0)
                // A capped read keeps historyStart as it was: that field is shared by every type and bounds the aggregates.
                val records = result.items.distinctBy { it.metadata.id }
                val seen = records.map { it.metadata.id }.toSet()
                repo.update { initial ->
                    require(initial.sync.profileId == config.profileId)
                    var next = if (!result.complete) initial else initial.copy(entries = initial.entries.map { e ->
                        val time = runCatching { Instant.parse(e.date) }.getOrNull()
                        if (e.profileId == config.profileId && e.source == Source.HEALTH_CONNECT && e.healthType == type && time != null && !time.isBefore(accessibleStart) && time.isBefore(now) && e.sourceKey !in seen) e.copy(active = false) else e
                    })
                    next = upsertAll(next, records, config.profileId)
                    next.copy(sync = next.sync.copy(tokens = next.sync.tokens + (type to nextToken), historyStart = if (recentOnly || !result.complete) next.sync.historyStart else accessibleStart.toString()))
                }
                if (!result.complete) partialTypes += type else if (result.skipped > 0) skippedTypes += type
            }
        }
        onStep("Envoi vers Health Connect")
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
        repo.update { SourceNames.relabel(it, ::appLabel).let { s -> s.copy(sync = s.sync.copy(lastSync = now.toString(), aggregates = aggregates)) } }
        return buildList {
            add("Synchronisation terminée.")
            if (denied.isNotEmpty()) add("Certains types ne sont pas autorisés ; leurs échanges ont été ignorés.")
            if (!history) add("Historique limité à la période autorisée par Health Connect.")
            skippedTypes.forEach { add("${measures.single { m -> m.type == it }.label} : des enregistrements illisibles d'une autre application ont été ignorés.") }
            partialTypes.forEach { add("${measures.single { m -> m.type == it }.label} : trop d'enregistrements illisibles, l'historique le plus ancien n'a pas été lu.") }
            addAll(writeErrors.take(3))
        }.joinToString("\n")
    }
    private val appLabels = mutableMapOf<String, String?>()
    private fun appLabel(packageName: String): String? = if (packageName in appLabels) appLabels[packageName] else {
        val label = try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(packageName, 0)).toString() } catch (e: PackageManager.NameNotFoundException) { null }
        appLabels[packageName] = label; label
    }
    /** Records written by other apps, merged in one pass (records of this app are its own entries, already in the vault). */
    private fun upsertAll(state: Snapshot, records: List<Record>, profile: String): Snapshot = SyncPolicy.upsertAll(state, profile,
        records.filter { it.metadata.dataOrigin.packageName != context.packageName }
            .map { HealthMapper.fromRecord(it, profile).copy(sourceLabel = SourceNames.label(it.metadata.dataOrigin.packageName, ::appLabel)) })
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
