package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlin.math.floor

@Serializable enum class DirectoryKind(val label: String, val plural: String) {
    PRACTITIONER("Soignant", "Soignants"), ORGANIZATION("Établissement", "Établissements"), MEDICATION("Médicament", "Médicaments")
}

/** A count of the pills left ([refill] false) or a new box added to the stock ([refill] true), at [date] (date-time with offset). */
@Serializable data class StockEvent(val id: String = newId(), val date: String, val quantity: Double, val refill: Boolean = false)

/**
 * The details of a directory card. A card exists as soon as its name is written in a record: this item only stores what
 * was added to it. Records are matched by name ([Directory.key] of [name] or of one of its [aliases], kept on a rename or a
 * merge), so no record is rewritten. Practitioners and facilities are shared by the family ([profileId] empty);
 * a medication belongs to one profile, whose intakes count down its stock.
 */
@Serializable data class DirectoryItem(
    val id: String = newId(), val kind: DirectoryKind, val name: String, val profileId: String = "",
    val aliases: List<String> = emptyList(),
    val specialty: String = "", val phone: String = "", val email: String = "", val address: String = "",
    /** Practitioner: name of the facility where they work, matched like a record. */
    val organization: String = "",
    /** Facility: one of [Directory.organizationTypes]. */
    val organizationType: String = "",
    /** Medication: one of [Directory.forms] (comprimé, gélule…), the unit of the stock. */
    val form: String = "",
    val notes: String = "", val alertDays: Int = Directory.DEFAULT_ALERT_DAYS, val stock: List<StockEvent> = emptyList(),
)

/** A card of the directory: its name, the stored details if any, and the records that name it. */
data class DirectoryCard(val kind: DirectoryKind, val name: String, val item: DirectoryItem?, val entries: List<Entry>, val profileId: String = "") {
    val key: String get() = item?.id ?: "${kind.name}:${profileId}:${Directory.key(name)}"
}

/**
 * What is left of a medication: [remaining] units since the last count of [counted], with [perDay] units planned per day
 * by its current treatments (null when unknown), [daysLeft] the whole days this covers, and [unmeasured] intakes since the
 * count whose dose is not a number of units, which are not counted down.
 */
data class StockStatus(val remaining: Double, val counted: String, val perDay: Double?, val daysLeft: Int?, val unmeasured: Int, val low: Boolean)

object Directory {
    const val DEFAULT_ALERT_DAYS = 7
    val organizationTypes = listOf("Hôpital", "Clinique", "Cabinet médical", "Centre de santé", "Laboratoire", "Imagerie médicale", "Pharmacie", "Autre").map { Option(it, it) }
    val forms = listOf(Option("comprimé", "Comprimés"), Option("gélule", "Gélules"), Option("sachet", "Sachets"), Option("dose", "Doses"),
        Option("bouffée", "Bouffées"), Option("ml", "Millilitres"), Option("goutte", "Gouttes"), Option("patch", "Patchs"), Option("ampoule", "Ampoules"))
    private val titles = Regex("^(dr|docteur|doctoresse|pr|professeur|mme|madame|m|monsieur|mr)\\s+")
    private val facilityWords = Regex("\\b(laboratoire|labo|biologie|clinique|polyclinique|hopital|chu|chr|ch|centre|cabinet|pharmacie|imagerie|radiologie|maison de sante|institut|ehpad|urgences|service)\\b")

    /** Matching key of a name: case, accents, punctuation and a title (Dr, Docteur, Pr…) do not count. */
    fun key(name: String): String = Vocabulary.key(name).replace(titles, "").trim()
    fun keys(item: DirectoryItem): Set<String> = (listOf(item.name) + item.aliases).map(::key).filter { it.isNotEmpty() }.toSet()

    /** Kind of a name only written in records: a facility when it says so or when a laboratory is asked, a practitioner otherwise. */
    fun guessKind(name: String, categories: Collection<Category>): DirectoryKind {
        val k = Vocabulary.key(name)
        return when {
            titles.containsMatchIn(k) -> DirectoryKind.PRACTITIONER
            facilityWords.containsMatchIn(k) -> DirectoryKind.ORGANIZATION
            Category.LAB in categories && categories.all { it == Category.LAB || it == Category.EXAM } -> DirectoryKind.ORGANIZATION
            else -> DirectoryKind.PRACTITIONER
        }
    }

    /** The names a record gives in the group: its practitioner, or its medications (see [Clinical.medications]). */
    private fun named(entry: Entry, medication: Boolean): List<String> =
        if (medication) Clinical.medications(entry) else listOf(entry.practitioner).filter { it.isNotBlank() }

    /**
     * Cards of [kind]: stored items and names written in records, each once. Practitioners and facilities come from all
     * profiles; medications from [profileId]'s records only. Most used first, then by name.
     */
    fun cards(snapshot: Snapshot, kind: DirectoryKind, profileId: String): List<DirectoryCard> {
        val medication = kind == DirectoryKind.MEDICATION
        val stored = snapshot.directory.filter { if (medication) it.kind == kind && it.profileId == profileId else it.kind != DirectoryKind.MEDICATION }
        val owners = stored.flatMap { item -> keys(item).map { it to item } }.toMap()
        val byItem = mutableMapOf<String, MutableList<Entry>>(); val loose = linkedMapOf<String, MutableList<Pair<Entry, String>>>()
        snapshot.entries.filter { !medication || it.profileId == profileId }.forEach { e ->
            named(e, medication).forEach { name ->
                val k = key(name)
                if (k.isNotEmpty()) {
                    val item = owners[k]
                    if (item != null) byItem.getOrPut(item.id) { mutableListOf() }.let { if (e !in it) it += e } else loose.getOrPut(k) { mutableListOf() } += e to name.trim()
                }
            }
        }
        // A prescription joins the card of the medication it names, but alone it makes no card: its title may name
        // something else (« Kinésithérapie », « Ordonnance du 12/11 »).
        if (medication) loose.entries.removeIf { (_, list) -> list.all { it.first.category == Category.PRESCRIPTION } }
        val fromItems = stored.filter { it.kind == kind }.map { DirectoryCard(kind, it.name, it, sorted(byItem[it.id].orEmpty()), it.profileId) }
        val fromRecords = loose.values.mapNotNull { list ->
            // The spelling used most often, the most recent one on a tie; a medication as its treatments and intakes spell it.
            val naming = list.filterNot { it.first.category == Category.PRESCRIPTION }.ifEmpty { list }
            val name = naming.sortedWith(compareByDescending<Pair<Entry, String>> { it.first.date }.thenBy { it.first.id }).groupingBy { it.second }.eachCount().maxBy { it.value }.key
            val entries = list.map { it.first }.distinctBy { it.id }
            val k = if (medication) kind else guessKind(name, entries.map { it.category }.toSet())
            if (k == kind) DirectoryCard(kind, name, null, sorted(entries), if (medication) profileId else "") else null
        }
        return (fromItems + fromRecords).sortedWith(compareByDescending<DirectoryCard> { it.entries.size }.thenBy { Vocabulary.key(it.name) })
    }
    private fun sorted(entries: List<Entry>) = entries.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })

    /** The card a name refers to, if one exists (stored or written in a record). */
    fun find(snapshot: Snapshot, kind: DirectoryKind, profileId: String, name: String): DirectoryCard? {
        val k = key(name); if (k.isEmpty()) return null
        val kinds = if (kind == DirectoryKind.MEDICATION) listOf(kind) else listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION)
        return kinds.flatMap { cards(snapshot, it, profileId) }.firstOrNull { c -> key(c.name) == k || (c.item != null && k in keys(c.item)) }
    }
    /** The card of a record's practitioner or facility. */
    fun practitionerOf(snapshot: Snapshot, entry: Entry): DirectoryCard? = entry.practitioner.takeIf { it.isNotBlank() }?.let { find(snapshot, DirectoryKind.PRACTITIONER, entry.profileId, it) }
    /** The card of a treatment's or an intake's medication. */
    fun medicationOf(snapshot: Snapshot, entry: Entry): DirectoryCard? = medicationsOf(snapshot, entry).firstOrNull()
    /** The cards of every medication a record names: one for a treatment or an intake, one per line of a prescription. */
    fun medicationsOf(snapshot: Snapshot, entry: Entry): List<DirectoryCard> =
        Clinical.medications(entry).mapNotNull { find(snapshot, DirectoryKind.MEDICATION, entry.profileId, it) }.distinctBy { it.key }

    /** Names offered while typing a practitioner or a facility: every card, most used first. */
    fun practitionerNames(snapshot: Snapshot): List<String> =
        (cards(snapshot, DirectoryKind.PRACTITIONER, "") + cards(snapshot, DirectoryKind.ORGANIZATION, "")).sortedByDescending { it.entries.size }.map { it.name }
    /** Medication names offered to [profileId]. */
    fun medicationNames(snapshot: Snapshot, profileId: String): List<String> = cards(snapshot, DirectoryKind.MEDICATION, profileId).map { it.name }

    /**
     * Stores [item] (new, or replacing the stored item of the same id). A new name keeps the former one as an alias, so the
     * records written with it stay on the card. Refused when another card of the group already answers to one of its names.
     */
    fun save(snapshot: Snapshot, item: DirectoryItem, formerName: String = ""): Snapshot {
        val prior = snapshot.directory.find { it.id == item.id }
        val former = listOfNotNull(prior?.name, formerName.takeIf { it.isNotBlank() })
        val aliases = (item.aliases + former).filter { key(it).isNotEmpty() && key(it) != key(item.name) }.distinctBy(::key)
        val next = clean(item.copy(aliases = aliases))
        return snapshot.copy(directory = snapshot.directory.filterNot { it.id == item.id } + next).validate()
    }
    /** Removes the stored details of a card. Records keep their text, so a name still written in one stays listed. */
    fun delete(snapshot: Snapshot, id: String): Snapshot = snapshot.copy(directory = snapshot.directory.filterNot { it.id == id }).validate()
    /**
     * Merges the card [from] into [into]: [into] answers to the names of both, keeps its details and takes those it lacks,
     * and the stock counts of both. The stored item of [from], if any, is removed.
     */
    fun merge(snapshot: Snapshot, from: DirectoryCard, into: DirectoryItem): Snapshot {
        val other = from.item
        fun pick(a: String, b: String?) = a.ifBlank { b.orEmpty() }
        val merged = into.copy(
            aliases = (into.aliases + from.name + other?.aliases.orEmpty()).filter { key(it) != key(into.name) }.distinctBy(::key),
            specialty = pick(into.specialty, other?.specialty), phone = pick(into.phone, other?.phone), email = pick(into.email, other?.email),
            address = pick(into.address, other?.address), organization = pick(into.organization, other?.organization),
            organizationType = pick(into.organizationType, other?.organizationType), form = pick(into.form, other?.form),
            notes = listOf(into.notes, other?.notes.orEmpty()).filter { it.isNotBlank() }.distinct().joinToString("\n"),
            stock = (into.stock + other?.stock.orEmpty()).distinctBy { it.id },
        )
        return snapshot.copy(directory = snapshot.directory.filterNot { it.id == into.id || it.id == other?.id } + merged).validate()
    }
    private fun clean(item: DirectoryItem) = item.copy(
        name = item.name.trim(), specialty = item.specialty.trim(), phone = item.phone.trim(), email = item.email.trim(), address = item.address.trim(),
        organization = item.organization.trim(), organizationType = item.organizationType.trim(), form = item.form.trim(), notes = item.notes.trim(),
        profileId = if (item.kind == DirectoryKind.MEDICATION) item.profileId else "",
    )

    /** Checks of [Snapshot.validate] for the directory. */
    fun validate(snapshot: Snapshot) {
        val patients = snapshot.profiles.map { it.id }.toSet()
        snapshot.directory.forEach { item ->
            require(item.name.isNotBlank()) { "Indiquez un nom." }
            require(if (item.kind == DirectoryKind.MEDICATION) item.profileId in patients else item.profileId.isEmpty()) { "Profil introuvable." }
            require(item.alertDays in 0..365) { "Alerte : entre 0 et 365 jours." }
            require(item.stock.all { it.quantity.isFinite() && it.quantity >= 0 && it.quantity <= 100000 && runCatching { OffsetDateTime.parse(it.date) }.isSuccess }) { "Stock invalide." }
            require(item.email.isEmpty() || item.email.matches(Regex("[^@\\s]+@[^@\\s]+"))) { "Adresse e-mail invalide." }
        }
        // One card per name in a group: practitioners and facilities together, each profile's medications.
        snapshot.directory.groupBy { if (it.kind == DirectoryKind.MEDICATION) it.profileId else "" }.values.forEach { group ->
            val names = group.flatMap { keys(it) }
            val clash = names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.firstOrNull()
            require(clash == null) { "Une fiche porte déjà ce nom : ${group.first { clash in keys(it) }.name}." }
        }
    }

    // ---- Stock ----

    private val massUnits = setOf("mg", "g", "µg", "μg", "mcg", "ug", "ui", "u", "kg", "ng")
    /**
     * Units of stock taken by a dose: "1 comprimé" → 1, "2" → 2, "1/2 comprimé" or "½" → 0.5, "0,5" → 0.5. Null when the dose
     * is not a single number of units: blank, a range ("1 à 2"), or a mass ("500 mg"), which says nothing of the count.
     */
    fun units(dose: String): Double? {
        val text = dose.replace("½", " 1/2").trim().replace(Regex("\\s+"), " ")
        val fraction = Regex("^(?:(\\d+) )?(\\d+) ?/ ?(\\d+)(?: (.*))?$").find(text)
        val (value, rest) = if (fraction != null) {
            val (whole, n, d, unit) = fraction.destructured
            val den = d.toDouble(); if (den == 0.0) return null
            ((whole.toDoubleOrNull() ?: 0.0) + n.toDouble() / den) to unit
        } else {
            val number = Regex("^(\\d+(?:[.,]\\d+)?) ?(.*)$").find(text) ?: return null
            number.groupValues[1].replace(',', '.').toDouble() to number.groupValues[2]
        }
        if (rest.any { it.isDigit() }) return null
        val words = Vocabulary.key(rest).split(' ').filter { it.isNotEmpty() }
        if (words.firstOrNull() in massUnits || words.any { it == "a" || it == "ou" }) return null
        return value
    }

    /** Units taken per day by the current treatments of a medication card, when their times and dose are known. */
    fun perDay(card: DirectoryCard): Double? {
        val doses = card.entries.filter { it.category == Category.TREATMENT && it.active }.mapNotNull { t ->
            val d = Clinical.details(t)
            if (d["status"] != "active") return@mapNotNull null
            val times = d["times"].orEmpty().split(",").count { it.isNotBlank() }
            val units = units(d["dose"].orEmpty())
            if (times == 0 || units == null) null else times * units
        }
        return doses.takeIf { it.isNotEmpty() }?.sum()
    }

    /**
     * The stock of a medication card on [today]: the last count, plus the boxes added since, minus the units of the intakes
     * marked taken since. Null when the stock was never counted.
     */
    fun stock(card: DirectoryCard, today: LocalDate): StockStatus? {
        val item = card.item ?: return null
        val events = item.stock.mapNotNull { e -> runCatching { OffsetDateTime.parse(e.date).toInstant() }.getOrNull()?.let { it to e } }.sortedBy { it.first }
        val (countedAt, count) = events.lastOrNull { !it.second.refill } ?: return null
        val added = events.filter { it.second.refill && it.first >= countedAt }.sumOf { it.second.quantity }
        val intakes = card.entries.filter { e ->
            e.category == Category.INTAKE && Journal.details(e)["intakeStatus"] == "completed" &&
                runCatching { OffsetDateTime.parse(e.date).toInstant() }.getOrNull()?.let { it >= countedAt } == true
        }
        val taken = intakes.mapNotNull { units(Journal.details(it)["dose"].orEmpty()) }.sum()
        val unmeasured = intakes.count { units(Journal.details(it)["dose"].orEmpty()) == null }
        val remaining = (count.quantity + added - taken).coerceAtLeast(0.0)
        val perDay = perDay(card)
        val days = perDay?.takeIf { it > 0 }?.let { floor(remaining / it).toInt() }
        val low = remaining <= 0.0 || (days != null && days <= item.alertDays)
        return StockStatus(remaining, count.date, perDay, days, unmeasured, low)
    }

    /**
     * The days on which a medication should raise its alert: the day its stock covers only [DirectoryItem.alertDays] more
     * days, for each counted medication of every profile whose daily use is known and which is not low yet. Days only,
     * no names: they are written outside the vault.
     */
    fun alertDays(snapshot: Snapshot, today: LocalDate): List<LocalDate> = snapshot.profiles.flatMap { p ->
        cards(snapshot, DirectoryKind.MEDICATION, p.id).mapNotNull { card ->
            val s = stock(card, today) ?: return@mapNotNull null
            val days = s.daysLeft ?: return@mapNotNull null
            if (s.low) null else today.plusDays((days - card.item!!.alertDays).toLong())
        }
    }.distinct().sorted()

    /** "18 comprimés", "0,5 gélule", "12" (no form). */
    fun quantity(value: Double, form: String): String {
        val n = Clinical.format(value)
        if (form.isBlank()) return n
        val plural = value >= 2 && !form.endsWith("s") && form != "ml"
        return "$n ${form}${if (plural) "s" else ""}"
    }

    // ---- FHIR ----

    /**
     * The FHIR resource of a practitioner or a facility card, for the export: name, telecom, address and, for a
     * practitioner, the specialty as a qualification. Null for a medication (its stock stays in the application).
     */
    fun resource(item: DirectoryItem): JsonObject? {
        if (item.kind == DirectoryKind.MEDICATION) return null
        val type = if (item.kind == DirectoryKind.PRACTITIONER) "Practitioner" else "Organization"
        return buildJsonObject {
            put("resourceType", type); put("id", item.id); put("active", true)
            if (type == "Practitioner") putJsonArray("name") { add(buildJsonObject { put("text", item.name) }) } else put("name", item.name)
            if (type == "Organization" && item.aliases.isNotEmpty()) putJsonArray("alias") { item.aliases.forEach { add(it) } }
            if (type == "Organization" && item.organizationType.isNotBlank()) putJsonArray("type") { add(buildJsonObject { put("text", item.organizationType) }) }
            if (item.phone.isNotBlank() || item.email.isNotBlank()) putJsonArray("telecom") {
                if (item.phone.isNotBlank()) add(buildJsonObject { put("system", "phone"); put("value", item.phone) })
                if (item.email.isNotBlank()) add(buildJsonObject { put("system", "email"); put("value", item.email) })
            }
            if (item.address.isNotBlank()) putJsonArray("address") { add(buildJsonObject { put("text", item.address) }) }
            if (type == "Practitioner" && item.specialty.isNotBlank()) putJsonArray("qualification") { add(buildJsonObject { putJsonObject("code") { put("text", item.specialty) } }) }
        }
    }

    /**
     * [resource] with a reference to [target] next to each display of the record's practitioner, where FHIR allows that
     * type: an encounter's participant is a person, never a facility.
     */
    fun reference(resource: JsonObject, practitioner: String, target: DirectoryItem): JsonObject {
        val type = if (target.kind == DirectoryKind.PRACTITIONER) "Practitioner" else "Organization"
        if (type == "Organization" && resource.text("resourceType") == "Encounter") return resource
        fun walk(node: JsonElement): JsonElement = when (node) {
            is JsonObject -> if (node.text("display") == practitioner.trim() && !node.containsKey("reference"))
                JsonObject(mapOf("reference" to JsonPrimitive("$type/${target.id}")) + node)
                else JsonObject(node.mapValues { walk(it.value) })
            is JsonArray -> JsonArray(node.map(::walk))
            else -> node
        }
        return walk(resource) as JsonObject
    }
}
