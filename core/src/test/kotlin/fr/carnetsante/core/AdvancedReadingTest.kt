package fr.carnetsante.core

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class AdvancedReadingTest {
    private fun ev(quote: String, top: Double = 0.3, doubt: Boolean = false) = Evidence(1, quote, Box(0.08, top, 0.9, top + 0.012), doubt)

    private val paracetamolText = "Paracétamol 1 g : 1 comprimé toutes les 6 heures si douleurs, pendant 5 jours"
    private val complete = Proposed(PrescriptionLine("Amoxicilline 1 g", "1 comprimé", "3 fois par jour", "7 jours"), ev("Amoxicilline 1 g : 1 comprimé 3 fois par jour pendant 7 jours", 0.2))
    private val paracetamol = Proposed(PrescriptionLine("Paracétamol 1 g", instructions = "1 comprimé toutes les 6 heures si douleurs, pendant 5 jours"), ev(paracetamolText, 0.3))
    private val steps = Proposed(
        PrescriptionLine("Prednisolone 20 mg", instructions = "3 comprimés pendant 3 jours puis 2 comprimés pendant 3 jours"),
        ev("Prednisolone 20 mg : 3 comprimés pendant 3 jours puis 2 comprimés pendant 3 jours", 0.4),
    )
    private val proposal = DocumentProposal(ReadKind.PRESCRIPTION, lines = listOf(complete, paracetamol, steps))

    private val good = """{"dose":"1 comprimé","frequence":"toutes les 6 heures si douleurs","duree":"5 jours","renouvellements":0,"consigne":""}"""

    /** Rend les réponses données, dans l'ordre, et compte les appels. */
    private class FakeModel(vararg val answers: String) : PosologyModel {
        val lines = mutableListOf<String>()
        override fun complete(system: String, line: String, schema: String, maxTokens: Int): String {
            lines += line
            return answers[(lines.size - 1) % answers.size]
        }
        override fun cancel() {}
        override fun close() {}
    }

    private fun answer(dose: String = "1 comprimé", frequence: String = "toutes les 6 heures si douleurs", duree: String = "5 jours", renouvellements: Int = 0, consigne: String = "") =
        """{"dose":"$dose","frequence":"$frequence","duree":"$duree","renouvellements":$renouvellements,"consigne":"$consigne"}"""

    @Test fun onlyIncompleteLinesWithoutStepsAreSent() {
        assertEquals(listOf(1), AdvancedReading.candidates(proposal))
    }

    @Test fun aLineWithoutReadTextIsNotSent() {
        val p = DocumentProposal(ReadKind.PRESCRIPTION, lines = listOf(paracetamol.copy(evidence = ev(""))))
        assertEquals(emptyList(), AdvancedReading.candidates(p))
    }

    @Test fun anAnswerBackedByTheTextIsAcceptedAndToCheck() {
        val line = assertNotNull(AdvancedReading.accept(paracetamol, good))
        assertEquals(PrescriptionLine("Paracétamol 1 g", "1 comprimé", "toutes les 6 heures si douleurs", "5 jours", 0, ""), line.value)
        assertTrue(line.evidence.doubt)
        assertEquals(paracetamol.evidence.copy(doubt = true), line.evidence)
    }

    @Test fun aNumberAbsentFromTheTextIsRejected() {
        assertNull(AdvancedReading.accept(paracetamol, answer(dose = "2 comprimés")))
    }

    @Test fun wordsAbsentFromTheTextAreRejected() {
        assertNull(AdvancedReading.accept(paracetamol, answer(frequence = "3 fois par jour")))
    }

    @Test fun aStrengthTakenForTheDoseIsRejected() {
        assertNull(AdvancedReading.accept(paracetamol, answer(dose = "1 g")))
        val levo = Proposed(PrescriptionLine("Lévothyrox 75 µg"), ev("Lévothyrox 75 µg : 1 cp le matin"))
        assertNull(AdvancedReading.accept(levo, answer(dose = "75 µg", frequence = "le matin", duree = "", consigne = "")))
    }

    @Test fun aLimitOrADelayIsNeitherAFrequencyNorADuration() {
        val ventoline = Proposed(PrescriptionLine("Ventoline 100 µg"), ev("Ventoline 100 µg : 2 bouffées en cas de gêne, maximum 8 par jour, sans dépasser 3 jours"))
        assertNull(AdvancedReading.accept(ventoline, answer(dose = "2 bouffées", frequence = "maximum 8 par jour", duree = "", consigne = "")))
        assertNull(AdvancedReading.accept(ventoline, answer(dose = "2 bouffées", frequence = "8 par jour au plus", duree = "", consigne = "")))
        assertNull(AdvancedReading.accept(ventoline, answer(dose = "2 bouffées", frequence = "en cas de gêne", duree = "sans dépasser 3 jours", consigne = "")))
        val later = Proposed(PrescriptionLine("Vermifuge 20 kg"), ev("Vermifuge 20 kg : 1 comprimé en une seule prise, à refaire dans 3 mois"))
        assertNull(AdvancedReading.accept(later, answer(dose = "1 comprimé", frequence = "en une seule prise", duree = "dans 3 mois", consigne = "")))
        assertNotNull(AdvancedReading.accept(later, answer(dose = "1 comprimé", frequence = "en une seule prise", duree = "", consigne = "à refaire dans 3 mois")))
    }

    @Test fun aNumberMustBeReadWithItsWord() {   // relecture : le « 1 » du dosage, le « 2 » d'une fraction, le « 6 » d'un rythme
        val strength = Proposed(PrescriptionLine("Paracétamol 1 g"), ev("Paracétamol 1 g : 2 comprimés matin et soir"))
        assertNull(AdvancedReading.accept(strength, answer(dose = "1 comprimé", frequence = "matin et soir", duree = "", consigne = "")))
        assertNotNull(AdvancedReading.accept(strength, answer(dose = "2 comprimés", frequence = "matin et soir", duree = "", consigne = "")))
        val half = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1/2 cp le soir"))
        assertNull(AdvancedReading.accept(half, answer(dose = "2 comprimés", frequence = "le soir", duree = "", consigne = "")))
        assertNotNull(AdvancedReading.accept(half, answer(dose = "1/2 comprimé", frequence = "le soir", duree = "", consigne = "")))
        assertNull(AdvancedReading.accept(paracetamol, answer(duree = "6 jours")))
    }

    @Test fun renewalsAreReadNotCounted() {
        val once = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp le soir, 3 mois, à renouveler une fois"))
        assertNull(AdvancedReading.accept(once, answer(dose = "1 cp", frequence = "le soir", duree = "3 mois", renouvellements = 3, consigne = "")))
        assertEquals(1, AdvancedReading.accept(once, answer(dose = "1 cp", frequence = "le soir", duree = "3 mois", renouvellements = 1, consigne = ""))?.value?.renewals)
    }

    @Test fun anInstructionWithAnInventedNumberIsReplaced() {
        val spaced = Proposed(PrescriptionLine("Fictivine 10 mg", instructions = "règle"), ev("Fictivine 10 mg : 1 cp le soir, à jeun 30 minutes avant"))
        assertEquals("règle", AdvancedReading.accept(spaced, answer(dose = "1 cp", frequence = "le soir", duree = "", consigne = "à jeun 20 minutes avant"))?.value?.instructions)
        assertEquals("à jeun 30 minutes avant", AdvancedReading.accept(spaced, answer(dose = "1 cp", frequence = "le soir", duree = "", consigne = "à jeun 30 minutes avant"))?.value?.instructions)
        // Un intervalle laissé à la seule consigne : le traitement le perdrait, la réponse est jetée.
        val interval = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp le soir, espacer de 4 heures"))
        assertNull(AdvancedReading.accept(interval, answer(dose = "1 cp", frequence = "le soir", duree = "", consigne = "espacer de 4 heures")))
    }

    @Test fun anEmptyDoseIsRejected() {
        assertNull(AdvancedReading.accept(paracetamol, answer(dose = "")))
    }

    @Test fun renewalsNeedTheWordInTheText() {
        assertNull(AdvancedReading.accept(paracetamol, answer(renouvellements = 2)))
        val renewed = Proposed(PrescriptionLine("Lévothyrox 75 µg"), ev("Lévothyrox 75 µg : 1 cp le matin. QSP 3 mois, à renouveler 2 fois"))
        assertEquals(2, AdvancedReading.accept(renewed, answer(frequence = "le matin", duree = "3 mois", renouvellements = 2, consigne = ""))?.value?.renewals)
        assertNull(AdvancedReading.accept(renewed, answer(frequence = "le matin", duree = "3 mois", renouvellements = 13, consigne = "")))
    }

    @Test fun somethingElseThanJsonIsRejected() {
        assertNull(AdvancedReading.accept(paracetamol, "1 comprimé toutes les 6 heures"))
        assertNull(AdvancedReading.accept(paracetamol, """{"dose":"1 comprimé"}"""))
    }

    @Test fun aTooLongFieldIsRejected() {
        assertNull(AdvancedReading.accept(paracetamol, answer(consigne = "si douleurs ".repeat(6))))
    }

    @Test fun anInventedInstructionIsReplacedByTheRulesOne() {
        val line = assertNotNull(AdvancedReading.accept(paracetamol, answer(consigne = "à jeun")))
        assertEquals(paracetamol.value.instructions, line.value.instructions)
        assertEquals("1 comprimé", line.value.dose)
    }

    @Test fun abbreviationsMatchTheirFullWords() {
        val cp = Proposed(PrescriptionLine("Doliprane 500 mg"), ev("Doliprane 500 mg, 2 cp x 3 /j pdt 5 j"))
        val line = AdvancedReading.accept(cp, answer(dose = "2 comprimés", frequence = "3 fois par jour", duree = "5 jours", consigne = ""))
        // « par » n'est pas dans le texte : la règle est stricte.
        assertNull(line)
        val one = Proposed(PrescriptionLine("Amoxicilline 1 g"), ev("Amoxicilline 1 g : 1 cp matin et soir"))
        assertEquals("1 comprimé", AdvancedReading.accept(one, answer(dose = "1 comprimé", frequence = "matin et soir", duree = "", consigne = ""))?.value?.dose)
        val gel = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 gél x 2 pdt 1 sem"))
        assertNotNull(AdvancedReading.accept(gel, answer(dose = "1 gélule", frequence = "2 fois", duree = "1 semaine", consigne = "")))
    }

    @Test fun decimalCommaAndPointAreTheSameNumber() {
        val half = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 0,5 comprimé le soir"))
        assertNotNull(AdvancedReading.accept(half, answer(dose = "0.5 comprimé", frequence = "le soir", duree = "", consigne = "")))
    }

    @Test fun completeAsksTheModelOnceAndLeavesTheRestUntouched() {
        val model = FakeModel(good)
        val ranks = mutableListOf<Pair<Int, Int>>()
        val done = AdvancedReading.complete(proposal, model, progress = { i, n -> ranks += i to n })
        assertEquals(listOf(paracetamolText), model.lines)
        assertEquals(listOf(1 to 1), ranks)
        assertEquals(complete, done.lines[0])
        assertEquals(steps, done.lines[2])
        assertEquals("1 comprimé", done.lines[1].value.dose)
        assertTrue(done.lines[1].evidence.doubt)
        assertEquals(proposal.copy(lines = emptyList()), done.copy(lines = emptyList()))
    }

    @Test fun aRejectedAnswerLeavesTheLineAsTheRulesLeftIt() {
        val done = AdvancedReading.complete(proposal, FakeModel(answer(dose = "2 comprimés")))
        assertEquals(proposal, done)
    }

    @Test fun aCheckThatThrowsStopsWithoutChangingTheProposal() {
        val model = FakeModel(good)
        assertFailsWith<IllegalStateException> { AdvancedReading.complete(proposal, model, check = { error("arrêt") }) }
        assertEquals(emptyList(), model.lines)
    }

    @Test fun aModelFailureLeavesTheLineAndGoesOn() {
        val two = proposal.copy(lines = listOf(paracetamol, paracetamol.copy(evidence = ev(paracetamolText, 0.5))))
        var calls = 0
        val model = object : PosologyModel {
            override fun complete(system: String, line: String, schema: String, maxTokens: Int): String { calls++; if (calls == 1) throw RuntimeException("panne"); return good }
            override fun cancel() {}
            override fun close() {}
        }
        val done = AdvancedReading.complete(two, model)
        assertEquals(paracetamol, done.lines[0])
        assertEquals("1 comprimé", done.lines[1].value.dose)
    }

    @Test fun atMostEightLinesAreSent() {
        val many = DocumentProposal(ReadKind.PRESCRIPTION, lines = (0 until 12).map { paracetamol.copy(evidence = ev(paracetamolText, 0.05 * it)) })
        val model = FakeModel(good)
        AdvancedReading.complete(many, model)
        assertEquals(AdvancedReading.MAX_LINES, model.lines.size)
        assertEquals(8, AdvancedReading.MAX_LINES)
    }

    @Test fun theInstructionAndSchemaAreTheFixedOnes() {
        assertTrue(AdvancedReading.system.startsWith("Tu lis une ligne d'ordonnance française"))
        listOf("dose", "frequence", "duree", "renouvellements", "consigne").forEach { assertTrue("\"$it\"" in AdvancedReading.schema) }
    }

    @Test fun aStopOrProhibitionIsNeverSent() {
        val no = Proposed(PrescriptionLine("Fictivine 10 mg", instructions = "ne pas prendre 1 cp le soir"), ev("Fictivine 10 mg : ne pas prendre 1 cp le soir"))
        val stop = Proposed(PrescriptionLine("Fictivine 10 mg", instructions = "arrêter 1 cp le soir"), ev("Fictivine 10 mg : arrêter 1 cp le soir"))
        // Une limite n'est pas une interdiction : la ligne part.
        val limit = Proposed(PrescriptionLine("Paracétamol 500 mg", instructions = "2 cp x3/j, ne pas dépasser 6 cp"), ev("Paracétamol 500 mg : 2 cp x3/j, ne pas dépasser 6 cp"))
        assertEquals(listOf(2), AdvancedReading.candidates(DocumentProposal(ReadKind.PRESCRIPTION, lines = listOf(no, stop, limit))))
        assertNull(AdvancedReading.accept(no, answer(dose = "1 cp", frequence = "le soir", duree = "", consigne = "")))
    }

    @Test fun aConditionLeftOnlyInTheInstructionIsRejected() {
        assertNull(AdvancedReading.accept(paracetamol, answer(frequence = "toutes les 6 heures", consigne = "si douleurs")))
        assertNotNull(AdvancedReading.accept(paracetamol, answer(frequence = "toutes les 6 heures si douleurs", consigne = "")))
    }

    @Test fun aQuantityWrittenInLettersIsChecked() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 2 cp le soir"))
        assertNull(AdvancedReading.accept(line, answer(dose = "un cp", frequence = "le soir", duree = "", consigne = "")))
        assertNotNull(AdvancedReading.accept(line, answer(dose = "deux comprimés", frequence = "le soir", duree = "", consigne = "")))
    }

    @Test fun aDayExceptionLeftOnlyInTheInstructionIsRejected() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp tous les jours sauf le dimanche"))
        assertNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "tous les jours", duree = "", consigne = "sauf le dimanche")))
        assertNotNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "tous les jours sauf le dimanche", duree = "", consigne = "")))
        val other = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp un jour sur deux"))
        assertNull(AdvancedReading.accept(other, answer(dose = "1 cp", frequence = "un jour", duree = "", consigne = "")))
    }

    @Test fun aLimitDoesNotBackADose() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg", instructions = "2 cp toutes les 6 heures si nécessaire, maximum 8 cp par jour"), ev("Fictivine 10 mg : 2 cp toutes les 6 heures si nécessaire, maximum 8 cp par jour"))
        assertNull(AdvancedReading.accept(line, answer(dose = "8 cp", frequence = "toutes les 6 heures si nécessaire", duree = "", consigne = "")))
        val kept = assertNotNull(AdvancedReading.accept(line, answer(dose = "2 cp", frequence = "toutes les 6 heures si nécessaire", duree = "", consigne = "")))
        // La limite reste : la consigne des règles est gardée.
        assertEquals(line.value.instructions, kept.value.instructions)
    }

    @Test fun aUnicodeFractionIsANumber() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 2 cp le soir si nécessaire"))
        assertNull(AdvancedReading.accept(line, answer(dose = "½ cp", frequence = "le soir si nécessaire", duree = "", consigne = "")))
        val half = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : ½ cp le soir"))
        assertNotNull(AdvancedReading.accept(half, answer(dose = "1/2 cp", frequence = "le soir", duree = "", consigne = "")))
    }

    @Test fun aRangeStaysWhole() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 à 2 cp le soir"))
        assertNull(AdvancedReading.accept(line, answer(dose = "2 cp", frequence = "le soir", duree = "", consigne = "")))
        assertNotNull(AdvancedReading.accept(line, answer(dose = "1 à 2 cp", frequence = "le soir", duree = "", consigne = "")))
    }

    @Test fun twoDifferentQuantitiesAreNeverMerged() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp le matin et 2 cp le soir"))
        assertNull(AdvancedReading.accept(line, answer(dose = "2 cp", frequence = "le matin et le soir", duree = "", consigne = "")))
    }

    @Test fun everyTimeOfDayIsKept() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp le matin et le soir si nécessaire"))
        assertNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "le soir si nécessaire", duree = "", consigne = "")))
        assertNotNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "le matin et le soir si nécessaire", duree = "", consigne = "")))
    }

    @Test fun aWrittenDurationIsNeverDropped() {
        assertNull(AdvancedReading.accept(paracetamol, answer(duree = "")))
        val every = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp tous les 2 jours si douleurs"))
        assertNotNull(AdvancedReading.accept(every, answer(dose = "1 cp", frequence = "tous les 2 jours si douleurs", duree = "", consigne = "")))
    }

    @Test fun anIntervalIsNeverDropped() {
        assertNull(AdvancedReading.accept(paracetamol, answer(frequence = "si douleurs")))
    }

    @Test fun aConditionInTheDurationIsNotKept() {
        assertNull(AdvancedReading.accept(paracetamol, answer(frequence = "toutes les 6 heures", duree = "5 jours si douleurs")))
    }

    @Test fun aDurationInLettersIsWrittenInDigits() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp le soir si nécessaire pendant cinq jours"))
        assertEquals("5 jours", AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "le soir si nécessaire", duree = "cinq jours", consigne = ""))?.value?.duration)
    }

    @Test fun writtenRenewalsAreNeverDropped() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp le soir si nécessaire, à renouveler 3 fois"))
        assertNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "le soir si nécessaire", duree = "", renouvellements = 0, consigne = "")))
        assertNotNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "le soir si nécessaire", duree = "", renouvellements = 3, consigne = "")))
    }

    @Test fun aHalfIsNeverDropped() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp et demi le soir si nécessaire"))
        assertNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "le soir si nécessaire", duree = "", consigne = "")))
        assertNotNull(AdvancedReading.accept(line, answer(dose = "1 cp et demi", frequence = "le soir si nécessaire", duree = "", consigne = "")))
    }

    @Test fun aNumberIsKeptWithItsRole() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp toutes les 6 heures si douleurs, pendant 6 jours"))
        assertNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "si douleurs", duree = "6 jours", consigne = "")))
        assertNotNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "toutes les 6 heures si douleurs", duree = "6 jours", consigne = "")))
    }

    @Test fun anInstructionLeftOutKeepsTheRulesInstruction() {
        val text = "Paracétamol 1 g : 1 comprimé toutes les 6 heures si douleurs, pendant 5 jours, à jeun"
        val line = Proposed(PrescriptionLine("Paracétamol 1 g", instructions = text.substringAfter(" : ")), ev(text))
        assertEquals(line.value.instructions, AdvancedReading.accept(line, answer(consigne = ""))?.value?.instructions)
        assertEquals("à jeun", AdvancedReading.accept(line, answer(consigne = "à jeun"))?.value?.instructions)
    }

    @Test fun aChoiceIsNotTwoIntakes() {
        val line = Proposed(PrescriptionLine("Fictivine 10 mg"), ev("Fictivine 10 mg : 1 cp le matin ou le soir si nécessaire"))
        assertNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "le matin et le soir si nécessaire", duree = "", consigne = "")))
        assertNotNull(AdvancedReading.accept(line, answer(dose = "1 cp", frequence = "le matin ou le soir si nécessaire", duree = "", consigne = "")))
    }
}
