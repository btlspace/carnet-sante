package fr.carnetsante

import fr.carnetsante.core.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SummaryDocTest {
    private val today = LocalDate.of(2026, 12, 1)
    private val alice = Profile("a", "Alice Martin", birthDate = "1980-03-12")
    private val lou = Profile("b", "Lou")
    private fun make(category: Category, title: String, date: String, details: Map<String, String> = emptyMap(), results: List<ResultInput> = emptyList(), profile: String = "a") =
        Clinical.create(profile, ClinicalInput(category, title, date, details = details, results = results))
    private fun state(vararg entries: Entry) = Snapshot(profiles = listOf(alice, lou), entries = entries.toList())
    private fun blocks(state: Snapshot, selection: Selection = Selection("a")) = SummaryDoc.blocks(state, selection, today)
    private fun headings(blocks: List<PdfBlock>) = blocks.filterIsInstance<PdfBlock.Heading>().map { it.text }
    /** The blocks under [heading], up to the next heading. */
    private fun section(blocks: List<PdfBlock>, heading: String) = blocks.dropWhile { it != PdfBlock.Heading(heading) }.drop(1).takeWhile { it !is PdfBlock.Heading }
    private fun text(blocks: List<PdfBlock>) = blocks.joinToString("\n") { b ->
        when (b) { is PdfBlock.Title -> b.text; is PdfBlock.Heading -> b.text; is PdfBlock.Text -> b.text; is PdfBlock.Row -> "${b.label} ${b.value}"; PdfBlock.Space -> "" }
    }
    private val emptyProfile = state()

    @Test fun sectionsComeInTheFixedOrderEvenWhenEmpty() {
        assertEquals(listOf("ALLERGIES", "TRAITEMENTS EN COURS", "ANTÉCÉDENTS", "DERNIER BILAN BIOLOGIQUE", "VACCINATIONS", "DÉTAIL"), headings(blocks(emptyProfile)))
        assertTrue(PdfBlock.Text("Aucune allergie renseignée.", muted = true) in blocks(emptyProfile))
        assertEquals(
            listOf(PdfBlock.Title("CARNET SANTÉ — SYNTHÈSE"), PdfBlock.Text("Alice Martin", bold = true), PdfBlock.Text("Né(e) le 12/03/1980 · 46 ans"),
                PdfBlock.Text("Synthèse du 01/12/2026. Informations saisies par le patient ou importées ; ce document n'est pas un avis médical.", muted = true)),
            blocks(emptyProfile).take(4),
        )
    }

    @Test fun examConclusionIsInTheDetail() {
        val exam = make(Category.EXAM, "IRM du genou", "2026-11-20", mapOf("conclusion" to "Pas de lésion méniscale"))
        val detail = section(blocks(state(exam)), "DÉTAIL")
        assertTrue(PdfBlock.Text("Conclusion du compte rendu : Pas de lésion méniscale") in detail)
        val lab = Clinical.create("a", ClinicalInput(Category.LAB, "Bilan", "2026-11-20", notes = "Contrôle dans 3 mois", results = listOf(ResultInput("Glycémie", "0,9", "g/L"))))
        assertFalse(text(section(blocks(state(lab)), "DÉTAIL")).contains("Conclusion"))
    }

    @Test fun allergiesAndAbnormalResultsAreBold() {
        val allergy = make(Category.ALLERGY, "Pénicilline", "2010", mapOf("allergyCategory" to "medication", "reaction" to "Urticaire"))
        val lab = make(Category.LAB, "Bilan sanguin", "2026-11-10", results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200"), ResultInput("Glycémie", "0,9", "g/L", low = "0,7", high = "1,1")))
        val all = blocks(state(allergy, lab))
        val rows = all.takeWhile { it != PdfBlock.Heading("DÉTAIL") }.filterIsInstance<PdfBlock.Row>()
        assertTrue(rows.single { it.label == "Pénicilline" }.bold)
        val ferritin = rows.single { it.label == "Ferritine" }
        assertTrue(ferritin.bold); assertTrue("normes :" in ferritin.value)
        assertEquals("250 µg/L (normes : 30 – 200 µg/L) · Élevé", ferritin.value)
        assertTrue(rows.none { it.label == "Glycémie" })
        assertEquals(PdfBlock.Text("Bilan sanguin · 10 nov. 2026"), section(all, "DERNIER BILAN BIOLOGIQUE").first())
    }

    @Test fun stoppedTreatmentIsNotListedAsCurrent() {
        val stopped = make(Category.TREATMENT, "Amoxicilline", "2026-10-01", mapOf("status" to "stopped"))
        val current = make(Category.TREATMENT, "Lévothyroxine", "2020-01-01", mapOf("status" to "active", "dose" to "75 µg"))
        val treatments = section(blocks(state(stopped, current)), "TRAITEMENTS EN COURS")
        assertEquals(listOf(PdfBlock.Row("Lévothyroxine", "75 µg")), treatments)
    }

    @Test fun olderAbnormalReportIsNotShownOnceANewerReportExists() {
        val old = make(Category.LAB, "Ancien bilan", "2025-03-01", results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200")))
        val newer = make(Category.LAB, "Bilan récent", "2026-11-10", results = listOf(ResultInput("Ferritine", "90", "µg/L", low = "30", high = "200")))
        assertEquals(listOf(PdfBlock.Text("Bilan récent · 10 nov. 2026"), PdfBlock.Text("Aucun résultat hors normes.", muted = true)), section(blocks(state(old, newer)), "DERNIER BILAN BIOLOGIQUE"))
        assertEquals(listOf(PdfBlock.Text("Aucun bilan renseigné.", muted = true)), section(blocks(emptyProfile), "DERNIER BILAN BIOLOGIQUE"))
    }

    @Test fun journalNotesAndOtherProfilesStayOut() {
        val mood = Clinical.create("a", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01T09:00:00+01:00", notes = "Journée difficile", value = "3", details = mapOf("stress" to "7")))
        val other = make(Category.ALLERGY, "Arachide", "2015", profile = "b")
        val all = text(blocks(state(mood, other)))
        assertFalse("Journée difficile" in all); assertFalse("Arachide" in all)
    }

    @Test fun inactiveEntriesStayOut() {
        val inactive = make(Category.ALLERGY, "Latex", "2012").copy(active = false)
        val vaccine = make(Category.VACCINE, "Grippe saisonnière", "2025-10-20", mapOf("doseNumber" to "Rappel"))
        val all = blocks(state(inactive, vaccine))
        assertFalse("Latex" in text(all))
        assertEquals(listOf(PdfBlock.Row("Grippe saisonnière", "20 oct. 2025")), section(all, "VACCINATIONS"))
    }

    @Test fun uncheckedCategoryHasNoSectionAndNoDetail() {
        val allergy = make(Category.ALLERGY, "Pénicilline", "2010")
        val vaccine = make(Category.VACCINE, "Grippe saisonnière", "2025-10-20")
        val all = blocks(state(allergy, vaccine), Selection("a", categories = setOf(Category.ALLERGY, Category.TREATMENT)))
        assertEquals(listOf("ALLERGIES", "TRAITEMENTS EN COURS", "DÉTAIL"), headings(all))
        assertTrue(PdfBlock.Text("Rubriques : Allergies, Traitements", muted = true) in all)
        assertFalse("Grippe saisonnière" in text(all))
        assertTrue(PdfBlock.Text("Rubriques : Allergies, Traitements", muted = true) !in blocks(state(allergy, vaccine)))
    }

    @Test fun periodLimitsTheDetailButNotCurrentTreatments() {
        val old = make(Category.TREATMENT, "Lévothyroxine", "2020-01-01", mapOf("status" to "active"))
        val recent = make(Category.CONSULTATION, "Consultation de suivi", "2026-10-15")
        val all = blocks(state(old, recent), Selection("a", from = "2026-09-01", to = "2026-12-01"))
        assertEquals(listOf(PdfBlock.Row("Lévothyroxine", "")), section(all, "TRAITEMENTS EN COURS"))
        val detail = text(section(all, "DÉTAIL"))
        assertFalse("Lévothyroxine" in detail); assertTrue("Consultation de suivi" in detail)
        assertTrue(PdfBlock.Text("Détail : Du 01/09/2026 au 01/12/2026", muted = true) in all)
        assertTrue(blocks(state(old, recent)).none { it is PdfBlock.Text && it.text.startsWith("Détail :") })
    }

    @Test fun latestLabReportIsTakenInThePeriod() {
        val inPeriod = make(Category.LAB, "Bilan de septembre", "2026-09-10", results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200")))
        val after = make(Category.LAB, "Bilan de novembre", "2026-11-20", results = listOf(ResultInput("Ferritine", "90", "µg/L", low = "30", high = "200")))
        val lab = section(blocks(state(inPeriod, after), Selection("a", from = "2026-09-01", to = "2026-10-31")), "DERNIER BILAN BIOLOGIQUE")
        assertEquals(PdfBlock.Text("Bilan de septembre · 10 sept. 2026"), lab.first())
        assertTrue(lab.any { it is PdfBlock.Row && it.label == "Ferritine" })
    }

    @Test fun dossierPdfHoldsOnlyTheEntriesLinkedToTheDossier() {
        val condition = make(Category.CONDITION, "Asthme", "2018")
        val allergy = make(Category.ALLERGY, "Pénicilline", "2010")
        val visit = make(Category.CONSULTATION, "Consultation cardiologie", "2026-11-05")
        val folder = Dossier("d1", "a", "Cardiologie")
        val inFolder = state(condition, allergy, visit).copy(dossiers = listOf(folder), links = listOf(Link("d1", visit.id)))
        val all = blocks(inFolder, Selection("a", dossierId = "d1"))
        assertFalse("Asthme" in text(all)); assertFalse("Pénicilline" in text(all))
        assertTrue("Consultation cardiologie" in text(section(all, "DÉTAIL")))
        assertEquals(listOf(PdfBlock.Text("Aucune allergie renseignée.", muted = true)), section(all, "ALLERGIES"))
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
        val lab = section(blocks(inFolder, Selection("a", dossierId = "d1")), "DERNIER BILAN BIOLOGIQUE")
        assertEquals(listOf(PdfBlock.Text("Potassium · 10 nov. 2026"), PdfBlock.Row("Potassium", "6,8 mmol/L (normes : 3,5 – 5 mmol/L) · Très élevé (critique)", bold = true)), lab)
        // Without a dossier the result stays under its report.
        assertEquals(PdfBlock.Text("Bilan ionique · 10 nov. 2026"), section(blocks(state(potassium, report)), "DERNIER BILAN BIOLOGIQUE").first())
    }

    @Test fun criticalFlagsAreWrittenInTheLabRows() {
        val lab = make(Category.LAB, "Bilan", "2026-11-10", results = listOf(
            ResultInput("Potassium", "6,8", "mmol/L", low = "3,5", high = "5,0", interpretation = "HH"),
            ResultInput("Antigène", "Positif", kind = ResultKind.QUALITATIVE, interpretation = "AA")))
        val rows = section(blocks(state(lab)), "DERNIER BILAN BIOLOGIQUE").filterIsInstance<PdfBlock.Row>()
        assertEquals(listOf(PdfBlock.Row("Potassium", "6,8 mmol/L (normes : 3,5 – 5 mmol/L) · Très élevé (critique)", bold = true), PdfBlock.Row("Antigène", "Positif · Anormal (critique)", bold = true)), rows)
    }

    @Test fun labReportsOutsideThePeriodAreNamedAsSuch() {
        val old = make(Category.LAB, "Ancien bilan", "2025-03-01", results = listOf(ResultInput("Ferritine", "250", "µg/L", low = "30", high = "200")))
        val period = Selection("a", from = "2026-09-01", to = "2026-12-01")
        assertEquals(listOf(PdfBlock.Text("Aucun bilan sur la période.", muted = true)), section(blocks(state(old), period), "DERNIER BILAN BIOLOGIQUE"))
        assertEquals(listOf(PdfBlock.Text("Aucun bilan renseigné.", muted = true)), section(blocks(emptyProfile, period), "DERNIER BILAN BIOLOGIQUE"))
    }
}
