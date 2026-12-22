package fr.carnetsante.core

import java.time.LocalDate

/**
 * « Cartes et papiers » of a profile (mockup rule 39): the carte Vitale, the carte mutuelle, an attestation… kept as
 * encrypted PDFs ([Document] with a [Document.paper] kind and an optional [Document.paperName]) to be shown or sent
 * quickly, to a pharmacy for instance. They stay in the vault and its backup, never in a FHIR, CSV or ZIP export: no
 * record lists them.
 *
 * Two papers of the same kind are told apart by their name (the insurer, the person covered): a named paper shows under
 * its name, its kind written below; an unnamed one shows under its kind, numbered from the second (« Carte mutuelle 2 »),
 * so that no two papers of a profile ever show, or are sent, under the same label (see [titles]).
 */
object Papers {
    const val MAX_LABEL = 60
    /** The labels offered when adding a paper, in this order; any other label may be typed (« Autre… »). */
    fun kinds(animal: Boolean): List<String> =
        if (animal) listOf("Passeport", "Carte d’identification", "Assurance")
        else listOf("Carte Vitale", "Carte mutuelle", "Attestation de droits", "Pièce d’identité")

    /** The papers of [profileId]: the offered kinds first, in their order, then the others by label, then by date added. */
    fun list(state: Snapshot, profileId: String): List<Document> {
        val animal = state.isAnimal(profileId)
        val order = kinds(animal).map { Vocabulary.key(it) }
        return state.documents.filter { it.profileId == profileId && it.paper.isNotEmpty() }.sortedWith(
            compareBy<Document> { d -> order.indexOf(Vocabulary.key(kindOf(d.paper, animal) ?: d.paper)).let { if (it < 0) order.size else it } }
                .thenBy { Vocabulary.key(it.paper) }.thenBy { it.added }.thenBy { it.id }
        )
    }

    /**
     * The offered kind [label] is, or begins with (« Carte mutuelle MGEN » typed as « Autre… » before papers had a name is a
     * carte mutuelle); null for another paper. Gives the badge of a paper and its place in the list.
     */
    fun kindOf(label: String, animal: Boolean): String? {
        val key = Vocabulary.key(label)
        return kinds(animal).firstOrNull { k -> Vocabulary.key(k).let { key == it || key.startsWith("$it ") } }
    }

    /**
     * An old label split into an offered kind and a name, for the edit sheet: « Carte mutuelle MGEN » → « Carte mutuelle » and
     * « MGEN ». A label that is exactly a kind, or none, keeps no name.
     */
    fun split(label: String, animal: Boolean): Pair<String, String> {
        val kind = kindOf(label, animal) ?: return label.trim() to ""
        if (Vocabulary.key(label) == Vocabulary.key(kind)) return kind to ""
        // The shortest start of the label that reads as the kind (spaces or accents may differ): the rest is the name.
        val text = label.trim()
        val end = (1..text.length).firstOrNull { Vocabulary.key(text.take(it)) == Vocabulary.key(kind) } ?: return text to ""
        val rest = text.drop(end).trimStart { !it.isLetterOrDigit() }.trim()
        return if (rest.isEmpty()) kind to "" else kind to rest
    }

    /** Whether [kind] is said in the feminine (« ajoutée le ») : every offered kind but the passport; another paper is « un papier ». */
    fun feminine(kind: String): Boolean {
        val k = kindOf(kind, false) ?: kindOf(kind, true) ?: return false
        return Vocabulary.key(k) != Vocabulary.key("Passeport")
    }

    /** Whether the papers of [profileId] already hold one of kind [kind]: then adding another asks for its name. */
    fun hasKind(state: Snapshot, profileId: String, kind: String): Boolean =
        Vocabulary.key(kind).let { k ->
            val animal = state.isAnimal(profileId)
            k.isNotEmpty() && state.documents.any { it.profileId == profileId && it.paper.isNotEmpty() && Vocabulary.key(kindOf(it.paper, animal) ?: it.paper) == k }
        }

    /**
     * The label each of [papers] (one profile's, in the order of [list]) shows under, by id: its name, or else its kind; a label
     * already taken gets the next free number (« Carte mutuelle 2 »), so that two papers never read the same.
     */
    fun titles(papers: List<Document>): Map<String, String> {
        val taken = mutableSetOf<String>()
        return papers.associate { p ->
            val base = p.paperName.trim().ifEmpty { p.paper.trim() }
            var title = base
            var n = 2
            while (!taken.add(Vocabulary.key(title))) title = "$base ${n++}"
            p.id to title
        }
    }

    /** The label [paper] shows under among the papers of its profile (see [titles]). */
    fun title(state: Snapshot, paper: Document): String =
        titles(list(state, paper.profileId))[paper.id] ?: paper.paperName.trim().ifEmpty { paper.paper }

    /** The line written under a paper's label: its kind when it shows under its own name, else nothing. */
    fun kindLine(paper: Document, title: String): String? =
        paper.paper.takeIf { paper.paperName.isNotBlank() && Vocabulary.key(title) != Vocabulary.key(it) }

    /**
     * The line of the profile menu when the profile has [paper] alone (board MenuProfilPartage, rule 39): « Envoyer la carte
     * mutuelle », « Envoyer le passeport », « Envoyer l’attestation de droits », its name after the kind when it has one
     * (« Envoyer la carte mutuelle MGEN »). Another paper is named as typed, its name after it: « Envoyer « Ordonnance de lunettes Lou » ».
     */
    fun sendLine(paper: Document, title: String): String {
        val full = kindLine(paper, title)?.let { "$it $title" } ?: title
        val kind = kindOf(paper.paper, false) ?: kindOf(paper.paper, true) ?: return "Envoyer « $full »"
        val text = full.replaceFirstChar { it.lowercase() }
        val article = if (kind.first().lowercaseChar() in "aàâeéèêiîoôuûy") "l’" else if (feminine(kind)) "la " else "le "
        return "Envoyer $article$text"
    }

    /** Whether [paper] has a « valable jusqu'au » day before [today]. */
    fun expired(paper: Document, today: LocalDate): Boolean =
        paper.validUntil.length == 10 && runCatching { LocalDate.parse(paper.validUntil).isBefore(today) }.getOrDefault(false)

    /**
     * The file name each of [papers] (one profile's, in the order of [list]) is sent under, by id: from its label (see [titles]),
     * then numbered when two still meet (« MGEN » and « Carte mutuelle MGEN » both give « Carte mutuelle MGEN »), so that no
     * two files of one sending share a name.
     */
    fun fileNames(papers: List<Document>, profile: Profile?): Map<String, String> {
        val titles = titles(papers)
        val taken = mutableSetOf<String>()
        return papers.associate { p ->
            val base = fileName(p, profile, titles.getValue(p.id)).removeSuffix(".pdf")
            var name = base
            var n = 2
            while (!taken.add(Vocabulary.key(name))) name = "$base ${n++}"
            p.id to "$name.pdf"
        }
    }

    /** The file name [paper] is sent under among the papers of its profile (see [fileNames]). */
    fun fileName(state: Snapshot, paper: Document): String {
        val profile = state.profiles.find { it.id == paper.profileId }
        return fileNames(list(state, paper.profileId), profile)[paper.id] ?: fileName(paper, profile)
    }

    /**
     * The file name a paper is sent under: « Carte Vitale – Camille Martin.pdf », « Carte mutuelle MGEN – Camille Martin.pdf »
     * for a named one (the kind first, unless the name already begins with it), « Carte mutuelle 2 – Camille Martin.pdf » for an
     * unnamed second. [title] is its label (see [titles]). Characters a file name cannot hold become spaces; the name stays
     * under 120 characters.
     */
    fun fileName(paper: Document, profile: Profile?, title: String = paper.paperName.trim().ifEmpty { paper.paper }): String {
        val label = when {
            paper.paperName.isBlank() -> title
            Vocabulary.key(title).let { t -> Vocabulary.key(paper.paper).let { k -> k.isEmpty() || t == k || t.startsWith("$k ") } } -> title
            else -> "${paper.paper.trim()} $title"
        }
        val base = listOfNotNull(label.ifBlank { null }, profile?.name?.ifBlank { null }).joinToString(" – ").ifBlank { "Document" }
        val clean = base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(120).trim()
        return "${clean.ifEmpty { "Document" }}.pdf"
    }

    fun validate(state: Snapshot) {
        state.documents.forEach { d ->
            require(d.paper.length <= MAX_LABEL && (d.paper.isEmpty() || d.paper.isNotBlank())) { "Nom de papier invalide." }
            require(d.paperName.length <= MAX_LABEL && (d.paperName.isEmpty() || d.paperName.isNotBlank())) { "Nom de carte invalide." }
            require(d.paper.isNotEmpty() || d.paperName.isEmpty()) { "Seul un papier du profil porte un nom de carte." }
            require(d.added.isEmpty() || (d.added.length == 10 && validDate(d.added))) { "Date d'ajout invalide." }
            require(d.validUntil.isEmpty() || (d.validUntil.length == 10 && validDate(d.validUntil))) { "Date de validité invalide." }
            require(d.paper.isNotEmpty() || d.validUntil.isEmpty()) { "Seul un papier du profil a une date de validité." }
        }
        // A paper is never a record's attachment too: an attachment leaves in the exports, a paper never does.
        val papers = state.documents.filter { it.paper.isNotEmpty() }.map { it.id }.toSet()
        require(state.entries.none { e -> e.attachmentIds.any { it in papers } }) { "Un papier du profil ne peut pas être joint à un élément." }
    }
}

/**
 * Makes [document] (new, or a paper already stored: never a record's attachment) a paper of its profile of kind [label],
 * named [name] (empty: none, see [Papers.titles]), valid until [validUntil] (an ISO date or empty); [added] is the day, kept
 * when it already was a paper.
 */
fun Snapshot.putPaper(document: Document, label: String, validUntil: String, added: String, name: String = ""): Snapshot {
    val kind = label.trim()
    val own = name.trim()
    require(kind.isNotEmpty()) { "Donnez un nom au papier." }
    require(kind.length <= Papers.MAX_LABEL) { "Nom trop long (${Papers.MAX_LABEL} caractères au plus)." }
    require(own.length <= Papers.MAX_LABEL) { "Nom trop long (${Papers.MAX_LABEL} caractères au plus)." }
    require(profiles.any { it.id == document.profileId }) { "Profil introuvable." }
    val prior = documents.find { it.id == document.id }
    // A name that only repeats the kind says nothing more.
    val paperName = own.takeUnless { Vocabulary.key(it) == Vocabulary.key(kind) }.orEmpty()
    val paper = (prior ?: document).copy(paper = kind, paperName = paperName, validUntil = validUntil.trim(), added = prior?.added?.ifEmpty { null } ?: added)
    return copy(documents = documents.filterNot { it.id == document.id } + paper).validate()
}

/** Removes the paper [documentId] and its document (no record holds a paper, see [Papers.validate]). */
fun Snapshot.removePaper(documentId: String): Snapshot {
    if (documents.none { it.id == documentId && it.paper.isNotEmpty() }) return this
    return copy(documents = documents.filterNot { it.id == documentId }).validate()
}
