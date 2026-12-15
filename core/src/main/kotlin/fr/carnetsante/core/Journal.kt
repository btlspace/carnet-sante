package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * Journal notes: mood and sleep quality, stored as survey Observations coded in a local code system, and medication
 * intakes, stored as MedicationAdministration.
 */
object Journal {
    const val SYSTEM = "https://carnet.invalid/fhir/CodeSystem/journal"
    /** Local extension holding the dose of an intake exactly as typed (`valueString`). */
    const val DOSE_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/intake-dose"
    /** Local extension holding the time an intake was planned for (`valueDateTime`), when it answers a treatment's schedule. */
    const val SCHEDULED_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/scheduled-time"
    private const val OBSERVATION_CATEGORY = "http://terminology.hl7.org/CodeSystem/observation-category"
    private val ID = Regex("[A-Za-z0-9.-]{1,64}")
    val categories: Set<Category> = setOf(Category.MOOD, Category.SLEEP, Category.INTAKE) + BabyLog.categories

    fun create(profileId: String, input: ClinicalInput, id: String): Entry {
        require(input.category in categories)
        if (input.category in BabyLog.categories) return BabyLog.create(profileId, input, id)
        if (input.category == Category.SLEEP) return createSleep(profileId, input, id)
        if (input.category == Category.INTAKE) return createIntake(profileId, input, id)
        val parsed = runCatching { OffsetDateTime.parse(input.date) }.getOrNull()
        require(parsed != null) { "L'humeur nécessite une date et une heure." }
        val date = fhirDateTime(parsed)
        val level = input.value.trim().toIntOrNull()
        require(level != null && Vocabulary.moodLevels.any { it.code == "$level" }) { "Choisissez une humeur." }
        val factors = input.details.mapNotNull { (key, raw) ->
            val option = Vocabulary.moodFactors.find { it.code == key } ?: throw IllegalArgumentException("Curseur inconnu.")
            val text = raw.trim()
            if (text.isEmpty()) null else {
                val n = text.toIntOrNull()
                require(n != null && n in 0..10) { "${option.label} : valeur de 0 à 10." }
                option to n
            }
        }.sortedBy { (option, _) -> Vocabulary.moodFactors.indexOf(option) }
        val resource = buildJsonObject {
            put("resourceType", "Observation"); put("id", id)
            putJsonObject("subject") { put("reference", "Patient/$profileId") }
            put("status", "final")
            putJsonArray("category") { add(coding(OBSERVATION_CATEGORY, "survey")) }
            put("code", coding(SYSTEM, "mood", "Humeur"))
            put("effectiveDateTime", date)
            put("valueInteger", level)
            if (factors.isNotEmpty()) putJsonArray("component") { factors.forEach { (option, n) -> add(buildJsonObject { put("code", coding(SYSTEM, option.code, option.label)); put("valueInteger", n) }) } }
            if (input.notes.isNotBlank()) putJsonArray("note") { add(buildJsonObject { put("text", input.notes) }) }
        }
        return Entry(id, profileId, Category.MOOD, input.title.trim(), date, input.notes, input.practitioner, resource = resource)
    }

    /**
     * A sleep note is dated on the wake-up day only (no time), unlike a mood note. It carries the quality of the night, the
     * hours of the sleep diary ([SleepDiaries]) as components, or both.
     */
    private fun createSleep(profileId: String, input: ClinicalInput, id: String): Entry {
        val day = input.date.trim()
        require(day.length == 10 && runCatching { LocalDate.parse(day) }.isSuccess) { "Indiquez la date du réveil." }
        val level = input.value.trim().toIntOrNull()
        require(input.value.isBlank() || (level != null && Vocabulary.sleepQualities.any { it.code == "$level" })) { "Choisissez la qualité de la nuit." }
        require(input.details.keys.all { it in SleepDiaries.keys }) { "Champ inconnu." }
        val diary = SleepDiaries.components(input.details, LocalDate.parse(day))
        require(level != null || diary.isNotEmpty()) { "Choisissez la qualité de la nuit ou notez au moins une heure." }
        val resource = buildJsonObject {
            put("resourceType", "Observation"); put("id", id)
            putJsonObject("subject") { put("reference", "Patient/$profileId") }
            put("status", "final")
            putJsonArray("category") { add(coding(OBSERVATION_CATEGORY, "survey")) }
            put("code", coding(SYSTEM, "sleep-quality", "Qualité du sommeil"))
            put("effectiveDateTime", day)
            if (level != null) put("valueInteger", level)
            if (diary.isNotEmpty()) putJsonArray("component") { diary.forEach { add(it) } }
            if (input.notes.isNotBlank()) putJsonArray("note") { add(buildJsonObject { put("text", input.notes) }) }
        }
        return Entry(id, profileId, Category.SLEEP, input.title.trim(), day, input.notes, input.practitioner, resource = resource)
    }

    /**
     * An intake carries a date and a time. The dose is kept as typed in [DOSE_EXTENSION]; R4 requires a dose or a rate in
     * any `dosage` (mad-1), so `dosage` is only written for a single number, optionally followed by a unit without digits
     * ("1 comprimé", "500 mg", "2,5 ml", "2"). "1/2 comprimé", "1 à 2 comprimés" or "2x500 mg" stay in the extension only.
     */
    private fun createIntake(profileId: String, input: ClinicalInput, id: String): Entry {
        val parsed = runCatching { OffsetDateTime.parse(input.date.trim()) }.getOrNull()
        require(parsed != null) { "Indiquez l'heure de la prise." }
        val date = fhirDateTime(parsed)
        fun detail(key: String) = input.details[key]?.trim().orEmpty()
        val status = detail("intakeStatus").ifEmpty { "completed" }
        require(Vocabulary.intakeStatuses.any { it.code == status }) { "Statut : valeur inconnue." }
        val treatment = detail("treatment")
        require(treatment.isEmpty() || ID.matches(treatment)) { "Traitement lié invalide." }
        val scheduled = detail("scheduled").takeIf { it.isNotEmpty() }?.let { s ->
            fhirDateTime(runCatching { OffsetDateTime.parse(s) }.getOrElse { throw IllegalArgumentException("Heure prévue invalide.") })
        }
        val dose = detail("dose")
        val counted = Regex("^(\\d+(?:[.,]\\d+)?)(?:\\s*([\\p{L}µ%][^\\d]*))?$").find(dose)
        val resource = buildJsonObject {
            put("resourceType", "MedicationAdministration"); put("id", id)
            if (dose.isNotEmpty() || scheduled != null) putJsonArray("extension") {
                if (dose.isNotEmpty()) add(buildJsonObject { put("url", DOSE_EXTENSION); put("valueString", dose) })
                if (scheduled != null) add(buildJsonObject { put("url", SCHEDULED_EXTENSION); put("valueDateTime", scheduled) })
            }
            put("status", status)
            putJsonObject("medicationCodeableConcept") { put("text", input.title.trim()) }
            putJsonObject("subject") { put("reference", "Patient/$profileId") }
            put("effectiveDateTime", date)
            if (treatment.isNotEmpty()) putJsonArray("supportingInformation") { add(buildJsonObject { put("reference", "MedicationStatement/$treatment") }) }
            if (input.notes.isNotBlank()) putJsonArray("note") { add(buildJsonObject { put("text", input.notes) }) }
            if (counted != null) putJsonObject("dosage") {
                put("text", dose)
                putJsonObject("dose") {
                    put("value", counted.groupValues[1].replace(',', '.').toBigDecimal())
                    counted.groupValues[2].trim().takeIf { it.isNotEmpty() }?.let { put("unit", it) }
                }
            }
        }
        return Entry(id, profileId, Category.INTAKE, input.title.trim(), date, input.notes, input.practitioner, resource = resource)
    }

    /** Id of the treatment an intake answers, read from its `MedicationStatement/<id>` reference; null when there is none. */
    fun treatmentId(intake: Entry): String? = if (intake.category != Category.INTAKE) null else intake.resource.array("supportingInformation").mapNotNull { (it as? JsonObject)?.text("reference") }
        .firstNotNullOfOrNull { ref -> ref.removePrefix("MedicationStatement/").takeIf { ref.startsWith("MedicationStatement/") && ID.matches(it) } }
    /**
     * The treatment an intake answers, looked up in the intake's own profile only (an imported reference may name another
     * profile's entry): by entry id first, then by source key, since an imported treatment gets a new id.
     */
    fun treatment(snapshot: Snapshot, intake: Entry): Entry? = treatmentId(intake)?.let { id ->
        val own = snapshot.entries.filter { it.profileId == intake.profileId && it.category == Category.TREATMENT }
        own.find { it.id == id } ?: own.find { it.sourceKey == "MedicationStatement/$id" }
    }
    private fun intakeDetails(entry: Entry): Map<String, String> {
        val r = entry.resource
        fun extension(url: String) = r.array("extension").mapNotNull { it as? JsonObject }.firstOrNull { it.text("url") == url }
        val scheduled = extension(SCHEDULED_EXTENSION)?.text("valueDateTime")?.let { s -> runCatching { fhirDateTime(OffsetDateTime.parse(s)) }.getOrNull() }.orEmpty()
        // A resource from another system has no dose extension: its dosage text is the dose.
        val dose = extension(DOSE_EXTENSION)?.text("valueString") ?: r.obj("dosage").text("text")
        return mapOf("dose" to dose, "intakeStatus" to r.text("status").takeIf { s -> Vocabulary.intakeStatuses.any { it.code == s } }.orEmpty(),
            "treatment" to treatmentId(entry).orEmpty(), "scheduled" to scheduled).filterValues { it.isNotEmpty() }
    }

    /** Code of the journal observation ("mood", "sleep-quality", "feeding" or "diaper"), or null for any other resource. */
    fun code(resource: JsonObject): String? {
        if (resource.text("resourceType") != "Observation") return null
        return resource.obj("code").array("coding").mapNotNull { it as? JsonObject }.firstOrNull { it.text("system") == SYSTEM }?.text("code")?.takeIf { it.isNotEmpty() }
    }
    fun level(entry: Entry): Int? = if (code(entry.resource) == "mood" || code(entry.resource) == "sleep-quality") (entry.resource["valueInteger"] as? JsonPrimitive)?.intOrNull else null
    fun factors(entry: Entry): Map<String, Int> = entry.resource.array("component").mapNotNull { c ->
        val o = c as? JsonObject ?: return@mapNotNull null
        val key = o.obj("code").array("coding").firstOrNull()?.jsonObject?.text("code").orEmpty()
        val n = (o["valueInteger"] as? JsonPrimitive)?.intOrNull
        if (n == null || Vocabulary.moodFactors.none { it.code == key }) null else key to n
    }.toMap()
    fun details(entry: Entry): Map<String, String> = when (entry.category) {
        Category.INTAKE -> intakeDetails(entry)
        Category.SLEEP -> SleepDiaries.details(entry)
        Category.FEEDING, Category.DIAPER -> BabyLog.details(entry)
        else -> factors(entry).mapValues { it.value.toString() }
    }
    /** "Prise · 1 comprimé", "Non prise", or the mood or sleep quality label; "Carnet du sommeil" for a night with hours but no quality. */
    fun summary(entry: Entry): String = if (entry.category in BabyLog.categories) BabyLog.summary(entry) else if (entry.category == Category.INTAKE) intakeDetails(entry).let { d ->
        when (d["intakeStatus"]) { "completed" -> listOfNotNull("Prise", d["dose"]).joinToString(" · "); "not-done" -> "Non prise"; else -> "" }
    } else (if (entry.category == Category.SLEEP) Vocabulary.sleepQualities else Vocabulary.moodLevels).find { it.code == level(entry)?.toString() }?.label
        ?: if (SleepDiaries.of(entry) != null) "Carnet du sommeil" else ""
}
