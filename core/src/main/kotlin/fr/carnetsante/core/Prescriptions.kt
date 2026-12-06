package fr.carnetsante.core

import kotlinx.serialization.json.*

/** One medication of a prescription, with its own dose, frequency, duration, renewals and instructions. */
data class PrescriptionLine(
    val medication: String, val dose: String = "", val frequency: String = "", val duration: String = "",
    val renewals: Int = 0, val instructions: String = "",
) {
    fun isBlank() = medication.isBlank()
    /** Some rule is filled in (dose, frequency, duration, renewals or instructions), whatever the medication. */
    fun hasRules() = listOf(dose, frequency, duration, instructions).any { it.isNotBlank() } || renewals > 0
}

/**
 * Prescription lines stored in a FHIR MedicationRequest: line 1 in the resource itself, lines 2..n as `contained`
 * MedicationRequests (ids `l2`, `l3`...). Prescriptions written by older builds (one title, one posology, the other
 * medications in [Clinical.PRESCRIBED_EXTENSION]) read back as lines too.
 */
object Prescriptions {
    /** Local extension holding the duration of a line (a MedicationRequest has no field for it). */
    const val DURATION_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/prescription-duration"

    /** System of the identifier grouping the MedicationRequests of one prescription's lines on export, its value the line 1 id. */
    const val GROUP = "https://carnet.invalid/fhir/prescription"

    private val lineId = Regex("""l\d+""")

    /**
     * The lines of a prescription, in order; blank ones are dropped. Only a prescription written in the app, or exported by
     * it and imported back (its resource carries the [GROUP] identifier), has lines in `contained` (ids `l2`, `l3`...): any
     * other imported request keeps its contained resources as they are, so that it is shown and exported with its own data.
     */
    fun lines(entry: Entry): List<PrescriptionLine> {
        val r = entry.resource
        val first = read(r).let { if (it.medication.isBlank()) it.copy(medication = entry.title) else it }
        val contained = if (entry.source != Source.MANUAL && r.obj("groupIdentifier").text("system") != GROUP) emptyList() else r.array("contained").mapNotNull { it as? JsonObject }
            .filter { it.text("resourceType") == "MedicationRequest" && lineId.matches(it.text("id")) }.map(::read)
        val legacy = Clinical.prescribed(r).map { PrescriptionLine(it) }
        return (listOf(first) + contained + legacy).filterNot { it.isBlank() }
    }

    /**
     * « Ordonnance · A, B », whole: the place that shows it cuts it in the middle when it is too long for it (rule 30),
     * so the stored title carries no ellipsis of its own.
     */
    fun defaultTitle(lines: List<PrescriptionLine>): String {
        val names = lines.map { it.medication.trim() }.filter { it.isNotEmpty() }
        return if (names.isEmpty()) "Ordonnance" else "Ordonnance · " + names.joinToString(", ")
    }

    /** The generated title as it was stored before: cut at 80 characters, with an ellipsis at the end. */
    private fun cutTitle(lines: List<PrescriptionLine>): String {
        val title = defaultTitle(lines)
        if (title.length <= 80) return title
        // It never ended on the first half of a surrogate pair.
        val cut = if (title[79].isHighSurrogate()) 79 else 80
        return title.take(cut).trimEnd() + "…"
    }

    /** Whether [title] is the one generated from [lines], today's or the cut one of an older version. */
    fun isDefaultTitle(title: String, lines: List<PrescriptionLine>): Boolean = title == defaultTitle(lines) || title == cutTitle(lines)

    /**
     * The prescriptions whose generated title was stored cut at the end get it whole again; a title typed by hand is
     * left as it is. Read each time the carnet is loaded: nothing else changes, so two devices agree without an exchange.
     */
    fun wholeTitles(snapshot: Snapshot): Snapshot {
        if (snapshot.entries.none { it.category == Category.PRESCRIPTION && it.title.endsWith("…") }) return snapshot
        return snapshot.copy(entries = snapshot.entries.map { e ->
            if (e.category != Category.PRESCRIPTION || !e.title.endsWith("…")) return@map e
            val lines = lines(e)
            val whole = defaultTitle(lines)
            if (e.title != whole && e.title == cutTitle(lines)) e.copy(title = whole) else e
        })
    }

    /** The line's rules on one line: dose · frequency · duration · renewals · instructions, empty parts skipped. */
    fun summary(line: PrescriptionLine): String = listOf(
        line.dose, line.frequency, line.duration,
        when (line.renewals.coerceAtLeast(0)) { 0 -> "non renouvelable"; 1 -> "1 renouvellement"; else -> "${line.renewals} renouvellements" },
        line.instructions,
    ).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")

    /**
     * The non-blank lines to store for [input]. Callers that send no lines (old screens, imports) get one line made of
     * the title and the former `posology`, `renewals` and `medications` details.
     */
    internal fun resolve(input: ClinicalInput): List<PrescriptionLine> {
        // A line left empty is dropped; one with rules but no medication would lose them silently.
        require(input.lines.none { it.isBlank() && it.hasRules() }) { "Indiquez le médicament de chaque ligne remplie." }
        val given = input.lines.filterNot { it.isBlank() }.map { if (it.renewals < 0) it.copy(renewals = 0) else it }
        val lines = if (input.lines.isNotEmpty()) given else {
            val title = input.title.trim()
            val others = input.details["medications"].orEmpty().lines().map { it.trim() }
                .filter { it.isNotEmpty() && Vocabulary.key(it) != Vocabulary.key(title) }.distinctBy { Vocabulary.key(it) }
            listOf(PrescriptionLine(title, dose = input.details["posology"].orEmpty().trim(), renewals = input.details["renewals"]?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0)) +
                others.map { PrescriptionLine(it) }
        }.filterNot { it.isBlank() }
        require(lines.isNotEmpty()) { "Ajoutez au moins un médicament." }
        return lines
    }

    /** Writes the fields of line [line] into a MedicationRequest being built. */
    internal fun write(builder: JsonObjectBuilder, line: PrescriptionLine) = with(builder) {
        put("medicationCodeableConcept", buildJsonObject { put("text", line.medication.trim()) })
        val dose = line.dose.trim(); val frequency = line.frequency.trim(); val instructions = line.instructions.trim()
        if (dose.isNotEmpty() || frequency.isNotEmpty() || instructions.isNotEmpty()) putJsonArray("dosageInstruction") {
            add(buildJsonObject {
                if (dose.isNotEmpty()) put("text", dose)
                if (frequency.isNotEmpty()) putJsonObject("timing") { putJsonObject("code") { put("text", frequency) } }
                if (instructions.isNotEmpty()) put("patientInstruction", instructions)
            })
        }
        if (line.renewals > 0) putJsonObject("dispenseRequest") { put("numberOfRepeatsAllowed", line.renewals) }
        val duration = line.duration.trim()
        if (duration.isNotEmpty()) putJsonArray("extension") { add(buildJsonObject { put("url", DURATION_EXTENSION); put("valueString", duration) }) }
    }

    private val durationPattern = Regex("""(?:^|\s)(\d+)\s*(jours?|j|semaines?|sem|mois|ans?|annees?)(?:\s|$)""")
    private val fullDay = Regex("""^(\d{4}-\d{2}-\d{2})(?:T.*)?$""")

    /** The ISO last day (inclusive, as treatments read `endDate`) of a course starting on [start] (a full day) and lasting [duration] (« 3 mois », « 10 jours »...), or null. */
    fun endDate(start: String, duration: String): String? {
        val from = fullDay.matchEntire(start.trim())?.groupValues?.get(1)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: return null
        if (Regex("""\d[.,]\d""").containsMatchIn(duration)) return null
        val match = durationPattern.find(Vocabulary.key(duration)) ?: return null
        val amount = match.groupValues[1].toLongOrNull()?.takeIf { it in 1..1200 } ?: return null
        val unit = match.groupValues[2]
        return when {
            unit.startsWith("j") -> from.plusDays(amount)
            unit.startsWith("s") -> from.plusWeeks(amount)
            unit == "mois" -> from.plusMonths(amount)
            else -> from.plusYears(amount)
        }.minusDays(1).toString()
    }

    /** A treatment prefilled from [line] of the prescription [entry]: same medication, dose, frequency and, when the duration is readable, end date. */
    fun treatmentInput(entry: Entry, line: PrescriptionLine): ClinicalInput {
        val details = buildMap {
            line.dose.trim().takeIf { it.isNotEmpty() }?.let { put("dose", it) }
            line.frequency.trim().takeIf { it.isNotEmpty() }?.let { put("frequency", it) }
            endDate(entry.date, line.duration)?.let { put("endDate", it) }
        }
        return ClinicalInput(Category.TREATMENT, line.medication.trim(), entry.date, practitioner = entry.practitioner, details = details)
    }

    /** Line [request] of an exported prescription as its contained line number [n] (`l2`, `l3`...). */
    internal fun containedLine(n: Int, request: JsonObject): JsonObject = buildJsonObject {
        put("resourceType", "MedicationRequest"); put("id", "l$n")
        put("status", request.text("status").ifEmpty { "active" }); put("intent", request.text("intent").ifEmpty { "proposal" })
        (request["subject"] as? JsonObject)?.let { put("subject", it) }
        write(this, read(request))
    }

    private fun read(r: JsonObject): PrescriptionLine {
        val dosage = r.array("dosageInstruction").firstOrNull() as? JsonObject
        return PrescriptionLine(
            medication = r.obj("medicationCodeableConcept").text("text").trim(),
            dose = dosage?.text("text").orEmpty(),
            frequency = dosage?.obj("timing")?.obj("code")?.text("text").orEmpty(),
            duration = r.array("extension").mapNotNull { it as? JsonObject }.firstOrNull { it.text("url") == DURATION_EXTENSION }?.text("valueString").orEmpty(),
            renewals = r.obj("dispenseRequest").text("numberOfRepeatsAllowed").toIntOrNull() ?: 0,
            instructions = dosage?.text("patientInstruction").orEmpty(),
        )
    }
}
