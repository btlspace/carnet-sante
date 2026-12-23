package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.util.Base64

data class ImportPatient(val key: String, val name: String, val birthDate: String = "", val gender: String = "unknown", val animal: Boolean = false, val species: String = "")
data class ImportResource(val key: String, val resource: JsonObject, val patient: String)
data class ImportPreview(val patients: List<ImportPatient>, val resources: List<ImportResource>, val warnings: List<String>, val binaries: Map<String, ByteArray>)
class ImportConflict(val titles: List<String>) : IllegalArgumentException("Des ressources existent avec un contenu différent : ${titles.take(3).joinToString()}")

object Fhir {
    const val MAX_JSON = 64 * 1024 * 1024
    private val shared = setOf("Medication", "Practitioner", "PractitionerRole", "Organization", "Device", "Location", "Substance")
    /** Extension of an animal patient (FHIR R4 core). */
    const val ANIMAL = "http://hl7.org/fhir/StructureDefinition/patient-animal"
    /** Local extension linking a record to another one of the same patient (see [relatedTo]), when no FHIR field says it. */
    const val RELATED_RECORD = "https://carnet.invalid/fhir/StructureDefinition/related-record"
    /** Field of a resource type naming the encounter it belongs to (FHIR R4), when it has one; DocumentReference uses `context.encounter`. */
    private val encounterField = mapOf("Observation" to "encounter", "DiagnosticReport" to "encounter", "MedicationRequest" to "encounter", "Immunization" to "encounter",
        "Condition" to "encounter", "Procedure" to "encounter", "AllergyIntolerance" to "encounter", "MedicationStatement" to "context", "MedicationAdministration" to "context")
    private fun animalExtension(patient: JsonObject): JsonObject? = patient.array("extension").mapNotNull { it as? JsonObject }.find { it.text("url") == ANIMAL }
    private fun speciesOf(extension: JsonObject): String = extension.array("extension").mapNotNull { it as? JsonObject }.find { it.text("url") == "species" }
        ?.obj("valueCodeableConcept")?.let { c -> c.text("text").ifBlank { (c.array("coding").firstOrNull() as? JsonObject)?.let { it.text("display").ifBlank { it.text("code") } }.orEmpty() } }.orEmpty().take(80)
    private val known = shared + setOf("Patient", "Observation", "Condition", "FamilyMemberHistory", "AllergyIntolerance", "Immunization", "MedicationStatement", "MedicationRequest", "MedicationAdministration", "Encounter", "Procedure", "DiagnosticReport", "DocumentReference", "Binary", "List", "Provenance")
    fun references(element: JsonElement): List<String> = when (element) {
        is JsonObject -> element.entries.flatMap { (k, v) -> if ((k == "reference" || k == "url") && v is JsonPrimitive) listOf(v.content) else references(v) }
        is JsonArray -> element.flatMap { references(it) }
        else -> emptyList()
    }
    fun preview(raw: String): ImportPreview {
        require(raw.toByteArray().size <= MAX_JSON) { "Fichier FHIR trop volumineux (64 Mo maximum)." }
        val root = json.parseToJsonElement(raw) as? JsonObject ?: error("Une ressource FHIR JSON est attendue.")
        require(root.text("fhirVersion").let { it.isEmpty() || it == "4.0.1" }) { "Seul FHIR R4 (4.0.1) est pris en charge." }
        val source = if (root.text("resourceType") == "Bundle") {
            require(root.text("type").isNotEmpty()) { "Le type du Bundle est obligatoire." }
            root.array("entry").map { node -> val e = node.jsonObject; e.text("fullUrl") to e.obj("resource") }
        } else listOf("" to root)
        require(source.size <= 20000) { "Trop de ressources dans un seul fichier." }
        val resources = linkedMapOf<String, JsonObject>(); val aliases = mutableMapOf<String, String>()
        source.forEachIndexed { index, (url, resource) ->
            val type = resource.text("resourceType")
            require(type.matches(Regex("[A-Z][A-Za-z]+"))) { "resourceType absent ou invalide." }
            require(resource.array("contained").none { (it as? JsonObject)?.text("resourceType") == "Patient" }) {
                "Les patients contenus ne sont pas pris en charge. Fournissez chaque Patient comme ressource séparée dans le Bundle."
            }
            validateRequiredFields(resource)
            val key = if (resource.text("id").isNotEmpty()) "$type/${resource.text("id")}" else url.ifEmpty { "urn:uuid:${Crypto.sha256(resource.toString().toByteArray()).take(32)}" }
            require(key !in resources) { "Identifiant FHIR dupliqué à l'entrée ${index + 1}." }
            resources[key] = resource
            aliases[key] = key
            if (url.isNotEmpty()) { require(url !in aliases || aliases[url] == key); aliases[url] = key }
        }
        fun resolve(ref: String): String = aliases[ref] ?: ref
        val owners = resources.keys.associateWith { mutableSetOf<String>() }.toMutableMap()
        val patients = linkedMapOf<String, ImportPatient>()
        resources.forEach { (key, r) -> if (r.text("resourceType") == "Patient") {
            owners.getValue(key).add(key)
            val name = r.array("name").firstOrNull()?.jsonObject
            patients[key] = ImportPatient(key, name?.text("text")?.ifBlank { null } ?: listOf(name?.array("given")?.joinToString(" ") { it.jsonPrimitive.content }.orEmpty(), name?.text("family").orEmpty()).filter { it.isNotBlank() }.joinToString(" ").ifBlank { key }, r.text("birthDate"), r.text("gender").ifEmpty { "unknown" },
                animal = animalExtension(r) != null, species = animalExtension(r)?.let(::speciesOf).orEmpty())
        } }
        resources.forEach { (key, r) ->
            references(r).map(::resolve).filter { it.startsWith("Patient/") || resources[it]?.text("resourceType") == "Patient" }.forEach {
                owners.getValue(key).add(it)
                patients.putIfAbsent(it, ImportPatient(it, it))
            }
        }
        // Resolve ownership through clinical references without spreading ownership through shared terminology/provider resources.
        repeat(20) {
            resources.forEach { (key, r) ->
                if (r.text("resourceType") !in shared && r.text("resourceType") != "Patient") {
                    references(r).map(::resolve).forEach { ref ->
                        if (resources[ref]?.text("resourceType") !in shared) owners[key]!!.addAll(owners[ref].orEmpty())
                    }
                }
            }
        }
        // A Binary an attachment links to belongs to the patient of the resource(s) linking to it: ownership does not flow
        // from a report to its Binary otherwise, and an image of one patient must not land in every profile.
        val linkOwners = mutableMapOf<String, MutableSet<String>>()
        resources.forEach { (key, r) ->
            val linker = owners.getValue(key)
            attachments(r).map { resolve(it.text("url")) }.filter { resources[it]?.text("resourceType") == "Binary" }.forEach { linkOwners.getOrPut(it) { mutableSetOf() }.addAll(linker) }
        }
        // A PDF Binary becomes each linking profile's own document; any other linked Binary is kept as one record, so linked
        // from two patients' resources it would mix their records: refused like any resource of two patients.
        fun becomesDocument(r: JsonObject) = r.text("contentType") == "application/pdf" && r.text("data").isNotEmpty()
        val mixed = linkOwners.any { (key, linkers) -> linkers.size > 1 && !becomesDocument(resources.getValue(key)) }
        require(resources.all { (k, r) -> r.text("resourceType") in shared || owners.getValue(k).size <= 1 } && !mixed) { "Une ressource relie plusieurs patients. Import refusé pour préserver la séparation des profils." }
        if (patients.isEmpty()) patients["unassigned"] = ImportPatient("unassigned", "Patient à associer")
        val warnings = mutableListOf<String>()
        val binaries = mutableMapOf<String, ByteArray>()
        resources.filterValues { it.text("resourceType") == "Binary" }.forEach { (key, r) ->
            if (becomesDocument(r)) {
                val bytes = pdfData(r.text("data"), key); checkPdf(bytes); binaries[key] = bytes
                aliases.filterValues { it == key }.keys.forEach { binaries[it] = bytes }
            }
        }
        val processed = resources.mapNotNull { (key, original) ->
            var r = original
            if (r.text("resourceType") !in known) warnings += "${r.text("resourceType")} : conservé sans interprétation."
            if (r.text("resourceType") == "DocumentReference") {
                val content = r.array("content").mapIndexed { index, c ->
                    val item = c.jsonObject; val attachment = item.obj("attachment")
                    val data = attachment.text("data")
                    if (data.isNotEmpty() && attachment.text("contentType") == "application/pdf") {
                        val bytes = pdfData(data, key); checkPdf(bytes)
                        val binaryKey = "$key/attachment-$index"; binaries[binaryKey] = bytes
                        JsonObject(item + ("attachment" to JsonObject((attachment - "data") + ("url" to JsonPrimitive(binaryKey)))))
                    } else {
                        if (attachment.text("url").isNotEmpty() && attachment.text("url") !in binaries) warnings += "Pièce jointe externe ou indisponible : aucun téléchargement automatique."
                        item
                    }
                }
                r = JsonObject(r + ("content" to JsonArray(content)))
            }
            if (r.text("resourceType") == "DiagnosticReport" && "presentedForm" in r) {
                val forms = r.array("presentedForm").mapIndexed { index, f ->
                    val attachment = f.jsonObject; val data = attachment.text("data")
                    if (data.isNotEmpty() && attachment.text("contentType") == "application/pdf") {
                        val bytes = pdfData(data, key); checkPdf(bytes)
                        val binaryKey = "$key/presented-form-$index"; binaries[binaryKey] = bytes
                        JsonObject((attachment - "data") + ("url" to JsonPrimitive(binaryKey)))
                    } else attachment
                }
                r = JsonObject(r + ("presentedForm" to JsonArray(forms)))
            }
            val patient = owners.getValue(key).singleOrNull() ?: linkOwners[key]?.singleOrNull() ?: if (patients.size == 1) patients.keys.single() else ""
            // A dossier (List) naming no patient of a file of several, nor listing any patient's record, is left out with a
            // warning and the rest imported (review B29): it has no profile to go to.
            if (patient.isEmpty() && r.text("resourceType") == "List") {
                warnings += "Dossier « ${r.text("title").ifBlank { key }} » sans patient : non importé."
                return@mapNotNull null
            }
            require(patient.isNotEmpty() || r.text("resourceType") in shared || r.text("resourceType") == "Binary") { "Patient indéterminé pour $key dans ce dossier multipatient." }
            ImportResource(key, rewrite(r) { aliases[it] ?: it }, patient)
        }
        return ImportPreview(patients.values.toList(), processed, warnings.distinct(), binaries)
    }
    fun apply(state: Snapshot, preview: ImportPreview, mapping: Map<String, String>, replaceConflicts: Boolean = false): Snapshot {
        require(preview.patients.all { mapping[it.key] in state.profiles.map { p -> p.id } }) { "Associez chaque patient à un profil." }
        require(mapping.values.distinct().size == mapping.values.size) { "Deux patients ne peuvent pas être fusionnés dans un même profil lors de cet import." }
        val entries = state.entries.toMutableList(); val documents = state.documents.toMutableList(); val dossiers = state.dossiers.toMutableList(); val links = state.links.toMutableList()
        val conflicts = mutableListOf<String>()
        // A Binary an attachment links to is stored once, as the attachment's document, only when it became one (a PDF);
        // any other linked Binary (an image…) is kept as its own record, like a Binary nothing links to.
        val linkedBinaries = preview.resources.flatMap { attachments(it.resource).map { a -> a.text("url") } }.filter { it in preview.binaries }.toSet()
        // A DocumentReference shaped exactly as [export] writes a record's PDF, whose PDFs all came in the file and which points
        // to a record of the same file and patient, gives that record its PDFs instead of becoming a document of its own.
        // Anything more (a type, a description, an author…) would be lost in the record: such a document stays one, and so
        // does one a dossier (List) of the file lists, so that the dossier keeps it ([export] never lists these documents).
        val byKey = preview.resources.associateBy { it.key }
        // A prescription of several lines comes as one MedicationRequest per line (see [export]). Lines 2..n, `<id>-<n>` in the
        // group of `MedicationRequest/<id>` of the same file and patient, become its contained lines again, ordered by n (from 1:
        // earlier builds numbered the other medications `<id>-1`, `<id>-2`…); a line without medication is left out.
        fun group(r: JsonObject) = r.obj("groupIdentifier").takeIf { r.text("resourceType") == "MedicationRequest" && it.text("system") == Prescriptions.GROUP }?.text("value")
        val lineOf = mutableMapOf<String, String>()
        preview.resources.forEach { item ->
            val value = group(item.resource)?.takeIf { it.isNotEmpty() } ?: return@forEach
            val firstKey = "MedicationRequest/$value"; val first = byKey[firstKey] ?: return@forEach
            val n = item.key.removePrefix("$firstKey-").takeIf { item.key.startsWith("$firstKey-") }?.toIntOrNull()
            if (n != null && n >= 1 && first.patient == item.patient && group(first.resource) == value) lineOf[item.key] = firstKey
        }
        val linesOf = lineOf.keys.groupBy { lineOf.getValue(it) }.mapValues { (_, lines) -> lines.sortedBy { it.substringAfterLast('-').toInt() } }
        val folded = linesOf.mapValues { (first, lines) ->
            val contained = lines.map { byKey.getValue(it).resource }.filter { it.obj("medicationCodeableConcept").text("text").isNotBlank() }
                .mapIndexed { i, line -> Prescriptions.containedLine(i + 2, line) }
            val r = byKey.getValue(first).resource
            if (contained.isEmpty()) r else JsonObject(r + ("contained" to JsonArray(r.array("contained") + contained)))
        }
        // A profile that already holds one of the lines as a record of its own (imported before lines were regrouped) keeps
        // them apart: regrouping there would be a conflict, then each medication twice.
        val heldKeys = state.entries.filter { it.source == Source.FHIR }.mapTo(HashSet()) { it.profileId to it.sourceKey }
        fun folds(profile: String, first: String) = linesOf[first]?.none { (profile to it) in heldKeys } == true
        /** The prescription (its line 1) that line [key] belongs to in [profile], or null. */
        fun lineFor(key: String, profile: String) = lineOf[key]?.takeIf { folds(profile, it) }
        val listed = preview.resources.filter { it.resource.text("resourceType") == "List" }.flatMap { l -> l.resource.array("entry").mapNotNull { (it as? JsonObject)?.obj("item")?.text("reference") } }.toSet()
        val carried = mutableMapOf<String, List<JsonObject>>(); val absorbed = mutableSetOf<String>()
        preview.resources.filter { it.resource.text("resourceType") == "DocumentReference" && it.key !in listed && onlyRelatedPdfs(it.resource) }.forEach { item ->
            val target = item.resource.obj("context").array("related").firstNotNullOfOrNull { ref ->
                byKey[(ref as? JsonObject)?.text("reference")]?.takeIf { it.patient == item.patient && it.resource.text("resourceType") !in shared + setOf("Patient", "List", "Binary", "DocumentReference") }
            } ?: return@forEach
            val pdfs = attachments(item.resource)
            if (pdfs.isEmpty() || pdfs.any { it.text("url") !in preview.binaries }) return@forEach
            carried[target.key] = carried[target.key].orEmpty() + pdfs; absorbed += item.key
        }
        // Each PDF of the file is hashed once (review B32), however many records and profiles it is stored for.
        val hashes = HashMap<String, String>()
        fun hashOf(url: String): String? = hashes[url] ?: preview.binaries[url]?.let { Crypto.sha256(it) }?.also { hashes[url] = it }
        // A PDF already stored in this profile (same content) is reused, never stored twice.
        fun stored(a: JsonObject, profile: String): String? {
            val bytes = preview.binaries[a.text("url")] ?: return null
            val hash = hashOf(a.text("url"))!!
            val existing = documents.find { it.profileId == profile && it.sha256 == hash && it.paper.isEmpty() }
            return (existing ?: Document(profileId = profile, name = a.text("title").ifBlank { "Document.pdf" }, sha256 = hash, size = bytes.size.toLong()).also { documents += it }).id
        }
        fun carriedFor(key: String, profile: String) = carried[key].orEmpty() + (if (folds(profile, key)) linesOf.getValue(key).flatMap { carried[it].orEmpty() } else emptyList())
        // A Provenance says where a resource comes from ([export] writes one per record): it is not a record of its own.
        preview.resources.filterNot { it.key in absorbed || it.resource.text("resourceType") in setOf("Patient", "List", "Provenance") || (it.resource.text("resourceType") == "Binary" && it.key in linkedBinaries) }.forEach { item ->
            val targets = if (item.patient.isEmpty()) mapping.values.toSet() else setOf(mapping.getValue(item.patient))
            targets.forEach { profile ->
                if (lineFor(item.key, profile) != null) return@forEach
                val resource = if (folds(profile, item.key)) folded.getValue(item.key) else item.resource
                val prior = entries.find { it.profileId == profile && it.source == Source.FHIR && it.sourceKey == item.key }
                if (prior != null && prior.resource != resource && !replaceConflicts) conflicts += title(resource)
                if (prior == null || (replaceConflicts && prior.resource != resource)) {
                    val attachmentRefs = attachments(resource).mapNotNull { a -> stored(a, profile)?.let { a.text("url") to it } }.toMap()
                    // A replaced record keeps the PDFs it held (one added by hand after the first import above all): dropped here,
                    // the document would be left unattached and deleted with the next record removed (review B2).
                    val attachmentIds = (attachmentRefs.values + carriedFor(item.key, profile).mapNotNull { stored(it, profile) } + prior?.attachmentIds.orEmpty()).distinct()
                    val entry = Entry(id = prior?.id ?: newId(), profileId = profile, category = category(resource), title = title(resource), date = date(resource), notes = resource.array("note").joinToString("\n") { it.jsonObject.text("text") }.ifBlank { Clinical.reportNotes(resource) }.ifBlank { if (category(resource) == Category.LAB) resource.text("conclusion") else "" }, source = Source.FHIR, sourceKey = item.key, sourceLabel = "FHIR R4", resource = resource, attachmentIds = attachmentIds, version = (prior?.version ?: 0) + 1, attachmentReferences = attachmentRefs, related = prior?.related.orEmpty())
                    val titled = if (folds(profile, item.key)) entry.copy(title = Prescriptions.defaultTitle(Prescriptions.lines(entry))) else entry
                    entries.removeAll { it.id == entry.id }; entries += titled
                } else if (prior.resource == resource) {
                    // The record is unchanged, but the file may carry PDFs added to it since: those it lacks (by content)
                    // are attached, none is removed, and the record counts as revised only when one is added.
                    val held = documents.filter { it.id in prior.attachmentIds }.map { it.sha256 }.toSet()
                    val added = carriedFor(item.key, profile).filter { a -> hashOf(a.text("url"))?.let { it !in held } == true }
                        .mapNotNull { stored(it, profile) }.filterNot { it in prior.attachmentIds }.distinct()
                    if (added.isNotEmpty()) entries[entries.indexOfFirst { it.id == prior.id }] = prior.copy(attachmentIds = prior.attachmentIds + added, version = prior.version + 1)
                }
            }
        }
        if (conflicts.isNotEmpty()) throw ImportConflict(conflicts)
        // Links: a reference written by [export] for one (encounter field, related-record extension) becomes a link between the
        // two records when both came in this file, added to the links the record already held. Any other reference is dropped.
        fun recordKey(key: String, profile: String): String = lineFor(key, profile) ?: key
        val versions = state.entries.associate { it.id to it.version }
        // A result a report of the file lists is shown within that report, never on its own: the report carries the link.
        val results = preview.resources.filter { it.resource.text("resourceType") == "DiagnosticReport" }
            .flatMapTo(HashSet()) { r -> r.resource.array("result").mapNotNull { (it as? JsonObject)?.text("reference")?.takeIf { ref -> ref.isNotEmpty() } } }
        preview.resources.filterNot { it.key in absorbed || it.key in results }.forEach { item ->
            // Only records of this file and patient: an entry imported earlier from another file may share a key by chance.
            val references = linkReferences(item.resource) { byKey[it]?.resource?.text("resourceType") == "Encounter" }
                .filter { key -> key !in absorbed && key !in results && byKey[key]?.patient == item.patient }
            if (references.isEmpty()) return@forEach
            val profiles = if (item.patient.isEmpty()) mapping.values.toSet() else setOfNotNull(mapping[item.patient])
            profiles.forEach { profile ->
                fun indexOf(key: String) = entries.indexOfFirst { it.profileId == profile && it.source == Source.FHIR && it.sourceKey == key }
                val from = indexOf(recordKey(item.key, profile)).takeIf { it >= 0 } ?: return@forEach
                references.map { recordKey(it, profile) }.forEach { key ->
                    val a = entries[from]; val b = indexOf(key).takeIf { it >= 0 }?.let { entries[it] }
                    if (b != null && a.id != b.id && relatable(a) && relatable(b) && b.id !in a.related && a.id !in b.related)
                        entries[from] = a.copy(related = a.related + b.id, version = if (a.version == versions[a.id]) a.version + 1 else a.version)
                }
            }
        }
        preview.resources.filter { it.resource.text("resourceType") == "List" }.forEach { item ->
            val profile = mapping.getValue(item.patient)
            val folderId = java.util.UUID.nameUUIDFromBytes("$profile/${item.key}".toByteArray()).toString()
            val folder = Dossier(folderId, profile, item.resource.text("title").ifBlank { "Dossier importé" }, item.resource.array("note").joinToString("\n") { it.jsonObject.text("text") })
            val prior = dossiers.find { it.id == folderId }
            if (prior != null && prior != folder && !replaceConflicts) throw ImportConflict(listOf(folder.title))
            dossiers.removeAll { it.id == folderId }; dossiers += folder
            if (replaceConflicts) links.removeAll { it.dossierId == folderId }
            item.resource.array("entry").forEach { ref ->
                // An item without reference names nothing: a blank key would match the first manual entry (sourceKey "").
                val key = ref.jsonObject.obj("item").text("reference").ifBlank { return@forEach }.let { lineFor(it, profile) ?: it }
                entries.find { it.profileId == profile && it.sourceKey == key }?.let { links += Link(folderId, it.id) }
            }
        }
        return state.copy(entries = entries, documents = documents, dossiers = dossiers, links = links.distinct()).validate()
    }
    fun export(state: Snapshot, selection: Selection, pdfs: Map<String, ByteArray> = emptyMap(), now: java.time.ZonedDateTime = java.time.ZonedDateTime.now()): JsonObject =
        export(state, selection, now) { id -> Base64.getEncoder().encodeToString(pdfs[id] ?: throw IllegalArgumentException("PDF manquant pour l'export : $id")) }
    /** [export] with the `data` of each Binary given by [data] (from the document id): [Exports.writeFhir] puts a marker there. */
    internal fun export(state: Snapshot, selection: Selection, now: java.time.ZonedDateTime = java.time.ZonedDateTime.now(), data: (String) -> String): JsonObject {
        state.validate()
        val profile = state.profiles.single { it.id == selection.profileId }
        val (selected, aliases) = closure(state, selection)
        val plan = linkPlan(selected, aliases)
        val output = mutableListOf<JsonObject>()
        output += buildJsonObject {
            put("resourceType", "Patient"); put("id", profile.id); put("active", true)
            putJsonArray("name") { add(buildJsonObject { put("text", profile.name) }) }
            if (profile.birthDate.isNotEmpty()) put("birthDate", profile.birthDate)
            put("gender", profile.gender)
            // FHIR R4 says an animal patient with this extension, whose species is required.
            if (profile.animal) putJsonArray("extension") { add(buildJsonObject {
                put("url", ANIMAL)
                putJsonArray("extension") { add(buildJsonObject { put("url", "species"); putJsonObject("valueCodeableConcept") { put("text", profile.species.ifBlank { "Animal" }) } }) }
            }) }
        }
        val usedDocuments = selected.flatMap { it.attachmentIds }.toSet()
        val cardsByName = state.directory.filter { it.kind != DirectoryKind.MEDICATION && it.animal == profile.animal }.flatMap { item -> Directory.keys(item).map { it to item } }.toMap()
        val usedCards = linkedSetOf<DirectoryItem>()
        selected.forEach { e ->
            var r = rewrite(e.resource) { ref ->
                when {
                    ref.startsWith("Patient/") -> "Patient/${profile.id}"
                    aliases[ref] != null -> aliases.getValue(ref).let { "${it.resource.text("resourceType")}/${it.id}" }
                    else -> ref
                }
            }
            r = withoutRelatedRecords(JsonObject(r + ("id" to JsonPrimitive(e.id))))
            // A practitioner or facility with a card is exported with its details, and the record points to it.
            cardsByName[Directory.key(e.practitioner)]?.takeIf { e.practitioner.isNotBlank() }?.let { item ->
                val linked = Directory.reference(r, e.practitioner, item)
                if (linked != r) { r = linked; usedCards += item }
            }
            val type = r.text("resourceType")
            val patientField = if (type in setOf("AllergyIntolerance", "Immunization", "FamilyMemberHistory")) "patient" else "subject"
            if (type in setOf("Observation", "Condition", "FamilyMemberHistory", "AllergyIntolerance", "Immunization", "MedicationStatement", "MedicationRequest", "MedicationAdministration", "Encounter", "Procedure", "DiagnosticReport", "DocumentReference", "List", "Basic")) r = JsonObject(r + (patientField to buildJsonObject { put("reference", "Patient/${profile.id}") }))
            // An appointment saved « planned » has passed since: the file says « finished », as the app shows it (review B28).
            // One still to book stays planned, whatever the day it was noted, and so does one without a readable date.
            if (type == "Encounter" && r.text("status") == "planned" && Appointments.booking(r).first != Appointments.TO_BOOK && Appointments.day(e.date, now.zone) != null)
                r = JsonObject(r + ("status" to JsonPrimitive(Appointments.status(e.date, now))))
            if (type == "DocumentReference" && e.attachmentIds.isNotEmpty()) {
                val represented = mutableSetOf<String>()
                val content = e.resource.array("content").map { original ->
                    val item = original.jsonObject; val attachment = item.obj("attachment")
                    val localId = e.attachmentReferences[attachment.text("url")]
                    if (localId == null) item else {
                        represented += localId
                        JsonObject(item + ("attachment" to JsonObject((attachment - "data") + ("url" to JsonPrimitive("Binary/$localId")))))
                    }
                }.toMutableList()
                e.attachmentIds.filterNot { it in represented }.forEach { id ->
                    val doc = state.documents.single { it.id == id }
                    content += buildJsonObject { putJsonObject("attachment") {
                        put("contentType", "application/pdf"); put("url", "Binary/$id"); put("title", doc.name); put("size", doc.size)
                    } }
                }
                r = JsonObject(r + ("content" to JsonArray(content)))
            }
            // A document saved without PDF still needs one content (R4: 1..*): an attachment naming it, with no data or url.
            if (type == "DocumentReference" && r.array("content").isEmpty())
                r = JsonObject(r + ("content" to buildJsonArray { add(buildJsonObject { putJsonObject("attachment") { put("title", e.title.ifBlank { "Document" }) } }) }))
            if (type == "DiagnosticReport" && e.attachmentIds.isNotEmpty()) {
                // A lab or exam report imported as a PDF keeps its PDF as the presented form.
                val kept = e.resource.array("presentedForm").filter { (it as? JsonObject)?.text("url") !in e.attachmentReferences }
                r = JsonObject(r + ("presentedForm" to JsonArray(kept + e.attachmentIds.map { id ->
                    val doc = state.documents.single { it.id == id }
                    buildJsonObject { put("contentType", "application/pdf"); put("url", "Binary/$id"); put("title", doc.name); put("size", doc.size) }
                })))
            }
            // Any other record keeps each of its PDFs as a DocumentReference pointing to it.
            val related = if (type in setOf("DocumentReference", "DiagnosticReport")) emptyList() else e.attachmentIds.mapIndexed { n, id ->
                val doc = state.documents.single { it.id == id }
                buildJsonObject {
                    put("resourceType", "DocumentReference"); put("id", "${e.id}-doc-${n + 1}"); put("status", "current")
                    putJsonObject("subject") { put("reference", "Patient/${profile.id}") }
                    putJsonArray("content") { add(buildJsonObject { putJsonObject("attachment") {
                        put("contentType", "application/pdf"); put("url", "Binary/$id"); put("title", doc.name); put("size", doc.size)
                    } }) }
                    putJsonObject("context") { putJsonArray("related") { add(buildJsonObject { put("reference", "$type/${e.id}") }) } }
                }
            }
            // A prescription of several medications: one MedicationRequest per line, grouped by the prescription's id.
            // Line 1 stays the main resource; each other line carries only its own rules, never those of line 1.
            val lines = if (type == "MedicationRequest") Prescriptions.lines(e) else emptyList()
            if (lines.size > 1) {
                val shared = r.array("extension").filterNot { (it as? JsonObject)?.text("url") in setOf(Clinical.PRESCRIBED_EXTENSION, Prescriptions.DURATION_EXTENSION) }
                val group = buildJsonObject { put("system", Prescriptions.GROUP); put("value", e.id) }
                val base = JsonObject(r - "contained" - "extension" - "dosageInstruction" - "dispenseRequest" - "medicationCodeableConcept" - "medicationReference" + ("groupIdentifier" to group))
                fun request(id: String, line: PrescriptionLine): JsonObject {
                    val own = buildJsonObject { Prescriptions.write(this, line) }
                    val extension = shared + own.array("extension")
                    return JsonObject(base + own + ("id" to JsonPrimitive(id)) + (if (extension.isEmpty()) emptyMap() else mapOf("extension" to JsonArray(extension))))
                }
                // The prescription's links are written on line 1, the record other links point to.
                // Lines 2..n do not repeat the encounter line 1 names for a link.
                val visits = plan.encounters[e.id].orEmpty()
                lines.forEachIndexed { index, line ->
                    output += if (index == 0) plan.apply(request(e.id, line), e.id) else request("${e.id}-${index + 1}", line).let { if (it.obj("encounter").text("reference") in visits) JsonObject(it - "encounter") else it }
                }
            } else output += plan.apply(if (type == "MedicationRequest") withoutStaleLines(r) else r, e.id)
            output += related
            output += buildJsonObject {
                put("resourceType", "Provenance"); put("id", "source-${e.id}")
                putJsonArray("target") { add(buildJsonObject { put("reference", "$type/${e.id}") }) }
                put("recorded", java.time.Instant.now().toString())
                putJsonArray("agent") { add(buildJsonObject { putJsonObject("who") { put("display", e.sourceLabel.ifBlank { e.source.label }) } }) }
            }
        }
        usedCards.forEach { item -> Directory.resource(item)?.let { output += it } }
        usedDocuments.forEach { id ->
            output += buildJsonObject { put("resourceType", "Binary"); put("id", id); put("contentType", "application/pdf"); put("data", data(id)) }
        }
        val selectedIds = selected.map { it.id }.toSet()
        state.dossiers.filter { it.profileId == profile.id && (selection.dossierId == null || selection.dossierId == it.id) }.forEach { folder ->
            val linked = state.links.filter { it.dossierId == folder.id && it.entryId in selectedIds }
            if (linked.isNotEmpty()) output += buildJsonObject {
                put("resourceType", "List"); put("id", folder.id); put("status", "current"); put("mode", "working"); put("title", folder.title)
                putJsonObject("subject") { put("reference", "Patient/${profile.id}") }
                if (folder.notes.isNotEmpty()) putJsonArray("note") { add(buildJsonObject { put("text", folder.notes) }) }
                putJsonArray("entry") { linked.forEach { l -> val e = selected.single { it.id == l.entryId }; add(buildJsonObject { putJsonObject("item") { put("reference", "${e.resource.text("resourceType")}/${e.id}") } }) } }
            }
        }
        return buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") { output.forEach { r -> add(buildJsonObject { put("fullUrl", "https://carnet.invalid/fhir/${r.text("resourceType")}/${r.text("id")}"); put("resource", r) }) } }
        }
    }
    /**
     * References of [r] that [export] writes for links: its related-record extensions, and its encounter fields when
     * [isEncounter] says they name one. Malformed items are skipped.
     */
    private fun linkReferences(r: JsonObject, isEncounter: (String) -> Boolean): List<String> {
        val extensions = r.array("extension").mapNotNull { (it as? JsonObject)?.takeIf { e -> e.text("url") == RELATED_RECORD }?.obj("valueReference")?.text("reference") }
        val context = r.obj("context")
        val encounters = listOf(r.obj("encounter").text("reference"), context.text("reference")) + context.array("encounter").map { (it as? JsonObject)?.text("reference").orEmpty() }
        return (extensions + encounters.filter(isEncounter)).filter { it.isNotEmpty() }.distinct()
    }
    /**
     * The records [export] writes for [selection], with the resources it starts from, and the aliases resolving the
     * references they hold: the selection, then every record of the profile they reference, in turn. Related-record
     * extensions are left out (the vault's links write them again), so a removed link pulls nothing in. [attachmentIds]
     * lists the PDFs of these same records for the ZIP export.
     */
    internal fun closure(state: Snapshot, selection: Selection): Pair<List<Entry>, Map<String, Entry>> {
        val own = state.entries.filter { it.profileId == selection.profileId }
        fun aliasesOf(entries: List<Entry>): Map<String, Entry> {
            val aliases = mutableMapOf<String, Entry>()
            entries.forEach { e ->
                if (e.sourceKey.isNotEmpty()) aliases[e.sourceKey] = e
                val type = e.resource.text("resourceType"); aliases["$type/${e.id}"] = e
                if (e.resource.text("id").isNotEmpty()) aliases.putIfAbsent("$type/${e.resource.text("id")}", e)
            }
            return aliases
        }
        // An appointment's points and a pregnancy's steps name their records by their current type (a PDF report may have become a structured one).
        val byId = own.associateBy { it.id }
        val reconciled = own.associate { it.id to it.copy(resource = Pregnancy.withCurrentRefs(Appointments.withCurrentRefs(withoutRelatedRecords(it.resource), byId), byId)) }
        val aliases = aliasesOf(own).mapValues { (_, e) -> reconciled.getValue(e.id) }
        val selected = state.select(selection).map { reconciled[it.id] ?: it }.toMutableList()
        var index = 0
        while (index < selected.size) {
            references(selected[index++].resource).mapNotNull { aliases[it] }.forEach { dependency -> if (selected.none { it.id == dependency.id }) selected += dependency }
        }
        return selected to aliases
    }
    /**
     * [r] without its encounter references (`encounter`, `context`, `context.encounter`) naming [other]: removing the link
     * between them removes the reference that made it (see [linkReferences]), or the next export would write it again.
     */
    internal fun withoutEncounterOf(r: JsonObject, other: Entry): JsonObject {
        val type = other.resource.text("resourceType")
        val names = setOfNotNull(other.sourceKey.takeIf { it.isNotEmpty() }, "$type/${other.id}", other.resource.text("id").takeIf { it.isNotEmpty() }?.let { "$type/$it" })
        fun named(node: JsonElement?) = (node as? JsonObject)?.text("reference") in names
        var out = r
        if (named(out["encounter"])) out = JsonObject(out - "encounter")
        val context = out["context"] as? JsonObject ?: return out
        if (named(context)) return JsonObject(out - "context")
        val encounters = context["encounter"] as? JsonArray ?: return out
        val kept = encounters.filterNot(::named)
        if (kept.size == encounters.size) return out
        val next = if (kept.isEmpty()) JsonObject(context - "encounter") else JsonObject(context + ("encounter" to JsonArray(kept)))
        return if (next.isEmpty()) JsonObject(out - "context") else JsonObject(out + ("context" to next))
    }
    private fun reference(e: Entry) = "${e.resource.text("resourceType")}/${e.id}"
    /** The links of an export, as encounter references (by record id) and related-record extension references (by holder id). */
    private class LinkPlan(val encounters: Map<String, List<String>>, val extensions: Map<String, List<String>>) {
        /** Resource [r] of record [id] with its planned links written. */
        fun apply(r: JsonObject, id: String): JsonObject {
            var out = r
            encounters[id]?.forEach { visit ->
                out = if (out.text("resourceType") == "DocumentReference") {
                    val context = out.obj("context"); val held = context.array("encounter")
                    if (held.any { (it as? JsonObject)?.text("reference") == visit }) out
                    else JsonObject(out + ("context" to JsonObject(context + ("encounter" to JsonArray(held + buildJsonObject { put("reference", visit) })))))
                } else encounterField.getValue(out.text("resourceType")).let { field ->
                    if (out.obj(field).text("reference") == visit) out else JsonObject(out + (field to buildJsonObject { put("reference", visit) }))
                }
            }
            extensions[id]?.let { refs ->
                out = JsonObject(out + ("extension" to JsonArray(out.array("extension") + refs.map { ref ->
                    buildJsonObject { put("url", RELATED_RECORD); putJsonObject("valueReference") { put("reference", ref) } }
                })))
            }
            return out
        }
    }
    /** Plans the links between the records of [selected], both exported; [aliases] resolves the references the records hold. */
    private fun linkPlan(selected: List<Entry>, aliases: Map<String, Entry>): LinkPlan {
        val exported = selected.associateBy { it.id }
        fun holdsExtension(e: Entry) = e.resource.text("resourceType") !in setOf("Binary", "Bundle", "Parameters")
        fun exportedReference(ref: String) = aliases[ref]?.let(::reference) ?: ref
        // Links whose two records are exported: a record linked to a consultation names it in its encounter field when it has
        // one that is free (or already names it); any other link is a related-record extension on the record holding it.
        val encounters = mutableMapOf<String, MutableList<String>>(); val extensions = mutableMapOf<String, MutableList<String>>()
        fun takesEncounter(record: Entry, visit: String): Boolean {
            val type = record.resource.text("resourceType"); val planned = encounters[record.id].orEmpty()
            if (visit in planned) return true
            if (type == "DocumentReference") return record.resource["context"].let { it == null || it is JsonObject }
            val field = encounterField[type] ?: return false
            val current = record.resource[field] ?: return planned.isEmpty()
            return planned.isEmpty() && (current as? JsonObject)?.text("reference")?.let(::exportedReference) == visit
        }
        selected.forEach { holder ->
            holder.related.mapNotNull { exported[it] }.forEach { other ->
                val visitOf = { e: Entry -> e.resource.text("resourceType") == "Encounter" }
                val (record, visit) = when {
                    visitOf(other) && !visitOf(holder) -> holder to other
                    visitOf(holder) && !visitOf(other) -> other to holder
                    else -> null to null
                }
                if (record != null && visit != null && takesEncounter(record, reference(visit))) encounters.getOrPut(record.id) { mutableListOf() }.let { if (reference(visit) !in it) it += reference(visit) }
                // A resource that is not a DomainResource (a Binary…) has no extension: the other end takes it, or neither does.
                else if (holdsExtension(holder)) extensions.getOrPut(holder.id) { mutableListOf() } += reference(other)
                else if (holdsExtension(other)) extensions.getOrPut(other.id) { mutableListOf() } += reference(holder)
            }
        }
        return LinkPlan(encounters, extensions)
    }
    /**
     * A prescription of one line as a plain request: without our group identifier (written again only for several lines,
     * under the vault's id) nor contained lines left without medication, which no element would reference.
     */
    private fun withoutStaleLines(r: JsonObject): JsonObject {
        if (r.obj("groupIdentifier").text("system") != Prescriptions.GROUP) return r
        val contained = r.array("contained").filterNot { (it as? JsonObject)?.let { c -> c.text("resourceType") == "MedicationRequest" && Regex("""l\d+""").matches(c.text("id")) } == true }
        return JsonObject(r - "groupIdentifier" - "contained" + (if (contained.isEmpty()) emptyMap() else mapOf("contained" to JsonArray(contained))))
    }
    /** [r] without its related-record extensions: the links it is exported with are those of the vault, written by [export]. */
    private fun withoutRelatedRecords(r: JsonObject): JsonObject {
        val extensions = r["extension"] as? JsonArray ?: return r
        val kept = extensions.filterNot { (it as? JsonObject)?.text("url") == RELATED_RECORD }
        return when { kept.size == extensions.size -> r; kept.isEmpty() -> JsonObject(r - "extension"); else -> JsonObject(r + ("extension" to JsonArray(kept))) }
    }
    /** Whether a DocumentReference holds nothing beyond what [export] writes for the PDF of another record. */
    private fun onlyRelatedPdfs(r: JsonObject): Boolean {
        fun JsonElement?.only(vararg keys: String) = this is JsonObject && this.keys.all { it in keys }
        val content = r["content"] as? JsonArray; val related = r.obj("context")["related"] as? JsonArray
        return r.only("resourceType", "id", "status", "subject", "content", "context") && r.text("status") == "current" &&
            (r["subject"] == null || r["subject"].only("reference")) &&
            !content.isNullOrEmpty() && content.all { it.only("attachment") && (it as JsonObject)["attachment"].only("contentType", "url", "title", "size") } &&
            r["context"].only("related") && related?.size == 1 && related.single().only("reference")
    }
    /** Attachments of a resource: DocumentReference content and DiagnosticReport presented form. */
    fun attachments(r: JsonObject): List<JsonObject> = when (r.text("resourceType")) {
        "DocumentReference" -> r.array("content").mapNotNull { (it as? JsonObject)?.obj("attachment") }
        "DiagnosticReport" -> r.array("presentedForm").mapNotNull { it as? JsonObject }
        else -> emptyList()
    }
    fun rewrite(element: JsonObject, resolve: (String) -> String): JsonObject {
        fun walk(node: JsonElement): JsonElement = when (node) {
            is JsonObject -> JsonObject(node.mapValues { (k, v) -> if ((k == "reference" || k == "url") && v is JsonPrimitive) JsonPrimitive(resolve(v.content)) else walk(v) })
            is JsonArray -> JsonArray(node.map(::walk)); else -> node
        }
        return walk(element).jsonObject
    }
    private fun validateRequiredFields(resource: JsonObject) {
        val type = resource.text("resourceType")
        val fields = when (type) {
            "Observation", "DiagnosticReport" -> listOf("status", "code")
            "DocumentReference" -> listOf("status", "content")
            "Binary" -> listOf("contentType")
            "MedicationStatement", "MedicationAdministration" -> listOf("status")
            "MedicationRequest" -> listOf("status", "intent")
            "Immunization" -> listOf("status", "vaccineCode")
            "Encounter" -> listOf("status", "class")
            "Procedure" -> listOf("status")
            "List" -> listOf("status", "mode")
            "Provenance" -> listOf("target", "recorded", "agent")
            else -> emptyList()
        }
        fields.forEach { key ->
            val value = resource[key]
            require(value != null && value != JsonNull && value.toString() !in setOf("{}", "[]", "\"\"")) { "$type : champ obligatoire absent ($key)." }
        }
        if (type in setOf("MedicationStatement", "MedicationRequest", "MedicationAdministration")) require("medicationCodeableConcept" in resource || "medicationReference" in resource) { "$type : médicament absent." }
        if (type == "MedicationAdministration") require("effectiveDateTime" in resource || "effectivePeriod" in resource) { "MedicationAdministration : date de la prise absente." }
        if (type == "Immunization") require("occurrenceDateTime" in resource || "occurrenceString" in resource) { "Immunization : date ou indication temporelle absente." }
        if (type == "DocumentReference") require(resource.array("content").all { "attachment" in it.jsonObject }) { "DocumentReference : pièce jointe absente." }
    }
    fun title(r: JsonObject): String = r.text("description").ifBlank { r.obj("code").text("text") }.ifBlank { r.obj("medicationCodeableConcept").text("text") }.ifBlank { r.obj("vaccineCode").text("text") }.ifBlank {
        // A coded concept without text (a SMART Health Card, for one) is named by the display of its first coding.
        listOf("code", "medicationCodeableConcept", "vaccineCode").firstNotNullOfOrNull { k -> r.obj(k).array("coding").mapNotNull { (it as? JsonObject)?.text("display") }.firstOrNull { it.isNotBlank() } }.orEmpty()
    }
        .ifBlank { (r.array("condition").firstOrNull() as? JsonObject)?.obj("code")?.let { c -> c.text("text").ifBlank { c.array("coding").firstOrNull()?.jsonObject?.text("display").orEmpty() } }.orEmpty() }.ifBlank { r.text("resourceType") }
    fun date(r: JsonObject): String = listOf("effectiveDateTime", "onsetDateTime", "occurrenceDateTime", "performedDateTime", "authoredOn", "date", "issued").firstNotNullOfOrNull { r.text(it).ifBlank { null } } ?: r.obj("period").text("start").ifBlank { r.obj("effectivePeriod").text("start") }
    fun category(r: JsonObject): Category = when (r.text("resourceType")) {
        "Observation" -> if (Journal.code(r) == "mood") Category.MOOD else if (Journal.code(r) == "sleep-quality") Category.SLEEP else if (Journal.code(r) == BabyLog.FEEDING) Category.FEEDING else if (Journal.code(r) == BabyLog.DIAPER) Category.DIAPER else if (r.array("category").toString().contains("laboratory")) Category.LAB else if (r.array("category").toString().contains("activity")) Category.ACTIVITY else Category.MEASURE
        "MedicationStatement" -> Category.TREATMENT; "MedicationRequest" -> Category.PRESCRIPTION; "MedicationAdministration" -> Category.INTAKE
        "Condition" -> Category.CONDITION; "FamilyMemberHistory" -> Category.FAMILY; "AllergyIntolerance" -> Category.ALLERGY; "Immunization" -> Category.VACCINE
        "Encounter" -> Category.CONSULTATION; "Procedure" -> Category.EXAM
        "DiagnosticReport" -> if (r.array("category").toString().let { it.contains("\"LAB\"") || it.contains("laboratory") }) Category.LAB else Category.EXAM
        // « Vaccinations » was the label of the vaccines until December 2026: documents written then keep their category.
        "DocumentReference" -> r.obj("type").text("text").let { text -> if (text == "Vaccinations") Category.VACCINE else Category.entries.find { it.label == text } } ?: Category.DOCUMENT
        else -> Category.OTHER
    }
}

/**
 * The bytes of a PDF's base64 [data] in resource [key]: blanks and line breaks, which FHIR allows in base64Binary, are
 * skipped (review B27); anything else unreadable is said in French, naming the resource.
 */
internal fun pdfData(data: String, key: String): ByteArray = try {
    java.util.Base64.getDecoder().decode(data.filterNot { it.isWhitespace() })
} catch (e: IllegalArgumentException) {
    throw IllegalArgumentException("Le PDF de $key est illisible : son contenu (base64) est abîmé.")
}

fun checkPdf(bytes: ByteArray) {
    require(isPdf(bytes)) { "Un PDF valide de 25 Mo maximum est attendu." }
}
/** What [checkPdf] accepts: a PDF header, 25 MB at most. */
fun isPdf(bytes: ByteArray): Boolean =
    bytes.size in 5..(25 * 1024 * 1024) && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte() && bytes[4] == '-'.code.toByte()
