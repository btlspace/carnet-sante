package fr.carnetsante.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PrescriptionReadingTest {
    private fun rows(vararg texts: String, conf: Double = 0.99) = texts.mapIndexed { i, t -> ReadRow(1, listOf(ReadLine(1, t, Box(0.08, 0.05 + i * 0.03, 0.9, 0.062 + i * 0.03), conf))) }
    private val head = arrayOf("Dr Camille Martin", "RPPS 10000000001", "Le 12/11/2026", "Mme Léa Fictive")

    @Test fun twoMedicationsWithTheirOwnRules() {
        val read = PrescriptionReading.read(rows(*head, "DOLIPRANE 1000 mg cp", "1 comprimé matin et soir pendant 7 jours", "- Amoxicilline 500 mg : 2 gél 3 fois par jour pendant 5 jours", "Signature"), emptyList())
        assertEquals(listOf(
            PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Matin et soir", "7 jours"),
            PrescriptionLine("Amoxicilline 500 mg", "2 gélules", "3 fois par jour", "5 jours"),
        ), read.lines.map { it.value })
        assertTrue(read.lines.none { it.evidence.doubt }); assertTrue(read.unread.isEmpty())
        assertEquals("DOLIPRANE 1000 mg cp 1 comprimé matin et soir pendant 7 jours", read.lines[0].evidence.quote)
    }
    @Test fun directorySpellingIsKeptWithoutRepeatingTheStrength() {
        val l = PrescriptionReading.read(rows(*head, "LEVOTHYROX 75 µg", "1 cp le matin à jeun QSP 3 mois AR 2"), listOf("Lévothyrox 75 µg")).lines.single().value
        assertEquals(PrescriptionLine("Lévothyrox 75 µg", "1 comprimé", "Le matin", "3 mois", 2, "à jeun"), l)
    }
    @Test fun aPosologyNotUnderstoodStaysAsText() {
        val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "selon schéma remis au patient"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Doliprane 1000 mg", instructions = "selon schéma remis au patient"), l.value); assertFalse(l.evidence.doubt)
    }
    @Test fun unknownMedicationIsProposedWithDoubt() {
        val l = PrescriptionReading.read(rows(*head, "Zyxomab 40 mg : 1 injection 1 fois par semaine"), emptyList()).lines.single()
        assertEquals("Zyxomab 40 mg", l.value.medication); assertEquals("1 fois par semaine", l.value.frequency); assertTrue(l.evidence.doubt)
    }
    @Test fun doubtFromConfidenceOrNearMatch() {
        assertTrue(PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir", conf = 0.7), emptyList()).lines.single().evidence.doubt)
        assertTrue(PrescriptionReading.read(rows(*head, "DOLIPRANF 1000 mg 1 cp le soir"), emptyList()).lines.single().evidence.doubt)
    }
    @Test fun headerAndFooterAreNotMedications() {
        val read = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir", "Signature", "Membre d'une association de gestion agréée 500 mg"), emptyList())
        assertEquals(1, read.lines.size)
    }
    // Ordonnance courte : le « RPPS » du pied, parmi les 12 premières rangées, ne fait pas disparaître les lignes.
    @Test fun footerRppsOfAShortPrescriptionIsNotHeader() {
        val read = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir", "Signature", "RPPS 10000000001"), emptyList())
        assertEquals(listOf("Doliprane 1000 mg"), read.lines.map { it.value.medication })
    }
    @Test fun numberedLineAndLiquidStrength() {
        val l = PrescriptionReading.read(rows(*head, "1) Doliprane 2,4 % sol buv", "2) Amoxicilline 500 mg/5 mL : 5 mL matin et soir pendant 7 jours"), emptyList()).lines
        assertEquals(listOf("Doliprane 2,4 %", "Amoxicilline 500 mg/5 mL"), l.map { it.value.medication })
        assertEquals(PrescriptionLine("Amoxicilline 500 mg/5 mL", "5 mL", "Matin et soir", "7 jours"), l[1].value)
    }
    @Test fun bodyRowsNotReadGoToUnread() {
        val read = PrescriptionReading.read(rows(*head, "Renouvellement de traitement", "Doliprane 1000 mg 1 cp le soir"), emptyList())
        assertEquals(listOf("Renouvellement de traitement"), read.unread.map { it.text }); assertEquals(1, read.lines.size)
    }
    @Test fun nothingReadableGivesNothing() { assertEquals(PrescriptionReading.Read(emptyList(), emptyList()), PrescriptionReading.read(emptyList(), emptyList())) }
}
