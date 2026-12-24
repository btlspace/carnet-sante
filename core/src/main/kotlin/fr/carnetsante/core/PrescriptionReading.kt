package fr.carnetsante.core

/**
 * Lignes d'une ordonnance : nom du médicament et son dosage, puis la posologie lue par [PosologyReading]. Le nom vient
 * de la liste des médicaments (ou du répertoire du profil) ; le dosage et la posologie sont le texte lu, jamais calculés.
 */
object PrescriptionReading {
    data class Read(val lines: List<Proposed<PrescriptionLine>>, val unread: List<ReadRow>)

    /** Rangées de posologie lues après la rangée du nom. */
    private const val POSOLOGY_ROWS = 3

    /** Puce ou numéro en tête de ligne : « - », « • », « 1) », « 1. », « 1/ ». */
    private val bullet = Regex("^\\s*(?:[-•*–]\\s*|\\d{1,2}[).\\/]\\s*(?=\\p{L}))")
    /**
     * Dosage : « 1000 mg », « 1 000 mg » (espace, espace insécable ou fine insécable entre les milliers), « 75 µg » (ou « 75 ug »),
     * « 500 mg/5 mL », et les concentrations « 100 mg/mL », « 1 g/L », « 100 000 UI/mL ». Le nombre est gardé tel que lu,
     * l'unité est écrite d'une seule façon.
     */
    private val strength = Regex(
        "(?<![\\p{L}\\d.,])(\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3})+(?![.,]?\\d)|\\d+(?:[.,]\\d+)?)[\\s\\u00A0\\u202F]?(mg|g|[µμu]g|mcg|ml|ui|%)(?:\\s?/\\s?(?:(\\d+(?:[.,]\\d+)?)\\s?)?(ml|l))?(?![\\p{L}\\d])",
        RegexOption.IGNORE_CASE,
    )
    /** Volume seul (« 10 mL ») : une dose à prendre, lue par [PosologyReading], pas un dosage du médicament. */
    private fun isVolume(m: MatchResult) = m.groupValues[2].equals("ml", ignoreCase = true)
    /** Barre juste après un dosage, sans dénominateur lu (« 1000 mg/dose ») : le dosage a pu être mal lu. */
    private val unreadPer = Regex("^\\s?/")
    private val units = mapOf("mg" to "mg", "g" to "g", "µg" to "µg", "μg" to "µg", "ug" to "µg", "mcg" to "mcg", "ml" to "mL", "ui" to "UI", "%" to "%", "l" to "L")
    /** Forme galénique ou « : » après le nom et le dosage : ni nom, ni posologie. */
    private val form = Regex(
        "^\\s*(?::|(?:cpr?|comprim[ée]s?|g[ée]l(?:ules?)?|sachets?|s[ée]c(?:able)?|pellicul[ée]e?s?|sol\\.?\\s?buv|bo[iî]tes?\\s+de\\s+\\d+)\\.?(?![\\p{L}\\d]))",
        RegexOption.IGNORE_CASE,
    )
    /**
     * Mode de libération (« LP », « L.P. », « SR », « libération prolongée », « gastro-résistant ») : il distingue deux
     * médicaments de même nom et de même dosage, il reste donc dans le nom.
     */
    private val release = Regex(
        "^\\s*(l\\.?\\s?[pmi]\\.?|sr|xr|xl|lib[ée]ration\\s+(?:prolong[ée]e|modifi[ée]e|imm[ée]diate|retard[ée]e)|gastro[- ]?r[ée]sistante?s?)(?![\\p{L}\\d])",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Repères de date d'une rangée d'en-tête, sans lecture de la date (celle-ci est lue par [ReadingHeader.date], aux motifs
     * plus complets) : [numericDate] sur le texte lu, [writtenDate] sur la clé (sans accents ni points).
     */
    private val numericDate = Regex("(?<!\\d)\\d{1,2}[/.-]\\d{1,2}[/.-](?:\\d{4}|\\d{2})(?!\\d)")
    private val writtenDate = Regex("(?<![a-z0-9])(?:1er|\\d{1,2}) (?:janv?|janvier|fev|fevr|fevrier|mars?|avr|avril|mai|juin|juil|juillet|aout|sept?|septembre|oct|octobre|nov|novembre|dec|decembre) \\d{4}(?![0-9])")
    /** Repères d'en-tête, sur la clé de la rangée. */
    private val header = Regex("(?:^| )(?:ordonnance|rpps)(?: |$)|(?:^| )nee? le(?: |$)|^(?:m|mme|enfant) [a-z]")
    /** Repères de fin d'ordonnance, sur la clé de la rangée. */
    private val footer = Regex("(?:^| )(?:signature|rpps|membre d une association)(?: |$)")
    /**
     * « En cas d'urgence » ne clôt l'ordonnance que sur une rangée sans nombre avant la formule (chiffre, nombre en
     * lettres, « ½ », vu sur le texte lu car [Vocabulary.key] perd « ½ ») et sans mot de forme ou de prise.
     */
    private val urgency = Regex("(?:^| )en cas d urgence(?: |$)")
    private val urgencyInText = Regex("en\\s+cas\\s+d\\W*urgence", RegexOption.IGNORE_CASE)
    private val numberInText = Regex("[\\d½¼¾⅓⅔]")
    private val numberWord = Regex("(?:^| )(?:un|une|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|demi)(?: |$)")
    private val doseWord = Regex("(?:^| )(?:cpr?|comprimes?|gel|gelules?|sachets?|gouttes?|ampoules?|injections?|suppositoires?|bouffees?|cuilleres?|doses?|prendre|prenez|prise)(?: |$)")
    /** Rythme ou durée sans dose reconnue : une date sur une telle rangée est une date de posologie, pas d'en-tête. */
    private val paceWords = Regex("(?:^| )(?:fois|par jour|par semaine|par mois|matin|midi|soir|pendant|jusqu a|a partir d)(?: |$)")
    /**
     * Texte avant un dosage qui n'est pas un nom de médicament : consigne de posologie (« Prendre 500 mg »,
     * « Ne pas dépasser 3 g », « soit 2 g »).
     */
    private val posologyLead = Regex("^(?:prendre|puis|soit|ne pas|maximum|max|jusqu a[a-z]*|sans depasser|dose|\\d)(?: |$)")
    /**
     * Mots d'outil, de posologie ou d'en-tête : un texte avant un dosage qui en contient un n'est pas un nom de
     * médicament inconnu.
     */
    private val unknownStopWords = setOf(
        "ne", "pas", "jamais", "au", "aux", "a", "de", "du", "des", "le", "la", "les", "un", "une", "sans", "si", "en", "par",
        "pour", "avec", "et", "ou", "puis", "soit", "prendre", "prise", "posologie", "maximum", "maximale", "max", "maxi",
        "depasser", "dose", "besoin", "jusqu", "matin", "midi", "soir", "jour", "jours", "fois", "ald", "charge", "poids",
        "taille", "age", "exoneration",
    )
    /** Rangée administrative d'en-tête : ALD, affection longue durée, prise en charge, exonération, poids, taille, âge. */
    private val administrative = Regex("(?:^| )(?:ald|affection longue duree|prise en charge|exoneration|poids|taille|age)(?: |$)")

    /** Repère d'en-tête par mot ; une date ne fait un en-tête que sur une rangée sans dosage ni posologie. */
    private fun isHeader(row: ReadRow): Boolean {
        val key = Vocabulary.key(row.text)
        if (header.containsMatchIn(key)) return true
        if (!writtenDate.containsMatchIn(key) && !numericDate.containsMatchIn(row.text)) return false
        return strength.find(row.text) == null && !paceWords.containsMatchIn(key) && !PosologyReading.parse(row.text).let { it.dose.isNotEmpty() || it.frequency.isNotEmpty() || it.duration.isNotEmpty() }
    }
    private fun isFooter(row: ReadRow): Boolean {
        val text = row.text.replace(bullet, "")
        val key = Vocabulary.key(text)
        if (footer.containsMatchIn(key)) return true
        if (!urgency.containsMatchIn(key)) return false
        val before = urgencyInText.find(text)?.let { text.substring(0, it.range.first) } ?: text
        return !numberInText.containsMatchIn(before) && !numberWord.containsMatchIn(Vocabulary.key(before)) && !doseWord.containsMatchIn(key)
    }

    /** Le début d'une ligne de médicament : le nom proposé, le reste de la rangée et si le nom ou son dosage sont « à vérifier ». */
    private class Start(val medication: String, val rest: String, val doubt: Boolean)

    /** [known] : noms de médicaments du répertoire du profil. */
    fun read(rows: List<ReadRow>, known: List<String>): Read {
        val body = rows.drop(headerEnd(rows, known))
        val lines = mutableListOf<Proposed<PrescriptionLine>>(); val unread = mutableListOf<ReadRow>()
        // La fin d'ordonnance ne vaut que pour sa page : une page suivante est lue comme la première.
        var afterFooter = false; var page = body.firstOrNull()?.page
        var i = 0
        while (i < body.size) {
            val row = body[i]
            if (row.page != page) { afterFooter = false; page = row.page }
            if (isFooter(row)) { afterFooter = true; i++; continue }
            val start = start(row, known, unknownAllowed = !afterFooter)
            if (start == null) { if (!afterFooter) unread += row; i++; continue }
            val used = mutableListOf(row)
            var next = i + 1
            while (next < body.size && used.size <= POSOLOGY_ROWS) {
                val candidate = body[next]
                if (isFooter(candidate) || start(candidate, known, unknownAllowed = !afterFooter || candidate.page != row.page) != null) break
                used += candidate; next++
            }
            // Une rangée suivante qui porte un dosage sans être un médicament reconnu (« Fer 80 mg », « Ne pas dépasser
            // 3 g ») ne passe pas par la posologie : elle pourrait en effacer ou en inventer la dose. Son texte va dans
            // les consignes et la ligne est « à vérifier ».
            val (aside, posologyRows) = used.drop(1).partition { strength.containsMatchIn(it.text) }
            val posologyText = (listOf(start.rest) + posologyRows.map { it.text }).joinToString(" ")
            val posology = PosologyReading.parse(posologyText)
            // Des chiffres dans la posologie sans dose comprise : un dosage ou une dose mal lus (« 75 µg » lu « 75 pig »).
            val lostDose = posology.dose.isEmpty() && posologyText.any { it.isDigit() }
            val doubt = start.doubt || lostDose || aside.isNotEmpty() || used.any { it.confidence < ReadingLayout.CONFIDENCE_FLOOR }
            val instructions = (listOf(posology.rest) + aside.map { it.text.trim() }).filter { it.isNotBlank() }.joinToString(" ")
            val value = PrescriptionLine(start.medication, posology.dose, posology.frequency, posology.duration, posology.renewals, instructions)
            lines += Proposed(value, Evidence(row.page, used.joinToString(" ") { it.text }, boxOf(row), doubt))
            i = next
        }
        return Read(lines, unread)
    }

    /**
     * Indice de la première rangée du corps : après la dernière rangée d'en-tête parmi les [ReadingHeader.HEADER_ROWS] premières.
     * Une rangée administrative (ALD, prise en charge, poids…) avant le premier médicament est un en-tête, même avec
     * un dosage apparent (« Poids : 3 500 g »), et ne clôt pas la recherche.
     * Un en-tête ne suit jamais un médicament ni une rangée de fin : le « RPPS » du pied d'une ordonnance courte
     * ne fait pas disparaître ses lignes. Une rangée de médicament (connu ou inconnu) ou qui porte un dosage n'est
     * jamais un en-tête et clôt la recherche.
     */
    private fun headerEnd(rows: List<ReadRow>, known: List<String>): Int {
        var end = 0
        for ((i, row) in rows.take(ReadingHeader.HEADER_ROWS).withIndex()) {
            when {
                administrative.containsMatchIn(Vocabulary.key(row.text)) && MedicationNames.atStart(row.text.replace(bullet, "").trim(), known) == null -> end = i + 1
                start(row, known, unknownAllowed = true) != null || strength.containsMatchIn(row.text) -> break
                isHeader(row) -> end = i + 1
                isFooter(row) -> break
            }
        }
        return end
    }

    private fun start(row: ReadRow, known: List<String>, unknownAllowed: Boolean): Start? {
        val text = row.text.replace(bullet, "").trim()
        val match = MedicationNames.atStart(text, known)
        if (match != null) {
            var rest = text.substring(afterWords(text, match.words))
            // « : » et mots de forme peuvent séparer le nom de son dosage (« Levothyrox : 75 µg ») ; le mode de libération est gardé.
            val releases = mutableListOf<String>()
            val after = stripForms(rest, releases)
            // Un volume seul (« Gaviscon : 10 mL ») est la dose, pas le dosage : il reste à la posologie.
            val dose = strength.find(after)?.takeIf { it.range.first == 0 && !isVolume(it) }
            var name = withReleases(match.name, releases)
            var unreadPerAfter = false
            if (dose != null) {
                val read = strengthOf(dose)
                if (!squash(name).contains(squash(read))) name = "$name $read"
                rest = after.substring(dose.range.last + 1)
                unreadPerAfter = unreadPer.containsMatchIn(rest)
            } else rest = after
            // Un chiffre après le nom, ni dosage ni début d'une dose lue (« LEVOTHYROX : 75 pig ») : le dosage a pu être mal lu.
            val unreadStrength = dose == null && after.firstOrNull()?.isDigit() == true && PosologyReading.parse(after).dose.isEmpty()
            val releasesAfter = mutableListOf<String>()
            rest = stripForms(rest, releasesAfter)
            return Start(withReleases(name, releasesAfter), rest, !match.exact || unreadStrength || unreadPerAfter)
        }
        if (!unknownAllowed) return null
        // Médicament inconnu : 1 à 3 mots, le premier commence par une lettre et en compte au moins 4, aucun mot de
        // consigne ou d'en-tête, puis un dosage. Sinon la rangée rejoint la posologie de la ligne précédente.
        val dose = strength.find(text) ?: return null
        val before = text.substring(0, dose.range.first).trim().trimEnd(':').trim()
        val words = Vocabulary.key(before).split(' ').filter { it.isNotEmpty() }
        val first = before.split(Regex("\\s+")).first()
        if (words.size !in 1..3 || !first.first().isLetter() || first.count { it.isLetter() } < 4 || words.any { it in unknownStopWords }) return null
        if (before.any { it.isDigit() } || posologyLead.containsMatchIn(Vocabulary.key(before))) return null
        if (isVolume(dose)) return Start(before, text.substring(dose.range.first).trim(), true)
        val releases = mutableListOf<String>()
        val rest = stripForms(text.substring(dose.range.last + 1), releases)
        return Start(withReleases("$before ${strengthOf(dose)}", releases), rest, true)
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
        return when { perUnit.isEmpty() -> main; per.isEmpty() -> "$main/${units.getValue(perUnit.lowercase())}"; else -> "$main/$per ${units.getValue(perUnit.lowercase())}" }
    }

    /** Pour comparer un dosage au nom du répertoire : sans espace, sans casse, µ et mc confondus. */
    private fun squash(s: String) = s.lowercase().replace(Regex("\\s+"), "").replace('μ', 'µ').replace("mcg", "µg")

    /** Retire « : » et mots de forme en tête de [rest] ; les modes de libération rencontrés vont dans [releases]. */
    private fun stripForms(rest: String, releases: MutableList<String>): String {
        var r = rest
        while (true) {
            val q = release.find(r)
            if (q != null) { releases += q.groupValues[1].trim(); r = r.substring(q.range.last + 1); continue }
            val m = form.find(r) ?: return r.trim(); r = r.substring(m.range.last + 1)
        }
    }

    /** Ajoute au nom les modes de libération lus qu'il ne porte pas déjà ; un sigle (« lp ») est écrit en capitales. */
    private fun withReleases(name: String, releases: List<String>): String = releases.fold(name) { n, q ->
        if (" ${Vocabulary.key(n)} ".contains(" ${Vocabulary.key(q)} ")) n
        else "$n ${if (q.count { it.isLetter() } <= 2) q.uppercase() else q.lowercase()}"
    }

    private fun boxOf(row: ReadRow): Box = row.cells.map { it.box }.reduce { a, b ->
        Box(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }
}
