package fr.carnetsante

import fr.carnetsante.core.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SummaryDocTest {
    private val today = LocalDate.of(2026, 12, 1)
    private val nir = "287037511604232"
    private val alice = Profile("a", "Alice Martin", birthDate = "1987-03-14", gender = "female", nir = nir)
    private val lou = Profile("b", "Lou")
    private val filou = Profile("c", "Filou", kind = ProfileKind.ANIMAL, species = "Chat")
    private fun make(category: Category, title: String, date: String, details: Map<String, String> = emptyMap(), results: List<ResultInput> = emptyList(), profile: String = "a") =
        Clinical.create(profile, ClinicalInput(category, title, date, details = details, results = results))
    private fun state(vararg entries: Entry) = Snapshot(profiles = listOf(alice, lou, filou), entries = entries.toList())
    private fun summary(state: Snapshot, options: SummaryDoc.Options = SummaryDoc.Options(), profile: String = "a") = SummaryDoc.summary(state, profile, today, options)
    private fun blocks(state: Snapshot, selection: Selection = Selection("a")) = SummaryDoc.blocks(state, selection, today)
    private fun headings(blocks: List<PdfBlock>) = blocks.filterIsInstance<PdfBlock.Heading>().map { it.text }
    /** The blocks under [heading], up to the next heading. */
    private fun section(blocks: List<PdfBlock>, heading: String) = blocks.dropWhile { it != PdfBlock.Heading(heading) }.drop(1).takeWhile { it !is PdfBlock.Heading }
    private fun table(blocks: List<PdfBlock>, heading: String) = section(blocks, heading).filterIsInstance<PdfBlock.Table>().single()
    private fun text(blocks: List<PdfBlock>) = blocks.joinToString("\n") { b ->
        when (b) {
            is PdfBlock.Header -> (listOf(b.document, b.name) + b.lines + b.issued).joinToString("\n")
            is PdfBlock.Title -> b.text; is PdfBlock.Heading -> b.text; is PdfBlock.Text -> b.text; is PdfBlock.Note -> b.text
            is PdfBlock.Row -> "${b.label} ${b.value}"
            is PdfBlock.Table -> (listOf(b.columns.map { it.title }) + b.rows).joinToString("\n") { it.joinToString(" | ") }
            is PdfBlock.Figure, PdfBlock.Space -> ""
        }
    }
    private val empty = state()

    // The health summary (rule 37).

    @Test fun summaryHasItsFiveSectionsInOrderEvenWhenEmpty() {
        val all = summary(empty)
        assertEquals(listOf("Allergies", "Traitements en cours", "Antécédents médicaux", "Antécédents familiaux", "Vaccins"), headings(all))
        assertEquals(listOf(PdfBlock.Text("Aucune allergie connue du carnet.", muted = true)), section(all, "Allergies"))
        assertEquals(listOf(PdfBlock.Text("Aucun antécédent familial dans le carnet.", muted = true)), section(all, "Antécédents familiaux"))
        assertEquals(
            PdfBlock.Header("Résumé de santé", "Alice Martin", listOf("Née le 14 mars 1987 · 39 ans · Féminin", "N° de sécurité sociale : 2 87 03 75 116 042 32"), "Édité le 1er déc. 2026"),
            all.first(),
        )
    }

    /** An ongoing pregnancy (rule 38) is the first line of the medical history; a closed one is only a row of the table. */
    @Test fun ongoingPregnancyIsSaidBeforeTheMedicalHistory() {
        val start = LocalDate.of(2026, 7, 14)
        val pregnancy = Clinical.create("a", Pregnancy.input(start, PregnancyBasis.CONCEPTION, 1, "", ""))
        val history = section(summary(state(pregnancy)), "Antécédents médicaux")
        assertEquals(PdfBlock.Text(Pregnancy.summaryLine(pregnancy, today)!!, bold = true), history.first())
        assertTrue((history.first() as PdfBlock.Text).text.startsWith("Grossesse en cours · terme prévu le 14 avr. 2027"))
        assertEquals("Grossesse", table(summary(state(pregnancy)), "Antécédents médicaux").rows.single().first())
        val closed = Clinical.revise(pregnancy, Pregnancy.closed(pregnancy, LocalDate.of(2026, 11, 20), false, ""))
        assertTrue(section(summary(state(closed)), "Antécédents médicaux").none { it is PdfBlock.Text })
    }

    @Test fun socialSecurityNumberIsPrintedOnlyWhenAskedAndKnown() {
        assertFalse("sécurité sociale" in text(summary(empty, SummaryDoc.Options(nir = false))))
        assertFalse("sécurité sociale" in text(summary(empty, profile = "b")))
        // The detailed carnet never prints it.
        assertFalse("sécurité sociale" in text(blocks(empty)))
        assertFalse("287" in text(blocks(empty)))
    }

    @Test fun severeAllergyIsWrittenInTheAlertColour() {
        val severe = make(Category.ALLERGY, "Pénicilline", "2010", mapOf("reaction" to "Œdème de Quincke", "criticality" to "high"))
        val mild = make(Category.ALLERGY, "Pollens de graminées", "2015", mapOf("reaction" to "Rhinite", "criticality" to "low"))
        val allergies = table(summary(state(mild, severe)), "Allergies")
        assertEquals(listOf("Allergène", "Réaction", "Gravité", "Depuis"), allergies.columns.map { it.title })
        val row = allergies.rows.indexOfFirst { it.first() == "Pénicilline" }
        assertEquals(listOf("Pénicilline", "Œdème de Quincke", "Élevée", "2010"), allergies.rows[row])
        assertEquals(setOf(row to 0, row to 2), allergies.warn)
    }

    @Test fun stoppedTreatmentIsNotListedAsCurrent() {
        val stopped = make(Category.TREATMENT, "Amoxicilline", "2026-10-01", mapOf("status" to "stopped"))
        val current = make(Category.TREATMENT, "Lévothyroxine", "2020-01-01", mapOf("status" to "active", "dose" to "75 µg"))
        val rows = table(summary(state(stopped, current)), "Traitements en cours").rows
        assertEquals(listOf("Lévothyroxine"), rows.map { it.first() })
        assertEquals("75 µg", rows.single()[1])
    }

    @Test fun familyHistoryGivesTheMemberAndTheAgeAtDiagnosis() {
        val mother = make(Category.FAMILY, "Cancer du sein", "2026-11-01", mapOf("relationship" to "MTH", "onsetAge" to "52", "deceased" to "no"))
        val grandfather = make(Category.FAMILY, "Infarctus du myocarde", "2026-11-01", mapOf("relationship" to "PGRFTH", "onsetAge" to "61", "deceased" to "yes"))
        val family = table(summary(state(grandfather, mother)), "Antécédents familiaux")
        assertEquals(listOf(listOf("Cancer du sein", "Mère", "52 ans", ""), listOf("Infarctus du myocarde", "Grand-père paternel", "61 ans", "Décès lié à cette maladie")), family.rows)
        // The day the note was written is not a medical fact: it is nowhere in the summary.
        assertFalse("nov. 2026" in text(summary(state(grandfather, mother)).drop(1)))
    }

    @Test fun importedFamilyHistoryWithSeveralDiseasesHasOneRowForEach() {
        val father = make(Category.FAMILY, "Diabète de type 2", "2026-11-01", mapOf("relationship" to "FTH", "onsetAge" to "52"))
        val second = """{"code":{"text":"Cancer colorectal"},"onsetAge":{"value":6,"code":"mo"},"contributedToDeath":true}"""
        val both = father.copy(resource = json.parseToJsonElement(father.resource.toString().replace("\"condition\":[", "\"condition\":[$second,")).jsonObject)
        assertEquals(listOf(listOf("Cancer colorectal", "Père", "6 mois", "Décès lié à cette maladie"), listOf("Diabète de type 2", "Père", "52 ans", "")), table(summary(state(both)), "Antécédents familiaux").rows)
    }

    @Test fun vaccinesAreListedMostRecentFirstWithTheirNextDose() {
        val flu = make(Category.VACCINE, "Grippe saisonnière", "2025-10-20", mapOf("doseNumber" to "Rappel"))
        val tetanus = make(Category.VACCINE, "DTP", "2017-05-02", mapOf("doseNumber" to "3", "nextDose" to "2037-05-02"))
        assertEquals(listOf(listOf("Grippe saisonnière", "20 oct. 2025", "Rappel", ""), listOf("DTP", "2 mai 2017", "Dose 3", "2 mai 2037")), table(summary(state(tetanus, flu)), "Vaccins").rows)
    }

    @Test fun uncheckedSectionIsNotPrinted() {
        val vaccine = make(Category.VACCINE, "Grippe saisonnière", "2025-10-20")
        val all = summary(state(vaccine), SummaryDoc.Options(sections = setOf(Category.ALLERGY, Category.TREATMENT)))
        assertEquals(listOf("Allergies", "Traitements en cours"), headings(all))
        assertFalse("Grippe" in text(all))
    }

    @Test fun animalHasNoFamilySectionUnlessItHasOne() {
        assertEquals(listOf(Category.ALLERGY, Category.TREATMENT, Category.CONDITION, Category.VACCINE), SummaryDoc.offered(empty, "c"))
        assertEquals(listOf("Allergies", "Traitements en cours", "Antécédents médicaux", "Vaccins"), headings(summary(empty, profile = "c")))
        assertEquals(PdfBlock.Header("Résumé de santé", "Filou", listOf("Chat"), "Édité le 1er déc. 2026"), summary(empty, profile = "c").first())
        assertEquals(SummaryDoc.sections, SummaryDoc.offered(empty, "a"))
    }

    @Test fun summaryLeavesOutJournalNotesOtherProfilesInactiveEntriesAndLabs() {
        val mood = Clinical.create("a", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01T09:00:00+01:00", notes = "Journée difficile", value = "3"))
        val other = make(Category.ALLERGY, "Arachide", "2015", profile = "b")
        val inactive = make(Category.ALLERGY, "Latex", "2012").copy(active = false)
        val lab = make(Category.LAB, "Bilan sanguin", "2026-11-10", results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200")))
        val all = text(summary(state(mood, other, inactive, lab)))
        listOf("Journée difficile", "Arachide", "Latex", "Ferritine").forEach { assertFalse(it, it in all) }
    }

    // The detailed carnet (rule 36).

    @Test fun detailedCarnetHasOneTablePerCategoryInTheOrderOfTheCarnet() {
        val allergy = make(Category.ALLERGY, "Pénicilline", "2010")
        val visit = make(Category.CONSULTATION, "Consultation de suivi", "2026-10-15")
        val exam = make(Category.EXAM, "IRM du genou", "2026-11-20", mapOf("conclusion" to "Pas de lésion méniscale"))
        val all = blocks(state(exam, visit, allergy))
        assertEquals(listOf("Allergies", "Consultations", "Examens"), headings(all))
        assertEquals("Carnet détaillé", (all.first() as PdfBlock.Header).document)
        assertTrue("Pas de lésion méniscale" in table(all, "Examens").rows.single()[2])
        assertEquals(listOf(PdfBlock.Space, PdfBlock.Text("Aucun élément sur cette sélection.", muted = true)), blocks(empty).drop(2))
    }

    @Test fun abnormalResultsOfTheLatestReportComeFirst() {
        val old = make(Category.LAB, "Ancien bilan", "2025-03-01", results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200")))
        val lab = make(Category.LAB, "Bilan sanguin", "2026-11-10", results = listOf(
            ResultInput("Potassium", "6,8", "mmol/L", low = "3,5", high = "5,0", interpretation = "HH"), ResultInput("Glycémie", "0,9", "g/L", low = "0,7", high = "1,1")))
        val all = blocks(state(old, lab))
        assertEquals("Dernier bilan : résultats hors normes", headings(all).first())
        assertEquals(PdfBlock.Text("Bilan sanguin · 10 nov. 2026", muted = true), section(all, "Dernier bilan : résultats hors normes").first())
        val abnormal = table(all, "Dernier bilan : résultats hors normes")
        assertEquals(listOf(listOf("Potassium", "6,8 mmol/L", "3,5 – 5 mmol/L", "Très élevé (critique)")), abnormal.rows)
        assertEquals(setOf(0 to 1, 0 to 3), abnormal.warn)
        // A newer report without anything out of range: no such section, the older one is not brought back.
        val normal = make(Category.LAB, "Bilan récent", "2026-11-20", results = listOf(ResultInput("Ferritine", "90", "µg/L", low = "30", high = "200")))
        assertEquals(listOf(Category.LAB.label), headings(blocks(state(old, lab, normal))))
    }

    @Test fun uncheckedCategoryIsNotInTheDetailedCarnet() {
        val allergy = make(Category.ALLERGY, "Pénicilline", "2010")
        val vaccine = make(Category.VACCINE, "Grippe saisonnière", "2025-10-20")
        val all = blocks(state(allergy, vaccine), Selection("a", categories = setOf(Category.ALLERGY, Category.TREATMENT)))
        assertEquals(listOf("Allergies"), headings(all))
        assertTrue(PdfBlock.Text("Rubriques : Allergies", muted = true) in all)
        assertFalse("Grippe saisonnière" in text(all))
        assertTrue(blocks(state(allergy, vaccine)).none { it is PdfBlock.Text && it.text.startsWith("Rubriques") })
    }

    @Test fun periodLimitsTheDetailedCarnet() {
        val old = make(Category.TREATMENT, "Lévothyroxine", "2020-01-01", mapOf("status" to "active"))
        val recent = make(Category.CONSULTATION, "Consultation de suivi", "2026-10-15")
        val all = blocks(state(old, recent), Selection("a", from = "2026-09-01", to = "2026-12-01"))
        assertFalse("Lévothyroxine" in text(all)); assertTrue("Consultation de suivi" in text(all))
        assertTrue(PdfBlock.Text("Période : du 01/09/2026 au 01/12/2026", muted = true) in all)
        assertTrue(blocks(state(old, recent)).none { it is PdfBlock.Text && it.text.startsWith("Période") })
    }

    @Test fun latestLabReportIsTakenInThePeriod() {
        val inPeriod = make(Category.LAB, "Bilan de septembre", "2026-09-10", results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200")))
        val after = make(Category.LAB, "Bilan de novembre", "2026-11-20", results = listOf(ResultInput("Ferritine", "90", "µg/L", low = "30", high = "200")))
        val lab = section(blocks(state(inPeriod, after), Selection("a", from = "2026-09-01", to = "2026-10-31")), "Dernier bilan : résultats hors normes")
        assertEquals(PdfBlock.Text("Bilan de septembre · 10 sept. 2026", muted = true), lab.first())
    }

    @Test fun familyHistoryOfTheDetailedCarnetNamesTheMemberInsteadOfADate() {
        val mother = make(Category.FAMILY, "Cancer du sein", "2026-11-01", mapOf("relationship" to "MTH", "onsetAge" to "52"))
        val family = table(blocks(state(mother)), "Antécédents familiaux")
        assertEquals("Membre de la famille", family.columns.first().title)
        assertEquals("Mère", family.rows.single()[0]); assertEquals("Cancer du sein", family.rows.single()[1])
        assertFalse("2026" in family.rows.single().joinToString())
    }

    @Test fun journalNotesAndOtherProfilesStayOutOfTheDetailedCarnet() {
        val mood = Clinical.create("a", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01T09:00:00+01:00", notes = "Journée difficile", value = "3", details = mapOf("stress" to "7")))
        val other = make(Category.ALLERGY, "Arachide", "2015", profile = "b")
        val all = text(blocks(state(mood, other)))
        assertFalse("Journée difficile" in all); assertFalse("Arachide" in all)
    }

    @Test fun dossierPdfHoldsOnlyTheEntriesLinkedToTheDossier() {
        val condition = make(Category.CONDITION, "Asthme", "2018")
        val visit = make(Category.CONSULTATION, "Consultation cardiologie", "2026-11-05")
        val folder = Dossier("d1", "a", "Cardiologie")
        val inFolder = state(condition, visit).copy(dossiers = listOf(folder), links = listOf(Link("d1", visit.id)))
        val all = blocks(inFolder, Selection("a", dossierId = "d1"))
        assertEquals("Dossier de suivi", (all.first() as PdfBlock.Header).document)
        assertTrue(PdfBlock.Text("Cardiologie", bold = true) in all)
        assertFalse("Asthme" in text(all)); assertTrue("Consultation cardiologie" in text(all))
    }

    @Test fun dossierShowsALinkedResultWhoseReportIsNotLinked() {
        val source = make(Category.LAB, "Source", "2026-11-10", results = listOf(ResultInput("Potassium", "6,8", "mmol/L", low = "3,5", high = "5,0", interpretation = "HH")))
        val observation = source.resource.array("contained").single().jsonObject
        val potassium = Entry(id = "k1", profileId = "a", category = Category.LAB, title = "Potassium", date = "2026-11-10", resource = JsonObject(observation + ("id" to JsonPrimitive("k1"))))
        val report = Entry(id = "r1", profileId = "a", category = Category.LAB, title = "Bilan ionique", date = "2026-11-10", resource = buildJsonObject {
            put("resourceType", "DiagnosticReport"); put("status", "final"); putJsonObject("code") { put("text", "Bilan ionique") }
            putJsonArray("result") { add(buildJsonObject { put("reference", "Observation/k1") }) }
        })
        val folder = Dossier("d1", "a", "Néphrologie")
        val inFolder = state(potassium, report).copy(dossiers = listOf(folder), links = listOf(Link("d1", "k1")))
        assertEquals(PdfBlock.Text("Potassium · 10 nov. 2026", muted = true), section(blocks(inFolder, Selection("a", dossierId = "d1")), "Dernier bilan : résultats hors normes").first())
        // Without a dossier the result stays under its report.
        assertEquals(PdfBlock.Text("Bilan ionique · 10 nov. 2026", muted = true), section(blocks(state(potassium, report)), "Dernier bilan : résultats hors normes").first())
    }
}
