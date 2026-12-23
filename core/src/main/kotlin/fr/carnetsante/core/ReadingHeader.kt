package fr.carnetsante.core

import java.time.LocalDate

/** En-tête d'un document lu : son type, sa date et son soignant ou laboratoire. */
object ReadingHeader {
    private val labWords = listOf("laboratoire", "biologie", "prelevement", "preleve", "valeurs de reference", "hematologie", "biochimie", "anteriorite")
    private val prescriptionWords = listOf("ordonnance", "prescription", "rpps", "renouveler", "qsp", "comprime", "gelule", "posologie")

    /** Occurrences des mots repères, au singulier ou au pluriel, sur la clé de chaque rangée. */
    private fun score(keys: List<String>, words: List<String>): Int =
        keys.sumOf { k -> words.sumOf { w -> Regex("(^| )${w}s?( |$)").findAll(k).count() } }

    fun kind(rows: List<ReadRow>): ReadKind {
        val keys = rows.map { Vocabulary.key(it.text) }
        val lab = score(keys, labWords); val rx = score(keys, prescriptionWords)
        return when {
            lab >= 2 && lab > rx -> ReadKind.LAB
            rx >= 2 && rx > lab -> ReadKind.PRESCRIPTION
            else -> ReadKind.OTHER
        }
    }

    // ---- Dates ----

    private val numeric = Regex("(?<![\\d/.-])(\\d{1,2})([/.-])(\\d{1,2})\\2(\\d{4}|\\d{2})(?![.\\-/]?\\d)")
    private val written = Regex(
        "(?<![\\d\\p{L}])(1er|\\d{1,2})\\s+(janvier|janv|jan|février|fevrier|févr|fevr|fév|fev|mars|mar|avril|avr|mai|juin|juillet|juil|août|aout|septembre|sept|sep|octobre|oct|novembre|nov|décembre|decembre|déc|dec)\\.?\\s+(\\d{4})(?!\\d)",
        setOf(RegexOption.IGNORE_CASE),
    )
    private fun month(name: String): Int = Vocabulary.key(name).let { k ->
        listOf("jan", "fe", "mar", "av", "mai", "juin", "juil", "ao", "se", "oc", "no", "de").indexOfFirst { k.startsWith(it) } + 1
    }

    // Libellés lus sur la clé du texte qui précède la date dans la rangée.
    private val birth = Regex("(^| )(ne|nee|ne e|date de naissance|ddn)( le)?$")
    private val labLabel = Regex("(^| )(preleve|prelevement|date de prelevement)( le| du)?$")
    private val prescriptionLabel = Regex("(^| )(fait le|date)$|^le$")
    private val cityLabel = Regex("\\p{L}[\\p{L}' -]*,\\s*le\\s*$", RegexOption.IGNORE_CASE)
    private val printLabel = Regex("(^| )(edite|imprime|valide)( le)?$")

    private enum class Label { GOOD, NONE, PRINT, BIRTH }
    private class Found(val at: Int, val date: LocalDate, val label: Label, val evidence: Evidence)

    private fun label(prefix: String, kind: ReadKind): Label {
        val k = Vocabulary.key(prefix)
        val lab = labLabel.containsMatchIn(k)
        val rx = prescriptionLabel.containsMatchIn(k) || cityLabel.containsMatchIn(prefix)
        return when {
            birth.containsMatchIn(k) -> Label.BIRTH
            (kind != ReadKind.PRESCRIPTION && lab) || (kind != ReadKind.LAB && rx) -> Label.GOOD
            printLabel.containsMatchIn(k) -> Label.PRINT
            else -> Label.NONE
        }
    }

    /** Le segment qui contient tout l'intervalle [range] du texte de la rangée, ou nul s'il en couvre plusieurs. */
    private fun cellOf(row: ReadRow, range: IntRange): ReadLine? {
        var start = 0
        for (cell in row.cells) {
            if (range.first >= start && range.last < start + cell.text.length) return cell
            start += cell.text.length + 1
        }
        return null
    }

    private fun found(row: ReadRow, match: MatchResult, date: LocalDate?, kind: ReadKind): Found? {
        date ?: return null
        val cell = cellOf(row, match.range)
        val doubt = (cell?.confidence ?: row.confidence) < ReadingLayout.CONFIDENCE_FLOOR
        return Found(match.range.first, date, label(row.text.substring(0, match.range.first), kind), Evidence(row.page, match.value, cell?.box, doubt))
    }

    private fun dates(row: ReadRow, kind: ReadKind): List<Found> {
        val text = row.text
        val n = numeric.findAll(text).mapNotNull { m ->
            val (d, _, mo, y) = m.destructured
            val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
            found(row, m, runCatching { LocalDate.of(year, mo.toInt(), d.toInt()) }.getOrNull(), kind)
        }
        val w = written.findAll(text).mapNotNull { m ->
            val (d, mo, y) = m.destructured
            val day = if (d.equals("1er", ignoreCase = true)) 1 else d.toInt()
            found(row, m, runCatching { LocalDate.of(y.toInt(), month(mo), day) }.getOrNull(), kind)
        }
        return (n + w).sortedBy { it.at }.toList()
    }

    /**
     * [today] borne les dates : aucune date future n'est proposée. D'abord la première date portant le libellé du type
     * (prélèvement, prescription ; les deux pour [ReadKind.OTHER]) ; sinon la plus récente sans libellé, « à vérifier » ;
     * en dernier recours la plus récente date d'édition, « à vérifier ». Une date de naissance n'est jamais proposée.
     */
    fun date(rows: List<ReadRow>, kind: ReadKind, today: LocalDate): Proposed<String>? {
        val all = rows.flatMap { dates(it, kind) }.filter { !it.date.isAfter(today) && it.label != Label.BIRTH }
        all.firstOrNull { it.label == Label.GOOD }?.let { return Proposed(it.date.toString(), it.evidence) }
        val fallback = all.filter { it.label == Label.NONE }.maxByOrNull { it.date } ?: all.filter { it.label == Label.PRINT }.maxByOrNull { it.date }
        return fallback?.let { Proposed(it.date.toString(), it.evidence.copy(doubt = true)) }
    }

    // ---- Soignant ----

    private const val HEADER_ROWS = 12
    private val doctor = Regex("^(dr|docteur|pr)( |$)")
    private val laboratory = Regex("(^| )laboratoire( |$)")

    private fun evidence(row: ReadRow, doubt: Boolean) = Evidence(row.page, row.text, row.cells.singleOrNull()?.box, doubt)

    /**
     * [known] : noms du répertoire du profil. Pour un bilan, le laboratoire ; pour une ordonnance, le prescripteur.
     * Un nom du répertoire retrouvé dans l'en-tête est rendu tel qu'écrit dans le répertoire ; sinon la rangée est rendue telle que lue.
     */
    fun practitioner(rows: List<ReadRow>, kind: ReadKind, known: List<String>): Proposed<String>? {
        val names = known.map { it to Directory.key(it) }.filter { it.second.length >= 3 }
        for (row in rows.take(HEADER_ROWS)) {
            val k = " ${Vocabulary.key(row.text)} "
            names.filter { k.contains(" ${it.second} ") }.maxByOrNull { it.second.length }?.let { return Proposed(it.first, evidence(row, false)) }
        }
        val patterns = when (kind) {
            ReadKind.PRESCRIPTION -> listOf(doctor)
            ReadKind.LAB -> listOf(laboratory)
            ReadKind.OTHER -> listOf(doctor, laboratory)
        }
        for (p in patterns) rows.firstOrNull { p.containsMatchIn(Vocabulary.key(it.text)) }?.let {
            return Proposed(it.text.trim(), evidence(it, it.confidence < ReadingLayout.CONFIDENCE_FLOOR))
        }
        return null
    }
}
