package fr.carnetsante.core

/**
 * Grammaire des posologies courantes d'une ordonnance française : dose, fréquence, durée, renouvellements.
 * Rien n'est deviné : sans dose reconnue, tout le texte reste dans [Posology.rest].
 */
object PosologyReading {
    /** Ce qui a été compris de [text]. Les champs non compris restent vides ; [rest] garde le texte non rangé. */
    data class Posology(val dose: String = "", val frequency: String = "", val duration: String = "", val renewals: Int = 0, val rest: String = "") {
        val understood: Boolean get() = dose.isNotEmpty() && (frequency.isNotEmpty() || duration.isNotEmpty())
    }

    private const val NUM = "(\\d+\\s*/\\s*\\d+|\\d+(?:[.,]\\d+)?|½|une|un|deux|trois|quatre)"
    private const val INT = "(\\d+|une|un|deux|trois|quatre|cinq|six)"
    private val words = mapOf("un" to "1", "une" to "1", "deux" to "2", "trois" to "3", "quatre" to "4", "cinq" to "5", "six" to "6")
    private const val B = "(?<![\\p{L}\\d])" // début de mot
    private const val E = "(?![\\p{L}\\d])"  // fin de mot

    /** Formes galéniques : motif sur le texte replié, singulier, pluriel. */
    private val forms = listOf(
        "cuilleres? a soupe|c\\.? ?a ?s\\.?|cas" to ("cuillère à soupe" to "cuillères à soupe"),
        "cuilleres? a cafe|c\\.? ?a ?c\\.?|cac" to ("cuillère à café" to "cuillères à café"),
        "comprimes?|cpr?s?|comp" to ("comprimé" to "comprimés"),
        "gelules?|gel" to ("gélule" to "gélules"),
        "sachets?" to ("sachet" to "sachets"),
        "gouttes?|gttes?|gtes?" to ("goutte" to "gouttes"),
        "bouffees?" to ("bouffée" to "bouffées"),
        "ampoules?|amp" to ("ampoule" to "ampoules"),
        "suppositoires?|suppos?" to ("suppositoire" to "suppositoires"),
        "applications?" to ("application" to "applications"),
        "injections?" to ("injection" to "injections"),
        "ml" to ("mL" to "mL"),
    )
    private val dose = Regex("$B$NUM\\s*(${forms.joinToString("|") { it.first }})(?![\\p{L}])")

    private val renewals = listOf(
        Regex("${B}(?:ne pas renouveler|non renouvelable|nr)$E") to { _: MatchResult -> 0 },
        Regex("${B}(?:a )?(?:renouveler|renouvelable)\\s*(?:x\\s*)?$INT\\s*(?:fois)?$E") to { m: MatchResult -> int(m.groupValues[1]) },
        Regex("${B}(?:ar|r)\\s*x?\\s*(\\d+)$E") to { m: MatchResult -> int(m.groupValues[1]) },
        Regex("${B}(?:a renouveler|renouvelable|ar)$E") to { _: MatchResult -> 1 },
    )

    private const val UNIT = "(jours?|j|semaines?|sem|mois)"
    private val duration = Regex("${B}(?:pendant|durant|pour|q\\.?s\\.?p\\.?)\\s*$INT\\s*$UNIT$E")
    private val bareDuration = Regex("$B$INT\\s*(jours?|j|semaines?|mois)$E")

    /** Limite de prise (« maximum 3 par jour ») : ni une fréquence, ni une durée ; elle reste dans le reste. */
    private val limit = Regex("${B}(?:au maximum|maximum|max|pas plus de|sans depasser|ne pas depasser)$E[^,;]*?(?=[,;]|$|${B}(?:pendant|durant|pour|qsp)$E)")

    private val frequencies: List<Pair<Regex, (MatchResult) -> String>> = listOf<Pair<String, (MatchResult) -> String>>(
        "(?:2 ?(?:fois|x) ?(?:par|/) ?(?:jour|j)\\s*,?\\s*)?(?:le )?matin et (?:le )?soir" to { _ -> "Matin et soir" },
        "(?:3 ?(?:fois|x) ?(?:par|/) ?(?:jour|j)\\s*,?\\s*)?(?:le )?matin,? (?:le )?midi et (?:le )?soir" to { _ -> "3 fois par jour" },
        "$INT ?(?:fois|x)? ?(?:par|/) ?(?:jour|j|24 ?h)" to { m -> perDay(int(m.groupValues[1])) },
        "(?:1|un) jour sur (?:2|deux)" to { _ -> "1 jour sur 2" },
        "$INT ?(?:fois|x)? ?(?:par|/) ?(?:semaine|sem)" to { m -> int(m.groupValues[1]).let { if (it == 1) "1 fois par semaine" else "$it fois par semaine" } },
        "$INT ?(?:fois|x)? ?(?:par|/) ?mois" to { m -> int(m.groupValues[1]).let { if (it == 1) "1 fois par mois" else "$it fois par mois" } },
        "tous les jours|chaque jour" to { _ -> "1 fois par jour" },
        "toutes les (\\d+) ?(heures|h)" to { m -> "Toutes les ${m.groupValues[1]} heures" },
        "tous les (\\d+) ?(jours|j)" to { m -> "Tous les ${m.groupValues[1]} jours" },
        "si besoin|si douleurs?|si fievre|a la demande|en cas de [\\p{L}]+" to { _ -> "Si besoin" },
        "au coucher" to { _ -> "Au coucher" },
        "(?:le |au )?(?:soir|diner)" to { _ -> "Le soir" },
        "(?:le |a )?midi|au dejeuner" to { _ -> "Le midi" },
        "(?:le |au )?(?:matin|reveil)|au petit dejeuner" to { _ -> "Le matin" },
    ).map { (p, f) -> Regex("$B(?:$p)$E") to f }

    fun parse(text: String): Posology {
        val original = text.replace(Regex("\\s+"), " ").trim()
        if (original.isEmpty()) return Posology()
        // Texte replié caractère par caractère (minuscules, sans accents) : mêmes positions que l'original.
        val folded = StringBuilder(original.map { c -> Vocabulary.key(c.toString()).singleOrNull() ?: c.lowercaseChar() }.joinToString(""))
        val doseMatch = dose.find(folded) ?: return Posology(rest = original)
        val taken = BooleanArray(original.length)
        fun take(r: IntRange) { r.forEach { taken[it] = true; folded[it] = '\u0001' } }

        // Les groupes d'un MatchResult se lisent dans le texte : les lire avant de masquer.
        val number = doseNumber(doseMatch.groupValues[1])
        val form = forms.first { Regex("(?:${it.first})").matches(doseMatch.groupValues[2]) }.second
        val doseText = "$number ${if (value(number) >= 2) form.second else form.first}"
        take(doseMatch.range)

        val renewal = renewals.firstNotNullOfOrNull { (r, f) -> r.find(folded)?.let { f(it).also { _ -> take(it.range) } } } ?: 0

        var durationText = ""
        duration.find(folded)?.let { durationText = durationOf(it.groupValues[1], it.groupValues[2]); take(it.range) }

        // Les limites sont protégées : masquées pour la recherche, rendues au reste.
        val blocked = limit.findAll(folded).map { it.range }.toList()
        val search = StringBuilder(folded).also { s -> blocked.forEach { r -> r.forEach { s[it] = '\u0001' } } }
        val frequency = frequencies.firstNotNullOfOrNull { (r, f) -> r.find(search)?.let { f(it).also { _ -> take(it.range); it.range.forEach { i -> search[i] = '\u0001' } } } } ?: ""

        if (durationText.isEmpty()) bareDuration.find(search)?.let { durationText = durationOf(it.groupValues[1], it.groupValues[2]); take(it.range) }

        val rest = original.mapIndexed { i, c -> if (taken[i]) ' ' else c }.joinToString("")
            .replace(Regex("\\s+"), " ").replace(Regex(" ([,;])"), "$1").replace(Regex("([,;])(?:\\s*[,;])+"), "$1")
            .trim(' ', ',', ';', ':', '-', '.')
        return Posology(doseText, frequency, durationText, renewal, rest)
    }

    private fun int(s: String): Int = (words[s] ?: s).toInt()
    private fun doseNumber(s: String): String = when {
        s == "½" -> "1/2"
        s in words -> words.getValue(s)
        else -> s.replace(Regex("\\s+"), "").replace('.', ',')
    }
    private fun value(n: String): Double = if ('/' in n) n.split('/').let { (a, b) -> a.toDouble() / b.toDouble().coerceAtLeast(1.0) } else n.replace(',', '.').toDouble()
    private fun perDay(n: Int): String = "$n fois par jour"
    private fun durationOf(n: String, unit: String): String {
        val k = int(n)
        val word = when { unit.startsWith("j") -> if (k >= 2) "jours" else "jour"; unit.startsWith("s") -> if (k >= 2) "semaines" else "semaine"; else -> "mois" }
        return "$k $word"
    }
}
