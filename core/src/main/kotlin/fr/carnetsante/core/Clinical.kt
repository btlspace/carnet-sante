package fr.carnetsante.core

import kotlinx.serialization.json.*

data class Measure(val type: String, val label: String, val code: String, val unit: String, val ucum: String, val max: Double)
val measures = listOf(
    Measure("Weight", "Poids", "29463-7", "kg", "kg", 1000.0), Measure("Height", "Taille", "8302-2", "cm", "cm", 300.0),
    Measure("BloodPressure", "Tension artérielle", "85354-9", "mmHg", "mm[Hg]", 300.0),
    Measure("HeartRate", "Fréquence cardiaque", "8867-4", "bpm", "/min", 400.0),
    Measure("BloodGlucose", "Glycémie", "2339-0", "mg/dL", "mg/dL", 1500.0),
    Measure("OxygenSaturation", "SpO₂", "2708-6", "%", "%", 100.0),
    Measure("BodyTemperature", "Température corporelle", "8310-5", "°C", "Cel", 60.0),
    Measure("Steps", "Pas", "55423-8", "pas", "{steps}", 1000000.0),
    Measure("SleepSession", "Sommeil", "93832-4", "min", "min", 1440.0),
    Measure("ExerciseSession", "Séance d’activité", "73985-4", "min", "min", 1440.0)
)
data class ClinicalInput(val category: Category, val title: String, val date: String, val notes: String = "", val practitioner: String = "", val measure: String = "Weight", val value: String = "", val secondValue: String = "", val unit: String = "", val referenceLow: String = "", val referenceHigh: String = "")

object Clinical {
    fun revise(prior: Entry, input: ClinicalInput): Entry {
        require(prior.source == Source.MANUAL) { "Une donnée importée conserve sa source ; créez une nouvelle saisie pour la corriger." }
        val document = prior.resource.text("resourceType") == "DocumentReference"
        var revised = create(prior.profileId, if (document) input.copy(category = Category.DOCUMENT) else input, prior.id)
        if (document) revised = revised.copy(category = prior.category, resource = JsonObject(revised.resource + ("type" to buildJsonObject { put("text", prior.category.label) })))
        require(prior.publishedVersion == 0L || revised.healthType == prior.healthType) {
            "Une mesure déjà publiée conserve son type. Créez une autre saisie et supprimez explicitement l'ancienne mesure si nécessaire."
        }
        return revised.copy(version = prior.version + 1, publishedId = prior.publishedId, publishedVersion = prior.publishedVersion, attachmentIds = prior.attachmentIds, attachmentReferences = prior.attachmentReferences)
    }
    fun create(profileId: String, input: ClinicalInput, id: String = newId()): Entry {
        require(input.title.isNotBlank()) { "Indiquez un titre." }
        require(validDate(input.date)) { "Date attendue : AAAA, AAAA-MM, AAAA-MM-JJ ou date et heure avec fuseau." }
        val m = measures.single { it.type == input.measure }
        fun number(value: String): Double = value.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw IllegalArgumentException("Valeur numérique attendue.")
        fun quantity(v: Double, unit: String, ucum: String? = null) = buildJsonObject {
            put("value", v); if (unit.isNotEmpty()) put("unit", unit)
            if (ucum != null) { put("system", "http://unitsofmeasure.org"); put("code", ucum) }
        }
        val type = when (input.category) {
            Category.MEASURE, Category.LAB, Category.ACTIVITY -> "Observation"
            Category.TREATMENT -> "MedicationStatement"; Category.PRESCRIPTION -> "MedicationRequest"
            Category.ALLERGY -> "AllergyIntolerance"; Category.VACCINE -> "Immunization"
            Category.CONDITION -> "Condition"; Category.CONSULTATION -> "Encounter"; Category.EXAM -> "Procedure"
            Category.DOCUMENT -> "DocumentReference"; Category.OTHER -> "Basic"
        }
        val resource = buildJsonObject {
            put("resourceType", type); put("id", id)
            val patientField = if (type in setOf("AllergyIntolerance", "Immunization")) "patient" else "subject"
            putJsonObject(patientField) { put("reference", "Patient/$profileId") }
            val concept = buildJsonObject { put("text", input.title.trim()) }
            when (type) {
                "Observation" -> {
                    put("status", "final"); put("effectiveDateTime", input.date)
                    val measured = input.category != Category.LAB
                    put("code", if (measured) coding("http://loinc.org", m.code, m.label) else concept)
                    putJsonArray("category") { add(coding("http://terminology.hl7.org/CodeSystem/observation-category", if (input.category == Category.LAB) "laboratory" else if (input.category == Category.ACTIVITY) "activity" else "vital-signs")) }
                    val v = number(input.value)
                    if (measured) require(v >= 0 && v <= m.max && (m.type == "Steps" || v > 0)) { "Valeur hors des limites de saisie." }
                    if (measured && m.type == "Steps") require(v % 1 == 0.0) { "Le nombre de pas doit être entier." }
                    if (measured && m.type in setOf("Steps", "SleepSession", "ExerciseSession")) {
                        val duration = if (m.type == "Steps") number(input.secondValue) else v
                        require(duration > 0 && duration <= 1440) { "Indiquez une durée entre 0 et 1440 minutes." }
                        val start = runCatching { java.time.OffsetDateTime.parse(input.date) }.getOrElse { throw IllegalArgumentException("L'activité nécessite une heure avec fuseau.") }
                        put("effectivePeriod", buildJsonObject { put("start", start.toString()); put("end", start.plusSeconds((duration * 60).toLong()).toString()) })
                        // A choice element has only one value in FHIR.
                    }
                    if (measured && m.type == "BloodPressure") {
                        val d = number(input.secondValue); require(d > 0 && d <= v) { "Vérifiez les valeurs systolique et diastolique." }
                        putJsonArray("component") {
                            listOf("8480-6" to v, "8462-4" to d).forEach { (code, value) -> add(buildJsonObject { put("code", coding("http://loinc.org", code)); put("valueQuantity", quantity(value, m.unit, m.ucum)) }) }
                        }
                    } else put("valueQuantity", if (measured) quantity(v, m.unit, m.ucum) else quantity(v, input.unit))
                    if (input.referenceLow.isNotBlank() || input.referenceHigh.isNotBlank()) putJsonArray("referenceRange") {
                        add(buildJsonObject {
                            if (input.referenceLow.isNotBlank()) put("low", quantity(number(input.referenceLow), input.unit))
                            if (input.referenceHigh.isNotBlank()) put("high", quantity(number(input.referenceHigh), input.unit))
                        })
                    }
                }
                "MedicationStatement" -> { put("status", "active"); put("medicationCodeableConcept", concept); putJsonObject("effectivePeriod") { put("start", input.date) } }
                "MedicationRequest" -> { put("status", "active"); put("intent", "proposal"); put("medicationCodeableConcept", concept); put("authoredOn", input.date) }
                "AllergyIntolerance" -> {
                    put("code", concept); put("onsetDateTime", input.date)
                    put("clinicalStatus", coding("http://terminology.hl7.org/CodeSystem/allergyintolerance-clinical", "active"))
                    put("verificationStatus", coding("http://terminology.hl7.org/CodeSystem/allergyintolerance-verification", "unconfirmed"))
                }
                "Immunization" -> { put("status", "completed"); put("vaccineCode", concept); put("occurrenceDateTime", input.date); put("primarySource", false) }
                "Condition" -> {
                    put("code", concept); put("onsetDateTime", input.date)
                    put("clinicalStatus", coding("http://terminology.hl7.org/CodeSystem/condition-clinical", "active"))
                    put("verificationStatus", coding("http://terminology.hl7.org/CodeSystem/condition-ver-status", "unconfirmed"))
                }
                "Encounter" -> {
                    put("status", "finished"); putJsonObject("class") { put("system", "http://terminology.hl7.org/CodeSystem/v3-ActCode"); put("code", "AMB") }
                    putJsonArray("type") { add(concept) }; putJsonObject("period") { put("start", input.date) }
                }
                "Procedure" -> { put("status", "completed"); put("code", concept); put("performedDateTime", input.date) }
                "DocumentReference" -> { put("status", "current"); put("description", input.title); put("type", concept) }
                else -> put("code", concept)
            }
            if (input.notes.isNotBlank() && type !in setOf("DocumentReference", "Encounter", "Basic")) putJsonArray("note") { add(buildJsonObject { put("text", input.notes) }) }
        }
        val normalized = if ("effectivePeriod" in resource) JsonObject(resource - "effectiveDateTime") else resource
        return Entry(id, profileId, input.category, input.title.trim(), input.date, input.notes, input.practitioner, resource = normalized, healthType = if (input.category in setOf(Category.MEASURE, Category.ACTIVITY)) m.type else "")
    }
    fun value(entry: Entry): Double? = (entry.resource.obj("valueQuantity")["value"] as? JsonPrimitive)?.doubleOrNull
    fun unit(entry: Entry): String = entry.resource.obj("valueQuantity").text("unit")
    fun summary(entry: Entry): String {
        val value = value(entry)
        if (value != null) return "${format(value)} ${unit(entry)}".trim()
        val parts = entry.resource.array("component").mapNotNull { (it as? JsonObject)?.obj("valueQuantity")?.get("value")?.jsonPrimitive?.doubleOrNull }
        return if (parts.size == 2) "${format(parts[0])} / ${format(parts[1])} mmHg" else ""
    }
    fun format(value: Double) = if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(java.util.Locale.FRANCE, value)
}
