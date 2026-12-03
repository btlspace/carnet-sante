package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class RelationsTest {
    private fun entry(id: String, profile: String = "a", date: String = "2026-11-12", category: Category = Category.CONSULTATION) = Entry(
        id = id, profileId = profile, category = category, title = id, date = date,
        resource = buildJsonObject { put("resourceType", "Encounter") }
    )
    private val state = Snapshot(
        profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")),
        entries = listOf(entry("c1"), entry("o1", date = "2026-11-12T10:00:00+01:00", category = Category.PRESCRIPTION),
            entry("x1", date = "2026-11-20", category = Category.EXAM), entry("l1", "b")),
    ).validate()
    private fun invalid(block: () -> Unit) = assertEquals("Lien entre éléments invalide.", assertFailsWith<IllegalArgumentException> { block() }.message)

    @Test fun relateIsReadBothWays() {
        val next = state.relate("c1", "o1").relate("x1", "c1")
        assertEquals(listOf("o1"), next.entries.single { it.id == "c1" }.related)
        assertEquals(listOf("x1", "o1"), next.relatedTo("c1").map { it.id })
        assertEquals(listOf("c1"), next.relatedTo("o1").map { it.id })
        // Already linked either way: nothing changes.
        assertSame(next, next.relate("o1", "c1")); assertSame(next, next.relate("c1", "o1"))
        // A revision of an entry stores the link once.
        assertEquals(2, next.entries.single { it.id == "c1" }.version)
        val apart = next.unrelate("o1", "c1").unrelate("c1", "x1")
        assertEquals(emptyList(), apart.relatedTo("c1")); assertEquals(3, apart.entries.single { it.id == "c1" }.version)
        assertSame(apart, apart.unrelate("c1", "o1"))
    }
    @Test fun relatedToLeavesOutInactiveEntries() {
        val next = state.relate("c1", "o1").let { s -> s.copy(entries = s.entries.map { if (it.id == "o1") it.copy(active = false) else it }) }
        assertEquals(emptyList(), next.relatedTo("c1"))
    }
    @Test fun relationsAcrossProfilesAreRefused() {
        invalid { state.relate("c1", "l1") }
        invalid { state.relate("c1", "inconnu") }
        // An imported or restored snapshot with such a link is refused by validation, not a crash.
        invalid { state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("l1")) else it }).validate() }
        invalid { state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("absent")) else it }).validate() }
    }
    @Test fun selfRelationIsRefused() {
        invalid { state.relate("c1", "c1") }
        invalid { state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("c1")) else it }).validate() }
    }
    @Test fun duplicateRelationsAreRefused() {
        invalid { state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("o1", "o1")) else it }).validate() }
        invalid { state.copy(entries = state.entries.map { when (it.id) { "c1" -> it.copy(related = listOf("o1")); "o1" -> it.copy(related = listOf("c1")); else -> it } }).validate() }
    }
    @Test fun deleteEntryDropsItsRelations() {
        val linked = state.relate("c1", "o1").relate("x1", "o1").relate("c1", "x1")
        val next = linked.deleteEntry("o1")
        assertEquals(listOf("x1"), next.entries.single { it.id == "c1" }.related)
        assertEquals(emptyList(), next.entries.single { it.id == "x1" }.related)
        val c = next.changesFrom(linked)
        assertEquals(listOf("o1"), c.entries.deletes)
        assertEquals(setOf("c1", "x1"), c.entries.upserts.map { it.id }.toSet())
        assertEquals(linked.entries.single { it.id == "c1" }.version + 1, next.entries.single { it.id == "c1" }.version)
        // An entry that did not name the deleted one is not rewritten.
        assertEquals(listOf("o1"), linked.deleteEntry("o1").changesFrom(linked).entries.deletes)
        assertEquals(emptySet(), state.relate("c1", "o1").deleteEntry("x1").changesFrom(state.relate("c1", "o1")).entries.upserts.map { it.id }.toSet())
    }
    @Test fun oldEntryJsonWithoutRelatedStillDecodes() {
        val old = """{"id":"e1","profileId":"a","category":"CONSULTATION","title":"Consultation","resource":{"resourceType":"Encounter"}}"""
        val e = json.decodeFromString(Entry.serializer(), old)
        assertEquals(emptyList(), e.related)
        assertEquals(e, json.decodeFromString(Entry.serializer(), json.encodeToString(Entry.serializer(), e)))
    }
    @Test fun putEntryRelatesTheSavedEntry() {
        val order = entry("o2", category = Category.PRESCRIPTION)
        val next = state.putEntry(order, relatedTo = "c1")
        assertEquals(listOf("c1"), next.entries.single { it.id == "o2" }.related)
        assertEquals(listOf("o2"), next.relatedTo("c1").map { it.id })
        // Saved again with the same link: still one.
        // A new linked entry is stored once, at its first version.
        assertEquals(1, next.entries.single { it.id == "o2" }.version)
        assertEquals(listOf("c1"), next.putEntry(next.entries.single { it.id == "o2" }, relatedTo = "c1").entries.single { it.id == "o2" }.related)
        // Linked the other way already: no second link.
        assertEquals(emptyList(), state.relate("c1", "o1").putEntry(state.entries.single { it.id == "o1" }, relatedTo = "c1").entries.single { it.id == "o1" }.related)
        invalid { state.putEntry(entry("o3", category = Category.PRESCRIPTION), relatedTo = "l1") }
    }
    @Test fun revisionKeepsTheLinks() {
        val prior = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Généraliste", "2026-11-12")).copy(related = listOf("o1"))
        assertEquals(listOf("o1"), Clinical.revise(prior, ClinicalInput(Category.CONSULTATION, "Généraliste revu", "2026-11-12")).related)
    }
    @Test fun replacedImportKeepsTheLinksItHeld() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Alice"}]}},{"resource":{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Poids"},"subject":{"reference":"Patient/p"},"valueQuantity":{"value":70,"unit":"kg"}}}]}"""
        val first = Fhir.apply(state, Fhir.preview(raw), mapOf("Patient/p" to "a"))
        val imported = first.entries.single { it.source == Source.FHIR }.id
        val linked = first.relate(imported, "c1")
        val replaced = Fhir.apply(linked, Fhir.preview(raw.replace("70", "71")), mapOf("Patient/p" to "a"), replaceConflicts = true)
        assertEquals(listOf(imported), replaced.relatedTo("c1").map { it.id })
    }
    @Test fun putEntryAlreadyLinkedStillValidates() {
        val linked = state.relate("c1", "o1")
        // The edited entry names a record deleted since the form opened; the link asked for already exists.
        val stale = linked.entries.single { it.id == "c1" }.copy(related = listOf("o1", "supprimé"))
        invalid { linked.putEntry(stale, relatedTo = "o1") }
        invalid { linked.putEntry(stale.copy(related = listOf("supprimé"), id = "c1"), relatedTo = null) }
    }
    @Test fun healthConnectEntriesAreNotLinked() {
        val steps = entry("hc1", category = Category.ACTIVITY).copy(source = Source.HEALTH_CONNECT, sourceKey = "daily:Steps:2026-11-12")
        val withSteps = state.copy(entries = state.entries + steps).validate()
        invalid { withSteps.relate("c1", "hc1") }
        invalid { withSteps.relate("hc1", "c1") }
        invalid { withSteps.putEntry(entry("o2", category = Category.PRESCRIPTION), relatedTo = "hc1") }
        invalid { withSteps.copy(entries = withSteps.entries.map { if (it.id == "hc1") it.copy(related = listOf("c1")) else it }).validate() }
        // Imported records are Carnet records: they may be linked.
        val imported = entry("f1").copy(source = Source.FHIR, sourceKey = "Encounter/e")
        assertEquals(listOf("f1"), state.copy(entries = state.entries + imported).relate("c1", "f1").relatedTo("c1").map { it.id })
    }
    @Test fun danglingRelationsAreDroppedWhenReading() {
        val stored = state.copy(entries = state.entries.map { if (it.id == "c1") it.copy(related = listOf("absent", "o1")) else it })
        invalid { stored.validate() }
        val read = stored.withoutDanglingRelations().validate()
        assertEquals(listOf("o1"), read.entries.single { it.id == "c1" }.related)
        assertSame(state, state.withoutDanglingRelations())
    }
    private fun bundle(vararg resources: String) =
        """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Alice"}]}},""" +
            resources.joinToString(",") { """{"resource":$it}""" } + "]}"
    private fun extension(reference: String) = """{"url":"${Fhir.RELATED_RECORD}","valueReference":{"reference":"$reference"}}"""
    private fun Snapshot.imported(key: String) = entries.single { it.source == Source.FHIR && it.sourceKey == key }
    /** Each link of the imported records, as the pair of their FHIR keys. */
    private fun Snapshot.importedLinks() = entries.filter { it.source == Source.FHIR }.flatMap { e -> e.related.map { setOf(e.sourceKey, entries.single { o -> o.id == it }.sourceKey) } }.toSet()
    @Test fun importDropsRelationToMissingRecord() {
        val visit = """{"resourceType":"Encounter","id":"visit","status":"finished","class":{"code":"AMB"},"subject":{"reference":"Patient/p"}}"""
        val request = """{"resourceType":"MedicationRequest","id":"ord","status":"active","intent":"order","medicationCodeableConcept":{"text":"Lévothyrox"},"subject":{"reference":"Patient/p"},"encounter":{"reference":"Encounter/visit"},
            "groupIdentifier":{"system":"https://carnet.invalid/fhir/prescription","value":"ord"}}"""
        // A reference to a later line of a prescription links the prescription, that is its line 1.
        val line2 = """{"resourceType":"MedicationRequest","id":"ord-2","status":"active","intent":"order","medicationCodeableConcept":{"text":"Vitamine D"},"subject":{"reference":"Patient/p"},"groupIdentifier":{"system":"https://carnet.invalid/fhir/prescription","value":"ord"}}"""
        val dose = """{"resourceType":"Observation","id":"dose","status":"final","code":{"text":"TSH"},"subject":{"reference":"Patient/p"},"extension":[${extension("MedicationRequest/ord-2")}]}"""
        // Records the file does not hold, itself, the patient, and malformed references: none becomes a link, none crashes.
        val weight = """{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Poids"},"subject":{"reference":"Patient/p"},"encounter":{"reference":"Encounter/absent"},
            "extension":[${extension("MedicationRequest/absent")},${extension("Observation/o")},${extension("Patient/p")},${extension("")},{"url":"${Fhir.RELATED_RECORD}","valueReference":"Encounter/visit"},
            {"url":"${Fhir.RELATED_RECORD}","valueReference":{"reference":12}},{"url":"${Fhir.RELATED_RECORD}","valueReference":{"reference":{"x":1}}},{"url":"${Fhir.RELATED_RECORD}"},"texte",12]}"""
        val malformed = listOf(""""encounter":"Encounter/visit"""", """"encounter":[{"reference":"Encounter/visit"}]""", """"context":{"encounter":"Encounter/visit"}""", """"extension":{"url":"${Fhir.RELATED_RECORD}"}""")
            .mapIndexed { n, field -> """{"resourceType":"Observation","id":"m$n","status":"final","code":{"text":"Tension"},"subject":{"reference":"Patient/p"},$field}""" }
        val raw = bundle(visit, request, line2, dose, weight, *malformed.toTypedArray())
        val next = Fhir.apply(state, Fhir.preview(raw), mapOf("Patient/p" to "a")).validate()
        assertEquals(setOf(setOf("Encounter/visit", "MedicationRequest/ord"), setOf("Observation/dose", "MedicationRequest/ord")), next.importedLinks())
        assertEquals(listOf("MedicationRequest/ord"), next.relatedTo(next.imported("Encounter/visit").id).map { it.sourceKey })
        // Records imported earlier from another file are not this file's: another source may use the same ids.
        val later = """{"resourceType":"Observation","id":"o9","status":"final","code":{"text":"Pouls"},"subject":{"reference":"Patient/p"},"encounter":{"reference":"Encounter/visit"},
            "extension":[${extension("MedicationRequest/ord")},${extension("Encounter/visit")}]}"""
        val again = Fhir.apply(next, Fhir.preview(bundle(later)), mapOf("Patient/p" to "a")).validate()
        assertEquals(emptyList(), again.imported("Observation/o9").related)
        assertEquals(next.importedLinks(), again.importedLinks())
    }
    @Test fun labResultsAreLinkedThroughTheirReport() {
        val visit = """{"resourceType":"Encounter","id":"visit","status":"finished","class":{"code":"AMB"},"subject":{"reference":"Patient/p"}}"""
        fun result(id: String) = """{"resourceType":"Observation","id":"$id","status":"final","code":{"text":"$id"},"subject":{"reference":"Patient/p"},"encounter":{"reference":"Encounter/visit"},"extension":[${extension("Encounter/visit")}]}"""
        val report = """{"resourceType":"DiagnosticReport","id":"dr","status":"final","code":{"text":"Bilan"},"subject":{"reference":"Patient/p"},"encounter":{"reference":"Encounter/visit"},
            "result":[{"reference":"Observation/r1"},{"reference":"Observation/r2"}]}"""
        // The visit pointing at a result is dropped too: the report carries the link for its results.
        val visitToResult = visit.replace(""""status":"finished"""", """"status":"finished","extension":[${extension("Observation/r1")}]""")
        val next = Fhir.apply(state, Fhir.preview(bundle(visitToResult, report, result("r1"), result("r2"))), mapOf("Patient/p" to "a")).validate()
        assertEquals(setOf(setOf("Encounter/visit", "DiagnosticReport/dr")), next.importedLinks())
    }
    @Test fun unlinkClearsTheEncounterReference() {
        val visit = """{"resourceType":"Encounter","id":"visit","status":"finished","class":{"code":"AMB"},"subject":{"reference":"Patient/p"}}"""
        val request = """{"resourceType":"MedicationRequest","id":"ord","status":"active","intent":"order","medicationCodeableConcept":{"text":"Lévothyrox"},"subject":{"reference":"Patient/p"},"encounter":{"reference":"Encounter/visit"}}"""
        val letter = """{"resourceType":"DocumentReference","id":"letter","status":"current","description":"Courrier","content":[{"attachment":{"title":"Courrier"}}],"subject":{"reference":"Patient/p"},"context":{"encounter":[{"reference":"Encounter/visit"},{"reference":"Encounter/elsewhere"}]}}"""
        // An encounter of another system, not in the vault, stays: it is the resource's own data.
        val weight = """{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Poids"},"subject":{"reference":"Patient/p"},"encounter":{"reference":"Encounter/elsewhere"}}"""
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("a", "Alice"))), Fhir.preview(bundle(visit, request, letter, weight)), mapOf("Patient/p" to "a")).validate()
        val visitId = imported.imported("Encounter/visit").id
        val apart = imported.unrelate(imported.imported("MedicationRequest/ord").id, visitId).unrelate(imported.imported("DocumentReference/letter").id, visitId)
        // Removing the link removes the reference that made it, in the same revision of the record.
        val request0 = imported.imported("MedicationRequest/ord"); val request1 = apart.imported("MedicationRequest/ord")
        assertFalse(request1.resource.containsKey("encounter")); assertEquals(request0.version + 1, request1.version)
        assertEquals(listOf("Encounter/elsewhere"), apart.imported("DocumentReference/letter").resource.obj("context").array("encounter").map { it.jsonObject.text("reference") })
        assertEquals(imported.imported("Encounter/visit"), apart.imported("Encounter/visit"))
        val bundle = Fhir.export(apart, Selection("a", categories = setOf(Category.PRESCRIPTION, Category.DOCUMENT, Category.MEASURE)))
        val resources = bundle.array("entry").map { it.jsonObject.obj("resource") }
        assertTrue(resources.none { it.text("resourceType") == "Encounter" }, "the consultation is no longer pulled into the export")
        assertFalse(resources.single { it.text("resourceType") == "MedicationRequest" }.containsKey("encounter"))
        assertEquals(listOf("Encounter/elsewhere"), resources.single { it.text("resourceType") == "DocumentReference" }.obj("context").array("encounter").map { it.jsonObject.text("reference") })
        assertEquals("Encounter/elsewhere", resources.single { it.text("resourceType") == "Observation" }.obj("encounter").text("reference"))
        // Exported with the consultation, the removed links do not come back on import.
        val all = Fhir.export(apart, Selection("a"))
        val again = Fhir.apply(Snapshot(profiles = listOf(Profile("a", "Alice"))), Fhir.preview(all.toString()), mapOf("Patient/a" to "a")).validate()
        assertTrue(again.entries.all { it.related.isEmpty() })
    }
    @Test fun encounterReferenceWithoutLinkIsExportedAsBefore() {
        val visit = """{"resourceType":"Encounter","id":"visit","status":"finished","class":{"code":"AMB"},"subject":{"reference":"Patient/p"}}"""
        val weight = """{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Poids"},"subject":{"reference":"Patient/p"},"encounter":{"reference":"Encounter/visit"}}"""
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("a", "Alice"))), Fhir.preview(bundle(visit, weight)), mapOf("Patient/p" to "a")).validate()
        // A vault that imported the file before links existed holds the reference without the link: it keeps the file's data.
        val old = imported.copy(entries = imported.entries.map { it.copy(related = emptyList()) }).validate()
        val resources = Fhir.export(old, Selection("a", category = Category.MEASURE)).array("entry").map { it.jsonObject.obj("resource") }
        val visitId = old.imported("Encounter/visit").id
        assertEquals("Encounter/$visitId", resources.single { it.text("resourceType") == "Observation" }.obj("encounter").text("reference"))
        assertEquals(listOf(visitId), resources.filter { it.text("resourceType") == "Encounter" }.map { it.text("id") })
    }
    @Test fun linkRoundTrips() {
        val p = Profile("a", "Alice")
        val visit = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Suivi annuel", "2026-11-03"), id = "visit").copy(related = listOf("lab"))
        val followUp = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Contrôle", "2026-11-20"), id = "follow-up").copy(related = listOf("visit"))
        val prescription = Clinical.create("a", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-03", lines = listOf(PrescriptionLine("Lévothyrox 75 µg"), PrescriptionLine("Vitamine D"))), id = "ord")
            .copy(related = listOf("visit"))
        val lab = Clinical.create("a", ClinicalInput(Category.LAB, "Bilan", "2026-11-03", results = listOf(ResultInput("CRP", "0.5", "mg/L"))), id = "lab").copy(related = listOf("ord"))
        val source = Snapshot(profiles = listOf(p), entries = listOf(visit, followUp, prescription, lab)).validate()
        val raw = Fhir.export(source, Selection("a")).toString()
        val expected = setOf(setOf("Encounter/visit", "DiagnosticReport/lab"), setOf("Encounter/follow-up", "Encounter/visit"),
            setOf("MedicationRequest/ord", "Encounter/visit"), setOf("DiagnosticReport/lab", "MedicationRequest/ord"))
        val empty = Snapshot(profiles = listOf(p))
        val first = Fhir.apply(empty, Fhir.preview(raw), mapOf("Patient/${p.id}" to "a")).validate()
        assertEquals(expected, first.importedLinks())
        assertTrue(first.entries.none { it.sourceKey == "MedicationRequest/ord-2" }, "the second line belongs to the prescription")
        // Importing the same file again changes nothing, with or without replacing.
        assertEquals(first, Fhir.apply(first, Fhir.preview(raw), mapOf("Patient/${p.id}" to "a")))
        assertEquals(first, Fhir.apply(first, Fhir.preview(raw), mapOf("Patient/${p.id}" to "a"), replaceConflicts = true))
        // Exported again from the vault it came into, the links come back the same.
        val reexported = Fhir.export(first, Selection("a"))
        val ordLines = reexported.array("entry").map { it.jsonObject.obj("resource") }.filter { it.text("resourceType") == "MedicationRequest" }
        assertEquals(listOf(true, false), ordLines.map { it.containsKey("encounter") }, "the encounter of the link is on line 1 only, as in the first export")
        val again = Fhir.apply(empty, Fhir.preview(reexported.toString()), mapOf("Patient/${p.id}" to "a")).validate()
        val firstKeys = first.entries.associate { "${it.resource.text("resourceType")}/${it.id}" to it.sourceKey }
        assertEquals(expected, again.importedLinks().map { pair -> pair.map { firstKeys.getValue(it) }.toSet() }.toSet())
        // A link added here meanwhile is kept, a link of the file already held the other way is not stored twice.
        val ordId = first.imported("MedicationRequest/ord").id; val visitId = first.imported("Encounter/visit").id
        val edited = first.unrelate(ordId, visitId).relate(visitId, ordId).relate(first.imported("Encounter/follow-up").id, ordId)
        val reimported = Fhir.apply(edited, Fhir.preview(raw.replace("Suivi annuel", "Suivi")), mapOf("Patient/${p.id}" to "a"), replaceConflicts = true).validate()
        assertEquals(expected + setOf(setOf("Encounter/follow-up", "MedicationRequest/ord")), reimported.importedLinks())
    }
}
