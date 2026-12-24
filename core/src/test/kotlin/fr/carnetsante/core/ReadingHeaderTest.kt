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
    // Correctifs de revue : naissance avec lieu, date d'impression avec lieu, en-tête sur deux colonnes.
    @Test fun birthDateWithPlaceIsNeverProposed() {
        for (kind in listOf(ReadKind.PRESCRIPTION, ReadKind.LAB)) for (t in listOf("Né à Lyon, le 03/02/1988", "Née à Lyon le 03/02/1988", "Né(e) à Saint-Étienne, le 03/02/1988", "Date de naissance : 03/02/1988", "DDN 03/02/1988"))
            assertNull(ReadingHeader.date(rows(t), kind, today), "$kind : $t")
        val d = ReadingHeader.date(rows("Mme Léa Fictive, née à Lyon, le 03/02/1988", "Paris, le 12/11/2026"), ReadKind.PRESCRIPTION, today)!!
        assertEquals("2026-11-12", d.value); assertFalse(d.evidence.doubt)
    }
    @Test fun printDateWithPlaceStaysALastResort() {
        for (t in listOf("Imprimé à Paris, le 14/11/2026", "Édité à Lyon, le 14/11/2026")) {
            val d = ReadingHeader.date(rows(t), ReadKind.PRESCRIPTION, today)!!
            assertEquals("2026-11-14", d.value); assertTrue(d.evidence.doubt, t)
        }
        assertEquals("2026-11-10", ReadingHeader.date(rows("Imprimé à Paris, le 14/11/2026", "Le 10/11/2026"), ReadKind.PRESCRIPTION, today)!!.value)
    }
    @Test fun twoColumnHeaderProposesTheMatchingCell() {
        val left = Box(0.08, 0.05, 0.45, 0.08); val right = Box(0.55, 0.05, 0.9, 0.08)
        fun row(a: String, b: String) = listOf(ReadRow(1, listOf(ReadLine(1, a, left, 0.99), ReadLine(1, b, right, 0.99))))
        val p = ReadingHeader.practitioner(row("Dr Noé Durand", "Mme Léa Fictive"), ReadKind.PRESCRIPTION, emptyList())!!
        assertEquals("Dr Noé Durand", p.value); assertEquals("Dr Noé Durand", p.evidence.quote); assertEquals(left, p.evidence.box)
        val q = ReadingHeader.practitioner(row("Mme Léa Fictive", "Dr Noé Durand"), ReadKind.PRESCRIPTION, emptyList())!!
        assertEquals("Dr Noé Durand", q.value); assertEquals(right, q.evidence.box)
        val l = ReadingHeader.practitioner(row("Laboratoire du Parc", "Mme Léa Fictive"), ReadKind.LAB, emptyList())!!
        assertEquals("Laboratoire du Parc", l.value); assertEquals(left, l.evidence.box)
        val k = ReadingHeader.practitioner(row("DOCTEUR CAMILLE MARTIN", "Mme Léa Fictive"), ReadKind.PRESCRIPTION, listOf("Dr Camille Martin"))!!
        assertEquals("Dr Camille Martin", k.value); assertEquals("DOCTEUR CAMILLE MARTIN", k.evidence.quote); assertEquals(left, k.evidence.box)
    }
    // Correctifs de revue (2) : le libellé le plus proche de la date l'emporte, quel que soit le lieu entre les deux.
    @Test fun birthWithLongPlaceOrMaidenNameIsNeverProposed() {
        val forms = listOf("Née à L'Isle-sur-la-Sorgue, le 03/02/1988", "Né à Saint-Germain-en-Laye (78), le 03/02/1988", "Née à La Chapelle-sur-Erdre (44) le 03/02/1988", "Mme Léa Durand née Fictive le 03/02/1988")
        for (kind in ReadKind.values()) for (t in forms) assertNull(ReadingHeader.date(rows(t), kind, today), "$kind : $t")
        for (t in forms) {
            val d = ReadingHeader.date(rows(t, "Paris, le 12/11/2026"), ReadKind.PRESCRIPTION, today)!!
            assertEquals("2026-11-12", d.value, t); assertFalse(d.evidence.doubt, t)
        }
    }
    @Test fun nearestLabelWinsOnARowWithTwoLabels() {
        for ((t, kind) in listOf("Édité à Lyon Prélevé le 12/11/2026" to ReadKind.LAB, "Né à Lyon Prélevé le 12/11/2026" to ReadKind.LAB, "Née à Lyon Fait le 12/11/2026" to ReadKind.PRESCRIPTION)) {
            val d = ReadingHeader.date(rows(t), kind, today)!!
            assertEquals("2026-11-12", d.value, t); assertFalse(d.evidence.doubt, t); assertEquals("12/11/2026", d.evidence.quote, t)
        }
    }
    @Test fun twoCellRowWithABirthLabelIsNeverProposed() {
        val left = Box(0.08, 0.05, 0.45, 0.08); val right = Box(0.55, 0.05, 0.9, 0.08)
        fun row(a: String, b: String) = listOf(ReadRow(1, listOf(ReadLine(1, a, left, 0.99), ReadLine(1, b, right, 0.99))))
        // Arbitrage : « Né à Lyon » | « Paris, le … » ne se distingue pas de « Née à Lyon » | « Lyon, le 03/02/1988 ».
        // Un mot de naissance suivi seulement de « …, le » reste une naissance : rien n'est proposé.
        for (kind in ReadKind.values()) {
            assertNull(ReadingHeader.date(row("Né à Lyon", "Paris, le 12/11/2026"), kind, today), "$kind")
            assertNull(ReadingHeader.date(row("Née à Lyon", "Lyon, le 03/02/1988"), kind, today), "$kind")
            // Cellule de la date sans texte devant : le libellé est lu dans la cellule précédente.
            assertNull(ReadingHeader.date(row("Née à Lyon, le", "03/02/1988"), kind, today), "$kind")
        }
    }
    // Correctifs de revue (3) : le libellé est cherché sur toute la rangée, même quand l'OCR la coupe en segments.
    private fun cells(vararg texts: String) = listOf(ReadRow(1, texts.mapIndexed { i, t -> ReadLine(1, t, Box(0.08 + i * 0.25, 0.05, 0.3 + i * 0.25, 0.08), 0.99) }))
    @Test fun segmentedBirthLabelIsNeverProposed() {
        val forms = listOf(listOf("Né à", "Lyon, le 03/02/1988"), listOf("Née à Lyon", "le 03/02/1988"), listOf("Née", "le 03/02/1988"),
            listOf("Née à", "Saint-Germain, le", "03/02/1988"), listOf("Née le", ":", "03/02/1988"))
        for (kind in ReadKind.values()) for (f in forms) assertNull(ReadingHeader.date(cells(*f.toTypedArray()), kind, today), "$kind : $f")
    }
    @Test fun abbreviatedBirthLabelIsNeverProposed() {
        for (kind in ReadKind.values()) for (t in listOf("Date naiss. : 03/02/1988", "Date de naiss. 03/02/1988")) assertNull(ReadingHeader.date(rows(t), kind, today), "$kind : $t")
        val d = ReadingHeader.date(rows("Date naiss. : 03/02/1988", "Paris, le 12/11/2026"), ReadKind.PRESCRIPTION, today)!!
        assertEquals("2026-11-12", d.value); assertFalse(d.evidence.doubt)
    }
    @Test fun segmentedPrescriptionLabelKeepsTheDateCellBox() {
        val r = cells("Mme Léa Fictive", "Fait le", "12/11/2026")
        val d = ReadingHeader.date(r, ReadKind.PRESCRIPTION, today)!!
        assertEquals("2026-11-12", d.value); assertFalse(d.evidence.doubt); assertEquals("12/11/2026", d.evidence.quote); assertEquals(r[0].cells[2].box, d.evidence.box)
    }
    // Libellé de naissance seul sur sa rangée, la date en tête de la rangée suivante : jamais proposée.
    @Test fun aBirthLabelOnTheRowAboveMarksTheNextDate() {
        for (kind in listOf(ReadKind.LAB, ReadKind.PRESCRIPTION)) for (label in listOf("Date de naissance", "Née le", "DDN :", "Mme Léa Fictive, né(e) le")) {
            assertNull(ReadingHeader.date(rows(label, "03/04/1985"), kind, today), "$kind « $label »")
            assertNull(ReadingHeader.date(rows("Patient", label, "03/04/1985 Mme Léa Fictive"), kind, today), "$kind « $label »")
        }
        // La date suivante de la rangée, ou une date libellée plus bas, reste lisible.
        assertEquals("2026-11-12", ReadingHeader.date(rows("Date de naissance", "03/04/1985", "Prélevé le 12/11/2026"), ReadKind.LAB, today)!!.value)
        val rx = ReadingHeader.date(rows("Née le", "03/04/1985", "Paris 12 novembre 2026"), ReadKind.PRESCRIPTION, today)!!
        assertEquals("2026-11-12", rx.value); assertTrue(rx.evidence.doubt)
    }

    // Correctif de revue : dans un bilan, le prescripteur du répertoire n'est jamais pris pour le laboratoire.
    @Test fun aLabNeverProposesItsPrescriber() {
        val known = listOf("Dr Camille Martin")
        for (label in listOf("Prescripteur : Dr Camille Martin", "Prescrit par Camille Martin", "Médecin prescripteur : Camille Martin", "Demandé par Camille Martin", "Dr Camille Martin")) {
            val p = ReadingHeader.practitioner(rows("Laboratoire du Parc", label), ReadKind.LAB, known)!!
            assertEquals("Laboratoire du Parc", p.value, label)
        }
        assertEquals("Laboratoire du Parc", ReadingHeader.practitioner(rows("Prescripteur : Dr Camille Martin", "Laboratoire du Parc"), ReadKind.LAB, known)!!.value)
        assertEquals("Dr Camille Martin", ReadingHeader.practitioner(rows("Laboratoire du Parc", "Prescripteur : Dr Camille Martin"), ReadKind.PRESCRIPTION, known)!!.value)
    }
}
