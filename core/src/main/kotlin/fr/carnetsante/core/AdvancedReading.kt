package fr.carnetsante.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.CancellationException

/**
 * Un modèle de langage qui complète une posologie. L'app le fait tourner sur le téléphone (llama.cpp) ; le banc, sur
 * ordinateur, rejoue des réponses enregistrées. Rien de ce qui passe ici n'est écrit dans un journal ni dans un fichier.
 */
interface PosologyModel : AutoCloseable {
    /** Réponse JSON du modèle à [line], sous la consigne et le schéma d'[AdvancedReading]. Bloquant ; [cancel] l'interrompt. */
    fun complete(system: String, line: String, schema: String, maxTokens: Int): String
    fun cancel()
}

/**
 * La lecture avancée des ordonnances : les lignes que les règles ont laissées sans posologie sont données au modèle, une à
 * une, et sa réponse n'est gardée que si chaque nombre et chaque mot de la posologie se retrouvent dans le texte lu. Une
 * ligne complétée est toujours « à vérifier ». Les bilans ne passent jamais par ici.
 */
object AdvancedReading {
    const val MAX_LINES = 8
    const val MAX_TOKENS = 160
    private const val MAX_FIELD = 60
    private const val MAX_RENEWALS = 12

    val system: String by lazy { resource("consigne.txt").trim() }
    val schema: String by lazy { resource("schema.json").trim() }

    private fun resource(name: String) = AdvancedReading::class.java.getResource("/lecture-avancee/$name")!!.readText()

    /** Posologie à paliers : une ligne de formulaire ne peut pas la porter, elle reste « à compléter ». */
    private val steps = Regex("(?:^| )(?:puis|ensuite|paliers?)(?: |$)")

    /** Indices des lignes d'ordonnance à envoyer : posologie incomplète, texte lu présent, pas de palier ; [MAX_LINES] au plus. */
    fun candidates(proposal: DocumentProposal): List<Int> =
        if (proposal.kind != ReadKind.PRESCRIPTION) emptyList()
        else proposal.lines.indices.filter { i ->
            val line = proposal.lines[i]
            ReadingForm.incomplete(line.value) && line.evidence.quote.isNotBlank() && !steps.containsMatchIn(Vocabulary.key(line.evidence.quote))
        }.take(MAX_LINES)

    private val json = Json { isLenient = false }

    /** Unité de dosage : la force du médicament prise pour la dose (« 1 g », « 75 µg »). */
    private val strengthUnit = Regex("(?<![\\p{L}])(?:mg|[µμu]g|mcg|g|ui)(?![\\p{L}])|%", RegexOption.IGNORE_CASE)
    /**
     * Une limite (« maximum 8 par jour », « 3 par jour au plus », « sans dépasser 6 ») n'est ni une fréquence ni une durée,
     * et un délai (« dans 3 mois ») n'est pas une durée : ranger l'une ou l'autre là ferait un schéma de prise faux. Même
     * garde que celle des règles ([PosologyReading]). Cherché sur la clé.
     */
    private val limitInFrequency = Regex("(?:^| )(?:maximum|maxi|max|au plus|plus de|depasser|jusqu a|dans)(?: |$)")
    private val limitInDuration = Regex("(?:^| )(?:maximum|maxi|max|au plus|plus de|depasser|dans)(?: |$)")
    private val number = Regex("\\d+(?:[.,]\\d+)?")
    /** Abréviations d'ordonnance et le mot qu'elles abrègent, en clés sans pluriel. */
    private val expansions = mapOf("cp" to "comprime", "cpr" to "comprime", "gel" to "gelule", "j" to "jour", "sem" to "semaine", "x" to "fois")

    private fun numbers(text: String): Set<String> = number.findAll(text).map { it.value.replace(',', '.') }.toSet()

    /** Mots d'une clé, chiffres et lettres séparés (« 3x » donne « 3 » et « x »), sans « s » ni « x » de pluriel. */
    private fun words(text: String): List<String> =
        Vocabulary.key(text).replace(Regex("(?<=\\d)(?=[a-z])|(?<=[a-z])(?=\\d)"), " ").split(' ').filter { it.isNotEmpty() }

    private fun singular(word: String) = if (word.length > 3 && (word.endsWith('s') || word.endsWith('x'))) word.dropLast(1) else word

    /** Les mots du texte lu, développements des abréviations compris. */
    private fun vocabulary(quote: String): Set<String> = words(quote).flatMap { w -> listOfNotNull(singular(w), expansions[w]?.let(::singular)) }.toSet()

    /** Chaque mot de trois lettres ou plus de [field] se retrouve dans le texte lu. */
    private fun wordsBacked(field: String, known: Set<String>) =
        words(field).filter { it.length >= 3 && it.any(Char::isLetter) }.all { singular(it) in known }

    private fun numbersBacked(field: String, known: Set<String>) = numbers(field).all { it in known }

    /** La ligne complétée, ou null si la réponse est illisible ou ne passe pas les garde-fous. */
    fun accept(line: Proposed<PrescriptionLine>, answer: String): Proposed<PrescriptionLine>? {
        val obj = runCatching { json.parseToJsonElement(answer).jsonObject }.getOrNull() ?: return null
        val dose = obj.text("dose") ?: return null
        val frequency = obj.text("frequence") ?: return null
        val duration = obj.text("duree") ?: return null
        val instructions = obj.text("consigne") ?: return null
        val renewals = (obj["renouvellements"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: return null
        val quote = line.evidence.quote
        val posology = listOf(dose, frequency, duration)
        if (dose.isEmpty()) return null
        if ((posology + instructions).any { it.length > MAX_FIELD }) return null
        if (strengthUnit.containsMatchIn(dose)) return null
        if (limitInFrequency.containsMatchIn(Vocabulary.key(frequency)) || limitInDuration.containsMatchIn(Vocabulary.key(duration))) return null
        val quoteNumbers = numbers(quote)
        if (!posology.all { numbersBacked(it, quoteNumbers) }) return null
        val known = vocabulary(quote)
        if (!posology.all { wordsBacked(it, known) }) return null
        if (renewals !in 0..MAX_RENEWALS) return null
        if (renewals > 0 && "renouvel" !in Vocabulary.key(quote)) return null
        val kept = if (wordsBacked(instructions, known)) instructions else line.value.instructions
        val value = PrescriptionLine(line.value.medication, dose, frequency, duration, renewals, kept)
        return Proposed(value, line.evidence.copy(doubt = true))
    }

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()

    /**
     * [candidates], [PosologyModel.complete] et [accept] pour chaque ligne ; [progress] reçoit (rang, total) avant chaque
     * ligne ; [check] peut lever pour arrêter (l'exception remonte, la proposition n'est pas rendue). Une panne du modèle
     * sur une ligne la laisse telle quelle et passe à la suivante. [stop] vrai arrête sans lever, en gardant les lignes déjà
     * complétées (durée bornée).
     */
    fun complete(
        proposal: DocumentProposal, model: PosologyModel,
        progress: (Int, Int) -> Unit = { _, _ -> }, check: () -> Unit = {}, stop: () -> Boolean = { false },
    ): DocumentProposal {
        val indices = candidates(proposal)
        val lines = proposal.lines.toMutableList()
        for ((rank, i) in indices.withIndex()) {
            check()
            if (stop()) break
            progress(rank + 1, indices.size)
            val answer = try {
                model.complete(system, lines[i].evidence.quote, schema, MAX_TOKENS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            check()
            accept(lines[i], answer)?.let { lines[i] = it }
        }
        return proposal.copy(lines = lines)
    }
}
