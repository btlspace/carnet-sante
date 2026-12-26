package fr.carnetsante

import fr.carnetsante.core.ShareStatus
import fr.carnetsante.share.ShareSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The schedule of profile sync inside the unlocked session, in virtual time: at start, every period, after writes, never after cancel. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShareSyncTest {
    private val runs = ArrayList<Pair<Long, String>>()
    private val writes = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** A [ShareSync] in its own child scope of the test, running on the test scheduler; [shared] are the shared profiles. */
    private fun TestScope.sync(shared: List<String> = listOf("a", "o")): Pair<ShareSync, CoroutineScope> {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(Job(coroutineContext[Job]) + dispatcher)
        val sync = ShareSync(scope, { shared }, { id -> runs += testScheduler.currentTime to id; ShareStatus(lastSync = testScheduler.currentTime) },
            writes, io = dispatcher, now = { testScheduler.currentTime })
        return sync to scope
    }

    private fun count(id: String) = runs.count { it.second == id }

    @Test fun syncsAllSharesAtStart() = runTest {
        val (sync, scope) = sync()
        sync.start()
        runCurrent()
        assertEquals(listOf(0L to "a", 0L to "o"), runs)
        assertEquals(setOf("a", "o"), sync.status.value.keys)
        scope.cancel()
    }

    @Test fun pullsEveryPeriod() = runTest {
        val (sync, scope) = sync()
        sync.start()
        advanceTimeBy(10.minutes)
        runCurrent()
        assertEquals(3, count("a"))
        assertEquals(3, count("o"))
        assertEquals(listOf(0L, 300_000L, 600_000L), runs.filter { it.second == "a" }.map { it.first })
        scope.cancel()
    }

    @Test fun writesAreDebounced() = runTest {
        val (sync, scope) = sync()
        sync.start()
        runCurrent()
        runs.clear()
        repeat(3) {
            writes.emit("a")
            runCurrent()
            if (it < 2) advanceTimeBy(2.seconds)
        }
        // Last write at 4 s: nothing before 14 s, then one run of "a" only.
        advanceTimeBy(9_999)
        runCurrent()
        assertTrue(runs.isEmpty())
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(listOf(14_000L to "a"), runs)
        scope.cancel()
    }

    @Test fun syncNowRunsAndUpdatesTheStatus() = runTest {
        val (sync, scope) = sync()
        val status = sync.syncNow("a")
        assertEquals(listOf(0L to "a"), runs)
        assertEquals(status, sync.status.value["a"])
        scope.cancel()
    }

    @Test fun runAfterLeavingLeavesNoStatus() = runTest {
        val shared = mutableListOf("a", "o")
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(Job(coroutineContext[Job]) + dispatcher)
        val sync = ShareSync(scope, { shared.toList() }, { id -> runs += testScheduler.currentTime to id; ShareStatus(error = "Ce profil n'est pas partagé.") },
            writes, io = dispatcher, now = { testScheduler.currentTime })
        sync.start()
        runCurrent()
        // A write schedules a sync of « a » in 10 s; the share is left meanwhile.
        writes.emit("a")
        runCurrent()
        shared.remove("a"); sync.forget("a")
        advanceTimeBy(11.seconds)
        runCurrent()
        assertEquals(2, count("a"))
        assertEquals(setOf("o"), sync.status.value.keys)
        scope.cancel()
    }

    @Test fun cancelledScopeStopsEverything() = runTest {
        val (sync, scope) = sync()
        sync.start()
        runCurrent()
        writes.emit("a")
        runCurrent()
        scope.cancel()
        runs.clear()
        writes.emit("o")
        advanceTimeBy(30.minutes)
        runCurrent()
        assertTrue(runs.isEmpty())
    }

    @Test fun shownProfileEveryMinuteOthersEveryFive() = runTest {
        val (sync, scope) = sync()
        sync.start()
        runCurrent()
        sync.show("a")
        runCurrent()
        // Shown: checked again at once, then every minute; « o » keeps its 5 minutes.
        assertEquals(2, count("a"))
        advanceTimeBy(5.minutes)
        runCurrent()
        assertEquals(listOf(0L, 0L, 60_000L, 120_000L, 180_000L, 240_000L, 300_000L), runs.filter { it.second == "a" }.map { it.first })
        assertEquals(listOf(0L, 300_000L), runs.filter { it.second == "o" }.map { it.first })
        scope.cancel()
    }

    @Test fun pausedChecksNothingAndResumeChecksTheShownProfile() = runTest {
        val (sync, scope) = sync()
        sync.show("a")
        sync.start()
        runCurrent()
        runs.clear()
        sync.pause()
        advanceTimeBy(20.minutes)
        runCurrent()
        assertTrue(runs.isEmpty())
        sync.resume()
        runCurrent()
        // Back in front: the shown profile at once, the other one overdue as well.
        assertEquals(listOf(1_200_000L to "a", 1_200_000L to "o"), runs)
        scope.cancel()
    }

    @Test fun failuresBackOff() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(Job(coroutineContext[Job]) + dispatcher)
        val sync = ShareSync(scope, { listOf("a") }, { id -> runs += testScheduler.currentTime to id; ShareStatus(error = "Le stockage ne répond pas.") },
            writes, io = dispatcher, now = { testScheduler.currentTime })
        sync.show("a")
        sync.start()
        advanceTimeBy(15.minutes)
        runCurrent()
        // 0, then 1, 2, 5, 5 minutes later.
        assertEquals(listOf(0L, 60_000L, 180_000L, 480_000L, 780_000L), runs.map { it.first })
        assertTrue(sync.status.value.getValue("a").error.isNotEmpty())
        scope.cancel()
    }

    @Test fun runningNamesTheProfileBeingSynced() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(Job(coroutineContext[Job]) + dispatcher)
        val seen = ArrayList<String?>()
        lateinit var sync: ShareSync
        sync = ShareSync(scope, { listOf("a") }, { seen += sync.running.value; ShareStatus(lastSync = 1) }, writes, io = dispatcher, now = { testScheduler.currentTime })
        sync.syncNow("a")
        assertEquals(listOf<String?>("a"), seen)
        assertEquals(null, sync.running.value)
        scope.cancel()
    }

    @Test fun aShareCreatedLaterJoinsTheSchedule() = runTest {
        val shared = mutableListOf<String>()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(Job(coroutineContext[Job]) + dispatcher)
        val sync = ShareSync(scope, { shared.toList() }, { id -> runs += testScheduler.currentTime to id; ShareStatus(lastSync = 1) },
            writes, io = dispatcher, now = { testScheduler.currentTime })
        sync.show("a")
        sync.start()
        advanceTimeBy(30.seconds)
        runCurrent()
        // The first share of the shown profile is created: checked every minute from then on.
        shared += "a"
        sync.report("a", ShareStatus(lastSync = 1))
        advanceTimeBy(2.minutes)
        runCurrent()
        assertEquals(listOf(90_000L, 150_000L), runs.map { it.first })
        scope.cancel()
    }

    @Test fun flushSendsAWriteAtOnceAndOnlyOnce() = runTest {
        val (sync, scope) = sync()
        sync.start()
        runCurrent()
        runs.clear()
        writes.emit("a")
        runCurrent()
        advanceTimeBy(2.seconds)
        // B26: the app goes to the background 2 s after the write: it leaves now, and the debounced run 8 s later does not happen.
        sync.flush()
        runCurrent()
        assertEquals(listOf(2_000L to "a"), runs)
        advanceTimeBy(20.seconds)
        runCurrent()
        assertEquals(listOf(2_000L to "a"), runs)
        // Nothing written since: a second flush sends nothing.
        sync.flush()
        runCurrent()
        assertEquals(1, runs.size)
        scope.cancel()
    }

    @Test fun flushSkipsAProfileAlreadySynced() = runTest {
        val (sync, scope) = sync()
        sync.start()
        runCurrent()
        runs.clear()
        writes.emit("o")
        runCurrent()
        advanceTimeBy(11.seconds)
        runCurrent()
        assertEquals(listOf(10_000L to "o"), runs)
        sync.flush()
        runCurrent()
        assertEquals(1, runs.size)
        scope.cancel()
    }

    @Test fun flushAlsoSendsWhatTheVaultStillHolds() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(Job(coroutineContext[Job]) + dispatcher)
        var left = listOf("o")
        val sync = ShareSync(scope, { listOf("a", "o") }, { id -> runs += testScheduler.currentTime to id; ShareStatus(lastSync = 1) },
            writes, io = dispatcher, now = { testScheduler.currentTime }, unsent = { left })
        sync.start()
        runCurrent()
        runs.clear()
        // "o" holds ops that an earlier send did not take (cut off): no write marks it in this session, the vault says so.
        val job = sync.flush()
        runCurrent()
        assertEquals(listOf(0L to "o"), runs)
        assertTrue(job.isCompleted)
        left = emptyList()
        sync.flush()
        runCurrent()
        assertEquals(1, runs.size)
        scope.cancel()
    }

    @Test fun aFailedSendOfAWriteIsTriedAgainSoonAndByFlush() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(Job(coroutineContext[Job]) + dispatcher)
        var fail = false
        val sync = ShareSync(scope, { listOf("a", "o") }, { id ->
            runs += testScheduler.currentTime to id
            if (fail) ShareStatus(error = "Le stockage ne répond pas.") else ShareStatus(lastSync = 1)
        }, writes, io = dispatcher, now = { testScheduler.currentTime })
        sync.show("a")
        sync.start()
        runCurrent()
        runs.clear()
        fail = true
        // "o" is not on screen (checked every 5 minutes): its write fails at 10 s, and is tried again 1 minute later, not 5.
        writes.emit("o")
        runCurrent()
        advanceTimeBy(11.seconds)
        runCurrent()
        assertEquals(listOf(10_000L to "o"), runs.filter { it.second == "o" })
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(listOf(10_000L, 70_000L), runs.filter { it.second == "o" }.map { it.first })
        // Still not sent when the app is put away: flush tries it once more.
        fail = false
        sync.flush()
        runCurrent()
        assertEquals(3, count("o"))
        // Sent: back to its usual period, and a second flush has nothing to send.
        sync.flush()
        runCurrent()
        assertEquals(3, count("o"))
        scope.cancel()
    }

    @Test fun writesDuringASlowRunDoNotPileUp() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(Job(coroutineContext[Job]) + dispatcher)
        val sync = ShareSync(scope, { listOf("a") }, { id ->
            runs += testScheduler.currentTime to id
            kotlinx.coroutines.delay(60.seconds)   // a slow store
            ShareStatus(lastSync = 1)
        }, writes, io = dispatcher, now = { testScheduler.currentTime })
        sync.start()
        runCurrent()
        runs.clear()
        // The start run holds the lock until 60 s; three writes 11 s apart each wait for it past their debounce.
        repeat(3) {
            writes.emit("a")
            runCurrent()
            advanceTimeBy(11.seconds)
            runCurrent()
        }
        advanceTimeBy(3.minutes)
        runCurrent()
        // Only the last waiting send runs (it sends every pending op), not one per write.
        assertEquals(listOf(60_000L), runs.map { it.first })
        scope.cancel()
    }
}
