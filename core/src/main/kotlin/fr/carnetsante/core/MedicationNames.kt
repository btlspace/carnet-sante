package fr.carnetsante.core

/**
 * Noms de médicaments français, pris dans la Base de données publique des médicaments
 * (`medicaments-fr.txt`, produit par `scripts/reading-bench/bdpm_names.py`), et rapprochement
 * du début d'une ligne lue avec ces noms.
 */
object MedicationNames {
    /** [name] tel qu'à afficher (« Doliprane »), [words] = nombre de mots du texte consommés, [exact] faux si rapproché à une faute près. */
    data class Match(val name: String, val words: Int, val exact: Boolean)

    private class Name(val display: String, val words: List<String>)
    private class Bundled(val source: String, val all: List<Name>) { val byFirst = all.groupBy { it.words[0] } }

    private const val MAX_WORDS = 4
    private const val NEAR_MIN = 7

    private val bundled by lazy {
        val lines = MedicationNames::class.java.getResource("/medicaments-fr.txt")!!.readText().lines()
        val names = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map(::nameOf).filter { it.words.size in 1..MAX_WORDS }
        Bundled(lines.first { it.startsWith("#") }, names)
    }

    /** Première ligne de commentaire du fichier, pour l'écran des licences. */
    val source: String get() = bundled.source

    private fun nameOf(display: String) = Name(display, keyOf(display).split(' ').filter { it.isNotEmpty() })

    /** Clé d'un mot ou d'un nom, « ug » et « mcg » écrits comme « µg » (même clé « g » : l'unité se compare à part). */
    private val microSpelling = Regex("(?<!\\p{L})(?:mc|u)(?=g(?!\\p{L}))", RegexOption.IGNORE_CASE)
    private fun keyOf(text: String) = Vocabulary.key(microSpelling.replace(text, "µ"))

    /** Cherche un nom de médicament au début de [text]. [known] (répertoire du profil) passe avant la liste embarquée. */
    fun atStart(text: String, known: List<String> = emptyList()): Match? {
        // Mots du texte, comptés comme le texte les découpe ; un mot sans lettre ni chiffre (« - ») ne compte pas.
        val tokens = text.split(Regex("\\s+")).filter { keyOf(it).isNotEmpty() }
        if (tokens.isEmpty()) return null
        // Clé de chaque mot (« Co-Amoxi » donne deux clés) et nombre de mots du texte consommés après chaque clé.
        val keys = ArrayList<String>(); val consumed = ArrayList<Int>()
        tokens.forEachIndexed { i, t -> keyOf(t).split(' ').forEach { keys += it; consumed += i + 1 } }
        // Un nom ne vaut que s'il finit sur une fin de mot du texte.
        fun wordsFor(n: Int) = if (n <= keys.size && (n == keys.size || consumed[n] != consumed[n - 1])) consumed[n - 1] else null
        fun exact(name: Name) = name.words.size <= keys.size && name.words.indices.all { keys[it] == name.words[it] }
        fun near(name: Name) = name.words[0].length >= NEAR_MIN && name.words.size <= keys.size &&
            oneEditApart(keys[0], name.words[0]) && (1 until name.words.size).all { keys[it] == name.words[it] }
        fun best(names: List<Name>, test: (Name) -> Boolean, isExact: Boolean) = names.sortedByDescending { it.words.size }
            .firstNotNullOfOrNull { n -> if (test(n)) wordsFor(n.words.size)?.let { Match(n.display, it, isExact) } else null }

        val directory = known.map(::nameOf).filter { it.words.isNotEmpty() }
        // La clé confond « µg » et « g » : un nom du répertoire dont l'unité du dosage diffère de celle lue n'est pas exact,
        // seul son nom (sans dosage) est proposé, à vérifier.
        fun sameUnits(n: Name) = wordsFor(n.words.size)?.let { unitsOf(tokens.take(it).joinToString(" ")) == unitsOf(n.display) } ?: false
        val fromDirectory = directory.sortedByDescending { it.words.size }.firstOrNull { exact(it) && wordsFor(it.words.size) != null }
        if (fromDirectory != null) {
            if (sameUnits(fromDirectory)) return Match(fromDirectory.display, wordsFor(fromDirectory.words.size)!!, true)
            val bare = nameOf(fromDirectory.display.split(Regex("\\s+")).takeWhile { !it.first().isDigit() }.joinToString(" "))
            return bare.takeIf { it.words.isNotEmpty() }?.let { b -> wordsFor(b.words.size)?.let { Match(b.display, it, false) } }
        }
        return best(bundled.byFirst[keys[0]].orEmpty(), ::exact, true)
            ?: best(directory, ::near, false) ?: best(bundled.all, ::near, false)
    }

    /** Unités d'un texte, µ / mc / u confondus (« µg », « ug », « mcg ») mais distincts de « mg » et « g ». */
    private val unit = Regex("(?<!\\p{L})([µμ]|mc|u|m|k|n)?(g|l|ui)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private fun unitsOf(text: String) = unit.findAll(text).map { m ->
        val prefix = m.groupValues[1].lowercase().let { if (it in setOf("µ", "μ", "mc", "u")) "µ" else it }
        prefix + m.groupValues[2].lowercase()
    }.toList()

    /** Vrai si [a] et [b] diffèrent d'exactement une lettre ajoutée, ôtée ou changée. */
    private fun oneEditApart(a: String, b: String): Boolean {
        if (a == b || kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return when {
            a.length == b.length -> a.substring(i + 1) == b.substring(i + 1)
            a.length > b.length -> a.substring(i + 1) == b.substring(i)
            else -> a.substring(i) == b.substring(i + 1)
        }
    }
}
