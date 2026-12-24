package fr.carnetsante.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class PosologyReadingTest {
    private fun p(t: String) = PosologyReading.parse(t)
    @Test fun commonForms() {
        assertEquals(PosologyReading.Posology("1 comprimé", "Matin et soir", "7 jours"), p("1 comprimé matin et soir pendant 7 jours"))
        assertEquals(PosologyReading.Posology("2 gélules", "3 fois par jour", "5 jours"), p("2 gél 3 fois par jour pendant 5 jours"))
        assertEquals(PosologyReading.Posology("1 comprimé", "Le soir", "1 mois"), p("1 cp le soir, 1 mois"))
        assertEquals(PosologyReading.Posology("1/2 comprimé", "Le matin", "3 mois", 2, "à jeun"), p("1/2 cp le matin à jeun QSP 3 mois à renouveler 2 fois"))
        assertEquals(PosologyReading.Posology("1 comprimé", "1 fois par jour", "3 mois", 1), p("Un comprimé 1x/j QSP 3 mois AR 1"))
    }
    @Test fun asNeededKeepsTheLimitAside() {
        assertEquals(PosologyReading.Posology("1 sachet", "Si besoin", rest = "maximum 3 par jour"), p("1 sachet si besoin, maximum 3 par jour"))
    }
    @Test fun aPaceOutsideTheListIsKeptInWords() { assertEquals("Toutes les 8 heures", p("1 gélule toutes les 8 heures pendant 6 jours").frequency) }
    @Test fun nothingIsGuessed() {
        val x = p("selon schéma remis au patient")
        assertFalse(x.understood); assertEquals("selon schéma remis au patient", x.rest); assertEquals("", x.dose)
        assertEquals(PosologyReading.Posology(), p(""))
    }
    @Test fun frequenciesComeFromTheVocabulary() {
        val known = Vocabulary.frequencies.map { it.code }
        listOf("1 cp matin et soir", "1 cp le matin", "1 cp au coucher", "1 cp 3/j", "1 cp 1 jour sur 2", "1 cp si douleur").forEach { assertTrue(p(it).frequency in known, it) }
    }
    @Test fun understoodNeedsADoseAndAPaceOrDuration() {
        assertTrue(p("1 cp le soir").understood); assertTrue(p("1 cp pendant 7 jours").understood); assertFalse(p("1 cp").understood)
    }
}
