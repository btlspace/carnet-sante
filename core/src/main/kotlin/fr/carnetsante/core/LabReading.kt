package fr.carnetsante.core

/**
 * Lignes de résultats d'un bilan : nom d'analyse, valeur, unité, valeurs de référence. La valeur proposée est toujours
 * le texte lu (virgule normalisée), jamais un calcul ; toute proposition porte l'extrait de la rangée dont elle vient.
 */
object LabReading {
    data class Read(val results: List<Proposed<ResultInput>>, val unread: List<ReadRow>)

    /** Un nom d'analyse compte au plus autant de mots (« Coefficient de saturation de la transferrine »). */
    private const val NAME_WORDS = 8
    /** Marge à gauche d'une colonne « Antériorités », en fraction de la largeur de page. */
    private const val COLUMN_SLACK = 0.01
    private val previousWords = listOf("anteriorite", "resultats anterieurs")

    /** Un mot d'une rangée (ou demi-rangée) et l'indice de sa cellule. */
    private class Word(val text: String, val cell: Int) { val key = Vocabulary.key(text) }
    private class Segment(val page: Int, val cells: List<ReadLine>, val words: List<Word>)
    private class Value(val text: String, val comparator: String, val kind: ResultKind, val end: Int)
    private class ReadUnit(val unit: String, val expected: Boolean, val start: Int, val end: Int)

    private val digit = Regex("\\d")
    private val number = Regex("([<>≤≥]=?)?(\\d+(?:[.,]\\d+)?)\\*?")
    private val plain = Regex("\\d+(?:[.,]\\d+)?")
    private val thousands = Regex("\\d{3}(?:[.,]\\d+)?")
    private val comparators = setOf("<", ">", "<=", ">=", "≤", "≥")
    private val flags = setOf("*", "**", "(*)", "H", "L", "(H)", "(L)", "↑", "↓")
    private val dateWord = Regex("\\(?\\d{1,2}[/.-]\\d{1,2}(?:[/.-]\\d{2,4})?\\)?")

    private const val NUM = "(\\d+(?:[.,]\\d+)?)(?![\\d/]|[.,]\\d)"
    private val range = Regex("^\\(?\\s*$NUM\\s*(?:-|–|—|à|a)\\s*$NUM\\s*\\)?", RegexOption.IGNORE_CASE)
    private val upper = Regex("^\\(?\\s*(?:<=?|≤|inf\\.?\\s*(?:à|a)?|inférieure?\\s*(?:à|a)?)\\s*$NUM\\s*\\)?", RegexOption.IGNORE_CASE)
    private val lower = Regex("^\\(?\\s*(?:>=?|≥|sup\\.?\\s*(?:à|a)?|supérieure?\\s*(?:à|a)?)\\s*$NUM\\s*\\)?", RegexOption.IGNORE_CASE)
    /** Un nombre suivi d'une date est une antériorité, jamais une valeur de référence. */
    private val followedByDate = Regex("^\\s*(?:le\\s+|du\\s+|\\(\\s*)?\\d{1,2}[/.-]\\d{1,2}", RegexOption.IGNORE_CASE)

    fun read(rows: List<ReadRow>): Read {
        val results = mutableListOf<Proposed<ResultInput>>(); val unread = mutableListOf<ReadRow>()
        var zones = emptyList<Pair<Double, Double>>(); var zonesPage = -1
        for (row in rows) {
            previousColumns(row)?.let { zones = it; zonesPage = row.page; continue }
            val cells = row.cells.filter { c -> row.page != zonesPage || zones.none { (from, to) -> c.box.left >= from && c.box.left < to } }
            val words = cells.flatMapIndexed { i, c -> c.text.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { Word(it, i) } }
            val start = words.indexOfFirst { it.key.isNotEmpty() }
            if (start < 0 || nameAt(words, start) == null) { if (digit.containsMatchIn(row.text)) unread += row; continue }
            // Deux colonnes : la rangée est coupée au début de chaque nom d'analyse reconnu.
            val starts = mutableListOf(start)
            var i = nameAt(words, start)!!.second
            while (i < words.size) { val n = nameAt(words, i); if (n != null) { starts += i; i = n.second } else i++ }
            val read = starts.indices.map { k -> segment(row.page, cells, words.subList(starts[k], starts.getOrElse(k + 1) { words.size })) }.map { it to result(it) }
            // Un nom sans valeur, ou une moitié de rangée illisible : toute la rangée est mise de côté (deux résultats justes, ou rien).
            if (read.all { it.second != null }) results += read.map { it.second!! } else unread += row
        }
        return Read(results, unread)
    }

    /** Zones des colonnes « Antériorités » d'une rangée d'en-tête, ou null quand ce n'en est pas une. */
    private fun previousColumns(row: ReadRow): List<Pair<Double, Double>>? = row.cells.mapIndexedNotNull { i, c ->
        val k = Vocabulary.key(c.text)
        val at = previousWords.map { k.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return@mapIndexedNotNull null
        // Cellule d'une seule pièce (« Analyse Résultat Antériorités ») : position du mot estimée sur sa longueur.
        val left = c.box.left + (c.box.right - c.box.left) * at / k.length
        val next = row.cells.getOrNull(i + 1)?.box?.left ?: Double.MAX_VALUE
        (left - COLUMN_SLACK) to (next - COLUMN_SLACK)
    }.ifEmpty { null }

    /** Le plus long nom d'analyse qui commence au mot [from], et l'indice du mot qui le suit. */
    private fun nameAt(words: List<Word>, from: Int): Pair<Analyte, Int>? {
        if (words[from].key.isEmpty()) return null
        for (n in minOf(NAME_WORDS, words.size - from) downTo 1) {
            if (words[from + n - 1].key.isEmpty()) continue
            Vocabulary.analyte(words.subList(from, from + n).joinToString(" ") { it.text })?.let { return it to from + n }
        }
        return null
    }

    /** Une demi-rangée : ses cellules, coupées quand le nom suivant commence au milieu d'une cellule. */
    private fun segment(page: Int, cells: List<ReadLine>, words: List<Word>): Segment {
        val byCell = words.groupBy { it.cell }
        val pieces = byCell.map { (cell, ws) ->
            val whole = cells[cell].text.split(Regex("\\s+")).count { it.isNotEmpty() } == ws.size
            if (whole) cells[cell] else cells[cell].copy(text = ws.joinToString(" ") { it.text })
        }
        val index = byCell.keys.withIndex().associate { (i, cell) -> cell to i }
        return Segment(page, pieces, words.map { Word(it.text, index.getValue(it.cell)) })
    }

    private fun result(s: Segment): Proposed<ResultInput>? {
        val w = s.words
        val (analyte, nameEnd) = nameAt(w, 0) ?: return null
        val value = valueAt(w, nameEnd) ?: return null
        var e = value.end
        while (e < w.size && w[e].text in flags) e++
        // Unité : juste après la valeur, sinon plus loin (avant toute date) ; les références se lisent entre les deux.
        val adjacent = unitAt(w, e, analyte)
        val unit = adjacent ?: (e until w.size).asSequence().takeWhile { !dateWord.matches(w[it].text) }.firstNotNullOfOrNull { unitAt(w, it, analyte) }
        val refsFrom = adjacent?.end ?: e
        val refs = w.subList(refsFrom, if (adjacent == null && unit != null) unit.start else w.size)
        val (low, high, refsUsed) = references(refs)
        val last = maxOf(value.end, unit?.end ?: 0, refsFrom + refsUsed) - 1

        val used = s.cells.subList(0, w[last].cell + 1)
        val v = value.text.replace(',', '.').toDoubleOrNull()
        val lo = low.replace(',', '.').toDoubleOrNull(); val hi = high.replace(',', '.').toDoubleOrNull()
        val needsUnit = value.kind == ResultKind.NUMBER && analyte.units.any { it.isNotBlank() }
        val doubt = used.minOf { it.confidence } < ReadingLayout.CONFIDENCE_FLOOR ||
            (unit == null && needsUnit) || (unit != null && !unit.expected) ||
            (v != null && lo != null && hi != null && (v < lo / 10 || v > hi * 10)) ||
            (lo != null && hi != null && lo > hi)
        val box = Box(used.minOf { it.box.left }, used.minOf { it.box.top }, used.maxOf { it.box.right }, used.maxOf { it.box.bottom })
        val input = ResultInput(analyte.label, value.text, unit?.unit ?: "", value.kind, value.comparator, low, high, code = analyte.code)
        return Proposed(input, Evidence(s.page, used.joinToString(" ") { it.text }, box, doubt))
    }

    /**
     * Le premier nombre (ou valeur qualitative) à droite du nom. Le premier mot qui porte un chiffre doit être ce nombre :
     * sinon la rangée n'a pas de valeur lisible, et une valeur de référence n'est jamais prise à sa place.
     */
    private fun valueAt(w: List<Word>, from: Int): Value? {
        for (j in from until w.size) {
            val qualitative = (minOf(2, w.size - j) downTo 1).firstOrNull { n ->
                val k = Vocabulary.key(w.subList(j, j + n).joinToString(" ") { it.text })
                Vocabulary.qualitativeValues.any { Vocabulary.key(it) == k }
            }
            if (qualitative != null) return Value(w.subList(j, j + qualitative).joinToString(" ") { it.text }, "", ResultKind.QUALITATIVE, j + qualitative)
            val (comparator, at) = if (w[j].text in comparators && j + 1 < w.size && plain.matches(w[j + 1].text)) w[j].text to j + 1 else "" to j
            if (!digit.containsMatchIn(w[at].text)) continue
            val m = number.matchEntire(w[at].text) ?: return null
            var digits = m.groupValues[2]; var end = at + 1
            // « 1 250 » : milliers séparés par une espace, dans la même cellule.
            if (digits.length <= 3 && end < w.size && w[end].cell == w[at].cell && thousands.matches(w[end].text)) { digits += w[end].text; end++ }
            val c = comparator.ifEmpty { m.groupValues[1] }.let { when (it) { "≤" -> "<="; "≥" -> ">="; else -> it } }
            return Value(digits.replace('.', ','), c, ResultKind.NUMBER, end)
        }
        return null
    }

    private fun unitKey(u: String) = u.lowercase().replace(Regex("\\s+"), "").replace('µ', 'u').replace('μ', 'u')
        .replace("10^9/l", "g/l").replace("10*9/l", "g/l").replace("10^12/l", "t/l").replace("10*12/l", "t/l")

    /** L'unité qui commence au mot [at] (un ou deux mots : « mL/min/1,73 m² »), prise dans l'analyse puis dans les unités usuelles. */
    private fun unitAt(w: List<Word>, at: Int, analyte: Analyte): ReadUnit? {
        for (n in minOf(2, w.size - at) downTo 1) {
            val k = unitKey(w.subList(at, at + n).joinToString("") { it.text })
            analyte.units.firstOrNull { it.isNotBlank() && unitKey(it) == k }?.let { return ReadUnit(it, true, at, at + n) }
            Vocabulary.labUnits.firstOrNull { unitKey(it) == k }?.let { return ReadUnit(it, false, at, at + n) }
        }
        return null
    }

    /** Valeurs de référence au début de [w] : bas, haut et nombre de mots lus. */
    private fun references(w: List<Word>): Triple<String, String, Int> {
        val text = w.joinToString(" ") { it.text }
        fun used(end: Int): Int { var at = 0; return w.count { word -> (at < end).also { at += word.text.length + 1 } } }
        fun ok(m: MatchResult) = !followedByDate.containsMatchIn(text.substring(m.range.last + 1))
        fun n(s: String) = s.replace('.', ',')
        range.find(text)?.takeIf(::ok)?.let { return Triple(n(it.groupValues[1]), n(it.groupValues[2]), used(it.range.last + 1)) }
        upper.find(text)?.takeIf(::ok)?.let { return Triple("", n(it.groupValues[1]), used(it.range.last + 1)) }
        lower.find(text)?.takeIf(::ok)?.let { return Triple(n(it.groupValues[1]), "", used(it.range.last + 1)) }
        return Triple("", "", 0)
    }
}
