package fr.carnetsante.health

import java.time.Duration
import java.time.Instant

/** Reads a time range even when the platform throws on some records written by other apps (e.g. zero-length ones). */
object TolerantRead {
    /** [skipped] counts the one-millisecond windows left out; [complete] is false when the read gave up. */
    data class Result<T>(val items: List<T>, val skipped: Int, val complete: Boolean)
    const val MAX_FAILURES = 600
    private val ONE_MILLI = Duration.ofMillis(1)

    /** Reads [start, end) with [read]; a window that throws IllegalArgumentException is halved and read again, down to one millisecond, which is skipped. */
    suspend fun <T> read(start: Instant, end: Instant, maxFailures: Int = MAX_FAILURES, read: suspend (Instant, Instant) -> List<T>): Result<T> {
        val items = mutableListOf<T>()
        var skipped = 0; var failures = 0
        val pending = ArrayDeque<Pair<Instant, Instant>>()
        if (start.isBefore(end)) pending.addLast(start to end)
        while (pending.isNotEmpty()) {
            val (a, b) = pending.removeLast()
            try { items += read(a, b) } catch (e: IllegalArgumentException) {
                if (++failures > maxFailures) return Result(items, skipped, false)
                val length = Duration.between(a, b)
                if (length <= ONE_MILLI) { skipped++; continue }
                val mid = a.plus(length.dividedBy(2))
                pending.addLast(mid to b); pending.addLast(a to mid) // earlier half is popped first
            }
        }
        return Result(items, skipped, true)
    }
}
