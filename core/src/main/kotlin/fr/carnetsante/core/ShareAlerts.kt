package fr.carnetsante.core

import java.time.Duration
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.abs

/** Warnings raised by what the other phone of a shared profile has recorded. */
object ShareAlerts {
    /**
     * The closest other active intake of the same medication, created by another phone, within [minutes] of [intake]
     * (ties go to the smaller entry id). The medication is the same linked treatment or the same normalized name ([Directory.key]),
     * so an as-needed dose picked from a tile and a dose of the treatment flag each other, with that phone's display name; null when there is none or a date is unreadable.
     */
    fun intakeByOtherNear(state: Snapshot, meta: ShareMeta, intake: Entry, minutes: Long = 60): Pair<Entry, String>? {
        if (!taken(intake)) return null
        val treatment = Journal.treatmentId(intake)
        val name = Directory.key(intake.title)
        if (treatment == null && name.isEmpty()) return null
        val at = instant(intake.date) ?: return null
        val window = Duration.ofMinutes(minutes).seconds
        val best = state.entries.asSequence()
            .filter { it.id != intake.id && it.active && it.profileId == intake.profileId && ((treatment != null && Journal.treatmentId(it) == treatment) || (name.isNotEmpty() && Directory.key(it.title) == name)) && taken(it) }
            .filter { (meta.creators["ENTRY/${it.id}"] ?: meta.device) != meta.device }
            .mapNotNull { e -> instant(e.date)?.let { e to abs(it - at) } }
            .filter { it.second <= window }
            .minWithOrNull(compareBy({ it.second }, { it.first.id })) ?: return null
        return best.first to (meta.devices[meta.creators.getValue("ENTRY/${best.first.id}")] ?: "l'autre téléphone")
    }

    /**
     * The double-intake alert of mockup board SaisiePriseAlerte, shown before [intake] is saved: « Téléphone de Lou a déjà noté une
     * prise de Doliprane à 8:40 (il y a 20 min). », or null when no other phone noted the same treatment within the hour.
     */
    fun intakeWarning(state: Snapshot, meta: ShareMeta, intake: Entry, now: Long, zone: ZoneId): String? {
        val (other, name) = intakeByOtherNear(state, meta, intake) ?: return null
        val at = instant(other.date) ?: return null
        val then = java.time.Instant.ofEpochSecond(at).atZone(zone)
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = "${then.hour}:${"%02d".format(java.util.Locale.ROOT, then.minute)}"
        val whenText = when (then.toLocalDate()) {
            today -> {
                val minutes = (now / 1000 - at) / 60
                val ago = when {
                    abs(minutes) < 1 -> "à l'instant"
                    minutes > 0 -> "il y a ${span(minutes)}"
                    else -> "dans ${span(-minutes)}"
                }
                "à $time ($ago)"
            }
            today.minusDays(1) -> "hier à $time"
            else -> "le ${ShareLabels.day(then.toLocalDate())} à $time"
        }
        return "${name.replaceFirstChar { it.uppercase() }} a déjà noté une prise de ${other.title} $whenText."
    }

    /** « 20 min », « 1 h », « 1 h 20 » (rule 45). */
    private fun span(minutes: Long): String = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60}"
    }

    /** A dose actually taken: « Non prise » (not-done) intakes never raise the alert. */
    private fun taken(e: Entry): Boolean = Journal.details(e)["intakeStatus"] == "completed"

    private fun instant(date: String): Long? =
        runCatching { OffsetDateTime.parse(date).toEpochSecond() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(date).atZone(ZoneId.systemDefault()).toEpochSecond() }.getOrNull()
}
