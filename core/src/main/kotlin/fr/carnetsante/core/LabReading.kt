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
    /** Mots entiers (pluriel admis) sur la clé d'une cellule : « anteriorite » ne se lit pas dans « anterioritesxyz ». */
    private val previousWords = Regex("(?<![a-z0-9])(?:anteriorites?|resultats anterieurs)(?![a-z0-9])")
    /** Autres mots d'en-tête : une rangée qui en porte un est un en-tête de tableau, pas une phrase. */
    private val headerWords = Regex("(?<![a-z0-9])(?:resultats?|analyses?|references?|unites?)(?![a-z0-9])")
    /** Seules notes entre parenthèses admises entre le nom et la valeur (clés) : toute autre désigne une autre analyse. */
    private val neutralNotes = setOf("serum", "plasma", "sang", "sang total", "a jeun")
    /** Une cellule d'en-tête est un libellé court. */
    private const val HEADER_WORDS = 3

    /** Un mot d'une rangée (ou demi-rangée) et l'indice de sa cellule. */
    private class Word(val text: String, val cell: Int) { val key = Vocabulary.key(text) }
    private class Segment(val page: Int, val cells: List<ReadLine>, val words: List<Word>)
    private class Value(val text: String, val comparator: String, val kind: ResultKind, val end: Int, val doubt: Boolean = false)
    private class Refs(val low: String = "", val high: String = "", val used: Int = 0, val doubt: Boolean = false)
    private class ReadUnit(val unit: String, val expected: Boolean, val start: Int, val end: Int)

    private val digit = Regex("\\d")
    private val number = Regex("([<>≤≥]=?)?(\\d+(?:[.,]\\d+)?)\\*?")
    private val thousands = Regex("\\d{3}(?:[.,]\\d+)?\\*?")
    /** Un mot qui commence par exactement trois chiffres (« 250 », « 250* », « 250,5 »). */
    private val threeDigits = Regex("^\\d{3}(?!\\d)")
    /** Une plage écrite en un mot (« 200-900 »). */
    private val glued = Regex("^\\d{3}(?:[.,]\\d+)?[-–—]\\d")
    private val smallInt = Regex("\\d{1,3}")
    private val rangeSeparators = setOf("-", "–", "—", "à", "a")
    private val startsNumber = Regex("^[(<>≤≥]*\\d")
    private val comparators = setOf("<", ">", "<=", ">=", "≤", "≥")
    private val flags = setOf("*", "**", "(*)", "H", "L", "(H)", "(L)", "↑", "↓")

    /** Un nombre de référence, milliers séparés par une espace admis (« 1 000 », « 150 000 »). */
    private const val NUM = "(\\d{1,3}(?: \\d{3})+(?:[.,]\\d+)?|\\d+(?:[.,]\\d+)?)(?![\\d/]|[.,]\\d)"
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
            // Un segment gardé qui déborde sur une colonne « Antériorités » peut en porter la valeur : la rangée n'est pas lue.
            if (row.page == zonesPage && cells.any { c -> zones.any { (from, _) -> c.box.left < from && c.box.right > from } }) {
                if (digit.containsMatchIn(row.text)) unread += row; continue
            }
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
    private fun previousColumns(row: ReadRow): List<Pair<Double, Double>>? {
        // Une phrase qui parle des résultats antérieurs n'est pas un en-tête : cellule courte, ou autre mot d'en-tête sur la rangée.
        val rest = previousWords.replace(row.cells.joinToString(" ") { Vocabulary.key(it.text) }, " ")
        val table = headerWords.containsMatchIn(rest)
        return row.cells.mapIndexedNotNull { i, c ->
            val k = Vocabulary.key(c.text)
            val at = previousWords.find(k)?.range?.first ?: return@mapIndexedNotNull null
            if (!table && k.split(" ").size > HEADER_WORDS) return@mapIndexedNotNull null
            // Cellule d'une seule pièce (« Analyse Résultat Antériorités ») : position du mot estimée sur sa longueur.
            val left = c.box.left + (c.box.right - c.box.left) * at / k.length
            val next = row.cells.getOrNull(i + 1)?.box?.left ?: Double.MAX_VALUE
            (left - COLUMN_SLACK) to (next - COLUMN_SLACK)
        }.ifEmpty { null }
    }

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
        // Unité : juste après la valeur, sinon juste après des valeurs de référence (« 0,95 0,70 - 1,10 g/L »). Un mot à
        // allure d'unité inconnue juste après la valeur (« mg/100mL ») laisse la rangée non lue : l'unité des références
        // n'est jamais prise à sa place.
        val adjacent = unitAt(w, e, analyte)
        if (adjacent == null && unknownUnit.matches(w.getOrNull(e)?.text ?: "")) return null
        val unit = adjacent ?: references(w.subList(e, w.size)).used.takeIf { it > 0 }?.let { unitAt(w, e + it, analyte) }
        val refsFrom = adjacent?.end ?: e
        val refs = w.subList(refsFrom, if (adjacent == null && unit != null) unit.start else w.size)
        val r = references(refs); val low = r.low; val high = r.high
        val last = maxOf(value.end, unit?.end ?: 0, refsFrom + r.used) - 1

        val used = s.cells.subList(0, w[last].cell + 1)
        val v = value.text.replace(',', '.').toDoubleOrNull()
        val lo = low.replace(',', '.').toDoubleOrNull(); val hi = high.replace(',', '.').toDoubleOrNull()
        val needsUnit = value.kind == ResultKind.NUMBER && analyte.units.any { it.isNotBlank() }
        // Virgule perdue (« 4,1 » lu « 41 ») : valeur entière, bornes lues toutes décimales (une seule admise : « < 5,0 »),
        // valeur au-dessus du haut ou sous le dixième du bas.
        val bounds = listOf(low, high).filter { it.isNotEmpty() }
        val lostComma = v != null && ',' !in value.text && bounds.isNotEmpty() && bounds.all { ',' in it } &&
            ((hi != null && v > hi) || (lo != null && v < lo / 10))
        val doubt = value.doubt || r.doubt || used.minOf { it.confidence } < ReadingLayout.CONFIDENCE_FLOOR ||
            (unit == null && needsUnit) || (unit != null && !unit.expected) ||
            (v != null && lo != null && hi != null && (v < lo / 10 || v > hi * 10)) || lostComma ||
            (lo != null && hi != null && lo > hi)
        val box = Box(used.minOf { it.box.left }, used.minOf { it.box.top }, used.maxOf { it.box.right }, used.maxOf { it.box.bottom })
        val input = ResultInput(analyte.label, value.text, unit?.unit ?: "", value.kind, value.comparator, low, high, code = analyte.code)
        return Proposed(input, Evidence(s.page, used.joinToString(" ") { it.text }, box, doubt))
    }

    /**
     * Le premier nombre (ou valeur qualitative) à droite du nom. Le premier mot qui porte un chiffre doit être ce nombre :
     * sinon la rangée n'a pas de valeur lisible, et une valeur de référence n'est jamais prise à sa place. Entre le nom et
     * la valeur, seuls des mots neutres sont admis : un autre mot (« PSA libre ») désigne une autre analyse, pas de valeur.
     */
    private fun valueAt(w: List<Word>, from: Int): Value? {
        var j = from
        while (j < w.size) {
            val qualitative = (minOf(2, w.size - j) downTo 1).firstOrNull { n ->
                val k = Vocabulary.key(w.subList(j, j + n).joinToString(" ") { it.text })
                Vocabulary.qualitativeValues.any { Vocabulary.key(it) == k }
            }
            if (qualitative != null) return Value(w.subList(j, j + qualitative).joinToString(" ") { it.text }, "", ResultKind.QUALITATIVE, j + qualitative)
            // Comparateur séparé (« < 0,5 », « < 0,5* ») : le mot suivant suit la grammaire des valeurs, sans second comparateur.
            val (comparator, at) = if (w[j].text in comparators && j + 1 < w.size && number.matchEntire(w[j + 1].text)?.groupValues?.get(1) == "") w[j].text to j + 1 else "" to j
            if (!digit.containsMatchIn(w[at].text)) { j = neutralEnd(w, j) ?: return null; continue }
            val m = number.matchEntire(w[at].text) ?: return null
            // Valeur perdue : un intervalle (« 0,70 - 1,10 », « 0,70 -1,10 ») juste après le nom n'est pas une valeur.
            val sep = w.getOrNull(at + 1)?.text
            if (sep != null && ((sep in rangeSeparators && startsNumber.containsMatchIn(w.getOrNull(at + 2)?.text ?: "")) ||
                    (sep.first() in "-–—" && startsNumber.containsMatchIn(sep.drop(1))))) return null
            var digits = m.groupValues[2]; var end = at + 1; var doubt = false
            // « 1 250 » : milliers séparés par une espace, dans la même cellule, comparateur (« < 1 000 ») ou drapeau final
            // (« 1 250* ») admis. Un nombre recollé (« 38 150 » peut être 38 suivi d'une antériorité) est toujours à vérifier.
            // Une valeur de 1 à 3 chiffres suivie (même cellule ou suivante) d'un mot qui commence par 3 chiffres et qui n'y
            // est pas recollé est à vérifier, sauf vraie plage (« 350 200 - 900 » : valeur 350, référence 200 - 900). Suivi
            // d'un autre nombre : ambigu, non recollé, et le groupe restant est sauté (il n'est ni valeur ni référence).
            val next = w.getOrNull(end)
            if (smallInt.matches(digits) && next != null && next.cell - w[at].cell in 0..1 && threeDigits.containsMatchIn(next.text)) {
                val after = w.getOrNull(end + 1)?.text
                val realRange = glued.containsMatchIn(next.text) || (after != null && (
                    (after in rangeSeparators && startsNumber.containsMatchIn(w.getOrNull(end + 2)?.text ?: "")) ||
                    ((after.startsWith("-") || after.startsWith("–") || after.startsWith("—")) && startsNumber.containsMatchIn(after.drop(1)))))
                when {
                    realRange -> {}
                    after != null && startsNumber.containsMatchIn(after) -> { doubt = true; end++ }
                    !w[at].text.endsWith("*") && next.cell == w[at].cell && thousands.matches(next.text) -> { digits += next.text.removeSuffix("*"); end++; doubt = true }
                    else -> { doubt = true; end++ }
                }
            }
            val c = comparator.ifEmpty { m.groupValues[1] }.let { when (it) { "≤" -> "<="; "≥" -> ">="; else -> it } }
            return Value(digits.replace('.', ','), c, ResultKind.NUMBER, end, doubt)
        }
        return null
    }

    /** Fin du mot neutre qui commence en [j] (ponctuation, points de conduite, drapeau, « (sérum) » et autres [neutralNotes], « à jeun »), ou null. */
    private fun neutralEnd(w: List<Word>, j: Int): Int? {
        val t = w[j].text
        if (t in flags || w[j].key.isEmpty()) return j + 1
        if (w[j].key == "a" && w.getOrNull(j + 1)?.key == "jeun") return j + 2
        if (t.startsWith("(")) {
            val close = (j until w.size).firstOrNull { w[it].text.endsWith(")") } ?: return null
            return if (Vocabulary.key(w.subList(j, close + 1).joinToString(" ") { it.text }) in neutralNotes) close + 1 else null
        }
        return null
    }

    private fun unitKey(u: String) = u.lowercase().replace(Regex("\\s+"), "").replace('µ', 'u').replace('μ', 'u')
        .replace("10^9/l", "g/l").replace("10*9/l", "g/l").replace("10^12/l", "t/l").replace("10*12/l", "t/l")

    /** Barre et traits verticaux que l'OCR confond (« G/L » lu « GIL », « UI/L » lu « UVL », « T/L » lu « TL »). */
    private val strokes = Regex("[/|il1v]")
    private val noUnit = Regex("[\\d,.()<>=]")
    /** Un mot à allure d'unité : lettres, barre, puis lettres ou chiffres (« mg/100mL », « mmol/24h »). */
    private val unknownUnit = Regex("[\\p{L}%][\\p{L}\\d%.^*²³]*/[\\p{L}\\d%.^*²³/]+")

    /**
     * L'unité qui commence au mot [at] (un ou deux mots : « mL/min/1,73 m² »), prise dans l'analyse puis dans les unités
     * usuelles. En dernier recours, un mot sans chiffre qui ne diffère d'une unité de l'analyse que par ses barres et
     * traits verticaux est lu comme cette unité, « à vérifier » : jamais une autre lettre (« pmol/L » n'est pas « µmol/L »).
     */
    private fun unitAt(w: List<Word>, at: Int, analyte: Analyte): ReadUnit? {
        for (n in minOf(2, w.size - at) downTo 1) {
            val k = unitKey(w.subList(at, at + n).joinToString("") { it.text })
            analyte.units.firstOrNull { it.isNotBlank() && unitKey(it) == k }?.let { return ReadUnit(it, true, at, at + n) }
            Vocabulary.labUnits.firstOrNull { unitKey(it) == k }?.let { return ReadUnit(it, false, at, at + n) }
        }
        val t = w.getOrNull(at)?.text ?: return null
        if (t.length < 2 || noUnit.containsMatchIn(t)) return null
        val folded = strokes.replace(unitKey(t), "")
        return analyte.units.firstOrNull { it.isNotBlank() && folded.isNotEmpty() && strokes.replace(unitKey(it), "") == folded }?.let { ReadUnit(it, false, at, at + 1) }
    }

    /**
     * Valeurs de référence au début de [w]. Une borne recollée à partir de groupes de chiffres (« 1 000 », « 5 120 ») est
     * toujours à vérifier. Une borne haute à milliers (« 400 120 ») dont le premier groupe suffit (400 > bas > 0, bas sans
     * milliers, borne recollée plus de 100 fois le bas) est lue sans le second groupe, sans doute une antériorité.
     */
    private fun references(w: List<Word>): Refs {
        val text = w.joinToString(" ") { it.text }
        fun used(end: Int): Int { var at = 0; return w.count { word -> (at < end).also { at += word.text.length + 1 } } }
        fun ok(m: MatchResult) = !followedByDate.containsMatchIn(text.substring(m.range.last + 1))
        fun n(s: String) = s.replace(" ", "").replace('.', ',')
        fun d(s: String) = n(s).replace(',', '.').toDoubleOrNull()
        range.find(text)?.takeIf(::ok)?.let { m ->
            val low = m.groupValues[1]; val high = m.groupValues[2]; val first = high.substringBefore(' ')
            val lo = d(low); val hi = d(first); val whole = d(high)
            if (' ' in high && ' ' !in low && lo != null && hi != null && whole != null && lo > 0 && hi > lo && whole > lo * 100)
                return Refs(n(low), n(first), used(m.groups[2]!!.range.first + first.length), doubt = true)
            return Refs(n(low), n(high), used(m.range.last + 1), doubt = ' ' in low || ' ' in high)
        }
        upper.find(text)?.takeIf(::ok)?.let { return Refs(high = n(it.groupValues[1]), used = used(it.range.last + 1), doubt = ' ' in it.groupValues[1]) }
        lower.find(text)?.takeIf(::ok)?.let { return Refs(low = n(it.groupValues[1]), used = used(it.range.last + 1), doubt = ' ' in it.groupValues[1]) }
        return Refs()
    }
}
