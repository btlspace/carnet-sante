package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class CoreTest {
    private val parent = Profile("parent", "Alice")
    private val child = Profile("child", "Lou")
    private fun entry(id: String = "e", profile: String = "parent") = Entry(
        id = id, profileId = profile, category = Category.MEASURE, title = "Poids",
        date = "2026-11-17", resource = Json.parseToJsonElement("""{"resourceType":"Observation","status":"final","code":{"text":"Poids"},"valueQuantity":{"value":70,"unit":"kg"}}""").jsonObject
    )

    @Test fun crossProfileLinksAreRejected() {
        val state = Snapshot(profiles = listOf(parent, child), entries = listOf(entry()), dossiers = listOf(Dossier("knee", "child", "Genou")))
        assertFailsWith<IllegalArgumentException> { state.link("knee", "e") }
        assertTrue(state.links.isEmpty())
    }
    @Test fun deletingProfileRemovesOnlyItsOwnedContent() {
        val state = Snapshot(profiles = listOf(parent, child), entries = listOf(entry(), entry("c", "child")))
        val result = state.deleteProfile("parent")
        assertEquals(listOf("c"), result.entries.map { it.id })
        assertEquals(listOf("child"), result.profiles.map { it.id })
    }
    @Test fun oneEntryCanBelongToTwoDossiersWithoutDuplication() {
        val state = Snapshot(profiles = listOf(parent), entries = listOf(entry()), dossiers = listOf(Dossier("a", "parent", "Genou"), Dossier("b", "parent", "Suivi")))
            .link("a", "e").link("b", "e").link("a", "e")
        assertEquals(1, state.entries.size)
        assertEquals(2, state.links.size)
    }
    @Test fun fhirExportDoesNotContainChildData() {
        val state = Snapshot(profiles = listOf(parent, child), entries = listOf(entry(), entry("childRecord", "child")))
        val bundle = Fhir.export(state, Selection("parent"))
        assertFalse(bundle.toString().contains("Lou"))
        assertFalse(bundle.toString().contains("childRecord"))
        assertEquals("Bundle", bundle["resourceType"]!!.jsonPrimitive.content)
        assertEquals("Patient/parent", bundle["entry"]!!.jsonArray[1].jsonObject["resource"]!!.jsonObject["subject"]!!.jsonObject["reference"]!!.jsonPrimitive.content)
    }
    @Test fun importingTwiceIsIdempotentAndChangedValuesAreConflicts() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Alice"}]}},{"resource":{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Poids"},"subject":{"reference":"Patient/p"},"valueQuantity":{"value":70,"unit":"kg"}}}]}"""
        val preview = Fhir.preview(raw)
        val first = Fhir.apply(Snapshot(profiles = listOf(parent)), preview, mapOf("Patient/p" to "parent"))
        val second = Fhir.apply(first, preview, mapOf("Patient/p" to "parent"))
        assertEquals(first.entries, second.entries)
        val changed = Fhir.preview(raw.replace("70", "71"))
        assertFailsWith<ImportConflict> { Fhir.apply(first, changed, mapOf("Patient/p" to "parent")) }
        assertEquals(1, Fhir.apply(first, changed, mapOf("Patient/p" to "parent"), replaceConflicts = true).entries.size)
    }
    @Test fun importedListItemWithoutReferenceLinksNothing() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Alice"}]}},{"resource":{"resourceType":"List","id":"l","status":"current","mode":"working","title":"Genou","subject":{"reference":"Patient/p"},"entry":[{"item":{"display":"Radio sans référence"}}]}}]}"""
        val manual = entry("manual")
        val imported = Fhir.apply(Snapshot(profiles = listOf(parent), entries = listOf(manual)), Fhir.preview(raw), mapOf("Patient/p" to "parent"))
        assertEquals("Genou", imported.dossiers.single().title)
        assertTrue(imported.links.isEmpty(), "Une saisie manuelle a été rattachée au dossier importé : ${imported.links}")
    }
    @Test fun mixedPatientReferenceIsRejected() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"a"}},{"resource":{"resourceType":"Patient","id":"b"}},{"resource":{"resourceType":"Observation","id":"o","status":"final","code":{"text":"x"},"subject":{"reference":"Patient/a"},"derivedFrom":[{"reference":"Patient/b"}]}}]}"""
        assertFailsWith<IllegalArgumentException> { Fhir.preview(raw) }
    }
    @Test fun futureFhirVersionIsNotSilentlyImported() {
        assertFailsWith<IllegalArgumentException> { Fhir.preview("""{"resourceType":"Bundle","fhirVersion":"5.0.0","type":"collection","entry":[]}""") }
    }
    @Test fun attachmentAndDossierSurviveFhirRoundTrip() {
        val doc = entry("doc").copy(category = Category.DOCUMENT, resource = buildJsonObject { put("resourceType", "DocumentReference"); put("status", "current") }, attachmentIds = listOf("pdf"))
        val bytes = "%PDF-1.4\nhello".toByteArray()
        val state = Snapshot(profiles = listOf(parent), entries = listOf(doc), documents = listOf(Document("pdf", "parent", "radio.pdf", Crypto.sha256(bytes), bytes.size.toLong())), dossiers = listOf(Dossier("k", "parent", "Genou")), links = listOf(Link("k", "doc")))
        val bundle = Fhir.export(state, Selection("parent"), mapOf("pdf" to bytes))
        val preview = Fhir.preview(bundle.toString())
        val restored = Fhir.apply(Snapshot(profiles = listOf(parent)), preview, mapOf("Patient/parent" to "parent"))
        assertEquals("Genou", restored.dossiers.single().title)
        assertEquals(1, restored.links.size)
        assertEquals(1, restored.documents.size)
        assertEquals(Crypto.sha256(bytes), restored.documents.single().sha256)
    }
    @Test fun csvEscapesQuotesAndFormulaPrefixes() {
        val state = Snapshot(profiles = listOf(parent), entries = listOf(entry().copy(title = "=HYPERLINK(\"evil\")")))
        val csv = Exports.csv(state, Selection("parent")).values.single()
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"evil\"\")\""))
    }
    @Test fun archiveRequiresPasswordAndDetectsTampering() {
        val state = Snapshot(profiles = listOf(parent), entries = listOf(entry()))
        val encrypted = java.io.ByteArrayOutputStream().also { Archives.backup(state, { error("no document") }, "une longue phrase secrète".toCharArray(), it) }.toByteArray()
        fun restore(bytes: ByteArray, password: String) = Archives.restore(bytes.inputStream(), password.toCharArray()) { _, _ -> error("no document") }
        assertFalse(encrypted.toString(Charsets.ISO_8859_1).contains("Alice"))
        assertEquals(state, restore(encrypted, "une longue phrase secrète"))
        assertFails { restore(encrypted, "un autre secret") }
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
        assertFails { restore(encrypted, "une longue phrase secrète") }
    }
    @Test fun backupRejectsMissingOrMismatchedDocuments() {
        val state = Snapshot(profiles = listOf(parent), documents = listOf(Document("pdf", "parent", "r.pdf", "wrong", 3)))
        assertFailsWith<IllegalArgumentException> { Archives.backup(state, { byteArrayOf(1, 2, 3) }, "longue phrase test".toCharArray(), java.io.ByteArrayOutputStream()) }
    }
    @Test fun ciphertextIsBoundToItsDocumentId() {
        val key = Crypto.randomKey()
        val encrypted = Crypto.encrypt(key, "medical".toByteArray(), "doc-a")
        assertEquals("medical", Crypto.decrypt(key, encrypted, "doc-a").decodeToString())
        assertFails { Crypto.decrypt(key, encrypted, "doc-b") }
    }
    @Test fun syncNeverPublishesChildOrImportedRecords() {
        val config = SyncConfig(profileId = "parent", writeTypes = setOf("Weight"))
        assertTrue(SyncPolicy.canPublish(entry(), "Weight", config))
        assertFalse(SyncPolicy.canPublish(entry(profile = "child"), "Weight", config))
        assertFalse(SyncPolicy.canPublish(entry().copy(source = Source.FHIR), "Weight", config))
        assertFalse(SyncPolicy.canPublish(entry().copy(source = Source.HEALTH_CONNECT), "Weight", config))
        assertFalse(SyncPolicy.canPublish(entry(), "Height", config))
    }
    @Test fun deletedHealthRecordIsRetainedOnlyAsInactiveHistory() {
        val e = entry().copy(source = Source.HEALTH_CONNECT, sourceKey = "hc-1")
        val state = Snapshot(profiles = listOf(parent), entries = listOf(e), dossiers = listOf(Dossier("d", "parent", "Suivi")), links = listOf(Link("d", "e")))
        val result = SyncPolicy.sourceDeleted(state, "parent", "hc-1")
        assertFalse(result.entries.single().active)
        assertEquals(0, result.select(Selection("parent")).size)
        assertEquals(1, result.links.size)
    }
    @Test fun restoredManualDataIsNotScheduledForRepublication() {
        val result = SyncPolicy.afterRestore(Snapshot(profiles = listOf(parent), entries = listOf(entry())))
        assertEquals(result.entries.single().version, result.entries.single().publishedVersion)
        assertEquals("", result.sync.profileId)
    }
    @Test fun aNonPdfBinaryLinkedFromAReportIsKeptAndExportedAgain() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Alice"}]}},""" +
            """{"resource":{"resourceType":"DiagnosticReport","id":"r","status":"final","code":{"text":"Radiographie"},"subject":{"reference":"Patient/p"},"presentedForm":[{"contentType":"image/png","url":"Binary/img","title":"Cliché"}]}},""" +
            """{"resource":{"resourceType":"Binary","id":"img","contentType":"image/png","data":"iVBORw0KGgo="}}]}"""
        val state = Fhir.apply(Snapshot(profiles = listOf(parent)), Fhir.preview(raw), mapOf("Patient/p" to "parent"))
        // Kept as its own record, like a Binary nothing links to, instead of being dropped.
        val image = state.entries.single { it.resource.text("resourceType") == "Binary" }
        assertEquals("iVBORw0KGgo=", image.resource.text("data"))
        val bundle = Fhir.export(state, Selection("parent")).toString()
        assertTrue(bundle.contains("iVBORw0KGgo="))
        assertTrue(bundle.contains("Binary/${image.id}"))
    }
    @Test fun aLinkedImageGoesOnlyToThePatientWhoseReportLinksIt() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[""" +
            """{"resource":{"resourceType":"Patient","id":"a","name":[{"text":"Alice"}]}},{"resource":{"resourceType":"Patient","id":"b","name":[{"text":"Lou"}]}},""" +
            """{"resource":{"resourceType":"DiagnosticReport","id":"r","status":"final","code":{"text":"Radiographie"},"subject":{"reference":"Patient/a"},"presentedForm":[{"contentType":"image/png","url":"Binary/img"}]}},""" +
            """{"resource":{"resourceType":"Observation","id":"o","status":"final","code":{"text":"Poids"},"subject":{"reference":"Patient/b"},"valueQuantity":{"value":20,"unit":"kg"}}},""" +
            """{"resource":{"resourceType":"Binary","id":"img","contentType":"image/png","data":"iVBORw0KGgo="}},""" +
            """{"resource":{"resourceType":"Binary","id":"loose","contentType":"text/plain","data":"aGk="}}]}"""
        val state = Fhir.apply(Snapshot(profiles = listOf(parent, child)), Fhir.preview(raw), mapOf("Patient/a" to "parent", "Patient/b" to "child"))
        assertEquals(listOf("parent"), state.entries.filter { it.sourceKey == "Binary/img" }.map { it.profileId })
        // A Binary nothing links to is unchanged: it still goes to every mapped profile.
        assertEquals(setOf("parent", "child"), state.entries.filter { it.sourceKey == "Binary/loose" }.map { it.profileId }.toSet())
    }
    @Test fun aBinaryLinkedFromTwoPatientsIsRefused() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[""" +
            """{"resource":{"resourceType":"Patient","id":"a","name":[{"text":"Alice"}]}},{"resource":{"resourceType":"Patient","id":"b","name":[{"text":"Lou"}]}},""" +
            """{"resource":{"resourceType":"DiagnosticReport","id":"ra","status":"final","code":{"text":"Radiographie"},"subject":{"reference":"Patient/a"},"presentedForm":[{"contentType":"image/png","url":"Binary/img"}]}},""" +
            """{"resource":{"resourceType":"DiagnosticReport","id":"rb","status":"final","code":{"text":"Radiographie"},"subject":{"reference":"Patient/b"},"presentedForm":[{"contentType":"image/png","url":"Binary/img"}]}},""" +
            """{"resource":{"resourceType":"Binary","id":"img","contentType":"image/png","data":"iVBORw0KGgo="}}]}"""
        val e = assertFailsWith<IllegalArgumentException> { Fhir.preview(raw) }
        assertEquals("Une ressource relie plusieurs patients. Import refusé pour préserver la séparation des profils.", e.message)
    }
    @Test fun aPdfLinkedFromTwoPatientsReportsGoesToEachProfile() {
        val raw = """{"resourceType":"Bundle","type":"collection","entry":[""" +
            """{"resource":{"resourceType":"Patient","id":"a","name":[{"text":"Alice"}]}},{"resource":{"resourceType":"Patient","id":"b","name":[{"text":"Lou"}]}},""" +
            """{"resource":{"resourceType":"DiagnosticReport","id":"ra","status":"final","code":{"text":"Bilan"},"subject":{"reference":"Patient/a"},"presentedForm":[{"contentType":"application/pdf","url":"Binary/pdf"}]}},""" +
            """{"resource":{"resourceType":"DiagnosticReport","id":"rb","status":"final","code":{"text":"Bilan"},"subject":{"reference":"Patient/b"},"presentedForm":[{"contentType":"application/pdf","url":"Binary/pdf"}]}},""" +
            """{"resource":{"resourceType":"Binary","id":"pdf","contentType":"application/pdf","data":"JVBERi0xLjQK"}}]}"""
        // A PDF becomes each linking profile's own document: nothing of one patient lands in the other's record.
        val state = Fhir.apply(Snapshot(profiles = listOf(parent, child)), Fhir.preview(raw), mapOf("Patient/a" to "parent", "Patient/b" to "child"))
        assertEquals(setOf("parent", "child"), state.documents.map { it.profileId }.toSet())
        state.entries.filter { it.category == Category.LAB }.forEach { report ->
            assertEquals(state.documents.single { it.profileId == report.profileId }.id, report.attachmentIds.single())
        }
        assertTrue(state.entries.none { it.resource.text("resourceType") == "Binary" })
    }
    @Test fun aPressureListingDiastolicFirstReadsSystolicFirst() {
        val e = Clinical.create("p", ClinicalInput(Category.MEASURE, "Tension", "2026-11-17T08:00:00+01:00", measure = "BloodPressure", value = "120", secondValue = "80"))
        val reversed = e.copy(resource = JsonObject(e.resource + ("component" to JsonArray(e.resource.array("component").reversed()))))
        assertEquals("120 / 80 mmHg", Clinical.summary(reversed))
        assertEquals(listOf("120", "80"), Clinical.componentQuantities(reversed).map { it.text("value").removeSuffix(".0") })
    }
    @Test fun aPressureRowOfTheCsvHasItsValueAndUnit() {
        val e = Clinical.create("p", ClinicalInput(Category.MEASURE, "Tension", "2026-11-17T08:00:00+01:00", measure = "BloodPressure", value = "120", secondValue = "80"))
        val w = Clinical.create("p", ClinicalInput(Category.MEASURE, "Poids", "2026-11-17T08:05:00+01:00", measure = "Weight", value = "70"))
        val lines = Exports.csv(Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(e, w)), Selection("p")).getValue("measure.csv").split("\r\n")
        val pressure = lines.single { it.contains(e.id) }
        assertEquals(listOf(e.id, e.date, "Tension", "", "120 / 80", "mmHg"), pressure.removeSurrounding("\"").split("\",\"").take(6))
        // Every row keeps the header's eight cells.
        assertTrue(lines.all { it.split("\",\"").size == 8 || it == lines.first() })
        assertEquals(8, lines.first().split(",").size)
    }
    @Test fun aPressureCodeOfAnotherSystemIsNotTakenForLoinc() {
        val e = Clinical.create("p", ClinicalInput(Category.MEASURE, "Tension", "2026-11-17T08:00:00+01:00", measure = "BloodPressure", value = "120", secondValue = "80"))
        // Another code system that happens to use the same codes, listed the other way round: array order stays.
        val foreign = JsonArray(e.resource.array("component").reversed().map { c ->
            val o = c.jsonObject; val code = o.obj("code").array("coding").first().jsonObject.text("code")
            JsonObject(o + ("code" to buildJsonObject { putJsonArray("coding") { add(buildJsonObject { put("system", "https://example.test/codes"); put("code", code) }) } }))
        })
        val other = e.copy(resource = JsonObject(e.resource + ("component" to foreign)))
        assertEquals(listOf("80", "120"), Clinical.componentQuantities(other).map { it.text("value").removeSuffix(".0") })
        // A coding without system is still read by its code.
        val bare = e.copy(resource = JsonObject(e.resource + ("component" to JsonArray(foreign.map { c -> val o = c.jsonObject
            JsonObject(o + ("code" to buildJsonObject { putJsonArray("coding") { add(buildJsonObject { put("code", o.obj("code").array("coding").first().jsonObject.text("code")) }) } })) }))))
        assertEquals(listOf("120", "80"), Clinical.componentQuantities(bare).map { it.text("value").removeSuffix(".0") })
    }
}
