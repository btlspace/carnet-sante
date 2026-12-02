package fr.carnetsante.health

import java.time.Duration
import java.time.Instant

/** Reads a time range even when the platform throws on some records written by other apps (e.g. zero-length ones). */
object TolerantRead {
    /**
     * [skipped] counts the one-millisecond windows left out; [complete] is false when the read gave up;
     * [failures] is the number of failed reads spent; [readFrom] is the instant from which everything up to the end was processed
     * (the start when [complete], otherwise the start of the earliest window fully handled, or the end if none was).
     */
    data class Result<T>(val items: List<T>, val skipped: Int, val complete: Boolean, val failures: Int, val readFrom: Instant)
    /** Budget of failed reads for a whole sync; callers pass what is left of it. */
    const val MAX_FAILURES = 400
    private val ONE_MILLI = Duration.ofMillis(1)

    /**
     * Reads [start, end) with [read], latest window first so that a capped read keeps the most recent data; items come back in chronological order.
     * A window that throws IllegalArgumentException is halved and read again, down to one millisecond, which is skipped.
     */
    suspend fun <T> read(start: Instant, end: Instant, maxFailures: Int = MAX_FAILURES, read: suspend (Instant, Instant) -> List<T>): Result<T> {
        val chunks = mutableListOf<List<T>>() // latest window first
        var skipped = 0; var failures = 0
        var handledFrom = end
        val pending = ArrayDeque<Pair<Instant, Instant>>()
        if (start.isBefore(end)) pending.addLast(start to end)
        while (pending.isNotEmpty()) {
            val (a, b) = pending.removeLast()
            try { chunks += read(a, b); handledFrom = a } catch (e: IllegalArgumentException) {
                if (++failures > maxFailures) return Result(chunks.asReversed().flatten(), skipped, false, failures, handledFrom)
                val length = Duration.between(a, b)
                if (length <= ONE_MILLI) { skipped++; handledFrom = a; continue }
                val mid = a.plus(length.dividedBy(2))
                pending.addLast(a to mid); pending.addLast(mid to b) // later half is popped first
            }
        }
        return Result(chunks.asReversed().flatten(), skipped, true, failures, start)
    }
}
