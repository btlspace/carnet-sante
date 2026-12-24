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

    // ---- Revue de la tâche 5, tour 1 ----
    private fun P(dose: String = "", frequency: String = "", duration: String = "", renewals: Int = 0, rest: String = "") = PosologyReading.Posology(dose, frequency, duration, renewals, rest)

    @Test fun aListOfMomentsIsNotCollapsedIntoTheLastOne() {
        assertEquals("3 fois par jour", p("1 cp matin midi soir").frequency)
        assertEquals("3 fois par jour", p("1 cp matin, midi, soir").frequency)
        assertEquals("3 fois par jour", p("1 cp matin, midi et soir").frequency)
        // Plusieurs moments sans libellé qui les réunit : rien n'est deviné, tout le texte reste (garde du tour 2).
        assertEquals(P(rest = "1 cp matin et midi"), p("1 cp matin et midi"))
        assertEquals(P(rest = "1 cp le matin et 1 cp le soir"), p("1 cp le matin et 1 cp le soir"))
    }
    @Test fun aRangeOrAMixedNumberIsNotADose() {
        listOf("1 à 2 comprimés si douleur", "1 1/2 comprimé", "1 cp et demi", "1-2 cp le soir", "1 ou 2 gélules le matin", "un à deux sachets")
            .forEach { assertEquals(P(rest = it), p(it), it) }
    }
    @Test fun everyFewWeeksOrMonthsIsAPaceNotADuration() {
        assertEquals(P("1 ampoule", "Tous les 3 mois"), p("1 ampoule tous les 3 mois"))
        assertEquals(P("1 injection", "Toutes les 2 semaines"), p("1 injection toutes les 2 semaines"))
        // Un chiffre laissé de côté : tout le texte reste (garde du tour 2).
        assertEquals(P(rest = "1 cp le soir, revoir dans 3 mois"), p("1 cp le soir, revoir dans 3 mois"))
    }
    @Test fun aMaximumIsNotThePace() {
        assertEquals(P("1 sachet", "Si besoin", rest = "3 par jour maximum"), p("1 sachet si besoin, 3 par jour maximum"))
        assertEquals(P("1 comprimé", "Si besoin", rest = "jusqu'à 3 fois par jour"), p("1 cp jusqu'à 3 fois par jour si douleur"))
        val noDose = "si douleur, maximum 6 comprimés par jour"
        assertEquals(P(rest = noDose), p(noDose))
    }
    @Test fun perDayAfterADoseIsOnceADay() {
        assertEquals(P("1 comprimé", "1 fois par jour"), p("1 comprimé par jour"))
        assertEquals(P("3 comprimés", "1 fois par jour"), p("3 comprimés par jour"))
        assertEquals(P("1 comprimé", "1 fois par jour"), p("1 cp/j"))
        assertEquals("1 fois par jour", p("1 cp 1 par jour").frequency)
    }
    @Test fun hugeNumbersNeverThrow() {
        // Le nombre démesuré n'est pas lu ; il reste un chiffre hors de toute case, donc tout le texte reste (garde du tour 2).
        assertEquals(P(rest = "1 cp AR 99999999999"), p("1 cp AR 99999999999"))
        assertEquals(P(rest = "1 cp 99999999999 par jour"), p("1 cp 99999999999 par jour"))
        assertEquals(P(rest = "99999999999 cp"), p("99999999999 cp"))
    }
    @Test fun numbersInWordsUpToTwelve() {
        assertEquals(7, p("1 cp le soir à renouveler sept fois").renewals)
        assertEquals("10 jours", p("1 cp le soir pendant dix jours").duration)
        assertEquals("5 gouttes", p("cinq gouttes le soir").dose)
        assertEquals("12 gouttes", p("douze gouttes le matin").dose)
        assertEquals(P("1 comprimé", "Le soir", renewals = 7), p("1 cp le soir à renouveler sept fois"))
    }
    @Test fun noStrayWordAfterRenewals() {
        assertEquals(P("1 comprimé", "Le soir"), p("1 cp le soir à ne pas renouveler"))
        assertEquals(P("1 comprimé", "Le soir", renewals = 1), p("1 cp le soir à renouveler"))
        assertEquals(P("1 comprimé", "Le soir", renewals = 2), p("1 cp le soir à renouveler 2 fois"))
    }

    // ---- Revue de la tâche 5, tour 2 : gardes de structure ----
    @Test fun anyRangeLeavesTheWholeText() {
        listOf("1 comprimé à 2 comprimés si douleur", "1 ampoule tous les 3 à 6 mois", "1 cp 2 à 3 fois par jour", "1 à 2 fois par jour 1 cp", "1 cp pendant 5 à 7 jours")
            .forEach { assertEquals(P(rest = it), p(it), it) }
    }
    @Test fun aNumberOrAPaceWordLeftOverLeavesTheWholeText() {
        listOf(
            "1 cp matin midi soir et au coucher", "1 cp 1/2 le soir", "1 cp le soir, à revoir dans les 3 mois",
            "3 comprimés par jour en 3 prises", "2 cp par jour en deux fois",
            // Dose par jour et moments : la dose de chaque prise n'est pas écrite, elle n'est pas devinée.
            "2 comprimés par jour, matin et soir", "3 cp par jour matin midi et soir",
        ).forEach { assertEquals(P(rest = it), p(it), it) }
    }
    @Test fun weekdaysLeftOverLeaveTheWholeText() {
        listOf("1 cp le soir le lundi et le jeudi", "1 cp le soir sauf le dimanche").forEach { assertEquals(P(rest = it), p(it), it) }
    }
    @Test fun harmlessWordsMayBeLeftOver() {
        assertEquals(P("1 comprimé", "Le soir", rest = "pendant le repas"), p("1 cp le soir pendant le repas"))
        assertEquals(P("1 comprimé", "Le matin", rest = "au cours du repas"), p("1 cp le matin au cours du repas"))
        assertEquals(P("1 sachet", "Si besoin", rest = "selon douleur"), p("1 sachet si besoin selon douleur"))
    }
    @Test fun moreLimitWords() {
        assertEquals(P("1 sachet", "Si besoin", rest = "3 par jour maxi"), p("1 sachet si besoin, 3 par jour maxi"))
        assertEquals(P("1 comprimé", rest = "au plus 3 fois par jour"), p("1 cp au plus 3 fois par jour"))
    }
    @Test fun aDoseNeverStartsInsideADecimal() {
        assertEquals(P(rest = "1,2345 mL"), p("1,2345 mL"))
        assertEquals("0,5 mL", p("0,5 mL le soir").dose)
    }
    @Test fun aStopOrProhibitionStaysInWords() {
        listOf("ne pas prendre 1 cp le soir", "arrêter 1 cp le soir", "1 cp le soir, ne plus prendre", "Arrêtez 1 cp le soir", "ne prenez pas 1 cp le soir", "suspendez 1 cp le soir").forEach { assertEquals(P(rest = it), p(it), it) }
        assertEquals(P("1 sachet", "Si besoin", rest = "ne pas dépasser 3 par jour"), p("1 sachet si besoin, ne pas dépasser 3 par jour"))
    }

    // Correctif de revue : un délai de contrôle ou de rendez-vous n'est pas une durée de traitement.
    @Test fun aFollowUpDelayIsNotADuration() {
        listOf("1 cp le soir, contrôle à 3 mois", "1 cp le soir, rdv 3 mois", "1 cp le soir, bilan après 3 mois", "1 cp le soir, consultation à 1 mois", "1 cp le soir, revoir 15 jours", "1 cp le soir, rendez-vous à 6 semaines")
            .forEach { assertEquals(P(rest = it), p(it), it) }
        assertEquals(P("1 comprimé", "Le soir", "3 mois"), p("1 cp le soir pendant 3 mois"))
        assertEquals(P("1 comprimé", "Le soir", "10 jours"), p("1 cp le soir durant 10 jours"))
        assertEquals(P("1 comprimé", "Le soir", "10 jours"), p("1 cp le soir, 10 jours"))
    }

    // Correctif de revue : une condition non comprise (« si nécessaire », « au besoin », « si toux ») change le sens du schéma ; rien n'est lu.
    @Test fun anUnreadConditionStaysInWords() {
        listOf("1 cp le soir si nécessaire", "1 cp au besoin le soir", "1 cp le matin si toux", "1 sachet le soir si constipation", "1 cp le soir s'il a mal",
            "1 cp matin et soir en cas d'allergie et si besoin", "1 cp le soir, si nausées")
            .forEach { assertEquals(P(rest = it), p(it), it) }
        // Les formes « si besoin » reconnues restent lues comme telles.
        assertEquals(P("1 comprimé", "Si besoin"), p("1 cp si douleur"))
        assertEquals(P("1 comprimé", "Si besoin"), p("1 cp en cas de fièvre"))
        assertEquals(P("1 comprimé", "Si besoin"), p("1 cp si besoin"))
    }
    // « ,5 cp » ou « .5 cp » : le chiffre avant la virgule a été perdu, la dose n'est pas 5.
    @Test fun aDoseAfterALoneDecimalSeparatorIsNotRead() {
        for (t in listOf("Doliprane : ,5 cp le soir", "Doliprane : .5 cp le soir", ",5 cp le soir")) {
            val x = p(t); assertEquals("", x.dose, t); assertEquals(t, x.rest, t)
        }
        assertEquals("0,5 comprimé", p("0,5 cp le soir").dose)
        assertEquals("1/2 comprimé", p("1/2 cp le soir").dose)
        assertEquals("1 comprimé", p("1 cp le soir").dose)
    }
}
