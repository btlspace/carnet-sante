package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.OffsetDateTime

/** Journal notes (mood, sleep quality) stored as survey Observations coded in a local code system. */
object Journal {
    const val SYSTEM = "https://carnet.invalid/fhir/CodeSystem/journal"
    private const val OBSERVATION_CATEGORY = "http://terminology.hl7.org/CodeSystem/observation-category"
    val categories: Set<Category> = setOf(Category.MOOD, Category.SLEEP)

    fun create(profileId: String, input: ClinicalInput, id: String): Entry {
        require(input.category in categories)
        if (input.category == Category.SLEEP) return createSleep(profileId, input, id)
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

    /** A sleep note is dated on the wake-up day only (no time), unlike a mood note. */
    private fun createSleep(profileId: String, input: ClinicalInput, id: String): Entry {
        val day = input.date.trim()
        require(day.length == 10 && runCatching { LocalDate.parse(day) }.isSuccess) { "Indiquez la date du réveil." }
        val level = input.value.trim().toIntOrNull()
        require(level != null && Vocabulary.sleepQualities.any { it.code == "$level" }) { "Choisissez la qualité de la nuit." }
        val resource = buildJsonObject {
            put("resourceType", "Observation"); put("id", id)
            putJsonObject("subject") { put("reference", "Patient/$profileId") }
            put("status", "final")
            putJsonArray("category") { add(coding(OBSERVATION_CATEGORY, "survey")) }
            put("code", coding(SYSTEM, "sleep-quality", "Qualité du sommeil"))
            put("effectiveDateTime", day)
            put("valueInteger", level)
            if (input.notes.isNotBlank()) putJsonArray("note") { add(buildJsonObject { put("text", input.notes) }) }
        }
        return Entry(id, profileId, Category.SLEEP, input.title.trim(), day, input.notes, input.practitioner, resource = resource)
    }

    /** Code of the journal observation ("mood"), or null for any other resource. */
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
    fun details(entry: Entry): Map<String, String> = factors(entry).mapValues { it.value.toString() }
    fun summary(entry: Entry): String = (if (entry.category == Category.SLEEP) Vocabulary.sleepQualities else Vocabulary.moodLevels).find { it.code == level(entry)?.toString() }?.label.orEmpty()
}
