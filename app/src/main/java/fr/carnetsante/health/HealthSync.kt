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
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.aggregate.AggregationResultGroupedByPeriod
import androidx.health.connect.client.time.TimeRangeFilter
import fr.carnetsante.core.*
import fr.carnetsante.storage.VaultRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.*

private const val MAX_RECORDS = 100000
private class HistoryTooLarge : RuntimeException()
private const val MAX_ENRICHED = 120

/** Heart rate over ten minutes of a day, read on demand and never stored. */
data class HeartPoint(val start: Instant, val avg: Double, val min: Double, val max: Double)

class HealthSync(private val context: Context) {
    private companion object { const val LAST_VERSION = "last_client_version" }
    /**
     * The last `clientRecordVersion` this phone published ([SyncPolicy.clientVersion]): on this phone only, never synced nor backed
     * up, and kept across a restore, as Health Connect keeps the records.
     */
    private val versions = context.getSharedPreferences("carnet_health", Context.MODE_PRIVATE)
    fun available() = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    private fun client(): HealthConnectClient {
        check(available()) { "Installez ou mettez à jour Health Connect pour activer les échanges." }
        return HealthConnectClient.getOrCreate(context)
    }
    fun historyAvailable(): Boolean = available() && client().features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
    /** Calories and distance of a session are other record types, read with the sessions; they are not types of their own in the settings. */
    private val sessionMetrics = listOf(ActiveCaloriesBurnedRecord::class, TotalCaloriesBurnedRecord::class, DistanceRecord::class).map { HealthPermission.getReadPermission(it) }.toSet()
    fun permissions(config: SyncConfig): Set<String> = typePermissions(config) + if ("ExerciseSession" in config.readTypes) sessionMetrics else emptySet()
    /** The permissions of the chosen types only: the "nothing granted" and "some types refused" messages are about them. */
    private fun typePermissions(config: SyncConfig): Set<String> = buildSet {
        config.readTypes.forEach { HealthMapper.types[it]?.let { type -> add(HealthPermission.getReadPermission(type)) } }
        config.writeTypes.forEach { HealthMapper.types[it]?.let { type -> add(HealthPermission.getWritePermission(type)) } }
        if (config.readHistory && historyAvailable()) add(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
    }
    suspend fun canReadHeartRate(): Boolean = HealthPermission.getReadPermission(HeartRateRecord::class) in client().permissionController.getGrantedPermissions()
    /** Heart rate of [day] by slices of 10 minutes (average, minimum, maximum), up to now for today. */
    suspend fun heartRateDay(day: LocalDate, zone: ZoneId): List<HeartPoint> {
        val start = day.atStartOfDay(zone).toInstant(); val end = minOf(day.plusDays(1).atStartOfDay(zone).toInstant(), Instant.now())
        if (!start.isBefore(end)) return emptyList()
        val groups = client().aggregateGroupByDuration(AggregateGroupByDurationRequest(setOf(HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_MAX),
            TimeRangeFilter.between(start, end), Duration.ofMinutes(10)))
        return groups.mapNotNull { g ->
            val avg = g.result[HeartRateRecord.BPM_AVG]?.toDouble() ?: return@mapNotNull null
            HeartPoint(g.startTime, avg, g.result[HeartRateRecord.BPM_MIN]?.toDouble() ?: avg, g.result[HeartRateRecord.BPM_MAX]?.toDouble() ?: avg)
        }
    }
    /** [onStep] receives the name of the type being read, then of the writing step, for the background banner. */
    suspend fun sync(repo: VaultRepository, onStep: (String) -> Unit = {}): String {
        val client = client(); val config = repo.state.value.sync
        require(config.profileId.isNotEmpty()) { "Associez d'abord un profil à Health Connect." }
        val granted = client.permissionController.getGrantedPermissions()
        val asked = typePermissions(config)
        val denied = asked - granted
        // Nothing granted at all (refused or never asked): say so rather than report a finished sync.
        if (asked.isNotEmpty() && denied.size == asked.size) return "Aucune autorisation Health Connect accordée. Vous pouvez les accorder dans Réglages, puis Health Connect."
        val skippedTypes = mutableListOf<String>(); val partialTypes = mutableListOf<String>()
        var failureBudget = TolerantRead.MAX_FAILURES // failed reads allowed for the whole sync
        val now = Instant.now()
        val history = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted
        val start = if (history) Instant.EPOCH else runCatching { Instant.parse(config.historyStart) }.getOrDefault(now.minus(Duration.ofDays(29)))
        val counts = mutableMapOf<String, Int>() // diagnostic: items read per type, -1 when not allowed
        for (type in config.readTypes) {
            currentCoroutineContext().ensureActive()
            val recordType = HealthMapper.types[type] ?: continue
            if (HealthPermission.getReadPermission(recordType) !in granted) { counts[type] = -1; continue }
            onStep(measures.firstOrNull { it.type == type }?.label ?: type)
            if (type in DailySummary.types) { counts[type] = readDaily(client, repo, config, type, history, start, now); continue }
            var read = 0
            var token = repo.state.value.sync.tokens[type]
            var fullRead = token == null; var recentOnly = false
            if (token != null) {
                do {
                    val changes = try { client.getChanges(token!!) } catch (e: IllegalArgumentException) { fullRead = true; recentOnly = true; break } // unreadable record written by another app
                    if (changes.changesTokenExpired) { fullRead = true; break }
                    read += changes.changes.count { it is UpsertionChange && !own(it.record) }
                    // Marked before they are stored: a mark without its entry is harmless, an entry of this phone without its mark would never be swept.
                    repo.markHealthImported(config.profileId, changes.changes.mapNotNull { (it as? UpsertionChange)?.record?.takeIf { r -> !own(r) }?.metadata?.id })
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
                read = 0 // the full read counts every record again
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
                read += records.count { !own(it) }
                val seen = records.map { it.metadata.id }.toSet()
                repo.markHealthImported(config.profileId, records.filter { !own(it) }.map { it.metadata.id })
                // Only the entries this phone imported are swept: in a shared profile, the other phone's never were in this Health Connect.
                val imported = if (result.complete) repo.healthImported(config.profileId) else emptySet()
                repo.update { initial ->
                    require(initial.sync.profileId == config.profileId)
                    var next = if (!result.complete) initial else SyncPolicy.sweep(initial, config.profileId, type, accessibleStart, now, seen, imported)
                    next = upsertAll(next, records, config.profileId)
                    next.copy(sync = next.sync.copy(tokens = next.sync.tokens + (type to nextToken), historyStart = if (recentOnly || !result.complete) next.sync.historyStart else accessibleStart.toString()))
                }
                if (!result.complete) partialTypes += type else if (result.skipped > 0) skippedTypes += type
            }
            counts[type] = read
        }
        // Calories and distance of the sessions: their permissions may be missing on an install that granted the types before they were asked.
        val sessionsRead = "ExerciseSession" in config.readTypes && HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted
        val metricsDenied = sessionsRead && sessionMetrics.none { it in granted }
        if (sessionsRead) {
            if (metricsDenied) counts["SessionMetrics"] = -1
            else { onStep("Calories et distance des séances"); counts["SessionMetrics"] = enrichSessions(client, repo, config, granted) }
        }
        onStep("Envoi vers Health Connect")
        val writeErrors = mutableListOf<String>()
        for (entry in repo.state.value.entries) {
            if (!SyncPolicy.canPublish(entry, entry.healthType, config) || entry.version <= entry.publishedVersion) continue
            val type = HealthMapper.types[entry.healthType] ?: continue
            if (HealthPermission.getWritePermission(type) !in granted) continue
            val version = SyncPolicy.clientVersion(entry, System.currentTimeMillis(), versions.getLong(LAST_VERSION, 0L))
            val record = try { HealthMapper.toRecord(entry, version) } catch (e: IllegalArgumentException) { writeErrors += "${entry.title} : vérifiez heure, durée et valeurs."; continue }
            // Kept before the insert: a version skipped is harmless, a version emitted twice would be ignored by Health Connect.
            versions.edit().putLong(LAST_VERSION, version).apply()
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
        repo.update { SourceNames.relabel(it, ::appLabel).let { s -> s.copy(sync = s.sync.copy(lastSync = now.toString(), aggregates = aggregates, lastCounts = counts)) } }
        return buildList {
            add("Synchronisation terminée.")
            if (denied.isNotEmpty()) add("Certains types ne sont pas autorisés ; leurs échanges ont été ignorés.")
            if (!history) add("Historique limité à la période autorisée par Health Connect.")
            if (metricsDenied) add("Calories et distance des séances : non autorisées. Touchez « Autoriser les types enregistrés » dans les réglages Health Connect.")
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
    private fun upsertAll(state: Snapshot, records: List<Record>, profile: String): Snapshot {
        val incoming = records.filter { !own(it) }
        if (incoming.isEmpty()) return state
        // A session read again unchanged keeps the calories and distance enrichSessions gave it.
        val sessions = if (incoming.none { it is ExerciseSessionRecord }) emptyMap()
            else state.entries.filter { it.profileId == profile && it.source == Source.HEALTH_CONNECT && it.healthType == "ExerciseSession" }.associateBy { it.sourceKey }
        return SyncPolicy.upsertAll(state, profile, incoming.map { record ->
            val fresh = HealthMapper.fromRecord(record, profile).copy(sourceLabel = SourceNames.label(record.metadata.dataOrigin.packageName, ::appLabel))
            if (record is ExerciseSessionRecord) Exercise.carryMetrics(sessions[fresh.sourceKey], fresh) else fresh
        })
    }
    /**
     * This app and its sibling build (release and debug, `.debug` suffix): each one's records are already in its own vault.
     * Importing the sibling's would mix test data into the real vault, or real data into the debug one.
     */
    private val ownPackages = context.packageName.removeSuffix(".debug").let { setOf(it, "$it.debug") }
    private fun own(record: Record) = record.metadata.dataOrigin.packageName in ownPackages
    /**
     * Steps and heart rate: one summary per local day, aggregated by Health Connect, instead of every record and sample.
     * Steps written by this app are subtracted, when it has any; the heart rate average, minimum and maximum include the records this app published.
     * Returns the number of days with a value.
     */
    private suspend fun readDaily(client: HealthConnectClient, repo: VaultRepository, config: SyncConfig, type: String, history: Boolean, start: Instant, now: Instant): Int {
        val zone = ZoneId.systemDefault()
        val lastSync = if (DailySummary.needsFullRead(repo.state.value, config.profileId, type)) "" else config.lastSync
        var from = DailySummary.firstDay(lastSync, start, now, zone)
        val to = now.atZone(zone).toLocalDate()
        if (!from.atStartOfDay(zone).toInstant().isBefore(now)) return 0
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
        val values = if (steps) {
            if (DailySummary.hasOwnSteps(repo.state.value, config.profileId)) DailySummary.withoutOwn(all, stepsOf(client.aggregateGroupByPeriod(request(from, setOf(DataOrigin(context.packageName))))))
            else all
        } else groups.mapNotNull { group ->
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
        return values.size
    }
    /**
     * Calories and distance of the sessions read without them, aggregated by Health Connect over each session for its source app only
     * (another app's walk at the same time must not count). Most recent first, at most [MAX_ENRICHED] per sync; a session whose
     * reading fails is marked measured without values, so that it is not tried again at every sync. Returns the number of sessions measured.
     */
    private suspend fun enrichSessions(client: HealthConnectClient, repo: VaultRepository, config: SyncConfig, granted: Set<String>): Int {
        val metrics = buildSet<AggregateMetric<*>> {
            if (HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in granted) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
            if (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) in granted) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
            if (HealthPermission.getReadPermission(DistanceRecord::class) in granted) add(DistanceRecord.DISTANCE_TOTAL)
        }
        if (metrics.isEmpty()) return 0
        val sessions = repo.state.value.entries.filter {
            it.active && it.source == Source.HEALTH_CONNECT && it.profileId == config.profileId && it.healthType == "ExerciseSession" && !Exercise.details(it).measured
        }.sortedByDescending { runCatching { Instant.parse(it.date) }.getOrNull() }.take(MAX_ENRICHED)
        if (sessions.isEmpty()) return 0
        val measured = mutableMapOf<String, Triple<Double?, Double?, Double?>>()
        for (e in sessions) {
            currentCoroutineContext().ensureActive()
            val period = Readings.period(e); val origin = Exercise.details(e).origin
            measured[e.id] = if (period == null || origin.isEmpty()) Triple(null, null, null) else try {
                val r = client.aggregate(AggregateRequest(metrics, TimeRangeFilter.between(period.first, period.second), setOf(DataOrigin(origin))))
                Triple(r[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories, r[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories, r[DistanceRecord.DISTANCE_TOTAL]?.inMeters)
            }
            // Refused (outside the allowed history) or invalid for this session: measured without values, never tried again.
            catch (x: SecurityException) { Triple(null, null, null) } catch (x: IllegalArgumentException) { Triple(null, null, null) }
            // Anything else may be passing (Health Connect busy): the rest waits for the next sync, what was measured is kept.
            catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (x: Exception) { break }
        }
        if (measured.isEmpty()) return 0
        repo.update { initial ->
            require(initial.sync.profileId == config.profileId)
            initial.copy(entries = initial.entries.map { e -> measured[e.id]?.takeIf { e.active && !Exercise.details(e).measured }?.let { (a, t, d) -> Exercise.withMetrics(e, a, t, d) } ?: e })
        }
        return measured.size
    }
}
