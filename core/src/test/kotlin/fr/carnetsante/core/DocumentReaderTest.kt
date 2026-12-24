package fr.carnetsante.core

import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class DocumentReaderTest {
    private val today = LocalDate.parse("2026-12-23")
    private fun doc(vararg rows: List<Pair<Double, String>>) = ReadDocument(1, rows.flatMapIndexed { i, cells -> cells.map { (x, t) -> ReadLine(1, t, Box(x, 0.05 + i * 0.03, x + 0.1, 0.062 + i * 0.03), 0.99) } })
    private fun one(t: String) = listOf(0.08 to t)

    @Test fun aLabReportBecomesALabForm() {
        val p = DocumentReader.read(doc(one("Laboratoire du Parc"), one("Biologie médicale"), one("Prélèvement du 12/11/2026"),
            listOf(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", 0.72 to "13,0 - 17,0")), Snapshot(), "p", today)
        assertEquals(ReadKind.LAB, p.kind)
        val input = DocumentReader.input(p)!!
        assertEquals(Category.LAB, input.category); assertEquals("2026-11-12", input.date); assertEquals("Laboratoire du Parc", input.practitioner)
        assertEquals("13,8", input.results.single().value)
        Clinical.create("p", input.copy(title = "Bilan"))   // la fiche proposée est acceptée par le modèle
    }
    @Test fun aPrescriptionBecomesAPrescriptionForm() {
        val p = DocumentReader.read(doc(one("Dr Camille Martin"), one("RPPS 10000000001"), one("Ordonnance"), one("Le 12/11/2026"), one("Doliprane 1000 mg 1 cp matin et soir pendant 7 jours")), Snapshot(), "p", today)
        val input = DocumentReader.input(p)!!
        assertEquals(Category.PRESCRIPTION, input.category); assertEquals("Dr Camille Martin", input.practitioner)
        assertEquals(PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Matin et soir", "7 jours"), input.lines.single())
        Clinical.create("p", input)
    }
    @Test fun emptyOrUnreadableTextIsAnEmptyOtherDocument() {   // Review Focus 5
        val empty = DocumentReader.read(ReadDocument(1, emptyList()), Snapshot(), "p", today)
        assertEquals(DocumentProposal(ReadKind.OTHER), empty); assertNull(DocumentReader.input(empty))
        val noise = DocumentReader.read(doc(one("~~ lll ///"), one("§§ 0O0 ..")), Snapshot(), "p", today)
        assertEquals(ReadKind.OTHER, noise.kind); assertEquals(0, noise.proposedCount)
    }
    @Test fun aLabReportWithNoReadableResultFallsBackToOther() {
        val p = DocumentReader.read(doc(one("Laboratoire du Parc"), one("Biologie médicale"), one("Prélèvement du 12/11/2026")), Snapshot(), "p", today)
        assertEquals(ReadKind.OTHER, p.kind); assertEquals("2026-11-12", p.date!!.value); assertEquals("Laboratoire du Parc", p.practitioner!!.value)
    }
    @Test fun everyProposalQuotesTheDocument() {
        val d = doc(one("Laboratoire du Parc"), one("Biologie médicale"), one("Prélèvement du 12/11/2026"), listOf(0.08 to "TSH", 0.45 to "2,1", 0.58 to "mUI/L"))
        val all = d.lines.joinToString(" ") { it.text }
        val p = DocumentReader.read(d, Snapshot(), "p", today)
        (listOfNotNull(p.date, p.practitioner) + p.results).forEach { assertTrue(it.evidence.quote.split(' ').all { w -> w in all }, it.evidence.quote) }
    }
    @Test fun aPrescriptionWithNoReadableLineFallsBackToOther() {
        val p = DocumentReader.read(doc(one("Dr Camille Martin"), one("RPPS 10000000001"), one("Ordonnance"), one("Le 12/11/2026"), one("Signature")), Snapshot(), "p", today)
        assertEquals(ReadKind.OTHER, p.kind); assertTrue(p.lines.isEmpty()); assertNull(DocumentReader.input(p))
        assertEquals("2026-11-12", p.date!!.value); assertEquals("Dr Camille Martin", p.practitioner!!.value)
    }
    @Test fun aDirectoryNameFromTheSnapshotReachesTheProposal() {
        val s = Snapshot(profiles = listOf(Profile("p", "Sam")), entries = listOf(
            Clinical.create("p", ClinicalInput(Category.CONSULTATION, "Consultation", "2026-11-10", practitioner = "Dr Camille Martin")))).validate()
        val p = DocumentReader.read(doc(one("DOCTEUR CAMILLE MARTIN"), one("RPPS 10000000001"), one("Ordonnance"), one("Le 12/11/2026"),
            one("Doliprane 1000 mg 1 cp matin et soir pendant 7 jours")), s, "p", today)
        assertEquals("Dr Camille Martin", p.practitioner!!.value); assertEquals("DOCTEUR CAMILLE MARTIN", p.practitioner!!.evidence.quote)
        assertEquals(false, p.practitioner!!.evidence.doubt)
    }
}
