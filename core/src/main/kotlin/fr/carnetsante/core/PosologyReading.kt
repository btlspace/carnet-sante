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

    private const val WORDS = "une|un|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|onze|douze"
    /** Nombres bornés (au plus 3 ou 4 chiffres) : un nombre démesuré n'est rien, jamais une exception. */
    private const val NUM = "(\\d{1,3}\\s*/\\s*\\d{1,3}|\\d{1,4}(?:[.,]\\d{1,3})?|½|$WORDS)"
    private const val INT = "(\\d{1,3}|$WORDS)"
    private val words = WORDS.split('|').let { w -> w.associateWith { "${maxOf(1, w.indexOf(it))}" } } // une, un -> 1 ; deux -> 2…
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
    private val formWords = forms.joinToString("|") { it.first }
    /**
     * Jamais dans les décimales d'un nombre (« 1,2345 mL » n'est pas « 2345 mL »), ni juste après une virgule ou un point
     * seuls (« ,5 cp » : le chiffre avant la virgule a été perdu, la dose n'est pas 5).
     */
    private val dose = Regex("$B(?<![.,])$NUM\\s*(${forms.joinToString("|") { it.first }})(?![\\p{L}])")
    /** Fourchette ou nombre composé autour de la dose (« 1 à 2 », « 1 1/2 », « 1 cp et demi ») : la dose serait fausse. */
    private val numberBefore = Regex("(?:\\d|½|$B(?:$WORDS))\\s*(?:(?:a|ou|-)\\s*)?$")
    private val halfAfter = Regex("^\\s*et demie?$E")
    /** « par jour » juste après la dose (« 1 comprimé par jour », « 1 cp/j ») : le nombre est dans la dose. */
    private val perDayAfterDose = Regex("^\\s*(?:par|/)\\s*(?:jour|j)$E")

    /** Garde A : une fourchette n'importe où (« 1 à 2 », « 1 comprimé à 2 comprimés », « 3 à 6 mois », « 1-2 ») ; rien n'est lu. */
    private const val RANGE_NUM = "(?:\\d+(?:[.,]\\d+)?|½|(?<![\\p{L}])(?:$WORDS)(?![\\p{L}]))"
    private val range = Regex("(?<![\\d.,])$RANGE_NUM\\s*(?:(?:$formWords)(?![\\p{L}])\\s*)?(?:[-–]|(?<![\\p{L}])(?:a|ou)(?![\\p{L}]))\\s*$RANGE_NUM")
    /** Garde B : un chiffre, un nombre en lettres ou un mot de rythme laissé hors de toute case et hors des limites ; rien n'est lu. */
    private val leftoverPace = Regex("\\d|½|$B(?:$WORDS|matin|midi|soir|coucher|reveil|jours?|j|fois|prises?|semaines?|sem|mois|heures?|nuit|diner|dejeuner|" +
        "(?:lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)s?|sauf|quinzaines?|hebdomadaires?|alternes?|alternance)$E")
    /**
     * Garde C : une condition laissée hors des cases (« si nécessaire », « au besoin », « si toux », « en cas d'allergie ») change
     * le sens du schéma de prise, que [Prescriptions.treatmentInput] reprend sans les consignes ; rien n'est lu. Les formes
     * « si besoin » reconnues par [paces] sont déjà rangées dans la fréquence.
     */
    private val leftoverCondition = Regex("$B(?:si|s['’]ils?|au besoin)$E|${B}en cas d(?:e$E|['’])")

    /** Un nombre suit (« à renouveler sept fois », « AR 99999999999 ») : « à renouveler » seul ne vaut pas 1. */
    private const val NO_COUNT = "(?!\\s*(?:x\\s*)?(?:\\d|(?:$WORDS)$E))"
    private val renewals = listOf(
        Regex("${B}(?:a )?(?:ne pas renouveler|non renouvelable|nr)$E") to { _: MatchResult -> 0 },
        Regex("${B}(?:a )?(?:renouveler|renouvelable)\\s*(?:x\\s*)?$INT\\s*(?:fois)?$E") to { m: MatchResult -> int(m.groupValues[1]) },
        Regex("${B}(?:ar|r)\\s*x?\\s*(\\d{1,3})$E") to { m: MatchResult -> int(m.groupValues[1]) },
        Regex("${B}(?:a renouveler|renouvelable|ar)$E$NO_COUNT") to { _: MatchResult -> 1 },
    )

    private const val UNIT = "(jours?|j|semaines?|sem|mois)"
    private val duration = Regex("${B}(?:pendant|durant|pour|q\\.?s\\.?p\\.?)\\s*$INT\\s*$UNIT$E")
    /** Durée sans préfixe ; jamais après « tous les », « toutes les » (un rythme) ni « dans » (un rendez-vous). */
    private val bareDuration = Regex("(?<!tous les |toutes les |dans |dans les )$B$INT\\s*(jours?|j|semaines?|mois)$E")
    /**
     * Suivi (« contrôle à 3 mois », « rdv 3 mois », « bilan après 1 mois ») : un délai, pas une durée de traitement. Cherché
     * dans le texte replié avant la durée, depuis la dernière virgule : la durée reste hors des cases.
     */
    private val followUp = Regex("$B(?:controle|revoir|rendez[- ]?vous|rdv|consultation|bilan)$E|$B(?:a|apres|dans)\\s*$")

    /** Un rythme chiffré (« 3 par jour », « 6 comprimés par jour ») ; sert à reconnaître les limites. */
    private val pace = "$INT\\s*(?:(?:fois|x|$formWords)(?![\\p{L}]))?\\s*(?:par|/)\\s*(?:jour|j|24\\s*h|semaine|sem)$E"
    /** Limites de prise (« maximum 3 par jour », « 3 par jour maximum », « jusqu'à 3 fois par jour ») : ni dose, ni fréquence, ni durée ; elles restent dans le reste. */
    private val limits = listOf(
        Regex("${B}(?:au maximum|maximum|maxi|max|au plus|pas plus de|sans depasser|ne pas depasser|jusqu\\s*['’]?\\s*a)\\s*$pace"),
        Regex("$B$pace\\s*(?:au\\s*)?(?:maximum|maxi|max)$E"),
        Regex("${B}(?:au maximum|maximum|maxi|max|au plus|pas plus de|sans depasser|ne pas depasser)$E[^,;]*?(?=[,;]|$|${B}(?:pendant|durant|pour|qsp)$E)"),
    )

    /** Consigne d'arrêt ou d'interdiction, cherchée dans le texte en clé (mots séparés par une espace). */
    private val stop = Regex("\\b(?:n ?e (?:pas|plus)|pas de|ne prenez pas|ne jamais prendre|arreter|arretez|arret|arrete|stop|stopper|suspendre|suspendez|interrompre|interrompez|supprimer)\\b")
    /** « ne pas renouveler » parle du renouvellement, pas de la prise. */
    private val noRenewal = Regex("\\bne pas renouveler\\b")

    private fun fold(text: String) = text.replace(Regex("\\s+"), " ").trim().map { c -> Vocabulary.key(c.toString()).singleOrNull() ?: c.lowercaseChar() }.joinToString("")

    /** Le texte interdit ou arrête une prise (« ne pas prendre », « arrêter ») ; une limite (« ne pas dépasser ») n'en est pas une. */
    internal fun forbids(text: String): Boolean {
        val folded = fold(text)
        val search = StringBuilder(folded).also { s -> limits.forEach { r -> r.findAll(folded).forEach { m -> m.range.forEach { s[it] = '\u0001' } } } }
        return stop.containsMatchIn(Vocabulary.key(search.toString()).replace(noRenewal, " "))
    }

    /** Le texte replié (minuscules, sans accents), ses limites (« maximum 8 cp par jour », « ne pas dépasser 6 ») effacées. */
    internal fun withoutLimits(text: String): String {
        val folded = fold(text)
        val search = StringBuilder(folded).also { s -> limits.forEach { r -> r.findAll(folded).forEach { m -> m.range.forEach { s[it] = ' ' } } } }
        return search.toString()
    }

    /** Le texte porte une limite de prise (« maximum 8 cp par jour », « ne pas dépasser 6 »). */
    internal fun limited(text: String): Boolean = withoutLimits(text) != fold(text)

    /** Le texte porte une condition de prise (« si douleurs », « au besoin », « en cas de fièvre »). */
    internal fun conditional(text: String): Boolean = leftoverCondition.containsMatchIn(fold(text))

    private val paces: List<Pair<Regex, (MatchResult) -> String>> = listOf<Pair<String, (MatchResult) -> String>>(
        "(?:2 ?(?:fois|x) ?(?:par|/) ?(?:jour|j)\\s*,?\\s*)?(?:le )?matin\\s*(?:,|et)?\\s*(?:le )?soir" to { _ -> "Matin et soir" },
        "(?:3 ?(?:fois|x) ?(?:par|/) ?(?:jour|j)\\s*,?\\s*)?(?:le )?matin\\s*,?\\s*(?:et )?(?:le )?midi\\s*,?\\s*(?:et )?(?:le )?soir" to { _ -> "3 fois par jour" },
        "$INT ?(?:fois|x)? ?(?:par|/) ?(?:jour|j|24 ?h)" to { m -> perDay(int(m.groupValues[1])) },
        "(?:1|un) jour sur (?:2|deux)" to { _ -> "1 jour sur 2" },
        "$INT ?(?:fois|x)? ?(?:par|/) ?(?:semaine|sem)" to { m -> "${int(m.groupValues[1])} fois par semaine" },
        "$INT ?(?:fois|x)? ?(?:par|/) ?mois" to { m -> "${int(m.groupValues[1])} fois par mois" },
        "tous les jours|chaque jour" to { _ -> "1 fois par jour" },
        "toutes les semaines|chaque semaine" to { _ -> "1 fois par semaine" },
        "tous les mois|chaque mois" to { _ -> "1 fois par mois" },
        "toutes les (\\d{1,3}) ?(heures|h)" to { m -> "Toutes les ${int(m.groupValues[1])} heures" },
        "tous les (\\d{1,3}) ?(jours|j)" to { m -> "Tous les ${int(m.groupValues[1])} jours" },
        "toutes les (\\d{1,3}) ?(semaines|sem)" to { m -> "Toutes les ${int(m.groupValues[1])} semaines" },
        "tous les (\\d{1,3}) ?mois" to { m -> "Tous les ${int(m.groupValues[1])} mois" },
        "si besoin|si douleurs?|si fievre|a la demande|en cas de [\\p{L}]+" to { _ -> "Si besoin" },
    ).map { (p, f) -> Regex("$B(?:$p)$E") to f }

    /** Moments isolés de la journée : un seul est rendu ; plusieurs, sans libellé qui les réunit, ne le sont pas. */
    private val moments = listOf(
        "au coucher" to "Au coucher",
        "(?:le |au )?(?:soir|diner)" to "Le soir",
        "(?:le |a )?midi|au dejeuner" to "Le midi",
        "(?:le |au )?(?:matin|reveil)|au petit dejeuner" to "Le matin",
    ).map { (p, f) -> Regex("$B(?:$p)$E") to f }

    fun parse(text: String): Posology {
        val original = text.replace(Regex("\\s+"), " ").trim()
        if (original.isEmpty()) return Posology()
        // Texte replié caractère par caractère (minuscules, sans accents) : mêmes positions que l'original.
        val folded = StringBuilder(original.map { c -> Vocabulary.key(c.toString()).singleOrNull() ?: c.lowercaseChar() }.joinToString(""))
        if (range.containsMatchIn(folded)) return Posology(rest = original)
        // Les limites sont protégées dès le départ : ni la dose, ni la fréquence, ni la durée n'y sont cherchées.
        val search = StringBuilder(folded).also { s -> limits.forEach { r -> r.findAll(folded).forEach { m -> m.range.forEach { s[it] = '\u0001' } } } }
        // Une interdiction ou un arrêt n'est jamais lu comme un schéma de prise ; une limite (« ne pas dépasser ») n'en est pas une.
        if (stop.containsMatchIn(Vocabulary.key(search.toString()).replace(noRenewal, " "))) return Posology(rest = original)
        val doseMatch = dose.find(search) ?: return Posology(rest = original)
        if (numberBefore.containsMatchIn(search.substring(0, doseMatch.range.first)) || halfAfter.containsMatchIn(search.substring(doseMatch.range.last + 1)))
            return Posology(rest = original)
        val taken = BooleanArray(original.length)
        fun take(r: IntRange) { r.forEach { taken[it] = true; search[it] = '\u0001' } }

        // Les groupes d'un MatchResult se lisent dans le texte : les lire avant de masquer.
        val number = doseNumber(doseMatch.groupValues[1])
        val form = forms.first { Regex("(?:${it.first})").matches(doseMatch.groupValues[2]) }.second
        val doseText = "$number ${if (value(number) >= 2) form.second else form.first}"
        val perDay = perDayAfterDose.find(search.substring(doseMatch.range.last + 1))?.range?.let { (it.first + doseMatch.range.last + 1)..(it.last + doseMatch.range.last + 1) }
        take(doseMatch.range)

        val renewal = renewals.firstNotNullOfOrNull { (r, f) -> r.find(search)?.let { f(it).also { _ -> take(it.range) } } } ?: 0

        var durationText = ""
        duration.find(search)?.let { durationText = durationOf(it.groupValues[1], it.groupValues[2]); take(it.range) }

        var frequency = paces.firstNotNullOfOrNull { (r, f) -> r.find(search)?.let { f(it).also { _ -> take(it.range) } } } ?: ""
        if (frequency.isEmpty()) {
            val found = moments.mapNotNull { (r, f) -> r.find(search)?.let { it to f } }
            when {
                found.size == 1 -> { frequency = found[0].second; take(found[0].first.range); perDay?.let { take(it) } }
                found.isEmpty() && perDay != null -> { frequency = perDay(1); take(perDay) }
            }
        }

        if (durationText.isEmpty()) bareDuration.find(search)?.takeIf { !followUp.containsMatchIn(folded.substring(0, it.range.first).substringAfterLast(',').substringAfterLast(';')) }
            ?.let { durationText = durationOf(it.groupValues[1], it.groupValues[2]); take(it.range) }

        // Ce qui n'est ni rangé ni dans une limite (masqués tous deux dans search) ne doit porter ni nombre ni rythme.
        val leftover = search.map { if (it == '\u0001') ' ' else it }.joinToString("")
        if (leftoverPace.containsMatchIn(leftover) || leftoverCondition.containsMatchIn(leftover)) return Posology(rest = original)

        val rest = original.mapIndexed { i, c -> if (taken[i]) ' ' else c }.joinToString("")
            .replace(Regex("\\s+"), " ").replace(Regex(" ([,;])"), "$1").replace(Regex("([,;])(?:\\s*[,;])+"), "$1")
            .trim(' ', ',', ';', ':', '-', '.')
        return Posology(doseText, frequency, durationText, renewal, rest)
    }

    private fun int(s: String): Int = (words[s] ?: s).toIntOrNull() ?: 0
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
