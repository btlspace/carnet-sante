package fr.carnetsante.core

import java.time.LocalDate

/**
 * « Cartes et papiers » of a profile (mockup rule 39): the carte Vitale, the carte mutuelle, an attestation… kept as
 * encrypted PDFs ([Document] with a [Document.paper] label) to be shown or sent quickly, to a pharmacy for instance.
 * They stay in the vault and its backup, never in a FHIR, CSV or ZIP export: no record lists them.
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
            compareBy<Document> { d -> order.indexOf(Vocabulary.key(d.paper)).let { if (it < 0) order.size else it } }
                .thenBy { Vocabulary.key(it.paper) }.thenBy { it.added }.thenBy { it.id }
        )
    }

    /** Whether [paper] has a « valable jusqu'au » day before [today]. */
    fun expired(paper: Document, today: LocalDate): Boolean =
        paper.validUntil.length == 10 && runCatching { LocalDate.parse(paper.validUntil).isBefore(today) }.getOrDefault(false)

    /**
     * The file name a paper is sent under: « Carte Vitale – Camille Martin.pdf ». Characters a file name cannot hold
     * become spaces; the name stays under 120 characters.
     */
    fun fileName(paper: Document, profile: Profile?): String {
        val base = listOfNotNull(paper.paper.ifBlank { null }, profile?.name?.ifBlank { null }).joinToString(" – ").ifBlank { "Document" }
        val clean = base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(120).trim()
        return "${clean.ifEmpty { "Document" }}.pdf"
    }

    fun validate(state: Snapshot) {
        state.documents.forEach { d ->
            require(d.paper.length <= MAX_LABEL && (d.paper.isEmpty() || d.paper.isNotBlank())) { "Nom de papier invalide." }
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
 * Makes [document] (new, or a paper already stored: never a record's attachment) a paper of its profile under [label], valid until [validUntil] (an ISO
 * date or empty); [added] is the day, kept when it already was a paper.
 */
fun Snapshot.putPaper(document: Document, label: String, validUntil: String, added: String): Snapshot {
    val name = label.trim()
    require(name.isNotEmpty()) { "Donnez un nom au papier." }
    require(name.length <= Papers.MAX_LABEL) { "Nom trop long (${Papers.MAX_LABEL} caractères au plus)." }
    require(profiles.any { it.id == document.profileId }) { "Profil introuvable." }
    val prior = documents.find { it.id == document.id }
    val paper = (prior ?: document).copy(paper = name, validUntil = validUntil.trim(), added = prior?.added?.ifEmpty { null } ?: added)
    return copy(documents = documents.filterNot { it.id == document.id } + paper).validate()
}

/** Removes the paper [documentId] and its document (no record holds a paper, see [Papers.validate]). */
fun Snapshot.removePaper(documentId: String): Snapshot {
    if (documents.none { it.id == documentId && it.paper.isNotEmpty() }) return this
    return copy(documents = documents.filterNot { it.id == documentId }).validate()
}
