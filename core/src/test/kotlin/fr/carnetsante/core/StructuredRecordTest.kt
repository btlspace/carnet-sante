package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class StructuredRecordTest {
    private val panel = ClinicalInput(Category.LAB, "Bilan annuel", "2026-11-17", results = listOf(
        ResultInput("hémoglobine", "12,1", "g/dL", low = "13", high = "17"),
        ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200"),
        ResultInput("Glycémie à jeun", "5,4", "mmol/L"),
        ResultInput("CRP", "0,5", "mg/L", comparator = "<", high = "5"),
        ResultInput("Sérologie", "Positif", kind = ResultKind.QUALITATIVE, interpretation = "A"),
        ResultInput("", ""),
    ))

    @Test fun labReportKeepsEveryResultWithItsKindUnitRangeAndFlag() {
        val e = Clinical.create("p", panel)
        assertEquals("DiagnosticReport", e.resource.text("resourceType"))
        val results = Clinical.results(e)
        assertEquals(listOf("hémoglobine", "Ferritine", "Glycémie à jeun", "CRP", "Sérologie"), results.map { it.name })
        assertEquals(listOf("L", "H", "", "", "A"), results.map { it.flag() })
        assertEquals("< 0,5 mg/L", Clinical.formatResult(results[3]))
        assertEquals("13 – 17", Clinical.formatRange(results[0]))
        assertEquals(ResultKind.QUALITATIVE, results[4].kind)
        assertEquals("5 résultats", Clinical.summary(e))
        // Every result is referenced by the report.
        assertEquals(listOf("#r1", "#r2", "#r3", "#r4", "#r5"), e.resource.array("result").map { it.jsonObject.text("reference") })
    }

    @Test fun loincCodeIsKeptOnlyWhenTheUnitMatchesTheAnalyte() {
        val results = Clinical.results(Clinical.create("p", panel))
        assertEquals("718-7", results[0].code) // matched case-insensitively from the catalogue
        assertEquals("2276-4", results[1].code)
        assertEquals("", results[2].code) // glycémie in mmol/L is not the mass-concentration LOINC code
        val obs = Clinical.create("p", panel).resource.array("contained")[0].jsonObject
        assertEquals("g/dL", obs.obj("valueQuantity").text("code"))
    }

    @Test fun summaryPdfListsEachResultOfAReport() {
        val e = Clinical.create("p", panel)
        assertEquals(listOf(
            "  • hémoglobine : 12,1 g/dL (norme 13 – 17 g/dL) · Bas",
            "  • Ferritine : 250 µg/L (norme 30 – 200 µg/L) · Élevé",
            "  • Glycémie à jeun : 5,4 mmol/L",
            "  • CRP : < 0,5 mg/L (norme < 5 mg/L)",
            "  • Sérologie : Positif · Anormal",
        ), Clinical.resultLines(e))
        // A single value keeps its one line: nothing more to list.
        assertEquals(emptyList<String>(), Clinical.resultLines(Clinical.create("p", ClinicalInput(Category.MEASURE, "Poids", "2026-11-17", measure = "Weight", value = "64"))))
    }

    @Test fun examNotesSurviveExportAndImportBesideTheConclusion() {
        val exam = Clinical.create("p", ClinicalInput(Category.EXAM, "IRM du genou", "2026-10-02", "Apporter les clichés de 2024.",
            details = mapOf("examType" to "IRM", "conclusion" to "Discrète entorse.")))
        assertEquals("Discrète entorse.", exam.resource.text("conclusion"))
        val bundle = Fhir.export(Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(exam)), Selection("p"))
        val preview = Fhir.preview(bundle.toString())
        val again = Fhir.apply(Snapshot(profiles = listOf(Profile("q", "Alice"))), preview, mapOf(preview.patients.single().key to "q")).entries.single { it.resource.text("resourceType") == "DiagnosticReport" }
        assertEquals(Category.EXAM, again.category)
        assertEquals("Apporter les clichés de 2024.", again.notes)
        assertEquals("Discrète entorse.", Clinical.details(again)["conclusion"])
        // Without notes, nothing is written.
        assertFalse("extension" in Clinical.create("p", ClinicalInput(Category.EXAM, "IRM", "2026-10-02", details = mapOf("conclusion" to "RAS"))).resource)
    }

    @Test fun aComputedFlagIsRecomputedWhenTheValueIsCorrected() {
        val e = Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(ResultInput("TSH", "4", "mUI/L", high = "5"))))
        val read = Clinical.results(e).single()
        assertEquals("", read.interpretation, "a flag computed from the range is not an explicit one")
        assertEquals("N", read.flag())
        val corrected = Clinical.revise(e, ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(read.copy(value = "6"))))
        assertEquals("H", Clinical.results(corrected).single().flag())
        // Still written to FHIR for other readers.
        assertTrue(corrected.resource.toString().contains("\"code\":\"H\""))
    }

    @Test fun anExplicitFlagSurvivesAnEditThatKeepsTheNumbers() {
        val explicit = Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(
            ResultInput("Sérologie", "Positif", kind = ResultKind.QUALITATIVE, interpretation = "A"),
            ResultInput("Fer", "12", "µmol/L", low = "10", high = "30", interpretation = "L"),
        )))
        val read = Clinical.results(explicit)
        assertEquals(listOf("A", "L"), read.map { it.interpretation })
        val renamed = Clinical.revise(explicit, ClinicalInput(Category.LAB, "Bilan martial", "2026-11-17", results = read))
        assertEquals(listOf("A", "L"), Clinical.results(renamed).map { it.flag() })
        // A report stored before computed flags were marked: a flag that matches its own range is read as computed.
        val old = Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(ResultInput("TSH", "4", "mUI/L", high = "5"))))
        val contained = JsonArray(old.resource.array("contained").map { JsonObject(it.jsonObject - "extension") })
        val unmarked = old.copy(resource = JsonObject(old.resource + ("contained" to contained)))
        assertEquals("N", Clinical.results(unmarked).single().flag())
        assertEquals("", Clinical.results(unmarked).single().interpretation)
    }

    @Test fun aReportWithOneResultIsPrintedOnce() {
        val single = Clinical.create("p", ClinicalInput(Category.LAB, "Ferritine", "2026-11-17", results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200"))))
        assertEquals(listOf("Ferritine", "  • Ferritine : 250 µg/L (norme 30 – 200 µg/L) · Élevé"), Clinical.summaryLines(single))
        val weight = Clinical.create("p", ClinicalInput(Category.MEASURE, "Poids", "2026-11-17", measure = "Weight", value = "64"))
        assertEquals(listOf("Poids 64 kg"), Clinical.summaryLines(weight))
    }

    @Test fun manualLabReportNeedsAtLeastOneResultAndValidRanges() {
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17")) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(ResultInput("Fer", "abc")))) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(ResultInput("Fer", "12", low = "20", high = "10")))) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(ResultInput("", "12")))) }
    }

    @Test fun legacySingleValueLabObservationIsReadAsOneResult() {
        val legacy = Entry(profileId = "p", category = Category.LAB, title = "Ferritine", date = "2024-01-01", resource = buildJsonObject {
            put("resourceType", "Observation"); put("status", "final"); put("code", buildJsonObject { put("text", "Ferritine") })
            put("valueQuantity", buildJsonObject { put("value", 80); put("unit", "µg/L") })
        })
        val r = Clinical.results(legacy).single()
        assertEquals("Ferritine", r.name); assertEquals("80 µg/L", Clinical.formatResult(r))
        // Editing it turns it into a report with the same result.
        val revised = Clinical.revise(legacy, ClinicalInput(Category.LAB, "Bilan martial", legacy.date, results = Clinical.results(legacy)))
        assertEquals("DiagnosticReport", revised.resource.text("resourceType"))
        assertEquals(listOf("Ferritine"), Clinical.results(revised).map { it.name })
    }

    @Test fun detailsRoundTripForEveryCategory() {
        val cases = mapOf(
            Category.CONSULTATION to mapOf("specialty" to "Cardiologue", "setting" to "VR", "reason" to "Palpitations"),
            Category.EXAM to mapOf("examType" to "IRM", "conclusion" to "Discrète entorse."),
            Category.TREATMENT to mapOf("status" to "stopped", "dose" to "1 comprimé", "frequency" to "Le matin", "route" to "Voie orale", "endDate" to "2026-03-01"),
            Category.PRESCRIPTION to mapOf("posology" to "1 le soir", "renewals" to "3"),
            Category.ALLERGY to mapOf("allergyType" to "intolerance", "allergyCategory" to "food", "reaction" to "Nausées", "criticality" to "low", "clinicalStatus" to "active", "verification" to "confirmed"),
            Category.VACCINE to mapOf("doseNumber" to "2e dose", "lot" to "X42"),
            Category.CONDITION to mapOf("conditionKind" to "surgery", "clinicalStatus" to "resolved", "endDate" to "2020-02"),
        )
        cases.forEach { (category, details) ->
            val e = Clinical.create("p", ClinicalInput(category, "Exemple", "2020-01-15", details = details))
            assertEquals(details, Clinical.details(e), category.name)
        }
    }

    @Test fun defaultsAreAppliedAndUnknownChoicesRejected() {
        val t = Clinical.create("p", ClinicalInput(Category.TREATMENT, "Paracétamol", "2026-11-17"))
        assertEquals("active", Clinical.details(t)["status"])
        assertEquals(listOf("Statut" to "En cours"), Clinical.detailLines(t))
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.TREATMENT, "X", "2026-11-17", details = mapOf("status" to "bientôt"))) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.CONDITION, "X", "2020", details = mapOf("clinicalStatus" to "active", "endDate" to "2021"))) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.TREATMENT, "X", "2026-11-17", details = mapOf("endDate" to "2026-01-01"))) }
    }

    @Test fun pdfLabReportBecomesStructuredOnlyWhenResultsAreAdded() {
        val doc = Clinical.create("p", ClinicalInput(Category.DOCUMENT, "Compte rendu", "2026-11-17")).copy(category = Category.LAB, attachmentIds = listOf("d"), attachmentReferences = mapOf("x" to "d"))
        val plain = Clinical.revise(doc, ClinicalInput(Category.LAB, "Compte rendu", "2026-11-17"))
        assertEquals("DocumentReference", plain.resource.text("resourceType"))
        val structured = Clinical.revise(doc, ClinicalInput(Category.LAB, "Compte rendu", "2026-11-17", results = listOf(ResultInput("TSH", "2,1", "mUI/L"))))
        assertEquals("DiagnosticReport", structured.resource.text("resourceType"))
        assertEquals(listOf("d"), structured.attachmentIds)
        // The PDF is exported as the report's presented form, and the PDF itself as a Binary.
        val state = Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(structured), documents = listOf(Document("d", "p", "labo.pdf", "00", 9)))
        val bundle = Fhir.export(state, Selection("p"), mapOf("d" to "%PDF-1.4\n".toByteArray()))
        val report = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "DiagnosticReport" }
        assertEquals("Binary/d", report.array("presentedForm").single().jsonObject.text("url"))
        // Re-import keeps the PDF attached to the report rather than as a separate entry.
        val preview = Fhir.preview(bundle.toString())
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("q", "Alice"))), preview, mapOf(preview.patients.single().key to "q"))
        val again = imported.entries.single { it.resource.text("resourceType") == "DiagnosticReport" }
        assertTrue(imported.entries.none { it.resource.text("resourceType") == "Binary" })
        assertEquals(Category.LAB, again.category)
        assertEquals(1, again.attachmentIds.size)
        assertEquals(listOf("TSH"), Clinical.results(again).map { it.name })
    }

    @Test fun searchFindsAReportByAnalyteAndCsvHasOneLinePerResult() {
        val e = Clinical.create("p", panel)
        val state = Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(e))
        assertEquals(listOf(e), state.select(Selection("p", query = "ferritine")))
        val csv = Exports.csv(state, Selection("p")).getValue("lab.csv").lines()
        assertEquals(6, csv.size)
        assertTrue(csv[2].contains("Bilan annuel — Ferritine") && csv[2].contains("Normes : 30 – 200"))
    }

    @Test fun catalogueFindsAnalytesByAliasIgnoringAccentsAndPanelsOnlyNameKnownAnalytes() {
        assertEquals("1920-8", Vocabulary.analyte("tgo")?.code)
        assertEquals("1558-6", Vocabulary.analyte("Glycemie")?.code)
        Vocabulary.panels.flatMap { it.analytes }.forEach { assertNotNull(Vocabulary.analyte(it), it) }
        assertEquals(Vocabulary.analytes.size, Vocabulary.analytes.map { Vocabulary.key(it.label) }.distinct().size)
        Vocabulary.analytes.forEach { a -> a.units.filter { it.isNotEmpty() }.forEach { u -> assertNotNull(Vocabulary.ucum(u), "${a.label} $u") } }
    }

    private fun imported(value: Double, unit: String, low: Double, high: Double, rangeUnit: String, flag: String = "") = buildJsonObject {
        put("resourceType", "Observation"); put("code", buildJsonObject { put("text", "Glucose") })
        put("valueQuantity", buildJsonObject { put("value", value); put("unit", unit) })
        putJsonArray("referenceRange") { add(buildJsonObject {
            put("low", buildJsonObject { put("value", low); put("unit", rangeUnit) }); put("high", buildJsonObject { put("value", high); put("unit", rangeUnit) })
        }) }
        if (flag.isNotEmpty()) putJsonArray("interpretation") { add(buildJsonObject { putJsonArray("coding") { add(buildJsonObject { put("code", flag) }) } }) }
    }

    @Test fun anImportedRangeInAnotherUnitIsConvertedToTheValueUnit() {
        // 1 g/L against 70-110 mg/dL: the range read as 0,7-1,1 g/L, so the result is within it, not low.
        val r = Clinical.result(imported(1.0, "g/L", 70.0, 110.0, "mg/dL"), "")
        assertEquals("0,7", r.low); assertEquals("1,1", r.high); assertEquals("N", r.flag())
        val mmol = Clinical.result(imported(5.0, "mmol/L", 3900.0, 5500.0, "µmol/L"), "")
        assertEquals("3,9", mmol.low); assertEquals("5,5", mmol.high)
    }
    @Test fun anImportedRangeInAnUnconvertibleUnitGivesNoInferredFlagNorBand() {
        // mg/dL to mmol/L needs the molar mass: not done.
        val r = Clinical.result(imported(5.5, "mmol/L", 70.0, 110.0, "mg/dL"), "")
        assertEquals("", r.low); assertEquals("", r.high); assertEquals("", r.flag())
        // "G/L" is giga per litre (cells), not grams.
        assertEquals("", Clinical.result(imported(1.0, "g/L", 4.0, 10.0, "G/L"), "").low)
        // The file's own interpretation still shows.
        assertEquals("H", Clinical.result(imported(5.5, "mmol/L", 70.0, 110.0, "mg/dL", flag = "H"), "").flag())
    }
    @Test fun anImportedRangeInTheValueUnitIsKept() {
        val r = Clinical.result(imported(1.2, "g/L", 0.7, 1.1, "g/l"), "")
        assertEquals("0,7", r.low); assertEquals("1,1", r.high); assertEquals("H", r.flag())
        assertEquals(100.0, Units.convert(1.0, "g/L", "mg/dL")!!, 1e-9)
        assertNull(Units.convert(1.0, "mmol/L", "mg/dL"))
    }
    @Test fun aRangeWrittenWithTheLitreInAnotherCaseIsTheSameUnit() {
        assertEquals(12.0, Units.convert(12.0, "UI/l", " UI / L")!!, 0.0)
        assertEquals(4.0, Units.convert(4.0, "G/l", "G/L")!!, 0.0)
        assertEquals(4.0, Units.convert(4.0, "mUI/ml", "mUI/mL")!!, 0.0)
        // Giga per litre is never grams per litre.
        assertNull(Units.convert(4.0, "G/L", "g/L")); assertNull(Units.convert(4.0, "G/l", "g/l"))
        val r = Clinical.result(imported(45.0, "UI/L", 10.0, 40.0, "UI/l"), "")
        assertEquals("10", r.low); assertEquals("40", r.high); assertEquals("H", r.flag())
    }
    @Test fun aRangeThatDoesNotConvertToAFiniteNumberIsLeftOut() {
        assertNull(Units.convert(1e308, "g/L", "ng/mL"))
        assertNull(Units.convert(Double.NaN, "g/L", "mg/dL"))
        val r = Clinical.result(imported(5.0, "ng/mL", 1e308, 1e308, "g/L"), "")
        assertEquals("", r.low); assertEquals("", r.high); assertEquals("", r.flag())
    }
    @Test fun aCalculatedFlagFollowsTheValueWhenAReportIsEdited() {
        val entry = Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-01-10", results = listOf(
            ResultInput("Glycémie à jeun", "1", "g/L", high = "1,05"), ResultInput("Ferritine", "40", "µg/L", low = "30", high = "300", interpretation = "A"))))
        val (glucose, ferritin) = Clinical.results(entry)
        assertEquals("", glucose.interpretation); assertEquals("N", glucose.flag())
        assertEquals("H", glucose.copy(value = "2").flag())
        assertEquals("A", ferritin.interpretation, "an explicit flag is kept")
        assertEquals(listOf("Glycémie à jeun : 2 g/L (norme < 1,05 g/L) · Élevé"), Clinical.resultLines(listOf(glucose.copy(value = "2"))))
    }

    @Test fun examNotesSurviveAFhirExportAndImport() {
        val p = Profile("p", "Camille", "1980-01-01")
        val exam = Clinical.create(p.id, ClinicalInput(Category.EXAM, "Échographie", "2026-10-02", "À refaire dans un an", details = mapOf("examType" to "Échographie", "conclusion" to "Pas d'anomalie.")))
        val bundle = Fhir.export(Snapshot(profiles = listOf(p), entries = listOf(exam)), Selection(p.id))
        val patient = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "Patient" }.text("id")
        val imported = Fhir.apply(Snapshot(profiles = listOf(p)), Fhir.preview(bundle.toString()), mapOf("Patient/$patient" to p.id)).entries.single { it.category == Category.EXAM }
        assertEquals("À refaire dans un an", imported.notes)
        assertEquals("Pas d'anomalie.", imported.resource.text("conclusion"))
    }
    @Test fun examNotesWrittenAsAnAnnotationByAnotherBuildAreReadToo() {
        fun report(value: Pair<String, JsonElement>) = buildJsonObject {
            put("resourceType", "DiagnosticReport")
            putJsonArray("extension") { add(buildJsonObject { put("url", Clinical.REPORT_NOTE_EXTENSION); put(value.first, value.second) }) }
        }
        assertEquals("À refaire", Clinical.reportNotes(report("valueString" to JsonPrimitive("À refaire"))))
        assertEquals("À refaire", Clinical.reportNotes(report("valueAnnotation" to buildJsonObject { put("text", "À refaire") })))
        // Written by this build as valueString.
        val exam = Clinical.create("p", ClinicalInput(Category.EXAM, "Échographie", "2026-10-02", "À refaire", details = mapOf("examType" to "Échographie")))
        assertEquals("À refaire", exam.resource.array("extension").single().jsonObject.text("valueString"))
    }
    @Test fun valueTextWithComparatorIsParsed() {
        fun saved(r: ResultInput) = Clinical.results(Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(r)))).single()
        val crp = saved(ResultInput("CRP", "<0.5", "mg/L"))
        assertEquals("<", crp.comparator); assertEquals(0.5, crp.number())
        val le = saved(ResultInput("CRP", "≤ 0,5"))
        assertEquals("<=", le.comparator); assertEquals(0.5, le.number())
        val gt = saved(ResultInput("X", "> 1000"))
        assertEquals(">", gt.comparator); assertEquals(1000.0, gt.number())
        assertEquals(">=", saved(ResultInput("X", ">=3")).comparator)
        assertEquals(">=", saved(ResultInput("X", "≥3")).comparator)
        // A comparator already set is left alone; text and qualitative results are never rewritten.
        assertEquals("<", saved(ResultInput("CRP", "0,5", "mg/L", comparator = "<")).comparator)
        val text = ResultInput("Aspect", "<b>", kind = ResultKind.TEXT)
        assertEquals(text, text.normalized())
        // Un-normalized text still reads as a number and, like a comparator result, carries no flag.
        val raw = ResultInput("CRP", "<0,5", "mg/L", high = "5")
        assertEquals(0.5, raw.number()); assertEquals("", raw.flag())
        assertEquals("N", ResultInput("CRP", "0,5", high = "5").flag())
        // Revising goes through create, so it normalizes too.
        val doc = Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(ResultInput("CRP", "1"))))
        assertEquals("<", Clinical.results(Clinical.revise(doc, ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(ResultInput("CRP", "<1"))))).single().comparator)
    }
    @Test fun reportCsvKeepsTheStoredNumberAndTheComparatorApart() {
        val e = Clinical.create("p", ClinicalInput(Category.LAB, "Bilan", "2026-11-17", results = listOf(
            ResultInput("Troponine", "0,0004", "µg/L"), ResultInput("Glycémie", "1,23456", "g/L"), ResultInput("CRP", "0,5", "mg/L", comparator = "<"))))
        val csv = Exports.csv(Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(e)), Selection("p")).getValue("lab.csv").lines()
        assertEquals("id,date,titre,comparateur,valeur,unite,source,notes", csv[0])
        assertTrue(csv[1].contains("\"Bilan — Troponine\",\"\",\"0,0004\",\"µg/L\""), csv[1])
        assertTrue(csv[2].contains("\"Bilan — Glycémie\",\"\",\"1,23456\",\"g/L\""), csv[2])
        assertTrue(csv[3].contains("\"Bilan — CRP\",\"<\",\"0,5\",\"mg/L\""), csv[3])
        // A single imported lab observation: same columns, same number format, no scientific notation.
        fun observation(id: String, value: Double, comparator: String) = Entry(id = id, profileId = "p", category = Category.LAB, title = "Observation $id", date = "2026-11-18", source = Source.FHIR,
            resource = buildJsonObject { put("resourceType", "Observation"); put("status", "final"); put("code", buildJsonObject { put("text", "Observation $id") })
                put("valueQuantity", buildJsonObject { put("value", value); put("unit", "mg/L"); if (comparator.isNotEmpty()) put("comparator", comparator) }) })
        val single = Exports.csv(Snapshot(profiles = listOf(Profile("p", "Alice")), entries = listOf(observation("crp", 0.5, "<"), observation("tiny", 0.0004, ""))), Selection("p")).getValue("lab.csv").lines()
        assertTrue(single.any { it.contains("\"Observation crp\",\"<\",\"0,5\",\"mg/L\"") }, single.toString())
        assertTrue(single.any { it.contains("\"Observation tiny\",\"\",\"0,0004\",\"mg/L\"") }, single.toString())
    }
    @Test fun criticalFlagsCountAsAbnormalAndKeepTheirCode() {
        fun withFlag(code: String) = Clinical.result(buildJsonObject {
            put("resourceType", "Observation"); put("code", buildJsonObject { put("text", "Potassium") })
            put("valueQuantity", buildJsonObject { put("value", 6.8); put("unit", "mmol/L") })
            putJsonArray("interpretation") { add(buildJsonObject { putJsonArray("coding") { add(buildJsonObject { put("code", code) }) } }) }
        }, "")
        for (code in listOf("HH", "LL", "AA")) { val r = withFlag(code); assertTrue(r.abnormal(), code); assertEquals(code, r.flag()) }
        assertEquals(listOf("Potassium : 6,8 mmol/L · Très élevé (critique)"), Clinical.resultLines(listOf(withFlag("HH"))))
        assertFalse(withFlag("N").abnormal())
    }
}
