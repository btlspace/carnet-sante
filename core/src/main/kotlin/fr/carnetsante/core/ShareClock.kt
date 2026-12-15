package fr.carnetsante.core

import java.util.Locale

private val HLC_TEXT = Regex("""(\d{13})\.(\d{5})\.([0-9a-f]{16})""")

/** Hybrid logical timestamp: wall-clock millis, tie-breaking counter, then the 16-hex device id. */
data class Hlc(val millis: Long, val counter: Int, val device: String) : Comparable<Hlc> {
    init {
        require(millis in 0..9_999_999_999_999L) { "Horloge invalide." }
        require(counter in 0..99_999) { "Horloge invalide." }
        require(DEVICE_ID.matches(device)) { "Identifiant d'appareil invalide." }
    }

    override fun compareTo(other: Hlc) = compareValuesBy(this, other, { it.millis }, { it.counter }, { it.device })

    /** Fixed-width text whose lexicographic order equals the clock order. */
    override fun toString() = String.format(Locale.ROOT, "%013d.%05d.%s", millis, counter, device)

    companion object {
        private val DEVICE_ID = Regex("[0-9a-f]{16}")

        /** Inverse of [toString]; throws [IllegalArgumentException] on anything else. */
        fun parse(text: String): Hlc {
            val m = requireNotNull(HLC_TEXT.matchEntire(text)) { "Horloge illisible." }
            return Hlc(m.groupValues[1].toLong(), m.groupValues[2].toInt(), m.groupValues[3])
        }
    }
}

/** Per-device hybrid logical clock: [tick] stamps local edits, [observe] absorbs remote stamps so local edits never sort before them. */
class ShareClock(val device: String, last: Hlc? = null, private val now: () -> Long = System::currentTimeMillis) {
    /** Highest stamp issued or observed so far (persist it between runs). */
    var latest: Hlc? = last
        private set

    /** Next strictly increasing stamp for this device; a full counter moves on to the next millisecond. */
    fun tick(): Hlc {
        val prev = latest
        val wall = now()
        val next = when {
            prev == null || wall > prev.millis -> Hlc(wall, 0, device)
            prev.counter == MAX_COUNTER -> Hlc(prev.millis + 1, 0, device)
            else -> Hlc(prev.millis, prev.counter + 1, device)
        }
        latest = next
        return next
    }

    /** Never lets the clock fall behind [remote], however far ahead the other phone's wall clock runs. */
    fun observe(remote: Hlc) {
        val prev = latest
        if (prev == null || remote > prev) latest = remote
    }

    private companion object { const val MAX_COUNTER = 99_999 }
}
