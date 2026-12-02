package fr.carnetsante

import fr.carnetsante.health.TolerantRead
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class TolerantReadTest {
    private val t0 = Instant.parse("2026-01-01T00:00:00Z")
    private val end = t0.plusSeconds(60L * 2000)
    private fun minutes(n: Int) = List(n) { t0.plusSeconds(60L * it) }

    /** Fake source: returns the items of [a, b) and throws like the connect-client when an unreadable one falls inside. */
    private class Source(val items: List<Instant>, val unreadable: Set<Instant>) {
        var calls = 0
        fun read(a: Instant, b: Instant): List<Instant> {
            calls++
            val inside = items.filter { !it.isBefore(a) && it.isBefore(b) }
            if (inside.any { it in unreadable }) throw IllegalArgumentException("startTime must be before endTime.")
            return inside
        }
    }

    @Test fun readsEverythingInOneCallWhenNothingFails() = runBlocking {
        val items = minutes(1000); val s = Source(items, emptySet())
        val r = TolerantRead.read(t0, end) { a, b -> s.read(a, b) }
        assertEquals(items, r.items); assertEquals(0, r.skipped); assertTrue(r.complete); assertEquals(1, s.calls)
    }

    @Test fun skipsOnlyTheUnreadableInstant() = runBlocking {
        val items = minutes(1000); val bad = t0.plusSeconds(60L * 500); val s = Source(items, setOf(bad))
        val r = TolerantRead.read(t0, end) { a, b -> s.read(a, b) }
        assertEquals(items - bad, r.items); assertEquals(1, r.skipped); assertTrue(r.complete)
    }

    @Test fun twoUnreadableInstantsAreBothSkipped() = runBlocking {
        val items = minutes(1000); val bad = setOf(t0.plusSeconds(60L * 100), t0.plusSeconds(60L * 900)); val s = Source(items, bad)
        val r = TolerantRead.read(t0, end) { a, b -> s.read(a, b) }
        assertEquals(items - bad, r.items); assertEquals(2, r.skipped); assertEquals(998, r.items.size); assertTrue(r.complete)
    }

    @Test fun itemInTheSameMillisecondIsLostButItsNeighbourIsKept() = runBlocking {
        val bad = t0.plusSeconds(60); val next = bad.plusMillis(1)
        val s = Source(listOf(bad, next), setOf(bad))
        val r = TolerantRead.read(t0, end) { a, b -> s.read(a, b) }
        assertEquals(listOf(next), r.items); assertEquals(1, r.skipped); assertTrue(r.complete)
    }

    @Test fun givesUpAfterTooManyFailures() = runBlocking {
        var calls = 0
        val r = TolerantRead.read<Instant>(t0, end, maxFailures = 5) { _, _ -> calls++; throw IllegalArgumentException("startTime must be before endTime.") }
        assertFalse(r.complete); assertTrue(r.items.isEmpty()); assertEquals(6, calls); assertEquals(6, r.failures); assertEquals(end, r.readFrom)
    }

    @Test fun otherErrorsAreNotSwallowed() {
        try {
            runBlocking { TolerantRead.read<Instant>(t0, end) { _, _ -> throw SecurityException("denied") } }
            fail("expected SecurityException")
        } catch (e: SecurityException) { assertEquals("denied", e.message) }
    }

    @Test fun emptyRangeIsNotRead() = runBlocking {
        var calls = 0
        val r = TolerantRead.read<Instant>(t0, t0) { _, _ -> calls++; emptyList() }
        assertEquals(0, calls); assertTrue(r.complete); assertTrue(r.items.isEmpty())
    }

    @Test fun cappedReadKeepsTheMostRecentItems() = runBlocking {
        val items = minutes(1000)
        val bads = setOf(100, 200, 300).map { t0.plusSeconds(60L * it) }.toSet()
        val s = Source(items, bads)
        val r = TolerantRead.read(t0, end, maxFailures = 40) { a, b -> s.read(a, b) }
        assertFalse(r.complete)
        assertEquals(r.items.sorted(), r.items)
        val newest = items.filter { it.isAfter(t0.plusSeconds(60L * 300)) }
        assertTrue(r.items.containsAll(newest))
        assertTrue(r.items.all { !it.isBefore(r.readFrom) })
        assertTrue(items.filter { it.isBefore(r.readFrom) }.none { it in r.items })
        assertTrue(r.readFrom.isAfter(t0))
        // The cap came after the latest unreadable instant was isolated, and nothing readable after readFrom is missing.
        assertTrue(r.skipped >= 1)
        assertEquals(items.filter { !it.isBefore(r.readFrom) && it !in bads }, r.items)
    }

    @Test fun completeReadReportsItsStart() = runBlocking {
        val items = minutes(1000); val bad = t0.plusSeconds(60L * 500); val s = Source(items, setOf(bad))
        var failed = 0
        val r = TolerantRead.read(t0, end) { a, b -> try { s.read(a, b) } catch (e: IllegalArgumentException) { failed++; throw e } }
        assertTrue(r.complete); assertEquals(t0, r.readFrom); assertEquals(failed, r.failures); assertTrue(failed > 0)
    }
}
