package fr.carnetsante.core

import java.time.Duration
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.abs

/** Warnings raised by what the other phone of a shared profile has recorded. */
object ShareAlerts {
    /**
     * The closest other active intake of the same treatment, created by another phone, within [minutes] of [intake]
     * (ties go to the smaller entry id), with that phone's display name; null when there is none or a date is unreadable.
     */
    fun intakeByOtherNear(state: Snapshot, meta: ShareMeta, intake: Entry, minutes: Long = 60): Pair<Entry, String>? {
        if (!taken(intake)) return null
        val treatment = Journal.treatmentId(intake) ?: return null
        val at = instant(intake.date) ?: return null
        val window = Duration.ofMinutes(minutes).seconds
        val best = state.entries.asSequence()
            .filter { it.id != intake.id && it.active && it.profileId == intake.profileId && Journal.treatmentId(it) == treatment && taken(it) }
            .filter { (meta.creators["ENTRY/${it.id}"] ?: meta.device) != meta.device }
            .mapNotNull { e -> instant(e.date)?.let { e to abs(it - at) } }
            .filter { it.second <= window }
            .minWithOrNull(compareBy({ it.second }, { it.first.id })) ?: return null
        return best.first to (meta.devices[meta.creators.getValue("ENTRY/${best.first.id}")] ?: "l'autre téléphone")
    }

    /** A dose actually taken: « Non prise » (not-done) intakes never raise the alert. */
    private fun taken(e: Entry): Boolean = Journal.details(e)["intakeStatus"] == "completed"

    private fun instant(date: String): Long? =
        runCatching { OffsetDateTime.parse(date).toEpochSecond() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(date).atZone(ZoneId.systemDefault()).toEpochSecond() }.getOrNull()
}
