package fr.carnetsante.core

import kotlinx.serialization.json.*
import kotlin.test.*

class PrescriptionLinesTest {
    @Test fun eachLineKeepsItsOwnRules() {
        val input = ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", practitioner = "Dr Martin", lines = listOf(
            PrescriptionLine("Lévothyrox 75 µg", "1 comprimé", "1 fois par jour", "3 mois", 2, "le matin à jeun"),
            PrescriptionLine("Paracétamol 1 g", "1 comprimé si douleur", "3 fois par jour maximum", "5 jours"),
            PrescriptionLine(""),
        ))
        val e = Clinical.create("p", input)
        assertEquals(listOf("Lévothyrox 75 µg", "Paracétamol 1 g"), Prescriptions.lines(e).map { it.medication })
        assertEquals(2, Prescriptions.lines(e)[0].renewals); assertEquals("5 jours", Prescriptions.lines(e)[1].duration)
        assertEquals("Ordonnance · Lévothyrox 75 µg, Paracétamol 1 g", e.title)
        assertEquals(listOf("Lévothyrox 75 µg", "Paracétamol 1 g"), Clinical.medications(e))
        assertEquals(input.lines.take(2), Prescriptions.lines(e))
        assertEquals("l2", e.resource.array("contained").single().jsonObject.text("id"))
        assertTrue(e.resource.array("extension").none { it.jsonObject.text("url") == Clinical.PRESCRIBED_EXTENSION })
    }

    @Test fun prescriptionNeedsOneMedication() {
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", lines = listOf(PrescriptionLine("")))) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12")) }
    }

    private fun legacy(): Entry {
        val resource = buildJsonObject {
            put("resourceType", "MedicationRequest"); put("id", "old"); put("status", "active"); put("intent", "proposal")
            putJsonObject("subject") { put("reference", "Patient/p") }
            putJsonObject("medicationCodeableConcept") { put("text", "Lévothyrox") }
            putJsonArray("dosageInstruction") { add(buildJsonObject { put("text", "1 cp le matin") }) }
            putJsonObject("dispenseRequest") { put("numberOfRepeatsAllowed", 2) }
            putJsonArray("extension") { add(buildJsonObject { put("url", Clinical.PRESCRIBED_EXTENSION); put("valueString", "Vitamine D") }) }
        }
        return Entry("old", "p", Category.PRESCRIPTION, "Lévothyrox", "2026-10-01", resource = resource)
    }

    @Test fun legacyPrescriptionReadsAsLines() {
        assertEquals(listOf(PrescriptionLine("Lévothyrox", dose = "1 cp le matin", renewals = 2), PrescriptionLine("Vitamine D")), Prescriptions.lines(legacy()))
        assertEquals(listOf("Lévothyrox", "Vitamine D"), Clinical.medications(legacy()))
    }

    @Test fun legacyPrescriptionEditKeepsEveryMedicationAndTitle() {
        val prior = legacy()
        val revised = Clinical.revise(prior, ClinicalInput(Category.PRESCRIPTION, prior.title, prior.date, lines = Prescriptions.lines(prior)))
        assertEquals(listOf("Lévothyrox", "Vitamine D"), Clinical.medications(revised))
        assertEquals("Lévothyrox", revised.title)
        assertEquals(Prescriptions.lines(prior), Prescriptions.lines(revised))
    }

    @Test fun oldCallersWithoutLinesStillGetOneLinePerMedication() {
        val e = Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "Amoxicilline 1 g", "2026-11-01", details = mapOf("posology" to "7 jours", "renewals" to "2", "medications" to "Paracétamol 1 g\namoxicilline 1 g")))
        assertEquals(listOf(PrescriptionLine("Amoxicilline 1 g", dose = "7 jours", renewals = 2), PrescriptionLine("Paracétamol 1 g")), Prescriptions.lines(e))
        assertEquals("Amoxicilline 1 g", e.title)
    }

    @Test fun summaryJoinsTheLine() {
        assertEquals("1 comprimé · 1 fois par jour · 3 mois · 2 renouvellements · le matin à jeun", Prescriptions.summary(PrescriptionLine("L", "1 comprimé", "1 fois par jour", "3 mois", 2, "le matin à jeun")))
        assertEquals("non renouvelable", Prescriptions.summary(PrescriptionLine("L")))
        assertEquals("1 comprimé · 1 renouvellement", Prescriptions.summary(PrescriptionLine("L", dose = "1 comprimé", renewals = 1)))
    }

    @Test fun defaultTitleIsWhole() {
        // The screen cuts a long title in the middle (rule 30): the stored one has no ellipsis of its own.
        val lines = List(10) { PrescriptionLine("Médicament numéro $it") }
        val title = Prescriptions.defaultTitle(lines)
        assertTrue(title.endsWith("Médicament numéro 9") && "…" !in title, title)
        assertEquals("Ordonnance", Prescriptions.defaultTitle(emptyList()))
    }

    @Test fun aTitleStoredCutByAnOlderVersionIsWholeAgain() {
        val lines = listOf("Lévothyrox 75 µg", "Paracétamol 1 g", "Vitamine D 100 000 UI", "Amoxicilline 500 mg", "Amoxicilline 1 g").map { PrescriptionLine(it) }
        val whole = Prescriptions.defaultTitle(lines)
        val cut = whole.take(80).trimEnd() + "…"
        assertTrue(whole.length > 80 && Prescriptions.isDefaultTitle(cut, lines) && Prescriptions.isDefaultTitle(whole, lines))
        val made = Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-25", lines = lines), id = "o1")
        assertEquals(whole, made.title)
        val typed = made.copy(id = "o2", title = "Renouvellement de l'hiver…")
        val state = Snapshot(profiles = listOf(Profile("p", "Patient fictif", "1980-01-01")), entries = listOf(made.copy(title = cut), typed))
        val read = Prescriptions.wholeTitles(state)
        assertEquals(listOf(whole, "Renouvellement de l'hiver…"), read.entries.map { it.title })
        assertEquals(made, read.entries.first())
        assertEquals(read, Prescriptions.wholeTitles(read))
    }

    private fun threeLines() = Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", practitioner = "Dr Martin", lines = listOf(
        PrescriptionLine("Lévothyrox 75 µg", "1 comprimé", "1 fois par jour", "3 mois", 2, "le matin à jeun"),
        PrescriptionLine("Paracétamol 1 g", "1 comprimé si douleur", "3 fois par jour maximum", "5 jours"),
        PrescriptionLine("Vitamine D", "1 ampoule", "", "", 1),
    )), id = "ord1")

    private fun exported(e: Entry): List<JsonObject> {
        val bundle = Fhir.export(Snapshot(profiles = listOf(Profile("p", "Patient fictif", "1980-01-01")), entries = listOf(e)), Selection("p"))
        return bundle.array("entry").map { it.jsonObject.obj("resource") }.filter { it.text("resourceType") == "MedicationRequest" }
    }

    @Test fun exportWritesOneRequestPerLineInOneGroup() {
        val requests = exported(threeLines())
        assertEquals(listOf("ord1", "ord1-2", "ord1-3"), requests.map { it.text("id") })
        assertEquals(setOf("ord1"), requests.map { it.obj("groupIdentifier").text("value") }.toSet())
        assertTrue(requests.none { it.containsKey("contained") })
        assertTrue(requests.none { r -> r.array("extension").any { it.jsonObject.text("url") == Clinical.PRESCRIBED_EXTENSION } })
        assertEquals(listOf("Lévothyrox 75 µg", "Paracétamol 1 g", "Vitamine D"), requests.map { it.obj("medicationCodeableConcept").text("text") })
        fun duration(r: JsonObject) = r.array("extension").map { it.jsonObject }.filter { it.text("url") == Prescriptions.DURATION_EXTENSION }.map { it.text("valueString") }
        assertEquals(listOf(listOf("3 mois"), listOf("5 jours"), emptyList()), requests.map(::duration))
        assertEquals(listOf("1 comprimé", "1 comprimé si douleur", "1 ampoule"), requests.map { it.array("dosageInstruction").single().jsonObject.text("text") })
        assertEquals(listOf("2", "", "1"), requests.map { it.obj("dispenseRequest").text("numberOfRepeatsAllowed") })
        assertEquals("le matin à jeun", requests[0].array("dosageInstruction").single().jsonObject.text("patientInstruction"))
        assertEquals("", requests[1].array("dosageInstruction").single().jsonObject.text("patientInstruction"))
        assertEquals(listOf("1 fois par jour", "3 fois par jour maximum", ""), requests.map { it.array("dosageInstruction").single().jsonObject.obj("timing").obj("code").text("text") })
    }

    /** A MedicationRequest from another system, with its own contained request and a coded, structured dosage. */
    private fun importedWithContained(): Entry {
        val resource = Json.parseToJsonElement("""
            {"resourceType":"MedicationRequest","id":"ext","status":"active","intent":"order","authoredOn":"2026-10-01",
             "contained":[{"resourceType":"MedicationRequest","id":"prev","status":"completed","intent":"order",
                           "medicationCodeableConcept":{"text":"Ancien traitement"}}],
             "priorPrescription":{"reference":"#prev"},
             "medicationCodeableConcept":{"coding":[{"system":"http://snomed.info/sct","code":"387517004","display":"Paracetamol"}],"text":"Paracétamol 500 mg"},
             "dosageInstruction":[{"text":"1 comprimé 3 fois par jour","route":{"text":"orale"},
                                   "timing":{"repeat":{"frequency":3,"period":1,"periodUnit":"d"}},
                                   "doseAndRate":[{"doseQuantity":{"value":1,"unit":"comprimé"}}]}],
             "dispenseRequest":{"quantity":{"value":30,"unit":"comprimé"},"numberOfRepeatsAllowed":1}}
        """.trimIndent()).jsonObject
        return Entry(id = "ext", profileId = "p", category = Category.PRESCRIPTION, title = "Paracétamol 500 mg", date = "2026-10-01",
            source = Source.FHIR, sourceKey = "MedicationRequest/ext", sourceLabel = "FHIR R4", resource = resource)
    }

    @Test fun importedRequestWithContainedRequestIsReadAndExportedUnchanged() {
        val e = importedWithContained()
        // Its contained request is not one of the app's lines: the prescription shows its own medication only.
        assertEquals(listOf("Paracétamol 500 mg"), Prescriptions.lines(e).map { it.medication })
        val exported = exported(e).single()
        assertEquals("ext", exported.text("id"))
        assertFalse(exported.containsKey("groupIdentifier"))
        for (key in listOf("contained", "priorPrescription", "medicationCodeableConcept", "dosageInstruction", "dispenseRequest", "intent", "authoredOn"))
            assertEquals(e.resource[key], exported[key], key)
    }

    @Test fun multiLinePrescriptionRoundTripsAsOneEntry() {
        val source = threeLines()
        val folder = Dossier("d", "p", "Thyroïde")
        val state = Snapshot(profiles = listOf(Profile("p", "Patient fictif", "1980-01-01")), entries = listOf(source), dossiers = listOf(folder), links = listOf(Link("d", source.id))).validate()
        val first = Fhir.export(state, Selection("p"))
        // A folder naming a later line names the prescription.
        val raw = first.toString().replace("\"item\":{\"reference\":\"MedicationRequest/ord1\"}", "\"item\":{\"reference\":\"MedicationRequest/ord1-3\"}")
        assertTrue("MedicationRequest/ord1-3\"}" in raw)
        val empty = Snapshot(profiles = listOf(Profile("p", "Patient fictif", "1980-01-01")))
        val imported = Fhir.apply(empty, Fhir.preview(raw), mapOf("Patient/p" to "p")).validate()
        val prescription = imported.entries.single { it.category == Category.PRESCRIPTION }
        assertEquals(Prescriptions.lines(source), Prescriptions.lines(prescription))
        assertEquals(source.title, prescription.title)
        assertEquals(listOf(prescription.id), imported.links.map { it.entryId })
        // The same file again changes nothing.
        assertEquals(imported, Fhir.apply(imported, Fhir.preview(raw), mapOf("Patient/p" to "p")))
        assertEquals(imported, Fhir.apply(imported, Fhir.preview(raw), mapOf("Patient/p" to "p"), replaceConflicts = true))
        // Exported again, it gives the same requests, under its id in this vault.
        val again = exported(prescription)
        assertEquals(listOf(prescription.id, "${prescription.id}-2", "${prescription.id}-3"), again.map { it.text("id") })
        assertEquals(setOf(prescription.id), again.map { it.obj("groupIdentifier").text("value") }.toSet())
        fun JsonObject.content() = JsonObject(this - "id" - "groupIdentifier")
        assertEquals(exported(source).map { it.content() }, again.map { it.content() })
    }

    /** A file as an earlier build exported a prescription of several medications: `X-1`, `X-2`… before `X`, all in X's group. */
    private fun splitFile(vararg names: String): String {
        fun request(id: String, name: String, dose: String = "") = """{"resource":{"resourceType":"MedicationRequest","id":"$id","status":"active","intent":"proposal","authoredOn":"2026-11-12",""" +
            """"subject":{"reference":"Patient/p"},"groupIdentifier":{"system":"${Prescriptions.GROUP}","value":"ord"},"medicationCodeableConcept":{"text":"$name"}""" +
            (if (dose.isEmpty()) "" else ""","dosageInstruction":[{"text":"$dose"}]""") + "}}"
        val others = names.drop(1).mapIndexed { i, name -> request("ord-${i + 1}", name) }
        return """{"resourceType":"Bundle","type":"collection","entry":[{"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Alice"}]}},""" +
            (others + request("ord", names.first(), "1 cp le matin")).joinToString(",") + "]}"
    }
    private val alice = Snapshot(profiles = listOf(Profile("a", "Alice")))

    @Test fun earlierSplitFileFoldsInOrder() {
        val raw = splitFile("Lévothyrox", "Vitamine D", "Fer")
        val imported = Fhir.apply(alice, Fhir.preview(raw), mapOf("Patient/p" to "a")).validate()
        val prescription = imported.entries.single { it.category == Category.PRESCRIPTION }
        assertEquals(listOf("Lévothyrox", "Vitamine D", "Fer"), Prescriptions.lines(prescription).map { it.medication })
        assertEquals("1 cp le matin", Prescriptions.lines(prescription).first().dose)
        assertEquals(imported, Fhir.apply(imported, Fhir.preview(raw), mapOf("Patient/p" to "a")))
    }

    @Test fun vaultHoldingSplitEntriesKeepsThem() {
        // A vault that imported such a file before lines were regrouped holds one entry per medication.
        val raw = splitFile("Lévothyrox", "Vitamine D", "Fer")
        val preview = Fhir.preview(raw)
        val split = alice.copy(entries = preview.resources.filter { it.resource.text("resourceType") == "MedicationRequest" }.map {
            Entry(profileId = "a", category = Category.PRESCRIPTION, title = Fhir.title(it.resource), date = Fhir.date(it.resource), source = Source.FHIR,
                sourceKey = it.key, sourceLabel = "FHIR R4", resource = it.resource)
        }).validate()
        assertEquals(split, Fhir.apply(split, preview, mapOf("Patient/p" to "a")), "no conflict, nothing changes")
        val replaced = Fhir.apply(split, preview, mapOf("Patient/p" to "a"), replaceConflicts = true)
        assertEquals(listOf("Fer", "Lévothyrox", "Vitamine D"), replaced.entries.flatMap { Prescriptions.lines(it).map { l -> l.medication } }.sorted(), "no medication twice")
    }

    @Test fun blankLaterLineIsLeftOut() {
        val raw = splitFile("Lévothyrox", " ")
        val imported = Fhir.apply(alice, Fhir.preview(raw), mapOf("Patient/p" to "a")).validate()
        val prescription = imported.entries.single { it.category == Category.PRESCRIPTION }
        assertEquals(listOf("Lévothyrox"), Prescriptions.lines(prescription).map { it.medication })
        val bundle = Fhir.export(imported, Selection("a"))
        val request = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "MedicationRequest" }
        assertFalse(request.containsKey("contained")); assertFalse(request.containsKey("groupIdentifier"))
        // A prescription left with one line (a later line was blank) exports as one plain request, with no stale group or line.
        val stale = prescription.copy(resource = JsonObject(prescription.resource + ("contained" to buildJsonArray { add(buildJsonObject {
            put("resourceType", "MedicationRequest"); put("id", "l2"); put("status", "active"); put("intent", "proposal"); putJsonObject("medicationCodeableConcept") { put("text", " ") } }) })))
        val staleBundle = Fhir.export(imported.copy(entries = imported.entries.map { if (it.id == stale.id) stale else it }), Selection("a"))
        val single = staleBundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "MedicationRequest" }
        assertFalse(single.containsKey("contained")); assertFalse(single.containsKey("groupIdentifier"))
        val context = ca.uhn.fhir.context.FhirContext.forR4()
        val result = context.newValidator().registerValidatorModule(org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator(context)).validateWithResult(staleBundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
    }

    @Test fun legacyPrescriptionStillExportsOneRequestPerName() {
        val requests = exported(legacy())
        assertEquals(listOf("old", "old-2"), requests.map { it.text("id") })
        assertEquals(listOf("Lévothyrox", "Vitamine D"), requests.map { it.obj("medicationCodeableConcept").text("text") })
        assertEquals("1 cp le matin", requests[0].array("dosageInstruction").single().jsonObject.text("text"))
        assertFalse(requests[1].containsKey("dosageInstruction"))
        assertTrue(requests.none { r -> r.array("extension").any { it.jsonObject.text("url") == Clinical.PRESCRIBED_EXTENSION } })
    }

    @Test fun negativeRenewalsAreClamped() {
        val e = Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", lines = listOf(PrescriptionLine("A", renewals = -3))))
        assertEquals(0, Prescriptions.lines(e).single().renewals)
        assertEquals("non renouvelable", Prescriptions.summary(PrescriptionLine("A", renewals = -3)))
    }

    @Test fun aCutTitleThatAvoidedASurrogatePairIsRecognised() {
        val lines = listOf(PrescriptionLine("x".repeat(66) + "\uD83D\uDC8A" + "yyy"))
        val whole = Prescriptions.defaultTitle(lines)
        assertTrue(whole[79].isHighSurrogate())
        assertTrue(Prescriptions.isDefaultTitle(whole.take(79) + "…", lines))
    }

    @Test fun durationGivesEndDate() {
        assertEquals("2027-02-11", Prescriptions.endDate("2026-11-12", "3 mois"))
        assertEquals("2026-11-21", Prescriptions.endDate("2026-11-12", "10 jours"))
        assertEquals("2026-11-25", Prescriptions.endDate("2026-11-12", "2 semaines"))
        assertEquals("2027-11-11", Prescriptions.endDate("2026-11-12", "1 an"))
        assertEquals("2026-11-18", Prescriptions.endDate("2026-11-12", "Pendant 7 J"))
        assertEquals("2028-11-11", Prescriptions.endDate("2026-11-12", "2 Années"))
        assertEquals("2026-12-09", Prescriptions.endDate("2026-11-12", "4 sem"))
        assertEquals("2026-11-21", Prescriptions.endDate("2026-11-12T08:00:00+01:00", "10j"))
        assertEquals("2026-11-12", Prescriptions.endDate("2026-11-12", "1 jour"))
    }

    @Test fun unreadableDurationGivesNoEndDate() {
        assertNull(Prescriptions.endDate("2026-11-12", "jusqu'à nouvel ordre"))
        assertNull(Prescriptions.endDate("2026-11-12", ""))
        assertNull(Prescriptions.endDate("2026-11-12", "1,5 mois"))
        assertNull(Prescriptions.endDate("2026-11-12", "0 jour"))
        assertNull(Prescriptions.endDate("2026-11", "3 mois"))
        assertNull(Prescriptions.endDate("", "3 mois"))
    }

    @Test fun treatmentInputCopiesTheLine() {
        val e = threeLines()
        val input = Prescriptions.treatmentInput(e, Prescriptions.lines(e)[0])
        assertEquals(Category.TREATMENT, input.category)
        assertEquals("Lévothyrox 75 µg", input.title); assertEquals("2026-11-12", input.date); assertEquals("Dr Martin", input.practitioner)
        assertEquals(mapOf("dose" to "1 comprimé", "frequency" to "1 fois par jour", "endDate" to "2027-02-11"), input.details)
        val bare = Prescriptions.treatmentInput(e, PrescriptionLine("Vitamine D"))
        assertEquals(emptyMap(), bare.details)
    }

    @Test fun renewalChoicesGoFromNoneToTwelve() {
        assertEquals(13, Vocabulary.renewals.size)
        assertEquals(Option("0", "Aucun"), Vocabulary.renewals.first())
        assertEquals(Option("1", "1 fois"), Vocabulary.renewals[1])
        assertEquals(Option("12", "12 fois"), Vocabulary.renewals.last())
    }

    @Test fun aLineWithRulesButNoMedicationIsRefused() {
        val input = ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", lines = listOf(PrescriptionLine("Lévothyrox 75 µg"), PrescriptionLine("", dose = "1 comprimé")))
        assertEquals("Indiquez le médicament de chaque ligne remplie.", assertFailsWith<IllegalArgumentException> { Clinical.create("p", input) }.message)
        // An empty line (just added, never filled) is still dropped.
        assertEquals(1, Prescriptions.lines(Clinical.create("p", input.copy(lines = listOf(PrescriptionLine("Lévothyrox 75 µg"), PrescriptionLine(""))))).size)
    }

    @Test fun searchFindsEveryMedicationOfNewAndLegacyPrescriptions() {
        val fresh = Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "Ordonnance du 12/11", "2026-11-12", lines = listOf(
            PrescriptionLine("Lévothyrox 75 µg", dose = "1 comprimé"), PrescriptionLine("Paracétamol 1 g", dose = "1 comprimé si douleur"))))
        assertTrue("paracétamol" in Clinical.searchText(fresh).lowercase())
        assertTrue("si douleur" in Clinical.searchText(fresh))
        assertTrue("vitamine d" in Clinical.searchText(legacy()).lowercase())
        assertTrue("1 cp le matin" in Clinical.searchText(legacy()))
    }

    @Test fun summaryListsOneLinePerMedication() {
        val e = Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", lines = listOf(
            PrescriptionLine("Lévothyrox 75 µg", dose = "1 comprimé", renewals = 2), PrescriptionLine("Paracétamol 1 g", duration = "5 jours"))))
        assertEquals(listOf(e.title, "Lévothyrox 75 µg : 1 comprimé · 2 renouvellements", "Paracétamol 1 g : 5 jours · non renouvelable"), Clinical.summaryLines(e))
        assertEquals(listOf("Lévothyrox", "Lévothyrox : 1 cp le matin · 2 renouvellements", "Vitamine D : non renouvelable"), Clinical.summaryLines(legacy()))
    }
}
