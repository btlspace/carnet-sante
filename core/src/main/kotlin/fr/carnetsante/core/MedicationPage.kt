package fr.carnetsante.core

import java.time.LocalDate

/**
 * What the page of a medication shows (mockup « Page d'un médicament »): the medication is the only page, and its
 * treatments are « how I take it » rather than records of their own. A treatment stays a MedicationStatement entry:
 * nothing is migrated, the page only groups what names the medication.
 */
object MedicationPage {
    private val ended = setOf("completed", "stopped")

    /** Whether [treatment] is « En cours », as the Carnet lists group it: any status but completed or stopped. */
    fun inProgress(treatment: Entry): Boolean = treatment.category == Category.TREATMENT && Clinical.details(treatment)["status"] !in ended

    /**
     * The page of the medication [name] in [profileId]'s carnet. A medication named only on prescriptions has no card in
     * the directory: its page is then built from those prescriptions, until a treatment, an intake or details make it one.
     */
    fun cardOf(snapshot: Snapshot, profileId: String, name: String): DirectoryCard? {
        val k = Directory.key(name); if (k.isEmpty()) return null
        Directory.find(snapshot, DirectoryKind.MEDICATION, profileId, name)?.let { return it }
        val prescriptions = snapshot.entries.filter { it.profileId == profileId && it.category == Category.PRESCRIPTION && Prescriptions.lines(it).any { l -> Directory.key(l.medication) == k } }
        return DirectoryCard(DirectoryKind.MEDICATION, name.trim(), null, prescriptions.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id }), profileId)
    }

    /** The treatments of [card], in progress first (most recent first), then the others. */
    fun treatments(card: DirectoryCard): Pair<List<Entry>, List<Entry>> =
        card.entries.filter { it.category == Category.TREATMENT }.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id }).partition(::inProgress)

    /** The prescriptions that name [card], most recent first. */
    fun prescriptions(card: DirectoryCard): List<Entry> = card.entries.filter { it.category == Category.PRESCRIPTION }.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })

    /** How many days back a medication's page looks for doses left « Sans réponse ». */
    const val UNANSWERED_DAYS = 30L

    /**
     * The doses of [card]'s treatments left « Sans réponse » at [now] (rule 54) over the last [UNANSWERED_DAYS] days, most
     * recent first: its page offers « Pris » and « Pas pris » on each.
     */
    fun unanswered(snapshot: Snapshot, card: DirectoryCard, now: java.time.ZonedDateTime): List<Dose> {
        val ids = card.entries.filter { it.category == Category.TREATMENT }.map { it.id }.toSet()
        if (ids.isEmpty()) return emptyList()
        val today = now.toLocalDate()
        return (0..UNANSWERED_DAYS).map { today.minusDays(it) }.flatMap { d ->
            Reminders.dueOn(snapshot, card.profileId, d, now.zone).filter { it.treatment.id in ids && Reminders.unanswered(it, now) }.sortedByDescending { it.scheduled.toInstant() }
        }
    }

    /** The intakes noted for [card], most recent first. */
    fun intakes(card: DirectoryCard): List<Entry> = card.entries.filter { it.category == Category.INTAKE }.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })

    /** The line of [prescription] that names [card], if any. */
    fun line(prescription: Entry, card: DirectoryCard): PrescriptionLine? {
        val keys = (card.item?.let(Directory::keys) ?: emptySet()) + Directory.key(card.name)
        return Prescriptions.lines(prescription).firstOrNull { Directory.key(it.medication) in keys }
    }

    /**
     * The new treatment « Commencer » opens: from the most recent manual prescription that names the medication (its
     * dose, frequency, practitioner and course), else only the medication's name, starting [today].
     */
    fun startInput(card: DirectoryCard, today: LocalDate): ClinicalInput {
        prescriptions(card).filter { it.source == Source.MANUAL }.firstNotNullOfOrNull { p -> line(p, card)?.let { p to it } }
            ?.let { (p, l) -> return Prescriptions.treatmentInput(p, l).copy(title = card.name) }
        return ClinicalInput(Category.TREATMENT, card.name, today.toString())
    }

    /** [treatment] stopped [today]: status « Arrêté » and today as its last day, everything else kept. */
    fun stopInput(treatment: Entry, today: LocalDate): ClinicalInput {
        require(treatment.category == Category.TREATMENT) { "Seul un traitement s'arrête." }
        val details = Clinical.details(treatment).filterValues { it.isNotBlank() } + mapOf("status" to "stopped", "endDate" to today.toString())
        return ClinicalInput(Category.TREATMENT, treatment.title, treatment.date, treatment.notes, treatment.practitioner, details = details)
    }

    /** How [card] is taken: the route of its card, else the one written on its most recent treatment that has one. */
    fun route(card: DirectoryCard): String = card.item?.route?.takeIf { it.isNotBlank() }
        ?: card.entries.filter { it.category == Category.TREATMENT }.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
            .firstNotNullOfOrNull { Clinical.details(it)["route"]?.takeIf(String::isNotBlank) }.orEmpty()

    /** « Comprimés · voie orale »: the form and the route of [card], whichever are known. */
    fun describe(card: DirectoryCard): String = listOfNotNull(
        Directory.forms.find { it.code == card.item?.form }?.label,
        route(card).takeIf { it.isNotBlank() }?.replaceFirstChar { it.lowercaseChar() },
    ).joinToString(" · ")

    /**
     * The details of a treatment of [card] as saved by the form, which no longer asks for the route: the route stored on
     * the medication's card when it has one, else the route [details] already held (an older treatment keeps its own),
     * else the one another treatment of the medication gives.
     */
    fun withRoute(details: Map<String, String>, card: DirectoryCard?): Map<String, String> {
        val route = card?.item?.route?.takeIf { it.isNotBlank() }
            ?: details["route"]?.takeIf { it.isNotBlank() } ?: card?.let(::route).orEmpty()
        return if (route.isNotBlank()) details + ("route" to route) else details
    }

    /** « 1 comprimé, le matin »: how [treatment] is taken, or null when neither dose nor frequency is known. */
    fun howTaken(treatment: Entry): String? {
        val d = Clinical.details(treatment)
        return listOfNotNull(d["dose"], d["frequency"]).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { null }
    }
}
