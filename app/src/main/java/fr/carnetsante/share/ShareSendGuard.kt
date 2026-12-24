package fr.carnetsante.share

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

/**
 * Keeps the app alive while the last sends of a shared profile run in the background (the app put away, the vault locking).
 *
 * Without it, Android freezes the app a few seconds after it leaves the screen (cached apps freezer): a send started then stops
 * in the middle of its requests and only goes on when the app is opened again, so the other phones see nothing new until then.
 * Expedited jobs ([ShareSendService]) keep the process running and its network open until the [hold]ed jobs end. The job does
 * not touch the vault or the share itself: the sends run where they started, with the keys of the open session; it only waits.
 * Never a scheduled check in the background (rule 50): only what this phone wrote and has not sent yet.
 */
object ShareSendGuard {
    /**
     * JobScheduler ids of [ShareSendService], in their own namespace from Android 14 (Glance's WorkManager numbers its jobs from 0).
     * Two jobs wait for the same sends: [NETWORK_JOB] asks for a connection, so that Android lets the sends through under Battery
     * Saver or Doze (only an expedited job with a connectivity constraint gets that); [PLAIN_JOB] asks for none, so that offline the
     * vault still closes (keys wiped) before the app is frozen.
     */
    private const val NETWORK_JOB = 0x5A1E_0001
    private const val PLAIN_JOB = 0x5A1E_0002
    private const val NAMESPACE = "partage"
    /** The longest the job waits: an expedited job is stopped by Android after a few minutes anyway. */
    val LIMIT = 2.minutes

    private val held: MutableSet<Job> = ConcurrentHashMap.newKeySet()
    /** The jobs of [ShareSendService] running and waiting ([awaitAll]): a new send joins them instead of scheduling them again. */
    private val active = HashSet<Int>()

    /** Keeps the app alive until [job] (a send) ends. Does nothing for a job already ended. */
    fun hold(context: Context, job: Job) {
        if (job.isCompleted) return
        job.invokeOnCompletion { held -= job }
        // Scheduling the same id again would stop the job that runs: it is only scheduled when none waits.
        val ids = synchronized(this) {
            if (!job.isCompleted) held += job
            if (job in held) listOf(NETWORK_JOB, PLAIN_JOB).filter { it !in active } else emptyList()
        }
        ids.forEach { schedule(context.applicationContext, it) }
    }

    /** Called by the job: suspends until every held send has ended, those held meanwhile included. */
    internal suspend fun awaitAll(id: Int) {
        synchronized(this) { active += id }
        while (true) {
            val jobs = synchronized(this) { held.toList().also { if (it.isEmpty()) active -= id } }
            if (jobs.isEmpty()) return
            jobs.joinAll()
            held -= jobs.toSet()
        }
    }

    /** The job was stopped (by Android, or past [LIMIT]): the next send schedules it again. */
    internal fun released(id: Int) { synchronized(this) { active -= id } }

    private fun scheduler(context: Context): JobScheduler? {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) scheduler.forNamespace(NAMESPACE) else scheduler
    }

    /** Schedules the job [id] of [ShareSendService] at once (expedited). */
    private fun schedule(context: Context, id: Int) {
        val info = JobInfo.Builder(id, ComponentName(context, ShareSendService::class.java))
            .setExpedited(true)
            .apply { if (id == NETWORK_JOB) setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY) }
            .build()
        // Refused (quota spent, too many jobs): the send still runs as long as Android lets the app run, as before.
        runCatching { scheduler(context)?.schedule(info) }
    }
}

/** The expedited job of [ShareSendGuard]: runs while the held sends run, then ends. */
class ShareSendService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = ConcurrentHashMap<JobParameters, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        running[params] = scope.launch {
            withTimeoutOrNull(ShareSendGuard.LIMIT) { ShareSendGuard.awaitAll(params.jobId) }
            ShareSendGuard.released(params.jobId)
            running.remove(params)
            jobFinished(params, false)
        }
        return true
    }

    /** Stopped by Android (time or quota spent): the sends go on as long as the app runs; not retried. */
    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params)?.cancel()
        ShareSendGuard.released(params.jobId)
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
