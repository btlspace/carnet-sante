package fr.carnetsante.core

import java.time.LocalTime

/**
 * A time of day as the app writes it (rule 45 of the mockup): « 8:00 », « 20:30 », the hour without a leading zero. Stored
 * times keep their « 08:00 » form ([Clinical.times], FHIR): only what is shown goes through here.
 */
object Hours {
    fun text(hour: Int, minute: Int): String = "$hour:${minute.toString().padStart(2, '0')}"
    fun text(time: LocalTime): String = text(time.hour, time.minute)
    /** A stored « 08:00 » (or « 08:00:00 ») shown as « 8:00 »; anything that is not a time, as it is. */
    fun text(stored: String): String = runCatching { text(LocalTime.parse(stored.trim())) }.getOrDefault(stored)
}
