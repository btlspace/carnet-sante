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
    // [PrescriptionReading] a ses propres motifs de date, plus simples : il ne lit pas la date, il repère seulement une rangée d'en-tête.

    private val numeric = Regex("(?<![\\d/.-])(\\d{1,2})([/.-])(\\d{1,2})\\2(\\d{4}|\\d{2})(?![.\\-/]?\\d)")
    private val written = Regex(
        "(?<![\\d\\p{L}])(1er|\\d{1,2})\\s+(janvier|janv|jan|février|fevrier|févr|fevr|fév|fev|mars|mar|avril|avr|mai|juin|juillet|juil|août|aout|septembre|sept|sep|octobre|oct|novembre|nov|décembre|decembre|déc|dec)\\.?\\s+(\\d{4})(?!\\d)",
        setOf(RegexOption.IGNORE_CASE),
    )
    private fun month(name: String): Int = Vocabulary.key(name).let { k ->
        listOf("jan", "fe", "mar", "av", "mai", "juin", "juil", "ao", "se", "oc", "no", "de").indexOfFirst { k.startsWith(it) } + 1
    }

    /*
     * Libellé d'une date : le texte qui la précède sur toute sa rangée (segments joints par des espaces), depuis la date
     * précédente. Le dernier mot repère explicite de ce texte décide ; un lieu entre le libellé et la date
     * (« Née à L'Isle-sur-la-Sorgue, le ») n'y change rien. « Date de naissance » finit sur « naissance » : naissance.
     */
    private val birthWords = setOf("ne", "nee", "naissance", "naiss", "ddn")   // « Né(e) » donne « ne e » : « ne » suffit
    private val printWords = setOf("edite", "imprime", "valide", "edition", "impression")
    private val labWordsForDate = setOf("preleve", "prelevement")
    private val prescriptionWordsForDate = setOf("fait", "date")
    private val labelWords = birthWords + printWords + labWordsForDate + prescriptionWordsForDate
    // Libellé faible, seulement sans mot repère explicite : « Le 12/11 », « Paris, le 12/11 ».
    private val finalLe = Regex("(^|,)\\s*le\\s*$", RegexOption.IGNORE_CASE)

    private enum class Label { GOOD, NONE, PRINT, BIRTH }
    private class Found(val at: Int, val date: LocalDate, val label: Label, val evidence: Evidence)

    /** Une mention de naissance n'est jamais levée : « Né à Lyon » | « Paris, le … » reste une date de naissance. */
    private fun label(before: String, kind: ReadKind): Label {
        val lab = kind != ReadKind.PRESCRIPTION; val rx = kind != ReadKind.LAB
        return when (Vocabulary.key(before).split(' ').lastOrNull { it in labelWords }) {
            in birthWords -> Label.BIRTH
            in printWords -> Label.PRINT
            in labWordsForDate -> if (lab) Label.GOOD else Label.NONE
            in prescriptionWordsForDate -> if (rx) Label.GOOD else Label.NONE
            else -> if (rx && finalLe.containsMatchIn(before.trimEnd())) Label.GOOD else Label.NONE
        }
    }

    /**
     * La rangée finit sur un mot de naissance (« le » et le « e » de « Né(e) » finaux ignorés) : sa date est sur la
     * rangée suivante. Seule la première date de celle-ci, sans libellé à elle, devient une date de naissance.
     */
    private fun endsOnBirth(row: ReadRow): Boolean =
        Vocabulary.key(row.text).split(' ').filter { it.isNotEmpty() }.dropLastWhile { it == "le" || it == "e" }.lastOrNull() in birthWords

    /** Début de chaque segment dans le texte de la rangée. */
    private fun starts(row: ReadRow): List<Int> = row.cells.runningFold(0) { at, c -> at + c.text.length + 1 }.dropLast(1)

    /** Le segment qui contient tout l'intervalle [range] du texte de la rangée, ou nul s'il en couvre plusieurs. */
    private fun cellOf(row: ReadRow, range: IntRange): Int? =
        starts(row).withIndex().firstOrNull { (i, at) -> range.first >= at && range.last < at + row.cells[i].text.length }?.index

    private fun dates(row: ReadRow, kind: ReadKind): List<Found> {
        val text = row.text
        val n = numeric.findAll(text).mapNotNull { m ->
            val (d, _, mo, y) = m.destructured
            val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
            runCatching { LocalDate.of(year, mo.toInt(), d.toInt()) }.getOrNull()?.let { m to it }
        }
        val w = written.findAll(text).mapNotNull { m ->
            val (d, mo, y) = m.destructured
            val day = if (d.equals("1er", ignoreCase = true)) 1 else d.toInt()
            runCatching { LocalDate.of(y.toInt(), month(mo), day) }.getOrNull()?.let { m to it }
        }
        var after = 0
        return (n + w).sortedBy { it.first.range.first }.map { (m, date) ->
            val cell = cellOf(row, m.range)?.let { row.cells[it] }
            val doubt = (cell?.confidence ?: row.confidence) < ReadingLayout.CONFIDENCE_FLOOR
            Found(m.range.first, date, label(text.substring(after, m.range.first), kind), Evidence(row.page, m.value, cell?.box, doubt)).also { after = m.range.last + 1 }
        }.toList()
    }

    /**
     * [today] borne les dates : aucune date future n'est proposée. D'abord la première date portant le libellé du type
     * (prélèvement, prescription ; les deux pour [ReadKind.OTHER]) ; sinon la plus récente sans libellé, « à vérifier » ;
     * en dernier recours la plus récente date d'édition, « à vérifier ». Une date de naissance n'est jamais proposée.
     */
    fun date(rows: List<ReadRow>, kind: ReadKind, today: LocalDate): Proposed<String>? {
        val all = rows.withIndex().flatMap { (i, row) ->
            val found = dates(row, kind)
            // « Date de naissance », « Née le », « DDN : » seuls en fin de rangée, la date en tête de la rangée suivante.
            val birthAbove = i > 0 && endsOnBirth(rows[i - 1]) && dates(rows[i - 1], kind).isEmpty()
            if (birthAbove && found.firstOrNull()?.label == Label.NONE) listOf(found.first().let { Found(it.at, it.date, Label.BIRTH, it.evidence) }) + found.drop(1) else found
        }.filter { !it.date.isAfter(today) && it.label != Label.BIRTH }
        all.firstOrNull { it.label == Label.GOOD }?.let { return Proposed(it.date.toString(), it.evidence) }
        val fallback = all.filter { it.label == Label.NONE }.maxByOrNull { it.date } ?: all.filter { it.label == Label.PRINT }.maxByOrNull { it.date }
        return fallback?.let { Proposed(it.date.toString(), it.evidence.copy(doubt = true)) }
    }

    // ---- Soignant ----

    /** Rangées lues comme en-tête, ici pour le soignant, et dans [PrescriptionReading] pour la fin de l'en-tête. */
    internal const val HEADER_ROWS = 12
    private val doctor = Regex("^(dr|docteur|pr)( |$)")
    private val laboratory = Regex("(^| )laboratoire( |$)")

    private fun evidence(row: ReadRow, doubt: Boolean) = Evidence(row.page, row.text, row.cells.singleOrNull()?.box, doubt)
    private fun evidence(row: ReadRow, cell: ReadLine) = Evidence(row.page, cell.text, cell.box, cell.confidence < ReadingLayout.CONFIDENCE_FLOOR)

    // Sur une rangée de plusieurs segments (en-tête sur deux colonnes), le segment qui porte à lui seul le nom.
    private val doctorCell = Regex("^(dr|docteur|pr) [a-z]")
    private val laboratoryCell = Regex("(^| )laboratoire [a-z]|[a-z] laboratoire( |$)")
    /** Dans un bilan, le prescripteur ou un médecin nommé n'est jamais le laboratoire (clés). */
    private val prescriber = Regex("(^| )(prescripteur|prescrit par|prescrite par|demande par|demandee par)( |$)")
    private val doctorWord = Regex("(^| )(dr|docteur|pr)( |$)")

    /**
     * [known] : noms du répertoire du profil. Pour un bilan, le laboratoire ; pour une ordonnance, le prescripteur.
     * Un nom du répertoire retrouvé dans l'en-tête est rendu tel qu'écrit dans le répertoire ; sinon la rangée est rendue telle que lue.
     * Un nom du répertoire retrouvé n'est jamais « à vérifier » (même sous le plancher de confiance) : il ne vient pas de
     * l'OCR mais d'une fiche déjà saisie, et sa clé entière, mots complets, doit se lire dans l'en-tête.
     * Le rôle d'abord : pour un bilan, une rangée ou un segment du prescripteur (« Prescripteur : », « Demandé par »)
     * ou d'un médecin ne fournit ni nom du répertoire ni laboratoire.
     */
    fun practitioner(rows: List<ReadRow>, kind: ReadKind, known: List<String>): Proposed<String>? {
        val names = known.map { it to Directory.key(it) }.filter { it.second.length >= 3 }
        fun role(text: String) = kind != ReadKind.LAB || Vocabulary.key(text).let { k -> !prescriber.containsMatchIn(k) && !doctorWord.containsMatchIn(k) }
        fun found(text: String) = if (!role(text)) null else " ${Vocabulary.key(text)} ".let { k -> names.filter { k.contains(" ${it.second} ") }.maxByOrNull { it.second.length } }
        for (row in rows.take(HEADER_ROWS)) {
            if (row.cells.size > 1) row.cells.firstNotNullOfOrNull { c -> found(c.text)?.let { c to it } }?.let { (c, n) -> return Proposed(n.first, evidence(row, c).copy(doubt = false)) }
            found(row.text)?.let { return Proposed(it.first, evidence(row, false)) }
        }
        val patterns = when (kind) {
            ReadKind.PRESCRIPTION -> listOf(doctor to doctorCell)
            ReadKind.LAB -> listOf(laboratory to laboratoryCell)
            ReadKind.OTHER -> listOf(doctor to doctorCell, laboratory to laboratoryCell)
        }
        for ((p, inCell) in patterns) for (row in rows) {
            // Un segment complet (titre et nom) l'emporte ; sinon la rangée entière, si elle commence par le titre.
            if (row.cells.size > 1) row.cells.firstOrNull { role(it.text) && inCell.containsMatchIn(Vocabulary.key(it.text)) }?.let { return Proposed(it.text.trim(), evidence(row, it)) }
            if (role(row.text) && p.containsMatchIn(Vocabulary.key(row.text))) return Proposed(row.text.trim(), evidence(row, row.confidence < ReadingLayout.CONFIDENCE_FLOOR))
        }
        return null
    }
}
