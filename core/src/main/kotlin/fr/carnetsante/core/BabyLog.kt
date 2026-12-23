package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Baby tracking (mockup page « Suivi bébé », rule 40): meals and diapers, one journal entry per event, so that two parents
 * noting on two phones never edit the same record.
 *
 * - A meal is an `Observation` coded `feeding` in the journal code system, dated by its `effectivePeriod`: a breastfeeding
 *   (side, minutes on each breast), a bottle of breast milk, or a bottle of something else (formula, water, other).
 *   The volume drunk is the `valueQuantity` in mL; the rest are components.
 * - A diaper is an `Observation` coded `diaper`, dated by its `effectiveDateTime`, with what it held (pee, stool, both,
 *   dry), the amount of pee, and the colour, consistency and amount of the stool.
 *
 * Nothing here judges a number: the statistics are facts, never compared with a norm (rule 40). The only flag is the one
 * the French child health booklet itself asks for: stool of one of its three pale colours (cards 1 to 3 of its colour
 * scale, HAS 2024 guidelines on biliary atresia) raises an « À surveiller » alert until someone marks it seen.
 */
object BabyLog {
    const val FEEDING = "feeding"
    const val DIAPER = "diaper"
    /** Local extension on a diaper: when its pale-stool alert was marked seen (`valueDateTime`). */
    const val SEEN_EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/pale-stool-seen"
    val categories: Set<Category> = setOf(Category.FEEDING, Category.DIAPER)

    // Keys of [ClinicalInput.details] and of [details].
    const val KIND = "kind"; const val SIDE = "side"; const val LEFT = "left"; const val RIGHT = "right"; const val END = "end"
    const val MILK = "milk"; const val MILK_NAME = "milkName"; const val VOLUME = "volume"; const val PREPARED = "prepared"
    const val SEEN = "seen"; const val CONTENT = "content"; const val PEE = "pee"; const val COLOR = "color"; const val CONSISTENCY = "consistency"; const val STOOL_AMOUNT = "stoolAmount"

    val feedingKinds = listOf(Option("breast", "Tétée"), Option("bottle-breast-milk", "Biberon de lait maternel"), Option("bottle-other", "Biberon autre"))
    val sides = listOf(Option("left", "Gauche"), Option("right", "Droit"), Option("both", "Les deux"))
    val milks = listOf(Option("formula", "Lait infantile"), Option("water", "Eau"), Option("other", "Autre"))
    val diaperContents = listOf(Option("pee", "Pipi"), Option("stool", "Selles"), Option("both", "Les deux"), Option("dry", "Sèche"))
    val amounts = listOf(Option("little", "Un peu"), Option("normal", "Normale"), Option("lot", "Beaucoup"))
    /** Stool colours: the usual ones, then the three pale ones of the booklet's colour scale, always named in words. */
    val colors = listOf(
        Option("mustard", "Jaune moutarde"), Option("golden", "Jaune d'or"), Option("green", "Vert"), Option("brown", "Marron"),
        Option("orange", "Orangé"), Option("black", "Noir"), Option("red", "Rouge, sang"),
        Option("pale-yellow", "Jaune pâle"), Option("beige", "Beige"), Option("white-grey", "Blanc, gris mastic"),
    )
    val paleColors: Set<String> = setOf("pale-yellow", "beige", "white-grey")
    val consistencies = listOf(
        Option("liquid", "Liquide"), Option("soft", "Molle"), Option("seedy", "Grumeleuse"), Option("pasty", "Pâteuse"),
        Option("formed", "Moulée"), Option("hard", "Dure"),
    )
    /** The sentence shown under the colours and in the alert, quoting the booklet; never a diagnosis. */
    const val PALE_NOTICE = "Le carnet de santé demande de signaler des selles décolorées à un médecin."
    /** Longest breastfeeding a form accepts, and the point where a forgotten timer stops by itself. */
    const val MAX_FEED_MINUTES = 180
    const val MAX_VOLUME_ML = 1000

    private val OPTION_LISTS = mapOf(KIND to feedingKinds, SIDE to sides, MILK to milks, CONTENT to diaperContents, PEE to amounts,
        STOOL_AMOUNT to amounts, COLOR to colors, CONSISTENCY to consistencies)

    data class Feeding(
        val kind: String, val start: OffsetDateTime, val end: OffsetDateTime?, val side: String?, val leftMinutes: Int?, val rightMinutes: Int?,
        val milk: String?, val milkName: String, val volumeMl: Int?, val preparedMl: Int?,
    ) {
        val breast: Boolean get() = kind == "breast"
        val breastMinutes: Int get() = (leftMinutes ?: 0) + (rightMinutes ?: 0)
        /** A bottle noted with an end time (timed, or Début and Fin under « Plus tôt »): its minutes. Null otherwise. */
        val bottleMinutes: Int? get() = if (breast) null else end?.let { Duration.between(start, it).toMinutes().toInt() }
        /** What is left in the bottle, when the prepared volume was noted. */
        val leftoverMl: Int? get() = if (preparedMl != null && volumeMl != null) (preparedMl - volumeMl).coerceAtLeast(0) else null
        /** Breasts used: the noted side, else those with minutes. */
        val usedSides: Set<String> get() = when (side) {
            "left" -> setOf("left"); "right" -> setOf("right"); "both" -> setOf("left", "right")
            else -> buildSet { if ((leftMinutes ?: 0) > 0) add("left"); if ((rightMinutes ?: 0) > 0) add("right") }
        }
    }

    data class Diaper(
        val at: OffsetDateTime, val content: String, val pee: String?, val color: String?, val consistency: String?, val stoolAmount: String?,
        val seen: OffsetDateTime?,
    ) {
        val hasPee: Boolean get() = content == "pee" || content == "both"
        val hasStool: Boolean get() = content == "stool" || content == "both"
        val pale: Boolean get() = hasStool && color in paleColors
    }

    fun label(list: List<Option>, code: String?): String = list.find { it.code == code }?.label.orEmpty()

    /** Title of a new entry, from its details: « Tétée », « Biberon de lait maternel », « Biberon · Lait 1er âge », « Couche ». */
    fun title(category: Category, details: Map<String, String>): String = when (category) {
        Category.FEEDING -> when (details[KIND]) {
            "breast" -> "Tétée"
            "bottle-breast-milk" -> "Biberon de lait maternel"
            else -> details[MILK_NAME]?.trim()?.takeIf { it.isNotEmpty() }?.let { "Biberon · $it" } ?: "Biberon · ${label(milks, details[MILK].orEmpty().ifEmpty { "formula" }).lowercase()}"
        }
        else -> "Couche"
    }

    fun create(profileId: String, input: ClinicalInput, id: String): Entry {
        require(input.category in categories)
        val at = runCatching { OffsetDateTime.parse(input.date.trim()) }.getOrNull()
        require(at != null) { "Indiquez l'heure." }
        fun detail(key: String) = input.details[key]?.trim().orEmpty()
        require(input.details.keys.all { it in OPTION_LISTS || it in setOf(LEFT, RIGHT, END, MILK_NAME, VOLUME, PREPARED, SEEN) }) { "Champ inconnu." }
        fun choice(key: String, required: Boolean = false): String? {
            val v = detail(key)
            if (v.isEmpty()) { require(!required) { requiredMessage(key) }; return null }
            require(OPTION_LISTS.getValue(key).any { it.code == v }) { "Valeur inconnue." }
            return v
        }
        fun whole(key: String, label: String, max: Int, min: Int = 0): Int? {
            val v = detail(key).removeSuffix("min").removeSuffix("mL").trim()
            if (v.isEmpty()) return null
            val n = v.toIntOrNull()
            require(n != null && n in min..max) { "$label : nombre de $min à $max." }
            return n
        }
        return if (input.category == Category.FEEDING) createFeeding(profileId, input, id, at, ::detail, ::choice, ::whole)
        else createDiaper(profileId, input, id, at, ::choice, ::detail)
    }

    private fun requiredMessage(key: String) = when (key) {
        KIND -> "Choisissez le type de repas."
        SIDE -> "Choisissez le sein."
        CONTENT -> "Choisissez ce que contenait la couche."
        else -> "Champ obligatoire."
    }

    private fun createFeeding(
        profileId: String, input: ClinicalInput, id: String, at: OffsetDateTime,
        detail: (String) -> String, choice: (String, Boolean) -> String?, whole: (String, String, Int, Int) -> Int?,
    ): Entry {
        val kind = choice(KIND, true)!!
        val breast = kind == "breast"
        val left = if (breast) whole(LEFT, "Gauche", MAX_FEED_MINUTES, 0) else null
        val right = if (breast) whole(RIGHT, "Droit", MAX_FEED_MINUTES, 0) else null
        val side = if (breast) choice(SIDE, false) ?: when {
            (left ?: 0) > 0 && (right ?: 0) > 0 -> "both"; (left ?: 0) > 0 -> "left"; (right ?: 0) > 0 -> "right"; else -> null
        } else null
        require(!breast || side != null) { requiredMessage(SIDE) }
        val end = detail(END).takeIf { it.isNotEmpty() }?.let { s ->
            val e = runCatching { OffsetDateTime.parse(s) }.getOrNull()
            require(e != null && !e.isBefore(at) && Duration.between(at, e).toMinutes() <= MAX_FEED_MINUTES * 2) { "Heure de fin invalide." }
            e
        }
        val milk = if (kind == "bottle-other") choice(MILK, false) ?: "formula" else null
        val milkName = if (kind == "bottle-other") detail(MILK_NAME) else ""
        val volume = if (!breast) whole(VOLUME, "Volume bu", MAX_VOLUME_ML, 1) else null
        require(breast || volume != null) { "Indiquez le volume bu." }
        val prepared = if (!breast) whole(PREPARED, "Volume préparé", MAX_VOLUME_ML, 1) else null
        require(prepared == null || volume == null || prepared >= volume) { "Le volume préparé est plus petit que le volume bu." }
        val start = fhirDateTime(at)
        val resource = buildJsonObject {
            put("resourceType", "Observation"); put("id", id)
            putJsonObject("subject") { put("reference", "Patient/$profileId") }
            put("status", "final")
            put("code", coding(Journal.SYSTEM, FEEDING, "Repas"))
            putJsonObject("effectivePeriod") { put("start", start); if (end != null) put("end", fhirDateTime(end)) }
            if (volume != null) put("valueQuantity", ml(volume))
            putJsonArray("component") {
                add(concept("feeding-kind", "Type de repas", kind, label(feedingKinds, kind)))
                if (side != null) add(concept("breast-side", "Sein", side, label(sides, side)))
                if (left != null) add(minutes("breast-left", "Sein gauche", left))
                if (right != null) add(minutes("breast-right", "Sein droit", right))
                if (milk != null) add(concept("milk", "Contenu", milk, label(milks, milk)))
                if (milkName.isNotEmpty()) add(buildJsonObject { put("code", coding(Journal.SYSTEM, "milk-name", "Nom du lait")); put("valueString", milkName) })
                if (prepared != null) add(buildJsonObject { put("code", coding(Journal.SYSTEM, "volume-prepared", "Volume préparé")); put("valueQuantity", ml(prepared)) })
            }
            if (input.notes.isNotBlank()) putJsonArray("note") { add(buildJsonObject { put("text", input.notes) }) }
        }
        val title = input.title.trim().ifEmpty { title(Category.FEEDING, mapOf(KIND to kind, MILK to milk.orEmpty(), MILK_NAME to milkName)) }
        return Entry(id, profileId, Category.FEEDING, title, start, input.notes, input.practitioner, resource = resource)
    }

    private fun createDiaper(profileId: String, input: ClinicalInput, id: String, at: OffsetDateTime, choice: (String, Boolean) -> String?, detail: (String) -> String): Entry {
        val content = choice(CONTENT, true)!!
        val pee = if (content == "pee" || content == "both") choice(PEE, false) else null
        val stool = content == "stool" || content == "both"
        val color = if (stool) choice(COLOR, false) else null
        val consistency = if (stool) choice(CONSISTENCY, false) else null
        val amount = if (stool) choice(STOOL_AMOUNT, false) else null
        val date = fhirDateTime(at)
        // An edited diaper keeps its « C'est vu » while its stool stays pale.
        val seen = detail(SEEN).takeIf { it.isNotEmpty() && color in paleColors }?.let { s -> parse(s)?.let(::fhirDateTime) ?: throw IllegalArgumentException("Date invalide.") }
        val resource = buildJsonObject {
            put("resourceType", "Observation"); put("id", id)
            if (seen != null) putJsonArray("extension") { add(buildJsonObject { put("url", SEEN_EXTENSION); put("valueDateTime", seen) }) }
            putJsonObject("subject") { put("reference", "Patient/$profileId") }
            put("status", "final")
            put("code", coding(Journal.SYSTEM, DIAPER, "Couche"))
            put("effectiveDateTime", date)
            putJsonArray("component") {
                add(concept("diaper-content", "Contenu", content, label(diaperContents, content)))
                if (pee != null) add(concept("urine-amount", "Pipi", pee, label(amounts, pee)))
                if (color != null) add(concept("stool-color", "Couleur des selles", color, label(colors, color)))
                if (consistency != null) add(concept("stool-consistency", "Consistance", consistency, label(consistencies, consistency)))
                if (amount != null) add(concept("stool-amount", "Quantité de selles", amount, label(amounts, amount)))
            }
            if (input.notes.isNotBlank()) putJsonArray("note") { add(buildJsonObject { put("text", input.notes) }) }
        }
        return Entry(id, profileId, Category.DIAPER, input.title.trim().ifEmpty { "Couche" }, date, input.notes, input.practitioner, resource = resource)
    }

    private fun ml(n: Int) = buildJsonObject { put("value", n); put("unit", "mL"); put("system", "http://unitsofmeasure.org"); put("code", "mL") }
    private fun minutes(code: String, display: String, n: Int) = buildJsonObject {
        put("code", coding(Journal.SYSTEM, code, display))
        putJsonObject("valueQuantity") { put("value", n); put("unit", "min"); put("system", "http://unitsofmeasure.org"); put("code", "min") }
    }
    private fun concept(code: String, display: String, value: String, valueDisplay: String) = buildJsonObject {
        put("code", coding(Journal.SYSTEM, code, display))
        put("valueCodeableConcept", coding(Journal.SYSTEM, value, valueDisplay))
    }

    private fun components(r: JsonObject): Map<String, JsonObject> = r.array("component").mapNotNull { it as? JsonObject }.mapNotNull { c ->
        val code = c.obj("code").array("coding").mapNotNull { it as? JsonObject }.firstOrNull { it.text("system") == Journal.SYSTEM }?.text("code")
        if (code.isNullOrEmpty()) null else code to c
    }.toMap()
    private fun JsonObject.conceptCode(): String? = obj("valueCodeableConcept").array("coding").mapNotNull { it as? JsonObject }.firstOrNull { it.text("system") == Journal.SYSTEM }?.text("code")?.ifEmpty { null }
    private fun JsonObject.quantity(): Int? = (obj("valueQuantity")["value"] as? JsonPrimitive)?.doubleOrNull?.let { Math.round(it).toInt() }
    private fun parse(s: String): OffsetDateTime? = runCatching { OffsetDateTime.parse(s) }.getOrNull()

    fun feeding(entry: Entry): Feeding? {
        val r = entry.resource
        if (Journal.code(r) != FEEDING) return null
        val start = parse(r.obj("effectivePeriod").text("start").ifEmpty { r.text("effectiveDateTime") }) ?: return null
        val c = components(r)
        val kind = c["feeding-kind"]?.conceptCode()?.takeIf { k -> feedingKinds.any { it.code == k } } ?: return null
        return Feeding(
            kind, start, parse(r.obj("effectivePeriod").text("end")), c["breast-side"]?.conceptCode(), c["breast-left"]?.quantity(), c["breast-right"]?.quantity(),
            c["milk"]?.conceptCode(), c["milk-name"]?.text("valueString").orEmpty(), r.quantity(), c["volume-prepared"]?.quantity(),
        )
    }

    fun diaper(entry: Entry): Diaper? {
        val r = entry.resource
        if (Journal.code(r) != DIAPER) return null
        val at = parse(r.text("effectiveDateTime")) ?: return null
        val c = components(r)
        val content = c["diaper-content"]?.conceptCode()?.takeIf { k -> diaperContents.any { it.code == k } } ?: return null
        val seen = r.array("extension").mapNotNull { it as? JsonObject }.firstOrNull { it.text("url") == SEEN_EXTENSION }?.text("valueDateTime")?.let(::parse)
        return Diaper(at, content, c["urine-amount"]?.conceptCode(), c["stool-color"]?.conceptCode(), c["stool-consistency"]?.conceptCode(), c["stool-amount"]?.conceptCode(), seen)
    }

    /** The form fields of an entry, to edit it ([ClinicalInput.details] keys). */
    fun details(entry: Entry): Map<String, String> {
        feeding(entry)?.let { f ->
            return mapOf(KIND to f.kind, SIDE to f.side.orEmpty(), LEFT to (f.leftMinutes?.toString() ?: ""), RIGHT to (f.rightMinutes?.toString() ?: ""),
                END to (f.end?.let(::fhirDateTime) ?: ""), MILK to f.milk.orEmpty(), MILK_NAME to f.milkName, VOLUME to (f.volumeMl?.toString() ?: ""),
                PREPARED to (f.preparedMl?.toString() ?: "")).filterValues { it.isNotEmpty() }
        }
        diaper(entry)?.let { d ->
            return mapOf(CONTENT to d.content, PEE to d.pee.orEmpty(), COLOR to d.color.orEmpty(), CONSISTENCY to d.consistency.orEmpty(),
                STOOL_AMOUNT to d.stoolAmount.orEmpty(), SEEN to (d.seen?.let(::fhirDateTime) ?: "")).filterValues { it.isNotEmpty() }
        }
        return emptyMap()
    }

    /**
     * One line under the title, everything the form noted (rule 59): « Gauche 10 min, droit 8 min », « 120 mL », « Pipi · beaucoup »,
     * « Pipi et selles · jaune moutarde, molles, beaucoup · pipi : un peu ».
     */
    fun summary(entry: Entry): String {
        feeding(entry)?.let { f ->
            return if (f.breast) {
                val parts = listOfNotNull(f.leftMinutes?.let { "gauche $it min" }, f.rightMinutes?.let { "droit $it min" })
                if (parts.isEmpty()) "Sein ${label(sides, f.side).lowercase()}" else parts.joinToString(", ").replaceFirstChar { it.uppercase() }
            } else listOfNotNull(f.volumeMl?.let { "$it mL" }, f.leftoverMl?.takeIf { it > 0 }?.let { "reste $it mL" }).joinToString(" · ")
        }
        diaper(entry)?.let { d ->
            val what = when (d.content) { "pee" -> "Pipi"; "stool" -> "Selles"; "both" -> "Pipi et selles"; else -> "Sèche" }
            val stool = if (d.hasStool) listOf(label(colors, d.color).lowercase(), consistencyAdjective(d.consistency), stoolAmountWords(d.stoolAmount))
                .filter { it.isNotEmpty() }.joinToString(", ") else ""
            val pee = label(amounts, d.pee).lowercase().takeIf { d.hasPee && it.isNotEmpty() }?.let { if (d.hasStool) "pipi : $it" else it }.orEmpty()
            return listOf(what, stool, pee).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        return ""
    }
    /** A stool's amount after its colour and consistency: « un peu », « quantité normale » (a bare « normale » would read as its look), « beaucoup ». */
    fun stoolAmountWords(code: String?): String = when (code) { "little" -> "un peu"; "normal" -> "quantité normale"; "lot" -> "beaucoup"; else -> "" }
    /** « liquides », « molles »…: a consistency after the stool's colour. */
    fun consistencyAdjective(code: String?): String = when (code) {
        "liquid" -> "liquides"; "soft" -> "molles"; "seedy" -> "grumeleuses"; "pasty" -> "pâteuses"; "formed" -> "moulées"; "hard" -> "dures"; else -> ""
    }

    private fun own(snapshot: Snapshot, profileId: String, category: Category) =
        snapshot.entries.filter { it.active && it.profileId == profileId && it.category == category }

    fun feedings(snapshot: Snapshot, profileId: String): List<Pair<Entry, Feeding>> =
        own(snapshot, profileId, Category.FEEDING).mapNotNull { e -> feeding(e)?.let { e to it } }.sortedBy { it.second.start.toInstant() }
    fun diapers(snapshot: Snapshot, profileId: String): List<Pair<Entry, Diaper>> =
        own(snapshot, profileId, Category.DIAPER).mapNotNull { e -> diaper(e)?.let { e to it } }.sortedBy { it.second.at.toInstant() }

    /**
     * The breast to offer next: the other one when the last breastfeeding used a single breast, the last one used when it
     * used both (it was the one not finished). Null without any breastfeeding that names a side.
     */
    fun breastToOffer(snapshot: Snapshot, profileId: String): String? {
        val last = feedings(snapshot, profileId).lastOrNull { it.second.breast && it.second.usedSides.isNotEmpty() }?.second ?: return null
        val used = last.usedSides
        if (used.size == 1) return if ("left" in used) "right" else "left"
        // Both used: the last one is the one with the noted order; without an order, the one with fewer minutes.
        return when {
            (last.leftMinutes ?: 0) < (last.rightMinutes ?: 0) -> "left"
            (last.rightMinutes ?: 0) < (last.leftMinutes ?: 0) -> "right"
            else -> last.side?.takeIf { it != "both" } ?: "left"
        }
    }

    /**
     * The volumes of the last bottles of that content ([kind], and [milk] for « bottle-other »), most recent first, without
     * repeats, at most [max]: the « Volumes récents » of the meal form, offered in one touch.
     */
    fun recentVolumes(snapshot: Snapshot, profileId: String, kind: String, milk: String?, max: Int = 4): List<Int> =
        feedings(snapshot, profileId).asReversed().asSequence().map { it.second }
            .filter { it.kind == kind && (kind != "bottle-other" || (it.milk ?: "formula") == (milk ?: "formula")) }
            .mapNotNull { it.volumeMl }.distinct().take(max).toList()

    /** The name of the milk of the last bottle of [milk], « Lait 1er âge », or "" : the form fills it in again. */
    fun lastMilkName(snapshot: Snapshot, profileId: String, milk: String): String =
        feedings(snapshot, profileId).lastOrNull { it.second.kind == "bottle-other" && (it.second.milk ?: "formula") == milk && it.second.milkName.isNotBlank() }?.second?.milkName.orEmpty()

    /**
     * The content of the last bottle of a profile, as the form's tiles name it: « breast-milk » or the milk of a
     * « bottle-other » (« formula », « water », « other »); null before any bottle. A new bottle starts on it.
     */
    fun lastBottleContent(snapshot: Snapshot, profileId: String): String? =
        feedings(snapshot, profileId).lastOrNull { !it.second.breast }?.second?.let { if (it.kind == "bottle-breast-milk") "breast-milk" else it.milk ?: "formula" }

    /** The last meal and the last diaper of a profile, for Accueil. */
    fun lastFeeding(snapshot: Snapshot, profileId: String): Pair<Entry, Feeding>? = feedings(snapshot, profileId).lastOrNull()
    fun lastDiaper(snapshot: Snapshot, profileId: String): Pair<Entry, Diaper>? = diapers(snapshot, profileId).lastOrNull()

    /** Diapers whose pale stool has not been marked seen: each raises the « À surveiller » alert, newest first. */
    fun paleAlerts(snapshot: Snapshot, profileId: String): List<Pair<Entry, Diaper>> =
        diapers(snapshot, profileId).filter { it.second.pale && it.second.seen == null }.reversed()

    /** [entry] with its pale-stool alert marked seen at [at]. */
    fun markSeen(entry: Entry, at: OffsetDateTime): Entry {
        val r = entry.resource
        val extensions = r.array("extension").filterNot { (it as? JsonObject)?.text("url") == SEEN_EXTENSION } +
            buildJsonObject { put("url", SEEN_EXTENSION); put("valueDateTime", fhirDateTime(at)) }
        val resource = JsonObject(buildMap { put("resourceType", r["resourceType"]!!); put("id", r["id"] ?: JsonPrimitive(entry.id)); put("extension", JsonArray(extensions)); r.forEach { (k, v) -> if (k !in setOf("resourceType", "id", "extension")) put(k, v) } })
        return entry.copy(resource = resource, version = entry.version + 1)
    }

    /**
     * Whether a profile shows the baby tracking: the switch of its Profil page when it was set, else on for a person under
     * one year old, or one who already has a meal or a diaper. Never for an animal.
     */
    fun enabled(snapshot: Snapshot, profile: Profile, today: LocalDate): Boolean {
        if (profile.animal) return false
        profile.babyTracking?.let { return it }
        if (snapshot.entries.any { it.profileId == profile.id && it.active && it.category in categories }) return true
        return ageInMonths(profile, today)?.let { it < 12 } ?: false
    }
    /** Whether the Profil page offers the switch: a person under three, or one whose tracking is on. */
    fun offered(snapshot: Snapshot, profile: Profile, today: LocalDate): Boolean =
        !profile.animal && ((ageInMonths(profile, today)?.let { it < 36 } ?: false) || enabled(snapshot, profile, today))
    fun ageInMonths(profile: Profile, today: LocalDate): Long? =
        runCatching { LocalDate.parse(profile.birthDate) }.getOrNull()?.takeIf { !it.isAfter(today) }?.let { ChronoUnit.MONTHS.between(it, today) }
}

/** Meals of one day, by local date of their start. */
data class FeedingDay(
    val date: LocalDate, val breast: Int, val bottleBreastMilk: Int, val bottleOther: Int, val volumeMl: Int, val leftMinutes: Int, val rightMinutes: Int,
) {
    val count: Int get() = breast + bottleBreastMilk + bottleOther
    val breastMinutes: Int get() = leftMinutes + rightMinutes
}
/** Diapers of one day. */
data class DiaperDay(val date: LocalDate, val peeOnly: Int, val withStool: Int, val dry: Int) {
    val count: Int get() = peeOnly + withStool + dry
}
/** Averages over the days of a period that have at least one meal (or diaper); null when none has. */
data class FeedingSummary(
    val days: Int, val perDay: Double, val breastPerDay: Double, val bottlesPerDay: Double, val volumePerDay: Double,
    val breastMinutesPerDay: Double, val leftShare: Double?, val meanIntervalMinutes: Long?, val longestIntervalMinutes: Long?,
)
data class DiaperSummary(val days: Int, val perDay: Double, val peePerDay: Double, val stoolPerDay: Double, val stools: Int, val colors: List<Pair<String, Int>>)
/** One event of the day timeline: minutes from midnight, duration in minutes (0 for a bottle or a diaper). */
data class TimelineMark(val startMinute: Int, val minutes: Int, val kind: String)

/** The longest stretch between the starts of two meals of a period. */
data class FeedingGap(val from: OffsetDateTime, val to: OffsetDateTime) {
    val minutes: Long get() = Duration.between(from, to).toMinutes()
}
/** One event on the « heure par heure » grid: minutes from midnight, and what it was (breast or bottle; pee, stool or dry). */
data class DayMark(val minute: Int, val kind: String)

/** The periods of the statistics: a day, a week from Monday to Sunday, or a calendar month, around an [anchor] day. */
enum class StatsPeriod(val label: String) {
    DAY("Jour"), WEEK("Semaine"), MONTH("Mois");
    fun first(anchor: LocalDate): LocalDate = when (this) { DAY -> anchor; WEEK -> anchor.minusDays(anchor.dayOfWeek.value - 1L); MONTH -> anchor.withDayOfMonth(1) }
    fun last(anchor: LocalDate): LocalDate = when (this) { DAY -> anchor; WEEK -> first(anchor).plusDays(6); MONTH -> anchor.withDayOfMonth(anchor.lengthOfMonth()) }
    /** The anchor of the period before ([step] -1) or after (+1). */
    fun shift(anchor: LocalDate, step: Int): LocalDate = when (this) { DAY -> anchor.plusDays(step.toLong()); WEEK -> anchor.plusWeeks(step.toLong()); MONTH -> anchor.plusMonths(step.toLong()) }
}

/** Day, week and month statistics of meals and diapers (mockup boards « Suivi › Repas » and « Suivi › Couches »). */
object BabyStats {
    private fun day(t: OffsetDateTime, zone: ZoneId): LocalDate = t.atZoneSameInstant(zone).toLocalDate()
    private fun minute(t: OffsetDateTime, zone: ZoneId): Int = t.atZoneSameInstant(zone).let { it.hour * 60 + it.minute }
    private fun within(d: LocalDate, from: LocalDate, to: LocalDate) = !d.isBefore(from) && !d.isAfter(to)

    /** The longest stretch between two meal starts of the period (the one [FeedingSummary.longestIntervalMinutes] measures), the first one on a tie. */
    fun longestGap(feedings: List<BabyLog.Feeding>, from: LocalDate, to: LocalDate, zone: ZoneId): FeedingGap? =
        feedings.filter { within(day(it.start, zone), from, to) }.sortedBy { it.start.toInstant() }
            .zipWithNext { a, b -> FeedingGap(a.start, b.start) }.filter { it.minutes > 0 }
            .fold(null as FeedingGap?) { best, g -> if (best == null || g.minutes > best.minutes) g else best }

    /** Bottle volume of the period by milk, in this order: breast milk, formula, water, other; only those drunk. */
    fun volumes(feedings: List<BabyLog.Feeding>, from: LocalDate, to: LocalDate, zone: ZoneId): List<Pair<String, Int>> {
        val bottles = feedings.filter { !it.breast && within(day(it.start, zone), from, to) }
        fun milk(f: BabyLog.Feeding) = if (f.kind == "bottle-breast-milk") "breast-milk" else f.milk ?: "formula"
        return listOf("breast-milk", "formula", "water", "other").map { code -> code to bottles.filter { milk(it) == code }.sumOf { it.volumeMl ?: 0 } }.filter { it.second > 0 }
    }

    /** The meals of [date] on the grid: « breast » or « bottle », by start time. */
    fun mealMarks(feedings: List<BabyLog.Feeding>, date: LocalDate, zone: ZoneId): List<DayMark> =
        feedings.filter { day(it.start, zone) == date }.map { DayMark(minute(it.start, zone), if (it.breast) "breast" else "bottle") }.sortedBy { it.minute }

    /** The diapers of [date] on the grid: « stool » when there were stools, else « pee », or « dry ». */
    fun diaperMarks(diapers: List<BabyLog.Diaper>, date: LocalDate, zone: ZoneId): List<DayMark> =
        diapers.filter { day(it.at, zone) == date }.map { DayMark(minute(it.at, zone), when { it.hasStool -> "stool"; it.hasPee -> "pee"; else -> "dry" }) }.sortedBy { it.minute }

    fun feedingDays(feedings: List<BabyLog.Feeding>, from: LocalDate, to: LocalDate, zone: ZoneId): List<FeedingDay> {
        val byDay = feedings.groupBy { day(it.start, zone) }
        return generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map { d ->
            val list = byDay[d].orEmpty()
            FeedingDay(d, list.count { it.kind == "breast" }, list.count { it.kind == "bottle-breast-milk" }, list.count { it.kind == "bottle-other" },
                list.sumOf { it.volumeMl ?: 0 }, list.sumOf { it.leftMinutes ?: 0 }, list.sumOf { it.rightMinutes ?: 0 })
        }.toList()
    }

    fun diaperDays(diapers: List<BabyLog.Diaper>, from: LocalDate, to: LocalDate, zone: ZoneId): List<DiaperDay> {
        val byDay = diapers.groupBy { day(it.at, zone) }
        return generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map { d ->
            val list = byDay[d].orEmpty()
            DiaperDay(d, list.count { it.content == "pee" }, list.count { it.hasStool }, list.count { it.content == "dry" })
        }.toList()
    }

    fun feedingSummary(feedings: List<BabyLog.Feeding>, from: LocalDate, to: LocalDate, zone: ZoneId): FeedingSummary? {
        val days = feedingDays(feedings, from, to, zone).filter { it.count > 0 }
        if (days.isEmpty()) return null
        val n = days.size.toDouble()
        val left = days.sumOf { it.leftMinutes }; val right = days.sumOf { it.rightMinutes }
        val inPeriod = feedings.filter { day(it.start, zone).let { d -> !d.isBefore(from) && !d.isAfter(to) } }.sortedBy { it.start.toInstant() }
        val gaps = inPeriod.zipWithNext { a, b -> Duration.between(a.start, b.start).toMinutes() }.filter { it > 0 }
        return FeedingSummary(
            days.size, days.sumOf { it.count } / n, days.sumOf { it.breast } / n, days.sumOf { it.bottleBreastMilk + it.bottleOther } / n,
            days.sumOf { it.volumeMl } / n, (left + right) / n, if (left + right > 0) left.toDouble() / (left + right) else null,
            gaps.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it) }, gaps.maxOrNull(),
        )
    }

    fun diaperSummary(diapers: List<BabyLog.Diaper>, from: LocalDate, to: LocalDate, zone: ZoneId): DiaperSummary? {
        val days = diaperDays(diapers, from, to, zone).filter { it.count > 0 }
        if (days.isEmpty()) return null
        val n = days.size.toDouble()
        val inPeriod = diapers.filter { day(it.at, zone).let { d -> !d.isBefore(from) && !d.isAfter(to) } }
        val colors = inPeriod.filter { it.hasStool }.mapNotNull { it.color }.groupingBy { it }.eachCount().toList()
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { c -> BabyLog.colors.indexOfFirst { it.code == c.first } })
        return DiaperSummary(days.size, days.sumOf { it.count } / n, inPeriod.count { it.hasPee } / n, inPeriod.count { it.hasStool } / n,
            inPeriod.count { it.hasStool }, colors)
    }

    /** Meals of [date] on a 24-hour line; a breastfeeding without end lasts its noted minutes. */
    fun timeline(feedings: List<BabyLog.Feeding>, date: LocalDate, zone: ZoneId): List<TimelineMark> =
        feedings.filter { day(it.start, zone) == date }.map { f ->
            val local: ZonedDateTime = f.start.atZoneSameInstant(zone)
            val minutes = if (f.breast) (f.end?.let { Duration.between(f.start, it).toMinutes().toInt() } ?: f.breastMinutes) else 0
            TimelineMark(local.hour * 60 + local.minute, minutes.coerceAtMost(24 * 60 - (local.hour * 60 + local.minute)), f.kind)
        }.sortedBy { it.startMinute }
}

/**
 * A running meal timer: a breastfeeding, or a bottle when [side] is [BOTTLE] (its time is counted in [leftMs]; it never
 * switches). It lives outside the vault (rule 27 spirit: the notification and the app share it while the vault may be
 * locked), holds no name, and becomes a meal entry on « Terminer ». One timer at a time (rule 40). Times are epoch milliseconds.
 */
data class NursingTimer(val startedAt: Long, val side: String, val leftMs: Long = 0, val rightMs: Long = 0, val runningSince: Long? = startedAt) {
    init { require(side == "left" || side == "right" || side == BOTTLE) }
    val paused: Boolean get() = runningSince == null
    /** A bottle being timed, not a breastfeeding. */
    val bottle: Boolean get() = side == BOTTLE
    private val limitMs: Long get() = BabyLog.MAX_FEED_MINUTES * 60_000L
    /** Counted time stops at [BabyLog.MAX_FEED_MINUTES] in all: a forgotten timer does not keep growing. */
    private fun settled(now: Long): NursingTimer {
        val since = runningSince ?: return this
        val d = (now - since).coerceAtLeast(0).coerceAtMost((limitMs - leftMs - rightMs).coerceAtLeast(0))
        return if (side == "right") copy(rightMs = rightMs + d, runningSince = now) else copy(leftMs = leftMs + d, runningSince = now)
    }
    /**
     * When the breastfeeding ended, for a timer finished at [now]: the moment it reached the limit if it ran that long, and never
     * more than twice the limit after its start (a timer left paused for hours), so the meal stays valid.
     */
    fun endedAt(now: Long): Long {
        val since = runningSince
        val reached = if (since != null && leftMs + rightMs + (now - since) > limitMs) since + (limitMs - leftMs - rightMs).coerceAtLeast(0) else now
        return reached.coerceIn(startedAt, startedAt + 2 * limitMs)
    }
    fun left(now: Long): Long = settled(now).leftMs
    fun right(now: Long): Long = settled(now).rightMs
    fun total(now: Long): Long = settled(now).let { it.leftMs + it.rightMs }
    /** Moves to the other breast; a paused timer starts again. A bottle has no other side: unchanged. */
    fun switch(now: Long): NursingTimer = if (bottle) this else settled(now).copy(side = if (side == "left") "right" else "left", runningSince = now)
    fun pause(now: Long): NursingTimer = settled(now).copy(runningSince = null)
    fun resume(now: Long): NursingTimer = if (paused) copy(runningSince = now) else this
    /** A forgotten timer: running for longer than [BabyLog.MAX_FEED_MINUTES] in all. */
    fun expired(now: Long): Boolean = total(now) >= BabyLog.MAX_FEED_MINUTES * 60_000L
    /** The meal form fields at [now]: minutes rounded to the nearest, a breast under 30 s left out. */
    fun details(now: Long, zone: ZoneId): Map<String, String> {
        require(!bottle) { "A bottle is finished with bottleDetails." }
        val s = settled(now)
        fun min(ms: Long) = Math.round(ms / 60_000.0).toInt()
        val l = min(s.leftMs); val r = min(s.rightMs)
        // Under 30 s on every breast: keep the breast the timer is on rather than defaulting to the left one.
        val side = when { l > 0 && r > 0 -> "both"; r > 0 -> "right"; l > 0 -> "left"; else -> s.side }
        val end = java.time.Instant.ofEpochMilli(endedAt(now)).atZone(zone).toOffsetDateTime()
        return buildMap {
            put(BabyLog.KIND, "breast"); put(BabyLog.SIDE, side)
            if (l > 0 || side == "left") put(BabyLog.LEFT, l.toString())
            if (r > 0 || side == "right") put(BabyLog.RIGHT, r.toString())
            put(BabyLog.END, fhirDateTime(end.withNano(0)))
        }
    }
    /**
     * The meal form fields of a timed bottle finished at [now]: what it holds ([content], one of the form's tiles: « breast-milk »,
     * « formula », « water », « other ») and its end; the volume drunk is noted in the form.
     */
    fun bottleDetails(now: Long, zone: ZoneId, content: String): Map<String, String> {
        require(bottle) { "A breastfeeding is finished with details." }
        val end = java.time.Instant.ofEpochMilli(endedAt(now)).atZone(zone).toOffsetDateTime()
        return buildMap {
            if (content == "breast-milk") put(BabyLog.KIND, "bottle-breast-milk")
            else { put(BabyLog.KIND, "bottle-other"); put(BabyLog.MILK, content.takeIf { c -> BabyLog.milks.any { it.code == c } } ?: "formula") }
            put(BabyLog.END, fhirDateTime(end.withNano(0)))
        }
    }
    fun start(zone: ZoneId): String = fhirDateTime(java.time.Instant.ofEpochMilli(startedAt).atZone(zone).toOffsetDateTime().withNano(0))
    /** « left|1700000000000|0|0|1700000000000 »: stored as a plain preference string. */
    fun encode(): String = listOf(side, startedAt, leftMs, rightMs, runningSince ?: "").joinToString("|")
    companion object {
        const val BOTTLE = "bottle"
        fun begin(side: String, now: Long) = NursingTimer(now, side, runningSince = now)
        fun decode(text: String): NursingTimer? = runCatching {
            val p = text.split('|')
            require(p.size == 5)
            NursingTimer(p[1].toLong(), p[0], p[2].toLong(), p[3].toLong(), p[4].ifEmpty { null }?.toLong())
        }.getOrNull()
    }
}
