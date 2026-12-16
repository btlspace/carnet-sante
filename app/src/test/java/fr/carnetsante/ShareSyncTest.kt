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
            writes, io = dispatcher)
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
            writes, io = dispatcher)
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
}
