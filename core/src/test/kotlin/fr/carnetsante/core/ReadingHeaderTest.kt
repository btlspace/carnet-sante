package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import kotlin.test.*

class ReadingHeaderTest {
    private fun rows(vararg texts: String, conf: Double = 0.99) = texts.mapIndexed { i, t -> ReadRow(1, listOf(ReadLine(1, t, Box(0.08, 0.05 + i * 0.03, 0.9, 0.062 + i * 0.03), conf))) }
    private val today = LocalDate.parse("2026-12-23")

    @Test fun kindFromLandmarks() {
        assertEquals(ReadKind.LAB, ReadingHeader.kind(rows("Laboratoire du Parc", "Prélevé le 12/11/2026", "Hématologie")))
        assertEquals(ReadKind.PRESCRIPTION, ReadingHeader.kind(rows("Dr Camille Martin", "RPPS 10000000001", "Ordonnance")))
        assertEquals(ReadKind.OTHER, ReadingHeader.kind(rows("Compte rendu de consultation", "Laboratoire")))
        assertEquals(ReadKind.OTHER, ReadingHeader.kind(emptyList()))
    }
    @Test fun samplingDateWinsOverBirthAndPrintDates() {   // Review Focus 4
        val r = rows("Né le 03/02/1988", "Édité le 14/11/2026", "Prélèvement du 12/11/2026 à 08h10")
        val d = ReadingHeader.date(r, ReadKind.LAB, today)!!
        assertEquals("2026-11-12", d.value); assertFalse(d.evidence.doubt); assertEquals("12/11/2026", d.evidence.quote)
    }
    @Test fun unlabelledDateIsDoubtfulAndNeverTheBirthDate() {
        val d = ReadingHeader.date(rows("Mme Léa Fictive, née le 03/02/1988", "Paris 12 novembre 2026"), ReadKind.PRESCRIPTION, today)!!
        assertEquals("2026-11-12", d.value); assertTrue(d.evidence.doubt)
        assertNull(ReadingHeader.date(rows("Née le 03/02/1988"), ReadKind.LAB, today))
    }
    @Test fun futureDatesAreIgnored() { assertNull(ReadingHeader.date(rows("Prélevé le 12/01/2027"), ReadKind.LAB, today)) }
    @Test fun writtenMonthsAndShortYears() {
        assertEquals("2026-03-01", ReadingHeader.date(rows("Fait le 1er mars 2026"), ReadKind.PRESCRIPTION, today)!!.value)
        assertEquals("2026-11-12", ReadingHeader.date(rows("Prélevé le 12.11.26"), ReadKind.LAB, today)!!.value)
    }
    @Test fun knownPractitionerKeepsTheDirectorySpelling() {
        val p = ReadingHeader.practitioner(rows("DOCTEUR CAMILLE MARTIN", "Médecine générale"), ReadKind.PRESCRIPTION, listOf("Dr Camille Martin"))!!
        assertEquals("Dr Camille Martin", p.value); assertEquals("DOCTEUR CAMILLE MARTIN", p.evidence.quote)
    }
    @Test fun unknownPractitionerIsProposedAsRead() {
        assertEquals("Dr Noé Durand", ReadingHeader.practitioner(rows("Dr Noé Durand", "Ordonnance"), ReadKind.PRESCRIPTION, emptyList())!!.value)
        assertEquals("Laboratoire du Parc", ReadingHeader.practitioner(rows("Laboratoire du Parc", "Biologie médicale"), ReadKind.LAB, emptyList())!!.value)
        assertTrue(ReadingHeader.practitioner(rows("Dr Noé Durand", conf = 0.6), ReadKind.PRESCRIPTION, emptyList())!!.evidence.doubt)
    }

    // Compléments : type indéterminé, dates écrites autrement, dernier recours.
    @Test fun otherKindAcceptsLabAndPrescriptionLabels() {
        val lab = ReadingHeader.date(rows("Né le 03/02/1988", "Date de prélèvement : 12-11-2026"), ReadKind.OTHER, today)!!
        assertEquals("2026-11-12", lab.value); assertFalse(lab.evidence.doubt); assertEquals("12-11-2026", lab.evidence.quote)
        val rx = ReadingHeader.date(rows("Lyon, le 12 nov. 2026"), ReadKind.OTHER, today)!!
        assertEquals("2026-11-12", rx.value); assertFalse(rx.evidence.doubt); assertEquals("12 nov. 2026", rx.evidence.quote)
    }
    @Test fun printDateIsOnlyALastResort() {
        val d = ReadingHeader.date(rows("Né le 03/02/1988", "Édité le 14/11/2026"), ReadKind.LAB, today)!!
        assertEquals("2026-11-14", d.value); assertTrue(d.evidence.doubt)
        val e = ReadingHeader.date(rows("Édité le 14/11/2026", "Résultats du 10/11/2026"), ReadKind.LAB, today)!!
        assertEquals("2026-11-10", e.value); assertTrue(e.evidence.doubt)
    }
    @Test fun prescriptionLabelsAtRowStartAndCity() {
        assertEquals("2026-11-12", ReadingHeader.date(rows("Le 12/11/2026"), ReadKind.PRESCRIPTION, today)!!.value)
        assertFalse(ReadingHeader.date(rows("Saint-Étienne, le 12/11/2026"), ReadKind.PRESCRIPTION, today)!!.evidence.doubt)
        assertNull(ReadingHeader.date(rows("Le 31/02/2026"), ReadKind.PRESCRIPTION, today))   // date impossible
    }
    @Test fun otherKindTriesDoctorThenLaboratory() {
        assertEquals("Dr Noé Durand", ReadingHeader.practitioner(rows("Laboratoire du Parc", "Dr Noé Durand"), ReadKind.OTHER, emptyList())!!.value)
        assertEquals("Laboratoire du Parc", ReadingHeader.practitioner(rows("Compte rendu", "Laboratoire du Parc"), ReadKind.OTHER, emptyList())!!.value)
        assertNull(ReadingHeader.practitioner(rows("Compte rendu"), ReadKind.OTHER, emptyList()))
    }
    @Test fun directoryNameBeatsTheFirstDoctorRow() {
        val p = ReadingHeader.practitioner(rows("Dr Noé Durand", "Remplaçant du Dr Camille Martin", conf = 0.6), ReadKind.PRESCRIPTION, listOf("Dr Camille Martin"))!!
        assertEquals("Dr Camille Martin", p.value); assertEquals("Remplaçant du Dr Camille Martin", p.evidence.quote)
    }
}
