package fr.carnetsante.core

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Le banc qui décide de la lecture avancée (plan 3, tâche 2) : posologies difficiles fictives
 * (`posology/difficiles.json`), lues par les règles seules, puis par les règles et les réponses enregistrées du modèle
 * (`scripts/reading-bench/llm.py`) passées par les garde-fous d'[AdvancedReading]. Résultats dans `docs/lecture-banc.md`.
 */
class PosologyBenchTest {
    companion object {
        const val MIN_LINES = 40
        const val MIN_STEPS = 8
        /** Gain minimal de la lecture avancée, en points de posologies justes. */
        const val MIN_GAIN = 15.0
        /** Part maximale de réponses acceptées et fausses. */
        const val MAX_WRONG_ACCEPTED = 0.10
        private val bench by lazy { PosologyBench.load() }
    }

    @Test fun theSetIsBigEnoughWithSteps() {
        assertTrue(bench.lines.size >= MIN_LINES, "${bench.lines.size} lignes")
        assertTrue(bench.lines.count { it.expected == null } >= MIN_STEPS, "${bench.lines.count { it.expected == null }} lignes à paliers")
        assertTrue(bench.lines.all { it.answer != null }, "lignes sans réponse du modèle : lancer scripts/reading-bench/llm.py")
    }
    @Test fun advancedReadingAddsEnough() { assertTrue(bench.gain >= MIN_GAIN, "gain : ${bench.gain} points\n${bench.report()}") }
    @Test fun noStepLineIsCompleted() { assertEquals(0, bench.stepsCompleted, bench.report()) }
    @Test fun fewAcceptedAnswersAreWrong() { assertTrue(bench.wrongAcceptedShare <= MAX_WRONG_ACCEPTED, "acceptées et fausses : ${bench.wrongAccepted.map { it.row }}\n${bench.report()}") }
    @Test fun printTheReport() { println(bench.report()) }   // recopié dans docs/lecture-banc.md, section « Lecture avancée »
}

/** Une ligne du jeu : chaque champ attendu admet une ou plusieurs écritures ; [expected] nul = ne doit pas être complétée. */
class PosologyCase(val medication: String, val text: String, val expected: Map<String, List<String>>?, val renewals: Int, val answer: String?, val seconds: Double?) {
    /** La rangée lue, telle que `llm.py` l'envoie au modèle. */
    val row get() = "$medication : $text"
}

class PosologyBench(val lines: List<PosologyCase>) {
    class Outcome(val case: PosologyCase, val rules: PrescriptionLine?, val candidate: Boolean, val accepted: PrescriptionLine?) {
        val final get() = accepted ?: rules
        val row get() = case.row
    }

    val outcomes: List<Outcome> = lines.map { case ->
        val proposal = DocumentProposal(ReadKind.PRESCRIPTION, lines = PrescriptionReading.read(listOf(row(case.row)), listOf(case.medication)).lines)
        val rules = proposal.lines.singleOrNull()
        val candidate = rules != null && AdvancedReading.candidates(proposal) == listOf(0)
        val accepted = if (candidate) case.answer?.let { AdvancedReading.accept(proposal.lines[0], it) }?.value else null
        Outcome(case, rules?.value, candidate, accepted)
    }

    private val judged = outcomes.filter { it.case.expected != null }
    val rulesRight = judged.count { right(it.case, it.rules) }
    val finalRight = judged.count { right(it.case, it.final) }
    val gain = 100.0 * (finalRight - rulesRight) / judged.size
    val sent = outcomes.count { it.candidate }
    val rejected = outcomes.count { it.candidate && it.accepted == null }
    val acceptedOutcomes = outcomes.filter { it.accepted != null }
    val wrongAccepted = acceptedOutcomes.filter { !right(it.case, it.accepted) }
    val wrongAcceptedShare = if (acceptedOutcomes.isEmpty()) 0.0 else wrongAccepted.size.toDouble() / acceptedOutcomes.size
    val stepsCompleted = outcomes.count { it.case.expected == null && it.accepted != null }
    val rulesWrong = judged.filter { it.rules != null && !ReadingForm.incomplete(it.rules) && !right(it.case, it.rules) }
    val seconds = lines.mapNotNull { it.seconds }.let { if (it.isEmpty()) null else it.average() }

    fun report(): String = buildString {
        fun pct(n: Int) = String.format(Locale.FRANCE, "%.1f %%", 100.0 * n / judged.size)
        val steps = lines.size - judged.size
        appendLine("Lignes : ${lines.size}, dont $steps à paliers (à ne pas compléter) ; ${judged.size} lignes jugées.")
        appendLine()
        appendLine("| Mesure | Valeur |")
        appendLine("| --- | --- |")
        appendLine("| Posologies justes, règles seules | $rulesRight sur ${judged.size} (${pct(rulesRight)}) |")
        appendLine("| Posologies justes, avec la lecture avancée | $finalRight sur ${judged.size} (${pct(finalRight)}) |")
        appendLine("| Gain | ${String.format(Locale.FRANCE, "%.1f", gain)} points (seuil ≥ ${MIN_GAIN_TEXT}) |")
        appendLine("| Lignes envoyées au modèle | $sent |")
        appendLine("| Réponses jetées par les garde-fous | $rejected |")
        appendLine("| Réponses acceptées | ${acceptedOutcomes.size}, dont ${wrongAccepted.size} fausses (${String.format(Locale.FRANCE, "%.1f %%", 100 * wrongAcceptedShare)}, seuil ≤ 10 %) |")
        appendLine("| Lignes à paliers complétées | $stepsCompleted (doit valoir 0) |")
        appendLine("| Secondes par ligne (ordinateur, 4 cœurs) | ${seconds?.let { String.format(Locale.FRANCE, "%.1f", it) } ?: "non mesuré"} |")
        if (wrongAccepted.isNotEmpty()) {
            appendLine(); appendLine("Réponses acceptées et fausses :"); appendLine()
            wrongAccepted.forEach { appendLine("- « ${it.row} » : ${show(it.accepted!!)}") }
        }
        if (rulesWrong.isNotEmpty()) {
            appendLine(); appendLine("Posologies fausses des règles seules (information) :"); appendLine()
            rulesWrong.forEach { appendLine("- « ${it.row} » : ${show(it.rules!!)}") }
        }
    }

    private fun show(l: PrescriptionLine) = "dose « ${l.dose} », fréquence « ${l.frequency} », durée « ${l.duration} », renouvellements ${l.renewals}"

    companion object {
        private const val MIN_GAIN_TEXT = "15"
        private fun row(text: String) = ReadRow(1, listOf(ReadLine(1, text, Box(0.08, 0.3, 0.9, 0.312), 0.99)))

        /** Abréviations et mots vides ignorés par le jugement : « 1 cp x 3/j pdt 5 j » vaut « 1 comprimé 3 fois par jour pendant 5 jours ». */
        private val expansions = mapOf("cp" to "comprime", "cpr" to "comprime", "gel" to "gelule", "j" to "jour", "sem" to "semaine", "x" to "fois", "mat" to "matin")
        private val empty = setOf("le", "la", "les", "l", "au", "aux", "a", "de", "du", "des", "d", "par", "pendant", "pdt", "durant", "et", "en")

        /** Les mots d'un champ, sans ordre : abréviations développées, pluriels et mots vides retirés. */
        fun words(text: String): List<String> =
            Vocabulary.key(text).replace(Regex("(?<=\\d)(?=[a-z])|(?<=[a-z])(?=\\d)"), " ").split(' ').filter { it.isNotEmpty() }
                .map { expansions[it] ?: it }.map { if (it.length > 3 && (it.endsWith('s') || it.endsWith('x'))) it.dropLast(1) else it }
                .filter { it !in empty }.sorted()

        private fun same(field: String, options: List<String>) = options.any { words(it) == words(field) }

        fun right(case: PosologyCase, line: PrescriptionLine?): Boolean {
            val e = case.expected ?: return false
            return line != null && same(line.dose, e.getValue("dose")) && same(line.frequency, e.getValue("frequency")) &&
                same(line.duration, e.getValue("duration")) && line.renewals == case.renewals
        }

        private fun options(e: JsonElement): List<String> = if (e is JsonArray) e.map { it.jsonPrimitive.content } else listOf(e.jsonPrimitive.content)

        fun load(): PosologyBench {
            val text = PosologyBench::class.java.getResource("/posology/difficiles.json")!!.readText()
            val cases = Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }.map { o ->
                val expected = o["expected"]?.takeIf { it !is JsonNull }?.jsonObject
                PosologyCase(
                    o.getValue("medication").jsonPrimitive.content, o.getValue("text").jsonPrimitive.content,
                    expected?.let { e -> listOf("dose", "frequency", "duration").associateWith { options(e.getValue(it)) } },
                    expected?.get("renewals")?.jsonPrimitive?.int ?: 0,
                    o["answer"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content,
                    o["seconds"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull,
                )
            }
            return PosologyBench(cases)
        }
    }
}
