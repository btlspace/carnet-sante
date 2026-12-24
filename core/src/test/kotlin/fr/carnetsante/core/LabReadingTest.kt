package fr.carnetsante.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class LabReadingTest {
    private var y = 0.20
    private fun row(vararg cells: Pair<Double, String>, conf: Double = 0.99): ReadRow { y += 0.03
        return ReadRow(1, cells.map { (x, t) -> ReadLine(1, t, Box(x, y, x + 0.10, y + 0.012), conf) }) }
    private fun one(vararg cells: Pair<Double, String>, conf: Double = 0.99) = LabReading.read(listOf(row(*cells, conf = conf)))

    @Test fun aPlainRow() {
        val r = one(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", 0.72 to "13,0 - 17,0").results.single()
        assertEquals(ResultInput("Hémoglobine", "13,8", "g/dL", low = "13,0", high = "17,0", code = "718-7"), r.value)
        assertFalse(r.evidence.doubt); assertEquals("Hémoglobine 13,8 g/dL 13,0 - 17,0", r.evidence.quote)
    }
    @Test fun oneCellRowAndDotDecimal() {
        val r = one(0.08 to "Hémoglobine 13.8 g/dL (13,0-17,0)").results.single().value
        assertEquals("13,8", r.value); assertEquals("13,0", r.low); assertEquals("17,0", r.high)
    }
    @Test fun aliasesAndComparators() {
        assertEquals("Hématies", one(0.08 to "Globules rouges", 0.45 to "4,85", 0.58 to "T/L").results.single().value.name)
        val r = one(0.08 to "CRP", 0.45 to "<0,5", 0.58 to "mg/L", 0.72 to "< 5").results.single().value
        assertEquals("<", r.comparator); assertEquals("0,5", r.value); assertEquals("", r.low); assertEquals("5", r.high)
    }
    @Test fun previousResultsColumnIsNeverRead() {   // Review Focus 1
        val head = row(0.08 to "Analyse", 0.45 to "Résultat", 0.72 to "Valeurs de référence", 0.86 to "Antériorités")
        val r = LabReading.read(listOf(head, row(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", 0.72 to "13,0 - 17,0", 0.86 to "12,9"))).results.single().value
        assertEquals("13,8", r.value); assertEquals("17,0", r.high)
        val bare = one(0.08 to "Ferritine", 0.45 to "38", 0.58 to "µg/L", 0.72 to "12,9 le 03/05/2026").results.single().value
        assertEquals("", bare.low); assertEquals("", bare.high)
    }
    @Test fun twoAnalytesOnARowNeverSwapValues() {   // Review Focus 3
        val r = one(0.05 to "Hémoglobine", 0.22 to "13,8", 0.30 to "g/dL", 0.52 to "Hématocrite", 0.70 to "41", 0.78 to "%").results.map { it.value.name to it.value.value }
        assertEquals(listOf("Hémoglobine" to "13,8", "Hématocrite" to "41"), r)
    }
    @Test fun doubtRules() {
        assertTrue(one(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", conf = 0.80).results.single().evidence.doubt)          // confiance
        assertTrue(one(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "mmol/L").results.single().evidence.doubt)                    // unité inattendue
        assertTrue(one(0.08 to "Hémoglobine", 0.45 to "13,8").results.single().evidence.doubt)                                      // unité absente
        assertTrue(one(0.08 to "Hémoglobine", 0.45 to "1380", 0.58 to "g/dL", 0.72 to "13,0 - 17,0").results.single().evidence.doubt) // implausible
    }
    @Test fun unknownAndValuelessRowsAreKeptAside() {
        val read = LabReading.read(listOf(row(0.08 to "Analyse inconnue XYZ", 0.45 to "12", 0.58 to "UI/L"), row(0.08 to "Hémoglobine"), row(0.08 to "Biologiste responsable : Dr Fictif")))
        assertTrue(read.results.isEmpty()); assertEquals(2, read.unread.size)
    }
    @Test fun qualitativeValue() {
        val r = one(0.08 to "CRP", 0.45 to "Négatif").results.single().value
        assertEquals(ResultKind.QUALITATIVE, r.kind); assertEquals("Négatif", r.value)
    }
    @Test fun valueIsAlwaysTextFromTheRow() {
        val r = one(0.08 to "Plaquettes", 0.45 to "1 250", 0.58 to "G/L").results.single()
        assertEquals("1250", r.value.value); assertTrue(r.evidence.quote.contains("1 250"))
    }
    @Test fun shortAliasesAreWholeWords() {
        assertEquals("Hémoglobine", one(0.08 to "Hb", 0.45 to "13,8", 0.58 to "g/dL").results.single().value.name)
        assertEquals("Hémoglobine glyquée (HbA1c)", one(0.08 to "HbA1c", 0.45 to "5,6", 0.58 to "%").results.single().value.name)
        assertEquals("CRP", one(0.08 to "C.R.P.", 0.45 to "3", 0.58 to "mg/L").results.single().value.name)
        assertEquals("TSH", one(0.08 to "TSH ultrasensible", 0.45 to "1,9", 0.58 to "mUI/L").results.single().value.name)
        assertEquals(1, one(0.08 to "GBX", 0.45 to "6,2", 0.58 to "G/L").unread.size)   // « GB » n'est pas un préfixe
    }
    @Test fun aHalfRowWithoutValueDropsTheWholeRow() {   // deux résultats justes, ou rien
        val read = one(0.05 to "Hémoglobine", 0.52 to "Hématocrite", 0.70 to "41", 0.78 to "%")
        assertTrue(read.results.isEmpty()); assertEquals(1, read.unread.size)
    }
    @Test fun thousandsNeverGlueTwoNumbers() {
        val b12 = one(0.08 to "Vitamine B12 350 200 - 900 pg/mL").results.single()
        assertEquals(listOf("350", "200", "900"), listOf(b12.value.value, b12.value.low, b12.value.high)); assertFalse(b12.evidence.doubt)
        val fer = one(0.08 to "Ferritine 38 150 - 300 µg/L").results.single().value
        assertEquals(listOf("38", "150", "300"), listOf(fer.value, fer.low, fer.high))
        assertEquals("3,0", one(0.08 to "CRP 3,0 150 mg/L").results.single().value.value)
        val glued = one(0.08 to "Plaquettes 1 250 300 G/L").results.single()   // second groupe suivi d'un nombre : ambigu
        assertEquals("1", glued.value.value); assertTrue(glued.evidence.doubt)
    }
    @Test fun aWordBetweenNameAndValueIsAnotherAnalyte() {
        val read = LabReading.read(listOf(row(0.08 to "PSA libre 0,8 ng/mL"), row(0.08 to "Bilirubine conjuguée 3 µmol/L"), row(0.08 to "Glucose urinaire 0,10 g/L")))
        assertTrue(read.results.isEmpty()); assertEquals(3, read.unread.size)
        assertEquals("0,95", one(0.08 to "Glycémie à jeun", 0.45 to "0,95", 0.58 to "g/L").results.single().value.value)
        assertEquals("0,95", one(0.08 to "Glucose", 0.30 to "à jeun", 0.45 to "0,95", 0.58 to "g/L").results.single().value.value)
        assertEquals("13,8", one(0.08 to "Hémoglobine ....... :", 0.40 to "*", 0.45 to "13,8", 0.58 to "g/dL").results.single().value.value)
        assertEquals("38", one(0.08 to "Ferritine (sérum)", 0.45 to "↑ 38", 0.58 to "µg/L").results.single().value.value)
    }
    @Test fun referenceBoundsKeepTheirThousands() {
        assertEquals("1000", one(0.08 to "Ferritine", 0.45 to "38", 0.58 to "µg/L", 0.72 to "< 1 000").results.single().value.high)
        val r = one(0.08 to "Ferritine", 0.45 to "38", 0.58 to "µg/L", 0.72 to "150 - 1 000").results.single().value
        assertEquals("150" to "1000", r.low to r.high)
        val p = one(0.08 to "Plaquettes", 0.45 to "250 000", 0.58 to "G/L", 0.72 to "150 000 - 400 000").results.single().value
        assertEquals("150000" to "400000", p.low to p.high)
    }
    @Test fun proseAboutPreviousResultsIsNotAHeader() {
        val read = LabReading.read(listOf(row(0.08 to "Les résultats antérieurs figurent à droite"), row(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", 0.86 to "12,9")))
        assertEquals("13,8", read.results.single().value.value)
    }
    @Test fun aGluedNumberIsAlwaysToCheck() {   // « 38 150 » peut être 38 suivi d'une antériorité
        for ((text, value) in listOf("Ferritine 38 150 < 300 µg/L" to "38150", "Ferritine 38 150 µg/L" to "38150", "Vitamine B12 350 200 pg/mL" to "350200")) {
            val r = one(0.08 to text).results.single()
            assertEquals(value, r.value.value, text); assertTrue(r.evidence.doubt, text)
        }
        assertTrue(one(0.08 to "Plaquettes", 0.45 to "1 250", 0.58 to "G/L").results.single().evidence.doubt)
    }
    @Test fun aGluedReferenceBoundIsAlwaysToCheck() {
        val crp = one(0.08 to "CRP 3 mg/L < 5 120").results.single()
        assertEquals("5120", crp.value.high); assertTrue(crp.evidence.doubt)
        val fer = one(0.08 to "Ferritine 38 µg/L > 20 150").results.single()
        assertEquals("20150", fer.value.low); assertTrue(fer.evidence.doubt)
        val zero = one(0.08 to "Ferritine", 0.45 to "38", 0.58 to "µg/L", 0.72 to "0 - 1 000").results.single()
        assertEquals("0" to "1000", zero.value.low to zero.value.high); assertTrue(zero.evidence.doubt)
        assertFalse(one(0.08 to "Ferritine", 0.45 to "38", 0.58 to "µg/L", 0.72 to "15 - 150").results.single().evidence.doubt)
    }
    @Test fun aLeftoverGroupIsNeverAReference() {
        val r = one(0.08 to "Plaquettes 250 000 150 000 - 400 000 /mm3").results.single()
        assertEquals("250", r.value.value); assertEquals("150000" to "400000", r.value.low to r.value.high); assertTrue(r.evidence.doubt)
    }
    @Test fun onlySampleNotesAreNeutralBetweenNameAndValue() {
        val read = LabReading.read(listOf(row(0.08 to "PSA (libre) 0,8 ng/mL"), row(0.08 to "Bilirubine (conjuguée) 3 µmol/L"), row(0.08 to "Glucose (urinaire) 0,10 g/L")))
        assertTrue(read.results.isEmpty()); assertEquals(3, read.unread.size)
        for (note in listOf("(sérum)", "(Plasma)", "(sang)", "(sang total)", "(à jeun)"))
            assertEquals("38", one(0.08 to "Ferritine $note", 0.45 to "38", 0.58 to "µg/L").results.single().value.value, note)
    }
    @Test fun headerWordsAreWholeWords() {
        // « Analysesxyz » n'est pas « analyse » : la phrase n'est pas un en-tête, la cellule de droite reste lue.
        val read = LabReading.read(listOf(row(0.08 to "Analysesxyz des antériorités sur demande"), row(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL")))
        assertEquals("13,8", read.results.single().value.value)
        val head = row(0.08 to "Analyse", 0.45 to "Résultat", 0.86 to "Antériorités")
        val r = LabReading.read(listOf(head, row(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", 0.86 to "12,9"))).results.single()
        assertEquals("", r.value.low); assertEquals("", r.value.high)
    }
    @Test fun aSplitThousandsValueIsNeverProposedUnflagged() {   // aucune valeur fausse sans la marque « à vérifier »
        val star = one(0.08 to "Ferritine 1 250* µg/L").results.single()
        assertEquals("1250", star.value.value); assertTrue(star.evidence.doubt)
        val lt = one(0.08 to "CRP < 1 000 mg/L").results.single()
        assertEquals("<" to "1000", lt.value.comparator to lt.value.value); assertTrue(lt.evidence.doubt)
        val gt = one(0.08 to "Ferritine > 1 500 µg/L").results.single()
        assertEquals(">" to "1500", gt.value.comparator to gt.value.value); assertTrue(gt.evidence.doubt)
        for (text in listOf("Ferritine 1 250 à jeun µg/L", "Ferritine 1 250 a jeun µg/L", "Ferritine 1 250 - µg/L", "Ferritine 1 250 -- µg/L")) {
            val r = one(0.08 to text).results.single()
            assertEquals("1250", r.value.value, text); assertTrue(r.evidence.doubt, text)
        }
        val cells = one(0.08 to "Ferritine", 0.40 to "1", 0.48 to "250", 0.58 to "µg/L").results.single()   // deux cellules
        assertTrue(cells.evidence.doubt); assertEquals("", cells.value.low)
        assertFalse(one(0.08 to "Ferritine", 0.45 to "38", 0.58 to "150 - 300", 0.72 to "µg/L").results.single().evidence.doubt)   // vraie plage
        assertFalse(one(0.08 to "Ferritine 38 150-300 µg/L").results.single().evidence.doubt)
    }
    @Test fun unitStrokesMisreadByTheOcrAreKeptAndDoubted() {   // banc : « G/L » lu « GIL », « UI/L » lu « UVL », « T/L » lu « TL »
        for ((name, read, unit) in listOf(Triple("Leucocytes", "GIL", "G/L"), Triple("ASAT", "UVL", "UI/L"), Triple("Hématies", "TL", "T/L"), Triple("TSH", "mUIL", "mUI/L"))) {
            val r = one(0.08 to name, 0.45 to "4,2", 0.58 to read, 0.72 to "1,0 - 9,0").results.single()
            assertEquals(unit, r.value.unit, read); assertEquals("1,0", r.value.low, read); assertTrue(r.evidence.doubt, read)
        }
    }
    @Test fun aMisreadLetterIsNeverAnotherUnit() {   // « pmol/L » pour la créatinine reste tel que lu, à vérifier
        val r = one(0.08 to "Créatinine", 0.45 to "68", 0.58 to "pmol/L", 0.72 to "45 - 90").results.single()
        assertEquals("pmol/L", r.value.unit); assertTrue(r.evidence.doubt)
        assertEquals("", one(0.08 to "Créatinine", 0.45 to "68", 0.58 to "I/").results.single().value.unit)
    }
    // Virgule perdue par l'OCR (« 4,1 » lu « 41 ») malgré une confiance haute : la valeur entière hors des bornes décimales est à vérifier.
    @Test fun aLostDecimalCommaIsDoubtful() {
        assertTrue(one(0.08 to "Potassium", 0.45 to "41", 0.58 to "mmol/L", 0.72 to "3,5 - 5,0").results.single().evidence.doubt)
        assertTrue(one(0.08 to "Potassium", 0.45 to "0", 0.58 to "mmol/L", 0.72 to "3,5 - 5,0").results.single().evidence.doubt)
        // Valeur décimale, ou bornes entières : rien ne change.
        assertFalse(one(0.08 to "Potassium", 0.45 to "4,1", 0.58 to "mmol/L", 0.72 to "3,5 - 5,0").results.single().evidence.doubt)
        assertFalse(one(0.08 to "Potassium", 0.45 to "4", 0.58 to "mmol/L", 0.72 to "3,5 - 5,0").results.single().evidence.doubt)
        assertFalse(one(0.08 to "Ferritine", 0.45 to "380", 0.58 to "µg/L", 0.72 to "30 - 300").results.single().evidence.doubt)
        // Banc (bilan-c, bilan-d) : une seule borne, décimale.
        assertTrue(one(0.08 to "CRP", 0.45 to "12", 0.58 to "mg/L", 0.72 to "<5,0").results.single().evidence.doubt)
        assertTrue(one(0.08 to "Cholestérol LDL", 0.45 to "132", 0.58 to "g/L", 0.72 to "(< 1,60)").results.single().evidence.doubt)
        assertFalse(one(0.08 to "CRP", 0.45 to "3", 0.58 to "mg/L", 0.72 to "<5,0").results.single().evidence.doubt)
    }
    // Valeur perdue par l'OCR : l'intervalle de référence juste après le nom n'est jamais pris pour la valeur.
    @Test fun aReferenceIntervalIsNeverTheValue() {
        for (cells in listOf(
            arrayOf(0.08 to "Glycémie", 0.72 to "0,70 - 1,10", 0.86 to "g/L"),
            arrayOf(0.08 to "Glycémie 0,70 - 1,10 g/L"),
            arrayOf(0.08 to "Glycémie 0,70 à 1,10 g/L"),
            arrayOf(0.08 to "Glycémie 0,70 -1,10 g/L"),
            arrayOf(0.08 to "Glycémie (0,70-1,10) g/L"),
            arrayOf(0.08 to "Glycémie (0,70 - 1,10) g/L"),
            arrayOf(0.08 to "Glycémie 0,70-1,10 g/L"),
        )) {
            val read = one(*cells)
            assertTrue(read.results.isEmpty(), cells.joinToString { it.second }); assertEquals(1, read.unread.size)
        }
        val r = one(0.08 to "Glycémie 0,95 g/L 0,70 - 1,10").results.single().value
        assertEquals(listOf("0,95", "0,70", "1,10"), listOf(r.value, r.low, r.high))
    }

    // Correctif de revue : comparateur séparé de la valeur, valeur marquée d'un astérisque.
    @Test fun aSeparateComparatorIsKeptBeforeAFlaggedValue() {
        for (cells in listOf(arrayOf(0.08 to "CRP", 0.45 to "<", 0.50 to "0,5*", 0.58 to "mg/L"), arrayOf(0.08 to "CRP < 0,5* mg/L"))) {
            val r = one(*cells).results.single().value
            assertEquals("<", r.comparator); assertEquals("0,5", r.value)
        }
    }

    // Correctif de revue : une unité inconnue juste après la valeur n'est jamais remplacée par l'unité des références.
    @Test fun anUnknownUnitAfterTheValueLeavesTheRowUnread() {
        for (cells in listOf(arrayOf(0.08 to "Glycémie 90 mg/100mL 0,70 - 1,10 g/L"), arrayOf(0.08 to "Glycémie", 0.45 to "90", 0.58 to "mg/100mL", 0.72 to "0,70 - 1,10", 0.86 to "g/L"))) {
            val read = one(*cells)
            assertTrue(read.results.isEmpty(), cells.joinToString { it.second }); assertEquals(1, read.unread.size)
        }
        // Après la valeur, l'unité n'est cherchée plus loin qu'au-delà de vraies valeurs de référence.
        val r = one(0.08 to "Glycémie 0,90 0,70 - 1,10 g/L").results.single()
        assertEquals(listOf("0,90", "g/L", "0,70", "1,10"), listOf(r.value.value, r.value.unit, r.value.low, r.value.high)); assertFalse(r.evidence.doubt)
        val junk = one(0.08 to "Glycémie 0,90 contrôle g/L").results.single()
        assertEquals("", junk.value.unit); assertTrue(junk.evidence.doubt)
    }
    // Un segment qui déborde sur la colonne « Antériorités » peut porter l'antériorité, pas le résultat du jour.
    @Test fun aSegmentOverlappingThePreviousColumnIsNotRead() {
        val head = row(0.08 to "Analyse", 0.45 to "Résultat", 0.80 to "Antériorités")
        y += 0.03
        val wide = ReadRow(1, listOf(ReadLine(1, "INR 1,1 (02/04/26)", Box(0.08, y, 0.95, y + 0.012), 0.99)))
        val read = LabReading.read(listOf(head, wide))
        assertTrue(read.results.none { !it.evidence.doubt }); assertTrue(read.results.isEmpty()); assertEquals(listOf(wide), read.unread)
    }
}
