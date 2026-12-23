package fr.carnetsante.core

import kotlinx.serialization.json.*

/** [healthConnect]: the type is exchanged with Health Connect (the head circumference of a baby has no Health Connect record). */
data class Measure(val type: String, val label: String, val code: String, val unit: String, val ucum: String, val max: Double, val healthConnect: Boolean = true)
val measures = listOf(
    Measure("Weight", "Poids", "29463-7", "kg", "kg", 1000.0), Measure("Height", "Taille", "8302-2", "cm", "cm", 300.0),
    Measure("HeadCircumference", "Tour de tête", "9843-4", "cm", "cm", 100.0, healthConnect = false),
    Measure("BloodPressure", "Tension artérielle", "85354-9", "mmHg", "mm[Hg]", 300.0),
    Measure("HeartRate", "Fréquence cardiaque", "8867-4", "bpm", "/min", 400.0),
    Measure("BloodGlucose", "Glycémie", "2339-0", "mg/dL", "mg/dL", 1500.0),
    Measure("OxygenSaturation", "SpO₂", "2708-6", "%", "%", 100.0),
    Measure("BodyTemperature", "Température corporelle", "8310-5", "°C", "Cel", 60.0),
    Measure("Steps", "Pas", "55423-8", "pas", "{steps}", 1000000.0),
    Measure("SleepSession", "Sommeil", "93832-4", "min", "min", 1440.0),
    Measure("ExerciseSession", "Séance d’activité", "73985-4", "min", "min", 1440.0)
)
/**
 * One result of a laboratory report or an exam: an analyte (or measurement) with a number, a qualitative value
 * (positif, négatif…) or text. [code] is the LOINC code when the analyte comes from [Vocabulary.analytes].
 * [comparator] is a FHIR comparator (<, <=, >=, >) for values such as "< 0,5". [interpretation] is an explicit
 * HL7 flag (N, L, H, A); when blank, numbers are flagged from the reference range.
 */
data class ResultInput(
    val name: String, val value: String = "", val unit: String = "", val kind: ResultKind = ResultKind.NUMBER,
    val comparator: String = "", val low: String = "", val high: String = "", val interpretation: String = "", val code: String = "",
) {
    fun isBlank() = name.isBlank() && value.isBlank()
    /** The number of [value]; a leading comparator the user typed ("<0,5") is ignored. */
    fun number(): Double? = splitComparator(value).second.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it.isFinite() }
    /** N, L, H or A (or, imported, the critical LL, HH, AA, kept as they are); blank when nothing can be said. */
    fun flag(): String {
        if (interpretation.isNotBlank()) return interpretation
        val v = number() ?: return ""
        if (kind != ResultKind.NUMBER || comparator.isNotBlank() || splitComparator(value).first.isNotEmpty()) return ""
        val lo = low.replace(',', '.').toDoubleOrNull(); val hi = high.replace(',', '.').toDoubleOrNull()
        return when { lo == null && hi == null -> ""; lo != null && v < lo -> "L"; hi != null && v > hi -> "H"; else -> "N" }
    }
    /** Out of range, critical codes included. */
    fun abnormal() = flag() in ABNORMAL_FLAGS
}

private val leadingComparator = Regex("""^\s*(<=|>=|≤|≥|<|>)\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)

/** Splits a typed value such as "≤ 0,5" into its FHIR comparator ("<=") and the rest ("0,5"); the comparator is empty when there is none. */
private fun splitComparator(value: String): Pair<String, String> {
    val m = leadingComparator.matchEntire(value) ?: return "" to value
    return when (m.groupValues[1]) { "≤" -> "<="; "≥" -> ">="; else -> m.groupValues[1] } to m.groupValues[2].trim()
}

/** Moves a comparator typed at the start of a number's value into [ResultInput.comparator]; an explicit comparator wins. */
fun ResultInput.normalized(): ResultInput {
    if (kind != ResultKind.NUMBER) return this
    val (typed, rest) = splitComparator(value)
    if (typed.isEmpty()) return this
    return copy(comparator = comparator.ifBlank { typed }, value = rest)
}

/** Interpretation codes of an out-of-range result: low, high, abnormal and their critical forms (HL7 v3). */
val ABNORMAL_FLAGS = setOf("L", "H", "A", "LL", "HH", "AA")

data class ClinicalInput(
    val category: Category, val title: String, val date: String, val notes: String = "", val practitioner: String = "",
    val measure: String = "Weight", val value: String = "", val secondValue: String = "", val unit: String = "",
    val referenceLow: String = "", val referenceHigh: String = "",
    /** Category-specific fields, keyed by [FieldSpec.key] (see [Vocabulary.fields]). */
    val details: Map<String, String> = emptyMap(),
    /** Results of a laboratory report or measurements of an exam. */
    val results: List<ResultInput> = emptyList(),
    /** Lines of a prescription: one per medication, each with its own rules. */
    val lines: List<PrescriptionLine> = emptyList(),
)

private const val INTERPRETATION = "http://terminology.hl7.org/CodeSystem/v3-ObservationInterpretation"
private const val SECTION = "http://terminology.hl7.org/CodeSystem/v2-0074"
private val comparators = setOf("<", "<=", ">=", ">")

object Clinical {
    fun revise(prior: Entry, input: ClinicalInput): Entry {
        require(prior.source == Source.MANUAL) { "Une donnée importée conserve sa source ; créez une nouvelle saisie pour la corriger." }
        val document = prior.resource.text("resourceType") == "DocumentReference"
        // A lab or exam report imported as a PDF becomes a structured report as soon as results or details are added.
        val structured = document && prior.category in setOf(Category.LAB, Category.EXAM) && input.category == prior.category &&
            (input.results.any { !it.isBlank() } || input.details.values.any { it.isNotBlank() })
        var revised = when {
            structured -> create(prior.profileId, input, prior.id, requireResults = false)
            document -> create(prior.profileId, input.copy(category = Category.DOCUMENT, details = emptyMap(), results = emptyList()), prior.id)
            else -> create(prior.profileId, input, prior.id)
        }
        if (document && !structured) revised = revised.copy(category = prior.category, resource = JsonObject(revised.resource + ("type" to buildJsonObject { put("text", prior.category.label) })))
        require(prior.publishedVersion == 0L || revised.healthType == prior.healthType) {
            "Une mesure déjà publiée conserve son type. Créez une autre saisie et supprimez explicitement l'ancienne mesure si nécessaire."
        }
        // Attachment references pointed into the DocumentReference content; a report lists its PDF in presentedForm at export.
        return revised.copy(version = prior.version + 1, publishedId = prior.publishedId, publishedVersion = prior.publishedVersion, attachmentIds = prior.attachmentIds,
            attachmentReferences = if (structured) emptyMap() else prior.attachmentReferences, related = prior.related)
    }
    fun create(profileId: String, input: ClinicalInput, id: String = newId(), requireResults: Boolean = true): Entry {
        // A meal or a diaper is named from its details (« Tétée », « Biberon · Lait 1er âge », « Couche »).
        require(input.title.isNotBlank() || input.category == Category.PRESCRIPTION || input.category in BabyLog.categories) { "Indiquez un titre." }
        require(validDate(input.date)) { "Date attendue : AAAA, AAAA-MM, AAAA-MM-JJ ou date et heure avec fuseau." }
        if (input.category in Journal.categories) return Journal.create(profileId, input, id)
        val m = measures.single { it.type == input.measure }
        fun number(value: String): Double = value.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw IllegalArgumentException("Valeur numérique attendue.")
        fun quantity(v: Double, unit: String, ucum: String? = null) = buildJsonObject {
            put("value", v); if (unit.isNotEmpty()) put("unit", unit)
            if (ucum != null) { put("system", "http://unitsofmeasure.org"); put("code", ucum) }
        }
        val specs = Vocabulary.fields(input.category).associateBy { it.key }
        fun detail(key: String): String {
            val spec = specs[key] ?: return ""
            val v = input.details[key]?.trim().orEmpty().ifEmpty { spec.default }
            if (v.isNotEmpty() && spec.kind == FieldKind.CHOICE) require(spec.options.any { it.code == v }) { "${spec.label} : valeur inconnue." }
            if (v.isNotEmpty() && spec.kind == FieldKind.DATE) require(validDate(v)) { "${spec.label} : date invalide." }
            if (v.isNotEmpty() && spec.kind == FieldKind.TIMES) return normalizeTimes(v)
            if (spec.kind == FieldKind.NAMES) return v.lines().map { it.trim() }.filter { it.isNotEmpty() && Vocabulary.key(it) != Vocabulary.key(input.title) }.distinctBy { Vocabulary.key(it) }.joinToString("\n")
            return v
        }
        fun label(key: String) = specs.getValue(key).display(detail(key))
        // Older screens and imports send a single lab value: it becomes a one-result report.
        val results = (if (input.category == Category.LAB && input.results.isEmpty() && input.value.isNotBlank())
            listOf(ResultInput(input.title.trim(), input.value, input.unit, low = input.referenceLow, high = input.referenceHigh)) else input.results).map { it.normalized() }.filterNot { it.isBlank() }
        val type = when (input.category) {
            Category.MEASURE, Category.ACTIVITY -> "Observation"
            Category.LAB, Category.EXAM -> "DiagnosticReport"
            Category.TREATMENT -> "MedicationStatement"; Category.PRESCRIPTION -> "MedicationRequest"
            Category.ALLERGY -> "AllergyIntolerance"; Category.VACCINE -> "Immunization"
            Category.CONDITION -> "Condition"; Category.FAMILY -> "FamilyMemberHistory"; Category.CONSULTATION -> "Encounter"
            Category.DOCUMENT -> "DocumentReference"; Category.OTHER -> "Basic"
            Category.MOOD, Category.SLEEP, Category.FEEDING, Category.DIAPER -> "Observation" // handled by Journal.create above
            Category.INTAKE -> "MedicationAdministration" // handled by Journal.create above
        }
        if (input.category == Category.LAB && requireResults) require(results.isNotEmpty()) { "Ajoutez au moins un résultat, ou importez le compte rendu en PDF." }
        val prescription = if (input.category == Category.PRESCRIPTION) Prescriptions.resolve(input) else emptyList()
        val title = if (input.category == Category.PRESCRIPTION) input.title.trim().ifEmpty { Prescriptions.defaultTitle(prescription) } else input.title.trim()
        val resource = buildJsonObject {
            put("resourceType", type); put("id", id)
            val patientField = if (type in setOf("AllergyIntolerance", "Immunization", "FamilyMemberHistory")) "patient" else "subject"
            putJsonObject(patientField) { put("reference", "Patient/$profileId") }
            val concept = buildJsonObject { put("text", input.title.trim()) }
            fun text(value: String) = buildJsonObject { put("text", value) }
            when (type) {
                "Observation" -> {
                    put("status", "final"); put("effectiveDateTime", input.date)
                    put("code", coding("http://loinc.org", m.code, m.label))
                    putJsonArray("category") { add(coding("http://terminology.hl7.org/CodeSystem/observation-category", if (input.category == Category.ACTIVITY) "activity" else "vital-signs")) }
                    val v = number(input.value)
                    require(v >= 0 && v <= m.max && (m.type == "Steps" || v > 0)) { "Valeur hors des limites de saisie." }
                    if (m.type == "Steps") require(v % 1 == 0.0) { "Le nombre de pas doit être entier." }
                    if (m.type in setOf("Steps", "SleepSession", "ExerciseSession")) {
                        val duration = if (m.type == "Steps") number(input.secondValue) else v
                        require(duration > 0 && duration <= 1440) { "Indiquez une durée entre 0 et 1440 minutes." }
                        val start = runCatching { java.time.OffsetDateTime.parse(input.date) }.getOrElse { throw IllegalArgumentException("L'activité nécessite une heure avec fuseau.") }
                        put("effectivePeriod", buildJsonObject { put("start", start.toString()); put("end", start.plusSeconds((duration * 60).toLong()).toString()) })
                        // A choice element has only one value in FHIR.
                    }
                    if (m.type == "BloodPressure") {
                        val d = number(input.secondValue); require(d > 0 && d <= v) { "Vérifiez les valeurs systolique et diastolique." }
                        putJsonArray("component") {
                            listOf("8480-6" to v, "8462-4" to d).forEach { (code, value) -> add(buildJsonObject { put("code", coding("http://loinc.org", code)); put("valueQuantity", quantity(value, m.unit, m.ucum)) }) }
                        }
                    } else put("valueQuantity", quantity(v, m.unit, m.ucum))
                }
                "DiagnosticReport" -> {
                    val lab = input.category == Category.LAB
                    val examType = if (lab) "" else detail("examType")
                    val section = if (lab) "LAB" else Vocabulary.examTypes.find { Vocabulary.key(it.label) == Vocabulary.key(examType) }?.code ?: "OTH"
                    put("status", "final")
                    putJsonArray("category") { add(buildJsonObject {
                        putJsonArray("coding") { add(buildJsonObject { put("system", SECTION); put("code", section) }) }
                        put("text", if (lab) "Biologie" else examType.ifEmpty { "Examen" })
                    }) }
                    put("code", concept); put("effectiveDateTime", input.date)
                    if (input.practitioner.isNotBlank()) putJsonArray("performer") { add(buildJsonObject { put("display", input.practitioner.trim()) }) }
                    val observations = results.mapIndexed { index, r -> observation("r${index + 1}", r, input.date, lab) }
                    if (observations.isNotEmpty()) {
                        put("contained", JsonArray(observations))
                        putJsonArray("result") { observations.forEachIndexed { index, o -> add(buildJsonObject { put("reference", "#${o.text("id")}"); put("display", results[index].name.trim()) }) } }
                    }
                    // R4 reports have no note: the lab's comment or the exam conclusion goes to conclusion.
                    val conclusion = if (lab) input.notes.trim() else detail("conclusion")
                    if (conclusion.isNotEmpty()) put("conclusion", conclusion)
                    // An exam's notes are not its conclusion: they go to a local extension, like a treatment's reminder.
                    if (!lab && input.notes.isNotBlank()) putJsonArray("extension") { add(buildJsonObject { put("url", REPORT_NOTE_EXTENSION); put("valueString", input.notes) }) }
                }
                "MedicationStatement" -> {
                    put("status", detail("status")); put("medicationCodeableConcept", concept)
                    val end = detail("endDate")
                    if (end.isNotEmpty()) require(end.take(10) >= input.date.take(minOf(10, end.length))) { "La date de fin précède le début du traitement." }
                    putJsonObject("effectivePeriod") { put("start", input.date); if (end.isNotEmpty()) put("end", end) }
                    val dose = detail("dose"); val frequency = detail("frequency"); val route = detail("route")
                    val times = detail("times").split(",").filter { it.isNotEmpty() }; val reminder = detail("reminder")
                    if (reminder.isNotEmpty() && reminder != "off") require(times.isNotEmpty()) { "Ajoutez au moins une heure de prise pour activer le rappel." }
                    if (dose.isNotEmpty() || frequency.isNotEmpty() || route.isNotEmpty() || times.isNotEmpty()) putJsonArray("dosage") { add(buildJsonObject {
                        if (dose.isNotEmpty()) put("text", dose)
                        if (frequency.isNotEmpty() || times.isNotEmpty()) putJsonObject("timing") {
                            if (frequency.isNotEmpty()) put("code", text(frequency))
                            if (times.isNotEmpty()) putJsonObject("repeat") { putJsonArray("timeOfDay") { times.forEach { add("$it:00") } } }
                        }
                        if (route.isNotEmpty()) put("route", text(route))
                    }) }
                    val since = detail(Reminders.SINCE)
                    require(since.isEmpty() || runCatching { java.time.OffsetDateTime.parse(since) }.isSuccess) { "Date du rappel illisible." }
                    if (reminder.isNotEmpty() && reminder != "off") putJsonArray("extension") {
                        add(buildJsonObject { put("url", REMINDER_EXTENSION); put("valueCode", reminder) })
                        if (since.isNotEmpty()) add(buildJsonObject { put("url", REMINDER_SINCE_EXTENSION); put("valueDateTime", since) })
                    }
                }
                "MedicationRequest" -> {
                    put("status", "active"); put("intent", "proposal"); put("authoredOn", input.date)
                    if (input.practitioner.isNotBlank()) putJsonObject("requester") { put("display", input.practitioner.trim()) }
                    Prescriptions.write(this, prescription.first())
                    // Lines 2..n are contained requests, each with its own dosage and renewals.
                    if (prescription.size > 1) putJsonArray("contained") {
                        prescription.drop(1).forEachIndexed { i, line ->
                            add(buildJsonObject {
                                put("resourceType", "MedicationRequest"); put("id", "l${i + 2}"); put("status", "active"); put("intent", "proposal")
                                putJsonObject("subject") { put("reference", "Patient/$profileId") }
                                Prescriptions.write(this, line)
                            })
                        }
                    }
                }
                "AllergyIntolerance" -> {
                    val status = detail("clinicalStatus")
                    put("clinicalStatus", coding("http://terminology.hl7.org/CodeSystem/allergyintolerance-clinical", status))
                    put("verificationStatus", coding("http://terminology.hl7.org/CodeSystem/allergyintolerance-verification", detail("verification")))
                    put("type", detail("allergyType"))
                    detail("allergyCategory").takeIf { it.isNotEmpty() }?.let { c -> putJsonArray("category") { add(c) } }
                    put("criticality", detail("criticality"))
                    put("code", concept); put("onsetDateTime", input.date)
                    detail("reaction").takeIf { it.isNotEmpty() }?.let { r -> putJsonArray("reaction") { add(buildJsonObject { putJsonArray("manifestation") { add(text(r)) } }) } }
                }
                "Immunization" -> {
                    put("status", "completed"); put("vaccineCode", concept); put("occurrenceDateTime", input.date); put("primarySource", false)
                    detail("lot").takeIf { it.isNotEmpty() }?.let { put("lotNumber", it) }
                    if (input.practitioner.isNotBlank()) putJsonArray("performer") { add(buildJsonObject { putJsonObject("actor") { put("display", input.practitioner.trim()) } }) }
                    detail("doseNumber").takeIf { it.isNotEmpty() }?.let { d -> putJsonArray("protocolApplied") { add(buildJsonObject { put("doseNumberString", d) }) } }
                    detail("nextDose").takeIf { it.isNotEmpty() }?.let { d ->
                        require(Regex("\\d{4}-\\d{2}-\\d{2}").matches(d) && runCatching { java.time.LocalDate.parse(d) }.isSuccess) { "Prochain rappel : date invalide." }
                        putJsonArray("extension") { add(buildJsonObject { put("url", NEXT_DOSE_EXTENSION); put("valueDate", d) }) }
                    }
                }
                "Condition" -> {
                    val status = detail("clinicalStatus")
                    put("clinicalStatus", coding("http://terminology.hl7.org/CodeSystem/condition-clinical", status))
                    put("verificationStatus", coding("http://terminology.hl7.org/CodeSystem/condition-ver-status", "unconfirmed"))
                    putJsonArray("category") { add(buildJsonObject {
                        putJsonArray("coding") { add(buildJsonObject { put("system", "http://terminology.hl7.org/CodeSystem/condition-category"); put("code", "problem-list-item") }) }
                        put("text", label("conditionKind"))
                    }) }
                    put("code", concept); put("onsetDateTime", input.date)
                    val end = detail("endDate")
                    if (end.isNotEmpty()) {
                        require(status in setOf("remission", "resolved", "inactive")) { "Une date de fin suppose un antécédent guéri, en rémission ou inactif." }
                        require(end.take(10) >= input.date.take(minOf(10, end.length))) { "La date de fin précède le début." }
                        put("abatementDateTime", end)
                    }
                    Pregnancy.extension(detail(Pregnancy.START), detail(Pregnancy.BASIS), detail(Pregnancy.BABIES), detail(Pregnancy.STEPS), detail(Pregnancy.OUTCOME))?.let { ext ->
                        require(detail("conditionKind") == Pregnancy.KIND) { "Le suivi de grossesse suppose un antécédent de nature « Grossesse »." }
                        putJsonArray("extension") { add(ext) }
                    }
                }
                "FamilyMemberHistory" -> {
                    val member = detail("relationship")
                    require(member.isNotEmpty()) { "Indiquez le membre de la famille." }
                    put("status", "completed"); put("date", input.date)
                    put("relationship", coding(FAMILY_ROLE, member, label("relationship")))
                    val age = detail("onsetAge"); val died = detail("deceased") == "yes"
                    require(age.length <= 40) { "Âge au diagnostic : 40 caractères au plus." }
                    if (died) put("deceasedBoolean", true)
                    putJsonArray("condition") { add(buildJsonObject {
                        put("code", concept)
                        if (died) put("contributedToDeath", true)
                        // « 52 » is an age in years; anything else (« vers 60 ans ») is kept as written.
                        val years = age.toIntOrNull()?.takeIf { it in 0..130 }
                        if (years != null) put("onsetAge", quantity(years.toDouble(), "ans", "a")) else if (age.isNotEmpty()) put("onsetString", age)
                    }) }
                }
                "Encounter" -> {
                    val setting = detail("setting")
                    // An appointment to book is planned until its date is entered, whatever the day it was noted.
                    val booking = Appointments.bookingExtension(detail(Appointments.BOOKING), detail(Appointments.DEADLINE))
                    put("status", if (booking != null) "planned" else Appointments.status(input.date, java.time.ZonedDateTime.now())); putJsonObject("class") { put("system", "http://terminology.hl7.org/CodeSystem/v3-ActCode"); put("code", setting); put("display", label("setting")) }
                    putJsonArray("type") { add(concept) }
                    detail("specialty").takeIf { it.isNotEmpty() }?.let { put("serviceType", text(it)) }
                    if (input.practitioner.isNotBlank()) putJsonArray("participant") { add(buildJsonObject { putJsonObject("individual") { put("display", input.practitioner.trim()) } }) }
                    putJsonObject("period") { put("start", input.date) }
                    detail("reason").takeIf { it.isNotEmpty() }?.let { r -> putJsonArray("reasonCode") { add(text(r)) } }
                    // The « À préparer » list of an appointment (rule 22).
                    (listOfNotNull(booking, Appointments.reminderExtension(detail(Appointments.REMINDER))) + Appointments.extensions(detail(Appointments.KEY))).takeIf { it.isNotEmpty() }?.let { items -> putJsonArray("extension") { items.forEach { add(it) } } }
                }
                "DocumentReference" -> { put("status", "current"); put("description", input.title); put("type", concept) }
                else -> put("code", concept)
            }
            if (input.notes.isNotBlank() && type !in setOf("DocumentReference", "Encounter", "Basic", "DiagnosticReport")) putJsonArray("note") { add(buildJsonObject { put("text", input.notes) }) }
        }
        val normalized = if ("effectivePeriod" in resource && type == "Observation") JsonObject(resource - "effectiveDateTime") else resource
        val measured = input.category in setOf(Category.MEASURE, Category.ACTIVITY)
        return Entry(id, profileId, input.category, title, input.date, input.notes, input.practitioner, resource = normalized, healthType = if (measured) m.type else "")
    }

    /**
     * Local extension holding the notes of an exam: an R4 DiagnosticReport has no `note`, and `conclusion` already holds
     * the exam's conclusion. (The R5 cross-version extension is refused by the R4 validator.)
     */
    /** Code system of a family member (FamilyMemberHistory.relationship). */
    const val FAMILY_ROLE = "http://terminology.hl7.org/CodeSystem/v3-RoleCode"
    const val REPORT_NOTE_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/report-note"

    /**
     * Notes of a report written with [REPORT_NOTE_EXTENSION], blank when there are none. Written as `valueString`; a
     * `valueAnnotation` (written by another build of the app) is read too, so that its notes are not lost.
     */
    fun reportNotes(resource: JsonObject): String = resource.array("extension").mapNotNull { it as? JsonObject }
        .filter { it.text("url") == REPORT_NOTE_EXTENSION }.map { it.text("valueString").ifBlank { it.obj("valueAnnotation").text("text") } }
        .filter { it.isNotBlank() }.joinToString("\n")

    /** Local extension marking a result's interpretation as computed from its reference range rather than chosen. */
    const val COMPUTED_FLAG_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/computed-interpretation"

    /** Local extension holding a treatment's reminder mode (`on` or `named`); absent when there is no reminder. */
    const val REMINDER_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/reminder"
    /** Local extension holding the instant from which a treatment's reminder counts its doses; absent on older treatments. */
    const val REMINDER_SINCE_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/reminder-since"
    const val PRESCRIBED_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/prescribed-medication"
    /**
     * Local extension holding the date of a vaccine's next dose (booster), as `valueDate`. R4 puts it in a separate
     * ImmunizationRecommendation; one date on the injection itself is what a family record needs.
     */
    const val NEXT_DOSE_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/next-dose"
    /** The next dose written with [NEXT_DOSE_EXTENSION], null when absent or unreadable. */
    fun nextDose(resource: JsonObject): java.time.LocalDate? = resource.array("extension").mapNotNull { it as? JsonObject }
        .firstOrNull { it.text("url") == NEXT_DOSE_EXTENSION }?.text("valueDate")?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
    const val MAX_TIMES = 8

    /** "20:00, 08:00,08:00" becomes "08:00,20:00": HH:MM only, sorted, no duplicate, at most [MAX_TIMES]. */
    private fun normalizeTimes(text: String): String {
        val times = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { t ->
            require(Regex("\\d{2}:\\d{2}").matches(t)) { "Heures de prise : format HH:MM." }
            runCatching { java.time.LocalTime.parse(t) }.getOrElse { throw IllegalArgumentException("Heures de prise : format HH:MM.") }
        }.distinct().sorted()
        require(times.size <= MAX_TIMES) { "$MAX_TIMES heures de prise au maximum." }
        return times.joinToString(",") { it.withSecond(0).withNano(0).toString() }
    }

    /** Times read back from a resource that may come from elsewhere: only well-formed FHIR times, as "HH:MM", sorted, no duplicate, capped. */
    private fun foreignTimes(array: JsonArray?): String = array.orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.let { t -> runCatching { java.time.LocalTime.parse(t) }.getOrNull() } }
        .map { it.withSecond(0).withNano(0) }.distinct().sorted().take(MAX_TIMES).joinToString(",") { it.toString() }

    /** A contained Observation for one result of a report. */
    private fun observation(id: String, r: ResultInput, date: String, lab: Boolean): JsonObject {
        val name = r.name.trim()
        require(name.isNotEmpty()) { "Chaque résultat doit avoir un nom." }
        require(r.comparator.isEmpty() || r.comparator in comparators)
        val analyte = (if (r.code.isNotBlank()) Vocabulary.analyteByCode(r.code) else null) ?: Vocabulary.analyte(name)
        val unit = r.unit.trim()
        // The LOINC code also fixes the kind of unit (mass, moles…): it is only kept when the unit matches.
        val loinc = analyte?.takeIf { it.code.isNotEmpty() && r.kind == ResultKind.NUMBER && (unit in it.units || (unit.isEmpty() && it.unit.isEmpty())) }
        return buildJsonObject {
            put("resourceType", "Observation"); put("id", id); put("status", "final")
            putJsonArray("category") { add(coding("http://terminology.hl7.org/CodeSystem/observation-category", if (lab) "laboratory" else "procedure")) }
            putJsonObject("code") {
                if (loinc != null) putJsonArray("coding") { add(buildJsonObject { put("system", "http://loinc.org"); put("code", loinc.code); put("display", loinc.label) }) }
                put("text", name)
            }
            put("effectiveDateTime", date)
            when (r.kind) {
                ResultKind.NUMBER -> {
                    val v = r.number() ?: throw IllegalArgumentException("$name : valeur numérique attendue.")
                    putJsonObject("valueQuantity") {
                        put("value", v); if (r.comparator.isNotEmpty()) put("comparator", r.comparator)
                        if (unit.isNotEmpty()) put("unit", unit)
                        Vocabulary.ucum(unit)?.let { put("system", "http://unitsofmeasure.org"); put("code", it) }
                    }
                    val low = r.low.replace(',', '.').trim(); val high = r.high.replace(',', '.').trim()
                    val lo = if (low.isEmpty()) null else low.toDoubleOrNull() ?: throw IllegalArgumentException("$name : norme basse invalide.")
                    val hi = if (high.isEmpty()) null else high.toDoubleOrNull() ?: throw IllegalArgumentException("$name : norme haute invalide.")
                    if (lo != null && hi != null) require(lo <= hi) { "$name : la norme basse dépasse la norme haute." }
                    fun bound(x: Double) = buildJsonObject { put("value", x); if (unit.isNotEmpty()) put("unit", unit); Vocabulary.ucum(unit)?.let { put("system", "http://unitsofmeasure.org"); put("code", it) } }
                    if (lo != null || hi != null) putJsonArray("referenceRange") { add(buildJsonObject { lo?.let { put("low", bound(it)) }; hi?.let { put("high", bound(it)) } }) }
                }
                ResultKind.QUALITATIVE -> { require(r.value.isNotBlank()) { "$name : indiquez le résultat." }; putJsonObject("valueCodeableConcept") { put("text", r.value.trim()) } }
                ResultKind.TEXT -> { require(r.value.isNotBlank()) { "$name : indiquez le résultat." }; put("valueString", r.value.trim()) }
            }
            val flag = r.flag()
            if (flag.isNotEmpty()) {
                val display = Vocabulary.interpretations.find { it.code == flag }?.label ?: throw IllegalArgumentException("$name : interprétation inconnue.")
                // Computed from the range, not chosen: read back as such, so that a corrected value is flagged again.
                if (r.interpretation.isBlank()) putJsonArray("extension") { add(buildJsonObject { put("url", COMPUTED_FLAG_EXTENSION); put("valueBoolean", true) }) }
                putJsonArray("interpretation") { add(buildJsonObject { putJsonArray("coding") { add(buildJsonObject { put("system", INTERPRETATION); put("code", flag); put("display", display) }) }; put("text", display) }) }
            }
        }
    }

    /** Results of a report (contained observations) or the single result of a lab observation. */
    fun results(entry: Entry): List<ResultInput> {
        val r = entry.resource
        return when (r.text("resourceType")) {
            "DiagnosticReport" -> {
                val contained = r.array("contained").mapNotNull { it as? JsonObject }.filter { it.text("resourceType") == "Observation" }.associateBy { "#" + it.text("id") }
                val referenced = r.array("result").mapNotNull { (it as? JsonObject)?.text("reference") }.mapNotNull { contained[it] }
                referenced.ifEmpty { contained.values.toList() }.map { result(it, "") }
            }
            "Observation" -> if (entry.category == Category.LAB) listOf(result(r, entry.title)) else emptyList()
            else -> emptyList()
        }
    }
    fun result(o: JsonObject, fallbackName: String): ResultInput {
        val code = o.obj("code")
        val loinc = code.array("coding").mapNotNull { it as? JsonObject }.firstOrNull { it.text("system") == "http://loinc.org" }?.text("code").orEmpty()
        val name = code.text("text").ifBlank { code.array("coding").firstOrNull()?.jsonObject?.text("display").orEmpty() }.ifBlank { fallbackName }
        val range = o.array("referenceRange").firstOrNull() as? JsonObject
        val flag = o.array("interpretation").firstOrNull()?.jsonObject?.array("coding")?.firstOrNull()?.jsonObject?.text("code").orEmpty()
        val q = o["valueQuantity"] as? JsonObject
        val computed = o.array("extension").any { (it as? JsonObject)?.text("url") == COMPUTED_FLAG_EXTENSION }
        return when {
            q != null -> run {
                // A range in another unit than the value is converted when that needs nothing about the analyte; otherwise
                // it is left out (no inferred flag, no band): its numbers would be read in the value's unit.
                val bounds = listOf("low", "high").map { key -> range?.obj(key)?.let { bound(it, q) } }
                val (low, high) = if (bounds.all { it != null }) bounds.map { it.orEmpty() } else listOf("", "")
                ResultInput(name, decimal(q.text("value")), q.text("unit"), ResultKind.NUMBER, q.text("comparator"), low, high, flag, loinc)
            }.let { r ->
                // Marked as computed, or (stored before the mark) the very flag its range gives: not an explicit choice.
                if (computed || r.flag() == r.copy(interpretation = "").flag()) r.copy(interpretation = "") else r
            }
            "valueCodeableConcept" in o -> ResultInput(name, o.obj("valueCodeableConcept").let { c -> c.text("text").ifBlank { c.array("coding").firstOrNull()?.jsonObject?.text("display").orEmpty() } }, kind = ResultKind.QUALITATIVE, interpretation = flag, code = loinc)
            else -> ResultInput(name, o.text("valueString"), kind = ResultKind.TEXT, interpretation = flag, code = loinc)
        }
    }

    /**
     * A reference bound as text in the unit of the value [q]: as stored when it has no unit or the value's, converted by
     * [Units.convert] (written unit, then UCUM code) when it can be, null when it cannot.
     */
    private fun bound(b: JsonObject, q: JsonObject): String? {
        val text = b.text("value")
        val units = listOf(b.text("unit"), b.text("code")).filter { it.isNotBlank() }
        if (text.isEmpty() || units.isEmpty()) return decimal(text)
        val value = text.toDoubleOrNull() ?: return null
        val targets = listOf(q.text("unit"), q.text("code")).filter { it.isNotBlank() }
        val converted = units.firstNotNullOfOrNull { from -> targets.firstNotNullOfOrNull { to -> Units.convert(value, from, to) } } ?: return null
        return if (converted == value) decimal(text) else decimal(java.math.BigDecimal(converted).round(java.math.MathContext(6)).toPlainString())
    }

    /** A stored number written back the French way for editing: "13", "1,12" (not "13.0", "1.12"). */
    private fun decimal(text: String): String = text.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString()?.replace('.', ',') ?: text

    /** Category-specific fields read back from the FHIR resource, keyed like [Vocabulary.fields]. */
    fun details(entry: Entry): Map<String, String> {
        if (entry.category in Journal.categories) return Journal.details(entry)
        val r = entry.resource
        fun status(key: String) = r.obj(key).array("coding").firstOrNull()?.jsonObject?.text("code").orEmpty()
        val values = when (r.text("resourceType")) {
            "Encounter" -> mapOf("specialty" to r.obj("serviceType").text("text"), "setting" to r.obj("class").text("code"),
                "reason" to (r.array("reasonCode").firstOrNull() as? JsonObject)?.text("text").orEmpty(), Appointments.KEY to Appointments.read(r),
                Appointments.BOOKING to Appointments.booking(r).first, Appointments.DEADLINE to Appointments.booking(r).second,
                Appointments.REMINDER to Appointments.reminder(r))
            "DiagnosticReport" -> if (entry.category == Category.EXAM) mapOf("examType" to (r.array("category").firstOrNull() as? JsonObject)?.text("text").orEmpty().takeUnless { it == "Examen" }.orEmpty(),
                "conclusion" to r.text("conclusion")) else emptyMap()
            "MedicationStatement" -> {
                val dosage = r.array("dosage").firstOrNull() as? JsonObject
                mapOf("status" to r.text("status"), "dose" to dosage?.text("text").orEmpty(), "frequency" to dosage?.obj("timing")?.obj("code")?.text("text").orEmpty(),
                    "route" to dosage?.obj("route")?.text("text").orEmpty(), "endDate" to r.obj("effectivePeriod").text("end"),
                    "times" to foreignTimes(dosage?.obj("timing")?.obj("repeat")?.array("timeOfDay")),
                    "reminder" to r.array("extension").mapNotNull { it as? JsonObject }.firstOrNull { it.text("url") == REMINDER_EXTENSION }?.text("valueCode").orEmpty().takeIf { it == "on" || it == "named" }.orEmpty(),
                    Reminders.SINCE to r.array("extension").mapNotNull { it as? JsonObject }.firstOrNull { it.text("url") == REMINDER_SINCE_EXTENSION }?.text("valueDateTime").orEmpty())
            }
            // Legacy keys: the first line's dose and renewals and the names of the other lines (the form edits lines, see [Prescriptions]).
            "MedicationRequest" -> Prescriptions.lines(entry).let { lines -> mapOf("medications" to lines.drop(1).joinToString("\n") { it.medication },
                "posology" to lines.firstOrNull()?.dose.orEmpty(), "renewals" to (lines.firstOrNull()?.renewals?.takeIf { it > 0 }?.toString() ?: r.obj("dispenseRequest").text("numberOfRepeatsAllowed"))) }
            "AllergyIntolerance" -> mapOf("allergyType" to r.text("type"), "allergyCategory" to (r.array("category").firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty(),
                "reaction" to (r.array("reaction").firstOrNull() as? JsonObject)?.array("manifestation")?.firstOrNull()?.jsonObject?.text("text").orEmpty(),
                "criticality" to r.text("criticality"), "clinicalStatus" to status("clinicalStatus"), "verification" to status("verificationStatus"))
            "Immunization" -> mapOf("doseNumber" to (r.array("protocolApplied").firstOrNull() as? JsonObject)?.let { it.text("doseNumberString").ifBlank { it.text("doseNumberPositiveInt") } }.orEmpty(),
                "lot" to r.text("lotNumber"), "nextDose" to nextDose(r)?.toString().orEmpty())
            "FamilyMemberHistory" -> familyConditions(entry).firstOrNull().let { c ->
                mapOf("relationship" to status("relationship").takeIf { code -> Vocabulary.familyMembers.any { it.code == code } }.orEmpty().ifEmpty { "FAMMEMB" },
                    "onsetAge" to c?.onsetAge.orEmpty(), "deceased" to if (c?.deceased == true) "yes" else "no")
            }
            "Condition" -> mapOf("conditionKind" to Vocabulary.conditionKinds.find { it.label == (r.array("category").firstOrNull() as? JsonObject)?.text("text") }?.code.orEmpty(),
                "clinicalStatus" to status("clinicalStatus"), "endDate" to r.text("abatementDateTime")) + Pregnancy.details(r)
            else -> emptyMap()
        }
        return values.filterValues { it.isNotBlank() }
    }

    /** The other medications of a legacy prescription, written in [PRESCRIBED_EXTENSION] (no longer written; see [Prescriptions]). */
    fun prescribed(r: JsonObject): List<String> = r.array("extension").mapNotNull { it as? JsonObject }.filter { it.text("url") == PRESCRIBED_EXTENSION }.map { it.text("valueString") }.filter { it.isNotBlank() }
    /** Every medication a record names: the title of a treatment or an intake, and every line of a prescription. */
    fun medications(entry: Entry): List<String> = when (entry.category) {
        Category.TREATMENT, Category.INTAKE -> listOf(entry.title)
        Category.PRESCRIPTION -> Prescriptions.lines(entry).map { it.medication }
        else -> emptyList()
    }.filter { it.isNotBlank() }

    /** Readable "label : value" pairs of the details, in form order. */
    fun detailLines(entry: Entry): List<Pair<String, String>> {
        val values = details(entry)
        val lines = Vocabulary.fields(entry.category).filter { it.kind != FieldKind.HIDDEN }.mapNotNull { spec -> values[spec.key]?.let { spec.label to spec.display(it) } }
        // An imported family history may name several diseases: those after the first are listed, none is dropped.
        val others = if (entry.category == Category.FAMILY) familyConditions(entry).drop(1) else emptyList()
        return if (others.isEmpty()) lines else lines + ("Autres maladies" to others.joinToString("\n") { c ->
            listOfNotNull(c.name, c.onsetAge.takeIf { it.isNotEmpty() }?.let { if (it.toIntOrNull() != null) "à $it ans" else it }, "décès lié".takeIf { c.deceased }).joinToString(", ")
        })
    }

    /** One disease of a family history: its [name], the age at diagnosis as written (a bare number is in years) and whether the death is linked to it. */
    data class FamilyCondition(val name: String, val onsetAge: String, val deceased: Boolean)

    /** The diseases of a family history: one for an entry of the app, possibly several for an imported one. */
    fun familyConditions(entry: Entry): List<FamilyCondition> = entry.resource.array("condition").mapNotNull { it as? JsonObject }.mapIndexed { index, c ->
        // An age in years is a bare number; one in months, weeks or days (an imported file) keeps its unit, so that 6 months never reads as 6 years.
        val onset = c.obj("onsetAge")
        val age = (onset["value"] as? JsonPrimitive)?.doubleOrNull?.let { value ->
            val code = onset.text("code").ifBlank { onset.text("unit") }
            val unit = when (code) { "a", "ans", "an", "years", "year", "yr", "" -> null; "mo", "months", "month" -> "mois"; "wk", "weeks", "week" -> if (value > 1) "semaines" else "semaine"; "d", "days", "day" -> if (value > 1) "jours" else "jour"; else -> onset.text("unit").ifBlank { code } }
            if (unit == null) format(value) else "${format(value)} $unit"
        } ?: c.text("onsetString")
        val name = c.obj("code").let { code -> code.text("text").ifBlank { code.array("coding").firstOrNull()?.jsonObject?.text("display").orEmpty() } }
        FamilyCondition(name.ifBlank { if (index == 0) entry.title else "Maladie non précisée" }, age, (c["contributedToDeath"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    /** "< 0,5 mg/L", "Négatif"… */
    fun formatResult(r: ResultInput): String = when (r.kind) {
        ResultKind.NUMBER -> {
            val symbol = mapOf("<" to "<", "<=" to "≤", ">=" to "≥", ">" to ">")[r.comparator]?.let { "$it " }.orEmpty()
            "$symbol${r.number()?.let(::format) ?: r.value} ${r.unit}".trim()
        }
        else -> r.value
    }
    /** One printable line per result of a report: "Glycémie à jeun : 1,12 g/L (norme 0,7 – 1,05) · Élevé". */
    fun resultLines(results: List<ResultInput>): List<String> = results.map { r ->
        val range = formatRange(r).let { if (it.isEmpty()) "" else " (norme $it${if (r.unit.isBlank()) "" else " ${r.unit}"})" }
        val flag = r.flag().takeIf { r.abnormal() }?.let { f -> Vocabulary.interpretations.find { it.code == f }?.label }?.let { " · $it" }.orEmpty()
        "${r.name} : ${formatResult(r)}$range$flag"
    }
    /** "3,5 – 5,0" or "< 5,0", blank without a reference range. */
    fun formatRange(r: ResultInput): String {
        val lo = r.low.replace(',', '.').toDoubleOrNull(); val hi = r.high.replace(',', '.').toDoubleOrNull()
        return when { lo != null && hi != null -> "${format(lo)} – ${format(hi)}"; hi != null -> "< ${format(hi)}"; lo != null -> "> ${format(lo)}"; else -> "" }
    }

    /**
     * One line per result of a report, for the PDF summary where the compact "5 résultats" would hide them:
     * "  • Ferritine : 250 µg/L (norme 30 – 200 µg/L) · Élevé". Empty for anything but a report.
     */
    fun resultLines(entry: Entry): List<String> =
        if (entry.resource.text("resourceType") != "DiagnosticReport") emptyList() else resultLines(results(entry)).map { "  • $it" }

    /** The lines of a record in the PDF summary: its title and value, or its title then one line per result of a report. */
    fun summaryLines(entry: Entry): List<String> {
        val results = resultLines(entry)
        if (prescribed(entry)) return listOf(entry.title.trim()) + Prescriptions.lines(entry).map { "${it.medication} : ${Prescriptions.summary(it)}" }
        return if (results.isEmpty()) listOf("${entry.title} ${summary(entry)}".trim()) else listOf(entry.title.trim()) + results
    }

    /** A prescription whose medications are kept as lines (a PDF prescription has none). */
    private fun prescribed(entry: Entry): Boolean = entry.category == Category.PRESCRIPTION && entry.resource.text("resourceType") == "MedicationRequest"

    fun value(entry: Entry): Double? = (entry.resource.obj("valueQuantity")["value"] as? JsonPrimitive)?.doubleOrNull

    /** LOINC codes of the systolic and diastolic components of a blood pressure, in the order they are read. */
    private val PRESSURE_CODES = listOf("8480-6", "8462-4")

    /**
     * The quantities of an observation's components, in the order they are read: systolic then diastolic when both are
     * coded (an imported observation may list diastolic first), array order otherwise.
     */
    fun componentQuantities(entry: Entry): List<JsonObject> {
        val components = entry.resource.array("component").mapNotNull { it as? JsonObject }
        // A code of another system (present and not LOINC) is not a LOINC code, even when it reads the same.
        fun code(c: JsonObject) = c.obj("code").array("coding").mapNotNull { it as? JsonObject }
            .filter { it.text("system").let { s -> s.isEmpty() || s == "http://loinc.org" } }.map { it.text("code") }
        val pressure = PRESSURE_CODES.map { code -> components.find { code in code(it) } }
        val ordered = if (pressure.all { it != null }) pressure.filterNotNull() else components
        return ordered.mapNotNull { it["valueQuantity"] as? JsonObject }
    }
    fun unit(entry: Entry): String = entry.resource.obj("valueQuantity").text("unit")

    /** "120 / 80" and its unit for an observation made of two numeric components (a blood pressure); null otherwise. */
    fun pairValue(entry: Entry): Pair<String, String>? {
        val parts = componentQuantities(entry)
        val numbers = parts.mapNotNull { (it["value"] as? JsonPrimitive)?.doubleOrNull }
        if (parts.size != 2 || numbers.size != 2) return null
        return "${format(numbers[0])} / ${format(numbers[1])}" to parts.first().text("unit")
    }
    fun summary(entry: Entry): String {
        if (entry.category in Journal.categories) return Journal.summary(entry)
        if (entry.resource.text("resourceType") == "DiagnosticReport") {
            val results = results(entry)
            return when (results.size) { 0 -> ""; 1 -> formatResult(results.single()); else -> "${results.size} résultats" }
        }
        val value = value(entry)
        if (value != null) return "${format(value)} ${unit(entry)}".trim()
        pairValue(entry)?.let { (text, _) -> return "$text mmHg" }
        // An imported observation may hold a text or a coded value instead of a number.
        val r = entry.resource
        val coded = r.obj("valueCodeableConcept")
        return r.text("valueString").trim().ifEmpty { coded.text("text").ifBlank { coded.array("coding").firstOrNull()?.jsonObject?.text("display").orEmpty() }.trim() }
    }
    fun format(value: Double): String = java.math.BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

    /** Text searched by the record search: title, notes, professional, details and result names. */
    fun searchText(entry: Entry): String = (listOf(entry.title, entry.notes, entry.practitioner, entry.sourceLabel) + detailLines(entry).map { it.second } +
        // A meal or a diaper has no field in the vocabulary: its summary is what the form noted (« beige », « molles », rule 59).
        listOfNotNull(BabyLog.summary(entry).takeIf { entry.category in BabyLog.categories }) + results(entry).map { it.name } + (if (prescribed(entry)) Prescriptions.lines(entry).flatMap { listOf(it.medication, Prescriptions.summary(it)) } else emptyList())).joinToString(" ")
}
