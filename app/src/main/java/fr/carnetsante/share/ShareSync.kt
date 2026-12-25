package fr.carnetsante.share

import fr.carnetsante.core.ShareStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * When the shared profiles sync (rule 50), inside the unlocked session only (no WorkManager: the vault key needs the user, and the
 * vault locks long before WorkManager's shortest period), and only while the app is in front ([pause] / [resume]):
 * - every shared profile at [start];
 * - the profile on screen ([show]) every [shownPeriod], the others every [period];
 * - the profile on screen at once when it changes, and when the app comes back to the front;
 * - a profile [debounce] after the last local write that gave it ops ([writes], profile ids), even just after [pause]: it sends
 *   the user's own entry;
 * - one profile on demand ([syncNow]: « Synchroniser maintenant », pull to refresh, « Réessayer »);
 * - what is written and not sent yet, at once ([flush]: the app goes to the background), whatever kept it from leaving before.
 * After a failure a profile is checked again after [backoff] (1, 2, then 5 minutes), never sooner than its usual period; a profile
 * whose own writes did not leave is tried again after its backoff alone (its period may be 5 minutes: the other phones wait for it).
 * Everything runs in [scope]: cancelling it (lock, change of vault) stops every schedule.
 *
 * [run] is the blocking sync of one profile ([fr.carnetsante.core.ShareRunner.sync], which never throws), called on [io]
 * (`Dispatchers.IO`; a test passes its own dispatcher). Runs never overlap: they wait for each other here, and the runner holds its
 * own lock. [status] holds the last status of each shared profile, [running] the profile being synced. [now] is a monotonic clock
 * in milliseconds (a test passes its virtual time). [unsent] lists the shared profiles whose vault still holds ops not sent
 * ([fr.carnetsante.core.ShareRunner.unsent]): [flush] sends them too, a write whose sync failed or was cut off included.
 */
class ShareSync(
    private val scope: CoroutineScope,
    private val profiles: suspend () -> List<String>,
    private val run: suspend (String) -> ShareStatus,
    private val writes: Flow<String>,
    private val period: Duration = 5.minutes,
    private val debounce: Duration = 10.seconds,
    private val io: CoroutineContext = Dispatchers.IO,
    private val shownPeriod: Duration = 1.minutes,
    private val backoff: List<Duration> = listOf(1.minutes, 2.minutes, 5.minutes),
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val unsent: suspend () -> List<String> = { emptyList() },
) {
    private companion object {
        const val FAILED = "La synchronisation a échoué."
    }

    private val mutableStatus = MutableStateFlow<Map<String, ShareStatus>>(emptyMap())
    /** The last status of each shared profile, by profile id. */
    val status: StateFlow<Map<String, ShareStatus>> = mutableStatus.asStateFlow()
    private val mutableRunning = MutableStateFlow<String?>(null)
    /** The profile being synced now, or null. */
    val running: StateFlow<String?> = mutableRunning.asStateFlow()
    private val lock = Mutex()

    /** When each profile was last synced (by [now]), and how many syncs in a row failed. */
    private val last = ConcurrentHashMap<String, Long>()
    private val failures = ConcurrentHashMap<String, Int>()
    /** The profiles written since their last sync started: what [flush] sends. */
    private val written: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** One debounced job per profile, replaced by each new write (or by [flush]). */
    private val pending = ConcurrentHashMap<String, Job>()
    /**
     * The jobs of [pending] not syncing yet (waiting for their [debounce], or for the run in progress): the only ones a new write
     * or [flush] cancels, so that slow runs do not pile up one sync per write.
     */
    private val delaying: MutableSet<Job> = ConcurrentHashMap.newKeySet()
    /** Set by [start]: [flush] reads the vault's unsent ops only from then on. */
    @Volatile private var started = false
    @Volatile private var shown: String? = null
    @Volatile private var paused = false
    /** Wakes the schedule up early: a profile shown, the app back in front. */
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Starts the schedules: every shared profile now, then as described above; a written profile [debounce] after its last write. */
    fun start() {
        scope.launch {
            while (true) {
                val ids = if (paused) emptyList() else syncDue()
                val next = ids.minOfOrNull { due(it) }
                val wait = when {
                    paused || next == null -> Long.MAX_VALUE
                    next == Long.MIN_VALUE -> 1L
                    else -> (next - now()).coerceAtLeast(1)
                }
                withTimeoutOrNull(wait) { wake.receive() }
            }
        }
        scope.launch {
            writes.collect { profileId ->
                written += profileId
                cancelWaiting(profileId)
                val job = scope.launch(start = CoroutineStart.LAZY) {
                    delay(debounce)
                    // Still replaceable while it waits for a run in progress: it leaves [delaying] once it holds the lock.
                    val self = coroutineContext.job
                    syncOne(profileId) { delaying -= self }
                }
                delaying += job
                job.invokeOnCompletion { delaying -= job }
                pending[profileId] = job
                job.start()
            }
        }
        started = true
    }

    /**
     * Drops the job of [profileId] still waiting for its [debounce] or for the lock; one already syncing is left to end (cancelled,
     * its status and its retry would be lost, and the same sync would run twice).
     */
    private fun cancelWaiting(profileId: String) {
        val job = pending.remove(profileId) ?: return
        if (job in delaying) job.cancel()
    }

    /**
     * B26: sends at once what was written and not sent yet, instead of [debounce] later (the app goes to the background: Android may
     * close it before then): the profiles written since their last sync, and those whose vault still holds unsent ops ([unsent]: a
     * send that failed, or was cut off). Changes nothing when every write has left. The returned job ends when these sends have:
     * the caller keeps the app alive until then ([ShareSendGuard]).
     */
    fun flush(): Job = scope.launch {
        val ids = LinkedHashSet(written)
        // Not before [start]: the send of the last lock may still have a request in flight on the same folder.
        if (started) try { ids += unsent() } catch (e: CancellationException) { throw e } catch (e: Exception) { /* the written ones still leave */ }
        // Children of this job: it ends with their sends, also when the scope is cancelled meanwhile.
        coroutineScope {
            for (profileId in ids) {
                cancelWaiting(profileId)
                pending[profileId] = launch { syncOne(profileId) }
            }
        }
    }

    /** The profile on screen is now [profileId] (null: none, or not a shared one): checked at once when it changed. */
    fun show(profileId: String?) {
        if (profileId == shown) return
        shown = profileId
        if (profileId != null) last.remove(profileId)
        wake.trySend(Unit)
    }

    /** The app went to the background: no scheduled check until [resume]. */
    fun pause() { paused = true }

    /** The app is in front again: the profile on screen is checked at once, the others when due. */
    fun resume() {
        paused = false
        shown?.let { last.remove(it) }
        wake.trySend(Unit)
    }

    /** Syncs [profileId] now, after the run in progress if any, and returns its status. */
    suspend fun syncNow(profileId: String): ShareStatus = syncOne(profileId)

    /** Records [status] for [profileId] (the share just created or joined), until its next sync; the schedule takes it in. */
    fun report(profileId: String, status: ShareStatus) {
        mutableStatus.update { it + (profileId to status) }
        last[profileId] = now()
        wake.trySend(Unit)
    }

    /**
     * The statuses stored with the shares, shown until their first sync of this session (rule 51: Réglages and the backup reminder
     * know at once which profiles a copy protects). Changes nothing in the schedule; a status already known is kept.
     */
    fun seed(stored: Map<String, ShareStatus>) {
        mutableStatus.update { known -> stored + known }
    }

    /** Forgets the status of [profileId] (its share was left). */
    fun forget(profileId: String) {
        mutableStatus.update { it - profileId }
        last.remove(profileId); failures.remove(profileId); written.remove(profileId)
    }

    /** When [profileId] is next due, by [now]: its period (or its backoff after failures) after its last sync; at once if never synced. */
    private fun due(profileId: String): Long {
        val at = last[profileId] ?: return Long.MIN_VALUE
        val base = if (profileId == shown) shownPeriod else period
        val failed = failures[profileId] ?: 0
        val retry = if (failed > 0) backoff[minOf(failed, backoff.size) - 1] else null
        // Own writes still waiting to leave: their backoff alone, not the 5 minutes of a profile not on screen.
        val wait = when { retry == null -> base; profileId in written -> retry; else -> maxOf(base, retry) }
        return at + wait.inWholeMilliseconds
    }

    /** Syncs every shared profile that is due, the one on screen first; returns the shared profiles (empty when they cannot be read). */
    private suspend fun syncDue(): List<String> {
        val ids = try { profiles() } catch (e: CancellationException) { throw e } catch (e: Exception) { return emptyList() }
        mutableStatus.update { current -> current.filterKeys { it in ids } }
        last.keys.retainAll(ids.toSet()); failures.keys.retainAll(ids.toSet())
        for (id in ids.sortedBy { it != shown }) {
            if (paused) break
            if (due(id) <= now()) syncOne(id)
        }
        return ids
    }

    private suspend fun syncOne(profileId: String, locked: () -> Unit = {}): ShareStatus = lock.withLock {
        locked()
        mutableRunning.value = profileId
        // Every sync sends all that is pending: a write made from now on marks the profile again.
        val wasWritten = written.remove(profileId)
        val result = try {
            withContext(io) { run(profileId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShareStatus(error = FAILED)
        } finally {
            mutableRunning.value = null
        }
        // A run scheduled before the share was left (a debounced write, or one waiting for the lock) must not bring its status back.
        val shared = try { profileId in profiles() } catch (e: CancellationException) { throw e } catch (e: Exception) { true }
        if (shared) {
            last[profileId] = now()
            if (result.error.isEmpty()) failures.remove(profileId) else failures.merge(profileId, 1, Int::plus)
            // A failed send of the user's own writes stays to send: [flush] and the backoff try it again.
            if (wasWritten && result.error.isNotEmpty()) written += profileId
        }
        mutableStatus.update { if (shared) it + (profileId to result) else it - profileId }
        // The schedule may be waiting with no shared profile, or for a time this run moved: it looks again.
        wake.trySend(Unit)
        result
    }
}
