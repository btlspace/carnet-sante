package fr.carnetsante.core

import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class ReadingFormTest {
    private fun ev(quote: String, top: Double, doubt: Boolean = false) = Evidence(1, quote, Box(0.08, top, 0.9, top + 0.012), doubt)
    private val ferritin = ResultInput("Ferritine", "318", "µg/L", low = "30", high = "400")
    private val hemoglobin = ResultInput("Hémoglobine", "14,2", "g/dL", low = "13,0", high = "17,0")
    private val proposal = DocumentProposal(
        ReadKind.LAB,
        date = Proposed("2026-11-12", ev("Prélèvement du 12/11/2026", 0.10)),
        practitioner = Proposed("Laboratoire du Parc", ev("Laboratoire du Parc", 0.05)),
        results = listOf(Proposed(hemoglobin, ev("Hémoglobine 14,2 g/dL 13,0 - 17,0", 0.20)), Proposed(ferritin, ev("Ferritine 318 µg/L 30 - 400", 0.23, doubt = true))),
    )
    private val input = DocumentReader.input(proposal)!!
    private fun doubts(results: List<ResultInput>, review: ReadReview = ReadReview(), date: String = input.date) =
        ReadingForm.doubts(proposal, date, input.practitioner, results, emptyList(), review)

    @Test fun aDoubtfulFieldIsToCheckAndASureOneIsRead() {
        assertEquals(ReadMark.DOUBT, ReadingForm.mark(ReadingForm.result(proposal, input.results[1]), input.results[1], ReadReview()))
        assertEquals(ReadMark.READ, ReadingForm.mark(ReadingForm.result(proposal, input.results[0]), input.results[0], ReadReview()))
        assertEquals(ReadMark.READ, ReadingForm.mark(proposal.date, input.date, ReadReview()))
        assertNull(ReadingForm.mark(null, "2026-11-12", ReadReview()))
    }
    @Test fun theMarkFollowsTheValue() {   // Review Focus 4
        val proposed = ReadingForm.result(proposal, ferritin)
        assertNull(ReadingForm.mark(proposed, ferritin.copy(value = "310"), ReadReview()))
        assertEquals(ReadMark.DOUBT, ReadingForm.mark(proposed, ferritin.copy(value = "310").copy(value = "318"), ReadReview()))
        assertNull(ReadingForm.mark(proposal.date, "2026-11-13", ReadReview()))
    }
    @Test fun aConfirmedDoubtStaysLifted() {   // Review Focus 4
        val proposed = ReadingForm.result(proposal, ferritin)!!
        val review = ReadReview().confirm(proposed.evidence)
        assertEquals(ReadMark.READ, ReadingForm.mark(proposed, ferritin, review))
        assertNull(ReadingForm.mark(proposed, ferritin.copy(value = "310"), review))
        assertEquals(ReadMark.READ, ReadingForm.mark(proposed, ferritin.copy(value = "318"), review))
    }
    @Test fun theKeyTellsEvidencesApart() {
        val e = ev("Ferritine 318", 0.23)
        assertEquals(ReadingForm.key(e), ReadingForm.key(e.copy(doubt = true)))
        assertNotEquals(ReadingForm.key(e), ReadingForm.key(e.copy(page = 2)))
        assertNotEquals(ReadingForm.key(e), ReadingForm.key(e.copy(quote = "Ferritine 310")))
        assertNotEquals(ReadingForm.key(e), ReadingForm.key(e.copy(box = null)))
    }
    @Test fun resultFindsTheProposalOfAnEqualResultOnly() {
        assertEquals(proposal.results[1], ReadingForm.result(proposal, ferritin))
        assertNull(ReadingForm.result(proposal, ResultInput("Glycémie", "1,02", "g/L")))
        val line = PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Matin et soir", "7 jours")
        val prescription = DocumentProposal(ReadKind.PRESCRIPTION, lines = listOf(Proposed(line, ev("Doliprane 1000 mg 1 cp matin et soir", 0.3))))
        assertEquals(prescription.lines.single(), ReadingForm.line(prescription, DocumentReader.input(prescription)!!.lines.single()))
        assertNull(ReadingForm.line(prescription, line.copy(duration = "5 jours")))
        assertNull(ReadingForm.line(prescription, PrescriptionLine("Ibuprofène 400 mg")))
    }
    @Test fun doubtsNameTheFieldsLeftToCheck() {
        assertEquals(listOf("Ferritine"), doubts(input.results))
        assertEquals(emptyList(), doubts(input.results, ReadReview().confirm(proposal.results[1].evidence)))
        assertEquals(emptyList(), doubts(listOf(hemoglobin, ferritin.copy(value = "310"))))
        assertEquals(listOf("Ferritine"), doubts(input.results + ResultInput("Glycémie", "1,02")))
    }
    @Test fun doubtsFollowTheOrderOfTheForm() {
        val all = proposal.copy(
            date = proposal.date!!.copy(evidence = proposal.date!!.evidence.copy(doubt = true)),
            practitioner = proposal.practitioner!!.copy(evidence = proposal.practitioner!!.evidence.copy(doubt = true)),
        )
        assertEquals(listOf("Date", "Laboratoire", "Ferritine"), ReadingForm.doubts(all, input.date, input.practitioner, input.results, emptyList(), ReadReview()))
        assertEquals(listOf("Laboratoire", "Ferritine"), ReadingForm.doubts(all, "2026-11-13", input.practitioner, input.results, emptyList(), ReadReview()))
        val line = PrescriptionLine("Doliprane 1000 mg", "1 comprimé")
        val prescription = DocumentProposal(ReadKind.PRESCRIPTION, practitioner = Proposed("Dr Camille Martin", ev("Dr Camille Martin", 0.05, doubt = true)),
            lines = listOf(Proposed(line, ev("Doliprane 1000 mg 1 cp", 0.3, doubt = true))))
        assertEquals(listOf("Prescripteur", "Doliprane 1000 mg"), ReadingForm.doubts(prescription, "", "Dr Camille Martin", emptyList(), listOf(line), ReadReview()))
    }
    @Test fun aLineWithNeitherDoseNorFrequencyIsIncomplete() {
        assertTrue(ReadingForm.incomplete(PrescriptionLine("Paracétamol 1 g", instructions = "selon douleurs")))
        assertFalse(ReadingForm.incomplete(PrescriptionLine("Paracétamol 1 g", dose = "1 comprimé", instructions = "selon douleurs")))
        assertFalse(ReadingForm.incomplete(PrescriptionLine("Paracétamol 1 g", frequency = "Matin et soir")))
    }
    @Test fun kindLines() {
        assertEquals("Lu comme un bilan", ReadingForm.kindLine(ReadKind.LAB))
        assertEquals("Lu comme une ordonnance", ReadingForm.kindLine(ReadKind.PRESCRIPTION))
    }
    @Test fun labSummary() {
        val eight = proposal.copy(results = (1..6).map { Proposed(ResultInput("Analyse $it", "$it"), ev("Analyse $it", 0.2 + it * 0.03)) })
        assertEquals("8 champs lus · 1 à vérifier", ReadingForm.summary(eight, 1))
        assertEquals("8 champs lus", ReadingForm.summary(eight, 0))
        assertEquals("1 champ lu", ReadingForm.summary(DocumentProposal(ReadKind.LAB, results = listOf(proposal.results[0])), 0))
        assertEquals("4 champs lus · 2 à vérifier", ReadingForm.summary(proposal, 2))
    }
    @Test fun prescriptionSummary() {
        fun p(vararg lines: PrescriptionLine) = DocumentProposal(ReadKind.PRESCRIPTION, lines = lines.mapIndexed { i, l -> Proposed(l, ev(l.medication, 0.3 + i * 0.03)) })
        val full = PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Matin et soir")
        val loose = PrescriptionLine("Paracétamol 1 g", instructions = "selon douleurs")
        assertEquals("3 médicaments lus · 1 à compléter", ReadingForm.summary(p(full, loose, full.copy(medication = "Ibuprofène 400 mg")), 0))
        assertEquals("3 médicaments lus", ReadingForm.summary(p(full, full, full), 1))
        assertEquals("1 médicament lu", ReadingForm.summary(p(full), 0))
        assertEquals("2 médicaments lus · 2 à compléter", ReadingForm.summary(p(loose, loose), 0))
    }
    @Test fun pendingSentence() {
        assertNull(ReadingForm.pending(emptyList()))
        assertEquals("Il reste 1 champ à vérifier : Ferritine", ReadingForm.pending(listOf("Ferritine")))
        assertEquals("Il reste 3 champs à vérifier", ReadingForm.pending(listOf("Date", "Laboratoire", "Ferritine")))
    }
    @Test fun anUnreadRowBecomesANamedResult() {
        val row = ReadRow(1, listOf(ReadLine(1, "Vitamine D", Box(0.08, 0.4, 0.3, 0.412), 0.8), ReadLine(1, "32 ng/mL", Box(0.45, 0.4, 0.6, 0.412), 0.7)))
        assertEquals(ResultInput("Vitamine D 32 ng/mL"), ReadingForm.unread(row))
    }
    @Test fun fileNames() {
        val today = LocalDate.parse("2026-12-24")
        assertEquals("bilan-2026-11-12.pdf", ReadingForm.fileName(ReadKind.LAB, "2026-11-12", today))
        assertEquals("ordonnance-2026-11-12.pdf", ReadingForm.fileName(ReadKind.PRESCRIPTION, "2026-11-12", today))
        assertEquals("document-2026-12-24.pdf", ReadingForm.fileName(ReadKind.OTHER, null, today))
        assertEquals("bilan-2026-12-24.pdf", ReadingForm.fileName(ReadKind.LAB, "", today))
        assertEquals("bilan-2026-12-24.pdf", ReadingForm.fileName(ReadKind.LAB, "../12/11", today))
    }
    @Test fun sourceLines() {
        assertEquals("bilan-labo.pdf · 2 pages", ReadingForm.sourceLine("bilan-labo.pdf", 2, photos = false))
        assertEquals("Photo · 1 page", ReadingForm.sourceLine("Photo", 1, photos = true))
        assertEquals("Photo · 3 pages", ReadingForm.sourceLine("scan.pdf", 3, photos = true))
    }
}
