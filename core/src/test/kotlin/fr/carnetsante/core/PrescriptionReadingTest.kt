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
    // Le répertoire ne corrige jamais une unité lue autrement (« 75 g » pour « 75 µg ») sans la marque « à vérifier ».
    @Test fun aDirectoryStrengthReadWithAnotherUnitIsDoubtful() {
        val known = listOf("Lévothyrox 75 µg")
        val g = PrescriptionReading.read(rows(*head, "LEVOTHYROX 75 g 1 cp le matin"), known).lines.single()
        assertTrue(g.evidence.doubt); assertEquals("Lévothyrox 75 g", g.value.medication)
        for (read in listOf("LEVOTHYROX 75 µg 1 cp le matin", "LEVOTHYROX 75 ug 1 cp le matin")) {
            val l = PrescriptionReading.read(rows(*head, read), known).lines.single()
            assertEquals("Lévothyrox 75 µg", l.value.medication, read); assertFalse(l.evidence.doubt, read)
        }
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
    // Une date sur une rangée de médicament ou de posologie n'en fait pas un en-tête.
    @Test fun aDateOnAMedicationRowKeepsTheLine() {
        val one = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir à partir du 15/11/2026"), emptyList())
        assertEquals(listOf("Doliprane 1000 mg"), one.lines.map { it.value.medication }); assertTrue(one.unread.isEmpty())
        val two = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir jusqu'au 30/11/2026", "Amoxicilline 500 mg 1 gél le soir"), emptyList())
        assertEquals(listOf("Doliprane 1000 mg", "Amoxicilline 500 mg"), two.lines.map { it.value.medication })
        val unknown = PrescriptionReading.read(rows(*head, "Zyxomab 40 mg", "1 injection par semaine jusqu'au 30/11/2026"), emptyList())
        assertEquals("Zyxomab 40 mg", unknown.lines.single().value.medication); assertTrue(unknown.lines.single().evidence.doubt)
        assertEquals("Zyxomab 40 mg 1 injection par semaine jusqu'au 30/11/2026", unknown.lines.single().evidence.quote)
    }
    // Une consigne chiffrée n'est pas un médicament inconnu : elle reste dans la posologie de la ligne précédente.
    @Test fun proseWithAStrengthIsNotAMedication() {
        for (prose in listOf("Ne pas dépasser 3 g par jour", "soit 2 g par jour pendant 6 jours", "Prendre 500 mg matin et soir pendant 5 jours")) {
            val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", prose), emptyList()).lines.single()
            assertEquals("Doliprane 1000 mg", l.value.medication, prose); assertEquals("Doliprane 1000 mg $prose", l.evidence.quote, prose)
            assertTrue(listOf(l.value.dose, l.value.frequency, l.value.duration, l.value.instructions).any { it.isNotEmpty() }, prose)
        }
        val alone = PrescriptionReading.read(rows(*head, "Ne pas dépasser 3 g par jour"), emptyList())
        assertTrue(alone.lines.isEmpty()); assertEquals(listOf("Ne pas dépasser 3 g par jour"), alone.unread.map { it.text })
    }
    @Test fun thousandsSpaceInAStrength() {
        assertEquals("Doliprane 1 000 mg", PrescriptionReading.read(rows(*head, "Doliprane 1 000 mg 1 cp le soir"), emptyList()).lines.single().value.medication)
        val u = PrescriptionReading.read(rows(*head, "Uvedose 100 000 UI 1 ampoule tous les 3 mois"), emptyList())
        assertEquals("Uvedose 100 000 UI", u.lines.single().value.medication); assertTrue(u.unread.isEmpty())
        val two = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir", "Vitamine D 100 000 UI : 1 ampoule par mois"), emptyList())
        assertEquals(listOf("Doliprane 1000 mg", "Vitamine D 100 000 UI"), two.lines.map { it.value.medication })
    }
    // « En cas d'urgence » après une dose fait partie de la posologie, pas du pied de l'ordonnance.
    @Test fun inCaseOfEmergencyAfterADoseIsPosology() {
        val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "1 comprimé en cas d'urgence"), emptyList()).lines.single()
        assertEquals("Doliprane 1000 mg 1 comprimé en cas d'urgence", l.evidence.quote)
        assertTrue(l.value.dose.isNotEmpty() || l.value.instructions.isNotEmpty())
        val footer = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir", "En cas d'urgence appeler le 15"), emptyList())
        assertEquals("Doliprane 1000 mg 1 cp le soir", footer.lines.single().evidence.quote); assertTrue(footer.unread.isEmpty())
    }
    // Au plus 3 rangées de posologie après la rangée du nom ; la suivante n'est pas lue.
    @Test fun posologyIsAtMostThreeRows() {
        val read = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "1 comprimé", "matin et soir", "pendant 7 jours", "à renouveler"), emptyList())
        assertEquals("Doliprane 1000 mg 1 comprimé matin et soir pendant 7 jours", read.lines.single().evidence.quote)
        assertEquals(listOf("à renouveler"), read.unread.map { it.text })
    }
    // Règle de forme du médicament inconnu : 1 à 3 mots, le premier d'au moins 4 lettres, aucun mot de consigne.
    @Test fun proseOpeningsAreNeverUnknownMedications() {
        for (prose in listOf("Ne jamais dépasser 3 g par jour", "Au maximum 3 g par jour", "Sans jamais dépasser 4 g par jour", "Si besoin 1 g toutes les 8 heures", "Posologie maximale : 3 g par jour", "A prendre : 500 mg le soir")) {
            val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", prose), emptyList()).lines.single()
            assertEquals("Doliprane 1000 mg", l.value.medication, prose); assertEquals("Doliprane 1000 mg $prose", l.evidence.quote, prose)
            assertTrue(listOf(l.value.dose, l.value.frequency, l.value.duration, l.value.instructions).any { it.isNotEmpty() }, prose)
        }
    }
    // ALD, prise en charge, poids : rangées d'en-tête, même avec un dosage apparent, jamais des médicaments.
    @Test fun administrativeHeaderRowsAreNotMedications() {
        val read = PrescriptionReading.read(rows("Dr Camille Martin", "RPPS 10000000001", "ALD 100 %", "Prise en charge 100 %", "Poids : 3 500 g", "Le 12/11/2026", "Mme Léa Fictive", "Doliprane 1000 mg 1 cp le soir"), emptyList())
        assertEquals(listOf(PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Le soir")), read.lines.map { it.value }); assertTrue(read.unread.isEmpty())
    }
    // « En cas d'urgence » sur une rangée avec un nombre ou une forme reste dans la posologie.
    @Test fun inCaseOfEmergencyWithAFormOrHalfIsPosology() {
        for (prose in listOf("½ comprimé en cas d'urgence", "Prendre 1 comprimé en cas d'urgence")) {
            val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", prose), emptyList()).lines.single()
            assertEquals("Doliprane 1000 mg $prose", l.evidence.quote, prose)
        }
        val footer = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir", "En cas d'urgence, appelez le 15"), emptyList())
        assertEquals("Doliprane 1000 mg 1 cp le soir", footer.lines.single().evidence.quote); assertTrue(footer.unread.isEmpty())
    }
    @Test fun nonBreakingThousandsSpaceInAStrength() {
        for (sp in listOf("\u00A0", "\u202F")) {
            val l = PrescriptionReading.read(rows(*head, "Doliprane 1${sp}000 mg 1 cp le soir"), emptyList()).lines.single()
            assertEquals("Doliprane 1${sp}000 mg", l.value.medication); assertEquals("1 comprimé", l.value.dose)
        }
    }
    // Une rangée suivante avec un dosage, refusée comme médicament inconnu, ne passe pas par la posologie : son texte
    // va dans les consignes et la ligne est « à vérifier ».
    @Test fun aRejectedStrengthRowIsSetAsideWithDoubt() {
        val before = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "Fer 80 mg", "1 cp le matin"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Le matin", instructions = "Fer 80 mg"), before.value); assertTrue(before.evidence.doubt)
        assertEquals("Doliprane 1000 mg Fer 80 mg 1 cp le matin", before.evidence.quote)
        val after = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "1 cp le soir", "Fer 80 mg"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Le soir", instructions = "Fer 80 mg"), after.value); assertTrue(after.evidence.doubt)
        for (row in listOf("Gel hydroalcoolique 70 %", "Sulfate de zinc 15 mg", "Chlorure de sodium 0,9 %", "Crème à l'urée 10 %", "Vitamine D3 100 000 UI")) {
            val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", row), emptyList()).lines.single()
            assertEquals(PrescriptionLine("Doliprane 1000 mg", instructions = row), l.value, row); assertTrue(l.evidence.doubt, row)
            assertEquals("Doliprane 1000 mg $row", l.evidence.quote, row)
        }
        val invented = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "Sérum de Zyx 5 ml"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Doliprane 1000 mg", instructions = "Sérum de Zyx 5 ml"), invented.value); assertTrue(invented.evidence.doubt)
    }
    @Test fun longTermConditionIsAnAdministrativeHeaderRow() {
        val read = PrescriptionReading.read(rows("Dr Camille Martin", "RPPS 10000000001", "Affection longue durée 100 %", "Le 12/11/2026", "Mme Léa Fictive", "Doliprane 1000 mg 1 cp le soir"), emptyList())
        assertEquals(listOf(PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Le soir")), read.lines.map { it.value }); assertTrue(read.unread.isEmpty())
    }
    @Test fun nothingReadableGivesNothing() { assertEquals(PrescriptionReading.Read(emptyList(), emptyList()), PrescriptionReading.read(emptyList(), emptyList())) }
    @Test fun microgramsWrittenWithAU() {   // banc : « µg » lu ou tapé « ug » est le même dosage
        val l = PrescriptionReading.read(rows(*head, "Ventoline 100 ug : 2 bouffées si besoin"), emptyList()).lines.single().value
        assertEquals(PrescriptionLine("Ventoline 100 µg", "2 bouffées", "Si besoin"), l)
    }
    // Banc (ordo-d) : « 75 µg » lu « 75 pig » ; le nom connu perd son dosage, la ligne est à vérifier.
    @Test fun aDigitAfterTheNameNotTakenAsAStrengthIsDoubtful() {
        val l = PrescriptionReading.read(rows(*head, "LEVOTHYROX 75 pig : 1 comprimé le matin"), emptyList()).lines.single()
        assertEquals("Levothyrox", l.value.medication); assertTrue(l.evidence.doubt)
        val glued = PrescriptionReading.read(rows(*head, "Doliprane 1000mgx 1 comprimé le soir"), emptyList()).lines.single()
        assertTrue(glued.evidence.doubt, glued.value.toString())
    }
    @Test fun digitsInThePosologyWithoutADoseAreDoubtful() {
        val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "x3 par 24 h"), emptyList()).lines.single()
        assertEquals("", l.value.dose); assertTrue(l.evidence.doubt, l.value.toString())
        // Sans chiffre dans la posologie, une ligne sans dose n'est pas à vérifier pour autant.
        assertFalse(PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "selon schéma remis au patient"), emptyList()).lines.single().evidence.doubt)
    }
    // Deux-points ou mot de forme entre le nom et le dosage : le dosage est lu ; mal lu, la ligne est à vérifier.
    @Test fun aColonOrAFormWordBeforeTheStrength() {
        for (row in listOf("Levothyrox : 75 µg", "Levothyrox comprimé 75 µg")) {
            val l = PrescriptionReading.read(rows(*head, row, "1 cp le matin"), emptyList()).lines.single()
            assertEquals(PrescriptionLine("Levothyrox 75 µg", "1 comprimé", "Le matin"), l.value, row); assertFalse(l.evidence.doubt, row)
        }
        for (row in listOf("LEVOTHYROX : 75 pig : 1 comprimé le matin", "LEVOTHYROX comprimé 75 pig : 1 comprimé le matin")) {
            val l = PrescriptionReading.read(rows(*head, row), emptyList()).lines.single()
            assertEquals("Levothyrox", l.value.medication, row); assertTrue(l.evidence.doubt, row)
        }
        val dose = PrescriptionReading.read(rows(*head, "Doliprane 1 comprimé matin et soir"), emptyList()).lines.single()
        assertEquals("1 comprimé", dose.value.dose); assertFalse(dose.evidence.doubt)
    }

    // Correctif de revue : un dosage en concentration garde son dénominateur.
    @Test fun aConcentrationKeepsItsDenominator() {
        val l = PrescriptionReading.read(rows(*head, "Amoxicilline 100 mg/mL : 5 mL matin et soir"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Amoxicilline 100 mg/mL", "5 mL", "Matin et soir"), l.value); assertFalse(l.evidence.doubt)
        assertEquals("Amoxicilline 1 g/L", PrescriptionReading.read(rows(*head, "Amoxicilline 1 g/L : 5 mL matin et soir"), emptyList()).lines.single().value.medication)
        // Un dénominateur non lu après le dosage : la ligne est « à vérifier ».
        assertTrue(PrescriptionReading.read(rows(*head, "Doliprane 1000 mg/dose : 1 cp le soir"), emptyList()).lines.single().evidence.doubt)
    }
    // Correctif de revue : « contrôle à 3 mois » n'est pas la durée du traitement.
    @Test fun aFollowUpIsNotTheTreatmentDuration() {
        val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir, contrôle à 3 mois"), emptyList()).lines.single()
        assertEquals("", l.value.duration); assertTrue(l.value.instructions.contains("contrôle à 3 mois"))
    }

    // Correctif de revue : une condition non comprise ne reste pas à côté d'un schéma sûr.
    @Test fun anUnreadConditionKeepsTheWholePosologyInWords() {
        val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg : 1 cp le soir si nécessaire"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Doliprane 1000 mg", instructions = "1 cp le soir si nécessaire"), l.value); assertTrue(l.evidence.doubt)
    }
    // Correctif de revue : la libération prolongée (« LP ») fait partie du nom du médicament.
    @Test fun aReleaseQualifierStaysInTheName() {
        for ((row, name) in listOf(
            "Metformine LP 500 mg : 1 cp le soir" to "Metformine LP 500 mg",
            "Metformine L.P. 500 mg : 1 cp le soir" to "Metformine L.P. 500 mg",
            "Metformine 500 mg LP : 1 cp le soir" to "Metformine 500 mg LP",
            "Metformine libération prolongée 500 mg : 1 cp le soir" to "Metformine libération prolongée 500 mg",
            "Metformine 500 mg cp gastro-résistant : 1 cp le soir" to "Metformine 500 mg gastro-résistant",
        )) {
            val l = PrescriptionReading.read(rows(*head, row), emptyList()).lines.single()
            assertEquals(PrescriptionLine(name, "1 comprimé", "Le soir"), l.value, row); assertFalse(l.evidence.doubt, row)
        }
        // Le répertoire qui porte déjà « LP » ne le répète pas.
        assertEquals("Metformine LP 500 mg", PrescriptionReading.read(rows(*head, "Metformine LP 500 mg : 1 cp le soir"), listOf("Metformine LP 500 mg")).lines.single().value.medication)
    }
    // Correctif de revue : un volume seul est une dose, pas un dosage.
    @Test fun aBareVolumeIsADoseNotAStrength() {
        val l = PrescriptionReading.read(rows(*head, "Gaviscon : 10 mL matin et soir"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Gaviscon", "10 mL", "Matin et soir"), l.value); assertFalse(l.evidence.doubt)
        assertEquals(PrescriptionLine("Gaviscon", "10 mL", "Matin et soir"), PrescriptionReading.read(rows(*head, "Gaviscon 10 mL matin et soir"), emptyList()).lines.single().value)
        // Médicament inconnu : le volume n'entre pas dans le nom, la ligne reste à vérifier.
        val unknown = PrescriptionReading.read(rows(*head, "Zyxasirop 10 mL matin et soir"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Zyxasirop", "10 mL", "Matin et soir"), unknown.value); assertTrue(unknown.evidence.doubt)
        // Un volume suivi d'une autre dose : rien n'est deviné, la ligne est à vérifier.
        val two = PrescriptionReading.read(rows(*head, "Gaviscon 10 mL : 1 sachet le soir"), emptyList()).lines.single()
        assertEquals("", two.value.dose); assertTrue(two.evidence.doubt)
    }
    // La fin d'ordonnance d'une page ne vaut que pour cette page : la page suivante est lue comme la première.
    @Test fun aFooterOnPageOneDoesNotHideMedicationsOfPageTwo() {
        val one = rows(*head, "DOLIPRANE 1000 mg cp", "1 comprimé matin et soir pendant 7 jours", "Signature", "RPPS 10000000001")
        val two = listOf(ReadRow(2, listOf(ReadLine(2, "Zyxomab 40 mg : 1 injection par semaine", Box(0.08, 0.10, 0.9, 0.112), 0.99))))
        val read = PrescriptionReading.read(one + two, emptyList())
        val z = read.lines.single { it.evidence.page == 2 }
        val alone = PrescriptionReading.read(rows(*head, "Zyxomab 40 mg : 1 injection par semaine"), emptyList()).lines.single()
        assertEquals("Zyxomab 40 mg", z.value.medication); assertEquals(alone.value, z.value); assertTrue(z.evidence.doubt)
        assertEquals(2, read.lines.size); assertTrue(read.unread.isEmpty())
    }
}
