package fr.carnetsante.core

import java.time.LocalDate

/** A vaccine booster to plan: the last injection of that vaccine for a profile, and the date of its next dose. */
data class VaccineDue(val entry: Entry, val date: LocalDate) {
    fun overdue(today: LocalDate) = date.isBefore(today)
}

/**
 * Vaccine boosters, from the « Prochain rappel » date of the injections. Only the latest injection of a vaccine (same
 * profile, same name) counts: once the booster is recorded, its own next date, if any, replaces the former one.
 */
object Vaccines {
    /** How far ahead a booster is shown in the Carnet and notified. */
    const val NOTICE_DAYS = 30L

    /** Every booster still planned, the earliest first, for [profileId] or for every profile when null. */
    fun due(snapshot: Snapshot, profileId: String? = null): List<VaccineDue> = snapshot.entries
        .filter { it.active && it.category == Category.VACCINE && (profileId == null || it.profileId == profileId) }
        .groupBy { it.profileId to Vocabulary.key(it.title) }.values
        .mapNotNull { injections ->
            val last = injections.maxWith(compareBy<Entry> { it.date }.thenBy { it.version })
            Clinical.nextDose(last.resource)?.let { VaccineDue(last, it) }
        }.sortedWith(compareBy<VaccineDue> { it.date }.thenBy { it.entry.title })

    /** Boosters to show now: overdue, or within [NOTICE_DAYS]. */
    fun soon(snapshot: Snapshot, profileId: String, today: LocalDate): List<VaccineDue> =
        due(snapshot, profileId).filter { !it.date.isAfter(today.plusDays(NOTICE_DAYS)) }

    /**
     * The days on which to notify, written outside the vault: no name, no profile. A booster is notified [NOTICE_DAYS]
     * before its date (or today if that day has passed), then on its date.
     */
    fun alertDays(snapshot: Snapshot, today: LocalDate): List<LocalDate> = due(snapshot)
        .flatMap { listOf(it.date.minusDays(NOTICE_DAYS), it.date) }
        .map { maxOf(it, today) }.filter { !it.isBefore(today) }.distinct().sorted()
}
