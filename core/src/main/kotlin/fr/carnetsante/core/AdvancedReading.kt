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

    /**
     * Indices des lignes d'ordonnance à envoyer : posologie incomplète, texte lu présent, pas de palier, ni interdiction ni arrêt
     * (« ne pas prendre le soir » ne doit jamais devenir un schéma de prise) ; [MAX_LINES] au plus.
     */
    fun candidates(proposal: DocumentProposal): List<Int> =
        if (proposal.kind != ReadKind.PRESCRIPTION) emptyList()
        else proposal.lines.indices.filter { i ->
            val line = proposal.lines[i]
            ReadingForm.incomplete(line.value) && line.evidence.quote.isNotBlank() && !steps.containsMatchIn(Vocabulary.key(line.evidence.quote)) &&
                !PosologyReading.forbids(line.evidence.quote)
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
    /** Mots qui restreignent les jours ou les moments de prise : laissés à la seule consigne, ils changeraient le schéma de prise. */
    private val rhythm = setOf("sauf", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche", "alterne", "alternance",
        "pair", "impair", "hebdomadaire", "quinzaine",
        // Les moments de prise : « le matin et le soir » ne devient pas « le soir ».
        "matin", "midi", "soir", "coucher", "nuit", "reveil",
        // Les parts de prise : « 1 cp et demi » ne devient pas « 1 cp ».
        "demi", "quart", "moitie", "tier").map(::singular).toSet()
    /** Mots qui ne portent pas de consigne : mention de renouvellement (déjà dans le nombre) et mots de liaison. */
    private val filler = setOf("foi", "fois", "qsp", "ordonnance",
        // et les mots de liaison, qui ne portent pas de consigne
        "les", "des", "aux", "par", "pour", "pendant", "durant", "pdt", "toute", "tous", "tout", "chaque", "avec", "sans", "une", "dan", "dans")
    /** Formes de prise, comme [tokens] les écrit : un nombre suivi de l'une d'elles est une quantité par prise. */
    private val forms = setOf("comprime", "gelule", "sachet", "goutte", "bouffee", "ampoule", "suppositoire", "cuillere", "pulverisation",
        "injection", "application", "capsule", "dose", "pastille", "ovule", "patch").map(::singular).toSet()
    /**
     * Une durée de traitement écrite (« pendant 5 jours », « QSP 3 mois », « x 28 j », « , 10 jours ») : la case durée ne peut
     * pas rester vide, sinon le traitement n'aurait plus de fin. Pas un rythme (« tous les 2 jours », « 1 jour sur 2 ») ni un
     * délai (« dans 3 mois »). Cherché sur la clé, limites effacées.
     */
    private val writtenDuration = Regex("(?<!tous les |toutes les |dans |par |tou )(?<![a-z])\\d+ ?(?:jours?|j|semaines?|sem|mois)(?![a-z])(?! sur)")
    /** « un jour sur deux », « 1 j sur 2 ». */
    private val everyOther = Regex("(?:jours?|j) sur ")
    /** Abréviations d'ordonnance et le mot qu'elles abrègent, en clés sans pluriel. */
    private val expansions = mapOf("cp" to "comprime", "cpr" to "comprime", "gel" to "gelule", "j" to "jour", "sem" to "semaine", "x" to "fois", "h" to "heure", "min" to "minute", "mn" to "minute")


    /** Mots d'une clé, chiffres et lettres séparés (« 3x » donne « 3 » et « x »), sans « s » ni « x » de pluriel. */
    private fun words(text: String): List<String> =
        Vocabulary.key(text).replace(Regex("(?<=\\d)(?=[a-z])|(?<=[a-z])(?=\\d)"), " ").split(' ').filter { it.isNotEmpty() }

    private fun singular(word: String) = if (word.length > 3 && (word.endsWith('s') || word.endsWith('x'))) word.dropLast(1) else word

    /** Les mots du texte lu, développements des abréviations compris. */
    private fun vocabulary(quote: String): Set<String> = words(quote).flatMap { w -> listOfNotNull(singular(w), expansions[w]?.let(::singular)) }.toSet()

    /** Chaque mot de trois lettres ou plus de [field] se retrouve dans le texte lu (les nombres en lettres sont vus par [numbersBacked]). */
    private fun wordsBacked(field: String, known: Set<String>) =
        words(field).filter { it.length >= 3 && it.any(Char::isLetter) && it !in numberWords }.all { singular(it) in known }

    /**
     * Le texte en jetons : nombres (décimale et fraction comprises, « 0,5 », « 1/2 » ; en lettres, « un » donne « 1 »), mots sans accents ni pluriel, abréviations
     * développées. Dans le texte lu, un dosage (« 1 g », « 75 µg », « 0,05 % ») est retiré : son nombre n'est pas une dose.
     */
    private val token = Regex("\\d+(?:[.,]\\d+)?(?:/\\d+)?|[a-z]+|%")
    /** Fractions d'un seul caractère, écrites comme le reste (« ½ » donne « 1/2 ») pour passer le contrôle des nombres. */
    private val fractions = mapOf("½" to "1/2", "¼" to "1/4", "¾" to "3/4", "⅓" to "1/3", "⅔" to "2/3")
    /** Une fourchette (« 1 à 2 », « 1-2 », « 2 ou 3 ») : elle reste entière dans le champ, jamais réduite à une borne. */
    private val rangePattern = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:-|–|(?<![a-z])(?:a|ou)(?![a-z]))\\s*(\\d+(?:[.,]\\d+)?)")
    private fun ranges(text: String) = rangePattern.findAll(Vocabulary.key(text.replace("–", "-"))).map { it.groupValues[1] to it.groupValues[2] }.toSet()
    /** Chaque fourchette du texte se retrouve entière dans une case, ou aucune case ne porte l'une de ses bornes. */
    private fun rangesKept(fields: List<String>, quote: String): Boolean {
        val inFields = fields.flatMap(::ranges).toSet()
        val numbers = fields.flatMap { tokens(it, dropStrength = false) }.filter(::isNumber).toSet()
        return ranges(quote).all { it in inFields || (it.first !in numbers && it.second !in numbers) }
    }
    private val strengthWords = setOf("mg", "g", "ug", "mcg", "ui", "%")
    private fun tokens(text: String, dropStrength: Boolean, lettersAsNumbers: Boolean = true): List<String> {
        val plain = fractions.entries.fold(text) { t, (glyph, written) -> t.replace(glyph, " $written ") }
        val folded = java.text.Normalizer.normalize(plain.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val raw = token.findAll(folded).map { it.value }.toList()
        val out = mutableListOf<String>()
        var i = 0
        while (i < raw.size) {
            val t = raw[i].let { w -> numberWords[w]?.takeIf { lettersAsNumbers }?.toString() ?: w }
            if (t[0].isDigit()) {
                if (dropStrength && raw.getOrNull(i + 1) in strengthWords) { i += 2; continue }
                out += t.replace(',', '.')
            } else if (t !in strengthWords || !dropStrength) out += expansions[t]?.let(::singular) ?: singular(t)
            i++
        }
        return out
    }
    private fun isNumber(t: String) = t[0].isDigit()
    /** « fois » tel que [tokens] l'écrit (sans son « s »). */
    private val times = singular("fois")
    /** Le nombre en [i] avec le mot qui le suit, ou « fois » quand il le précède (« x 2 » se lit « 2 fois »). */
    private fun pairsAt(t: List<String>, i: Int): List<Pair<String, String?>> =
        listOf(t[i] to t.getOrNull(i + 1)?.takeUnless(::isNumber), t[i] to t.getOrNull(i - 1)?.takeIf { it == times })
    private fun pairs(t: List<String>) = t.indices.filter { isNumber(t[it]) }.flatMap { pairsAt(t, it) }
    /** Chaque nombre de [field] est dans le texte lu, suivi du même mot quand il en a un (« 2 comprimés », pas le « 2 » de « 1/2 cp »). */
    private fun numbersBacked(field: String, quote: List<String>): Boolean {
        val f = tokens(field, dropStrength = false)
        // Le mot qui suit le nombre, ou celui qui le précède pour « fois » (« x 2 » se lit « 2 fois »).
        val pairs = pairs(quote).toSet()
        val alone = pairs.map { it.first }.toSet()
        return f.indices.filter { isNumber(f[it]) }.all { i ->
            val next = f.getOrNull(i + 1)?.takeUnless(::isNumber)
            if (next == null) f[i] in alone else (f[i] to next) in pairs
        }
    }
    /** Les nombres lus juste après « renouveler » ou « renouvelable » (« x » ou « fois » sautés), en chiffres ou en lettres. */
    private fun renewalsRead(quote: List<String>): Set<Int> = quote.indices.filter { quote[it].startsWith("renouvel") }.mapNotNull { i ->
        val next = quote.drop(i + 1).firstOrNull { it != times }
        next?.toIntOrNull() ?: numberWords[next]
    }.toSet()
    private val numberWords = mapOf("un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12)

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
        if (PosologyReading.forbids(quote)) return null
        // Une condition (« si douleurs ») doit rester dans les cases que le traitement reprend, pas seulement dans la consigne :
        // sinon la prise au besoin deviendrait un schéma régulier.
        // La durée devient une date de fin dans le traitement : seules la dose et la fréquence gardent leur texte.
        val schedule = "$dose $frequency"
        if (PosologyReading.conditional(quote) && !PosologyReading.conditional(schedule)) return null
        // De même pour une exception ou un rythme (« sauf le dimanche », « le lundi », « un jour sur deux ») : chaque mot de ce
        // genre lu dans le texte reste dans les cases, sinon « tous les jours » deviendrait faux.
        // « le matin ou le soir » est un choix, pas deux prises : le « ou » du texte reste, et la réponse n'en invente pas.
        if (("ou" in words(quote)) != ("ou" in words(schedule))) return null
        val inFields = words(schedule).map(::singular).toSet()
        if (words(quote).map(::singular).any { it in rhythm && it !in inFields }) return null
        if (everyOther.containsMatchIn(Vocabulary.key(quote)) && !everyOther.containsMatchIn(Vocabulary.key(schedule))) return null
        if (duration.isEmpty() && writtenDuration.containsMatchIn(Vocabulary.key(PosologyReading.withoutLimits(quote)))) return null
        // Les limites sont effacées : « maximum 8 cp par jour » ne justifie pas une dose de « 8 cp ».
        val quoteTokens = tokens(PosologyReading.withoutLimits(quote), dropStrength = true)
        if (!rangesKept(posology, quote)) return null
        // Deux quantités différentes (« 1 cp le matin et 2 cp le soir ») : une seule dose ne peut pas les porter.
        if (quoteTokens.indices.filter { isNumber(quoteTokens[it]) && quoteTokens.getOrNull(it + 1) in forms }.map { quoteTokens[it] }.toSet().size > 1) return null
        if (!posology.all { numbersBacked(it, quoteTokens) }) return null
        // Et l'inverse : chaque nombre du texte reste dans les cases que le traitement reprend, avec son mot (« 6 heures » ne
        // tient pas par « 6 jours »). Un intervalle, une durée ou une quantité ne disparaît pas. Hors nom du médicament,
        // dosage, limites, renouvellements, délais (« dans 3 mois ») et minutes.
        val fieldPairs = posology.flatMap { pairs(tokens(it, dropStrength = false)) }.toSet()
        val fieldNumbers = fieldPairs.map { it.first }.toSet()
        // Ici seuls les chiffres comptent : « un verre d'eau » n'est pas une quantité à garder.
        val digits = tokens(PosologyReading.withoutLimits(quote), dropStrength = true, lettersAsNumbers = false)
        val name = tokens(line.value.medication, dropStrength = true, lettersAsNumbers = false)
        val skip = if (digits.take(name.size) == name) name.size else 0
        val missing = digits.indices.filter { i ->
            i >= skip && isNumber(digits[i]) && digits.getOrNull(i + 1) != "minute" && digits.getOrNull(i - 1) !in setOf("dan", "dans") &&
                digits.subList(0, i).lastOrNull { it != times }?.startsWith("renouvel") != true
        }.filter { i ->
            val alternatives = pairsAt(digits, i).filter { it.second != null }
            if (alternatives.isEmpty()) digits[i] !in fieldNumbers else alternatives.none { it in fieldPairs }
        }
        if (missing.isNotEmpty()) return null
        val known = vocabulary(quote)
        if (!posology.all { wordsBacked(it, known) }) return null
        if (renewals !in 0..MAX_RENEWALS) return null
        // Le nombre de renouvellements est lu, en chiffres ou en lettres : jamais calculé.
        val renewalsInText = renewalsRead(quoteTokens)
        if (renewals > 0 && renewals !in renewalsInText) return null
        // Un nombre de renouvellements écrit n'est jamais remis à zéro.
        if (renewalsInText.isNotEmpty() && renewals !in renewalsInText) return null
        // Une limite du texte n'est jamais perdue : la consigne des règles, qui la garde, reste alors en place.
        // Et rien du texte ne se perd : chaque mot qui n'est ni dans le nom, ni dans la dose, la fréquence ou la durée doit être dans
        // la consigne du modèle (« à jeun »), sinon la consigne des règles, qui garde le texte entier, reste en place.
        val placed = words("${line.value.medication} $dose $frequency $duration $instructions").map(::singular).toSet() +
            words("${line.value.medication} $dose $frequency $duration $instructions").mapNotNull { expansions[it]?.let(::singular) }
        val leftOut = words(quote).filter { it.length >= 3 && it.none(Char::isDigit) && it !in strengthWords }
            .map { expansions[it]?.let(::singular) ?: singular(it) }.filter { it !in placed && "renouvel" !in it && it !in filler }
        val kept = if (leftOut.isEmpty() && !PosologyReading.limited(quote) && wordsBacked(instructions, known) && numbersBacked(instructions, quoteTokens)) instructions
            else line.value.instructions
        // « cinq jours » devient « 5 jours » : la date de fin du traitement ne se calcule que sur des chiffres.
        val days = Regex("(?<![\\p{L}])(${numberWords.keys.joinToString("|")})(?![\\p{L}])", RegexOption.IGNORE_CASE)
            .replace(duration) { numberWords.getValue(it.value.lowercase()).toString() }
        val value = PrescriptionLine(line.value.medication, dose, frequency, days, renewals, kept)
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
