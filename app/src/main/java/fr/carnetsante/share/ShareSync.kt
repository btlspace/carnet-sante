package fr.carnetsante.share

import fr.carnetsante.core.ShareStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * When the shared profiles sync, inside the unlocked session only (no WorkManager: the vault key needs the user, and the vault
 * locks long before WorkManager's shortest period): every shared profile at [start] then every [period], a profile [debounce]
 * after the last local write that gave it ops ([writes], profile ids), and one profile on demand ([syncNow], « Synchroniser
 * maintenant »). Everything runs in [scope]: cancelling it (lock, change of vault) stops every schedule.
 *
 * [run] is the blocking sync of one profile ([fr.carnetsante.core.ShareRunner.sync], which never throws), called on [io]
 * (`Dispatchers.IO`; a test passes its own dispatcher). Runs never overlap: they wait for each other here, and the runner holds its
 * own lock. [status] holds the last status of each shared profile.
 */
class ShareSync(
    private val scope: CoroutineScope,
    private val profiles: suspend () -> List<String>,
    private val run: suspend (String) -> ShareStatus,
    private val writes: Flow<String>,
    private val period: Duration = 5.minutes,
    private val debounce: Duration = 10.seconds,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private companion object {
        const val FAILED = "La synchronisation a échoué."
    }

    private val mutableStatus = MutableStateFlow<Map<String, ShareStatus>>(emptyMap())
    /** The last status of each shared profile, by profile id. */
    val status: StateFlow<Map<String, ShareStatus>> = mutableStatus.asStateFlow()
    private val running = Mutex()

    /** Starts the schedules: every shared profile now, then every [period]; a written profile [debounce] after its last write. */
    fun start() {
        scope.launch {
            while (true) {
                syncAll()
                delay(period)
            }
        }
        scope.launch {
            // Only touched by this collector: one pending job per profile, replaced by each new write.
            val pending = HashMap<String, Job>()
            writes.collect { profileId ->
                pending.remove(profileId)?.cancel()
                pending[profileId] = scope.launch {
                    delay(debounce)
                    syncOne(profileId)
                }
            }
        }
    }

    /** Syncs [profileId] now, after the run in progress if any, and returns its status. */
    suspend fun syncNow(profileId: String): ShareStatus = syncOne(profileId)

    /** Records [status] for [profileId] (the share just created or joined), until its next sync. */
    fun report(profileId: String, status: ShareStatus) = mutableStatus.update { it + (profileId to status) }

    /** Forgets the status of [profileId] (its share was left). */
    fun forget(profileId: String) = mutableStatus.update { it - profileId }

    /** Syncs every shared profile in turn; the statuses of profiles no longer shared are dropped. */
    private suspend fun syncAll() {
        val ids = try { profiles() } catch (e: CancellationException) { throw e } catch (e: Exception) { return }
        mutableStatus.update { current -> current.filterKeys { it in ids } }
        for (id in ids) syncOne(id)
    }

    private suspend fun syncOne(profileId: String): ShareStatus = running.withLock {
        val result = try {
            withContext(io) { run(profileId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShareStatus(error = FAILED)
        }
        // A run scheduled before the share was left (a debounced write, or one waiting for the lock) must not bring its status back.
        val shared = try { profileId in profiles() } catch (e: CancellationException) { throw e } catch (e: Exception) { true }
        mutableStatus.update { if (shared) it + (profileId to result) else it - profileId }
        result
    }
}
