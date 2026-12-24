package fr.carnetsante.core

/**
 * Lignes d'une ordonnance : nom du médicament et son dosage, puis la posologie lue par [PosologyReading]. Le nom vient
 * de la liste des médicaments (ou du répertoire du profil) ; le dosage et la posologie sont le texte lu, jamais calculés.
 */
object PrescriptionReading {
    data class Read(val lines: List<Proposed<PrescriptionLine>>, val unread: List<ReadRow>)

    private const val HEADER_ROWS = 12
    /** Rangées de posologie lues après la rangée du nom. */
    private const val POSOLOGY_ROWS = 3

    /** Puce ou numéro en tête de ligne : « - », « • », « 1) », « 1. », « 1/ ». */
    private val bullet = Regex("^\\s*(?:[-•*–]\\s*|\\d{1,2}[).\\/]\\s*(?=\\p{L}))")
    /** Dosage : « 1000 mg », « 75 µg », « 500 mg/5 mL ». Le nombre est gardé tel que lu, l'unité est écrite d'une seule façon. */
    private val strength = Regex(
        "(?<![\\p{L}\\d.,])(\\d+(?:[.,]\\d+)?)\\s?(mg|g|[µμ]g|mcg|ml|ui|%)(?:\\s?/\\s?(\\d+(?:[.,]\\d+)?)\\s?(ml))?(?![\\p{L}\\d])",
        RegexOption.IGNORE_CASE,
    )
    private val units = mapOf("mg" to "mg", "g" to "g", "µg" to "µg", "μg" to "µg", "mcg" to "mcg", "ml" to "mL", "ui" to "UI", "%" to "%")
    /** Forme galénique ou « : » après le nom et le dosage : ni nom, ni posologie. */
    private val form = Regex(
        "^\\s*(?::|(?:cpr?|comprim[ée]s?|g[ée]l(?:ules?)?|sachets?|s[ée]c(?:able)?|pellicul[ée]e?s?|lp|sol\\.?\\s?buv|bo[iî]tes?\\s+de\\s+\\d+)\\.?(?![\\p{L}\\d]))",
        RegexOption.IGNORE_CASE,
    )

    private val numericDate = Regex("(?<!\\d)\\d{1,2}[/.-]\\d{1,2}[/.-](?:\\d{4}|\\d{2})(?!\\d)")
    private val writtenDate = Regex("(?<![a-z0-9])(?:1er|\\d{1,2}) (?:janv?|janvier|fev|fevr|fevrier|mars?|avr|avril|mai|juin|juil|juillet|aout|sept?|septembre|oct|octobre|nov|novembre|dec|decembre) \\d{4}(?![0-9])")
    /** Repères d'en-tête, sur la clé de la rangée. */
    private val header = Regex("(?:^| )(?:ordonnance|rpps)(?: |$)|(?:^| )nee? le(?: |$)|^(?:m|mme|enfant) [a-z]")
    /** Repères de fin d'ordonnance, sur la clé de la rangée. */
    private val footer = Regex("(?:^| )(?:signature|rpps|membre d une association|en cas d urgence)(?: |$)")

    private fun isHeader(row: ReadRow) = Vocabulary.key(row.text).let { header.containsMatchIn(it) || writtenDate.containsMatchIn(it) } || numericDate.containsMatchIn(row.text)
    private fun isFooter(row: ReadRow) = footer.containsMatchIn(Vocabulary.key(row.text))

    /** Le début d'une ligne de médicament : le nom proposé, le reste de la rangée et si le nom est « à vérifier ». */
    private class Start(val medication: String, val rest: String, val doubt: Boolean)

    /** [known] : noms de médicaments du répertoire du profil. */
    fun read(rows: List<ReadRow>, known: List<String>): Read {
        val body = rows.drop(headerEnd(rows, known))
        val lines = mutableListOf<Proposed<PrescriptionLine>>(); val unread = mutableListOf<ReadRow>()
        var afterFooter = false
        var i = 0
        while (i < body.size) {
            val row = body[i]
            if (isFooter(row)) { afterFooter = true; i++; continue }
            val start = start(row, known, unknownAllowed = !afterFooter)
            if (start == null) { if (!afterFooter) unread += row; i++; continue }
            val used = mutableListOf(row)
            var next = i + 1
            while (next < body.size && used.size <= POSOLOGY_ROWS) {
                val candidate = body[next]
                if (isFooter(candidate) || start(candidate, known, unknownAllowed = !afterFooter) != null) break
                used += candidate; next++
            }
            val posology = PosologyReading.parse((listOf(start.rest) + used.drop(1).map { it.text }).joinToString(" "))
            val doubt = start.doubt || used.any { it.confidence < ReadingLayout.CONFIDENCE_FLOOR }
            val value = PrescriptionLine(start.medication, posology.dose, posology.frequency, posology.duration, posology.renewals, posology.rest)
            lines += Proposed(value, Evidence(row.page, used.joinToString(" ") { it.text }, boxOf(row), doubt))
            i = next
        }
        return Read(lines, unread)
    }

    /**
     * Indice de la première rangée du corps : après la dernière rangée d'en-tête parmi les [HEADER_ROWS] premières.
     * Un en-tête ne suit jamais un médicament ni une rangée de fin : le « RPPS » du pied d'une ordonnance courte
     * ne fait pas disparaître ses lignes.
     */
    private fun headerEnd(rows: List<ReadRow>, known: List<String>): Int {
        var end = 0
        for ((i, row) in rows.take(HEADER_ROWS).withIndex()) {
            when {
                isHeader(row) -> end = i + 1
                isFooter(row) || start(row, known, unknownAllowed = false) != null -> break
            }
        }
        return end
    }

    private fun start(row: ReadRow, known: List<String>, unknownAllowed: Boolean): Start? {
        val text = row.text.replace(bullet, "").trim()
        val match = MedicationNames.atStart(text, known)
        if (match != null) {
            var rest = text.substring(afterWords(text, match.words))
            val dose = strength.find(rest)?.takeIf { rest.substring(0, it.range.first).isBlank() }
            var name = match.name
            if (dose != null) {
                val read = strengthOf(dose)
                if (!squash(name).contains(squash(read))) name = "$name $read"
                rest = rest.substring(dose.range.last + 1)
            }
            return Start(name, stripForms(rest), !match.exact)
        }
        if (!unknownAllowed) return null
        // Médicament inconnu : du texte sans chiffre, puis un dosage.
        val dose = strength.find(text) ?: return null
        val before = text.substring(0, dose.range.first).trim().trimEnd(':').trim()
        if (before.isEmpty() || !before.first().isLetter() || before.any { it.isDigit() }) return null
        return Start("$before ${strengthOf(dose)}", stripForms(text.substring(dose.range.last + 1)), true)
    }

    /** Position dans [text] juste après ses [words] premiers mots, comptés comme [MedicationNames.atStart] les compte. */
    private fun afterWords(text: String, words: Int): Int {
        var counted = 0
        for (m in Regex("\\S+").findAll(text)) {
            if (Vocabulary.key(m.value).isNotEmpty()) counted++
            if (counted == words) return m.range.last + 1
        }
        return text.length
    }

    private fun strengthOf(m: MatchResult): String {
        val (n, unit, per, perUnit) = m.destructured
        val main = "$n ${units.getValue(unit.lowercase())}"
        return if (per.isEmpty()) main else "$main/$per ${units.getValue(perUnit.lowercase())}"
    }

    /** Pour comparer un dosage au nom du répertoire : sans espace, sans casse, µ et mc confondus. */
    private fun squash(s: String) = s.lowercase().replace(Regex("\\s+"), "").replace('μ', 'µ').replace("mcg", "µg")

    private fun stripForms(rest: String): String {
        var r = rest
        while (true) { val m = form.find(r) ?: return r.trim(); r = r.substring(m.range.last + 1) }
    }

    private fun boxOf(row: ReadRow): Box = row.cells.map { it.box }.reduce { a, b ->
        Box(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }
}
