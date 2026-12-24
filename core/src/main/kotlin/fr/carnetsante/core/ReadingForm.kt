package fr.carnetsante.core

import java.time.LocalDate

/** La marque d'un champ rempli par la lecture : « Lu » ou « À vérifier ». */
enum class ReadMark { READ, DOUBT }

/** Ce que la personne a fait de la proposition : les doutes levés par « C'est juste ». */
data class ReadReview(val confirmed: Set<String> = emptySet()) {
    fun confirm(evidence: Evidence) = copy(confirmed = confirmed + ReadingForm.key(evidence))
}

/**
 * Marques et phrases d'une fiche remplie depuis un document lu. Tout se calcule depuis la proposition et la saisie en
 * cours : une marque suit la valeur (elle disparaît quand le champ est changé, revient quand il retrouve la valeur lue),
 * et un doute levé par « C'est juste » reste levé, puisque [ReadReview] retient l'extrait et non la valeur.
 */
object ReadingForm {
    /** Ce qui identifie un extrait : page, texte et boîte (pas le doute, qui est ce qu'on lève). */
    fun key(evidence: Evidence): String = "${evidence.page}|${evidence.quote}|${evidence.box}"

    /** La marque d'un champ : null dès que sa valeur n'est plus celle qui a été lue. */
    fun <T> mark(proposed: Proposed<T>?, current: T, review: ReadReview): ReadMark? = when {
        proposed == null || proposed.value != current -> null
        proposed.evidence.doubt && key(proposed.evidence) !in review.confirmed -> ReadMark.DOUBT
        else -> ReadMark.READ
    }

    /** La proposition dont le résultat est égal à [current], ou null pour un résultat changé ou ajouté à la main. */
    fun result(proposal: DocumentProposal, current: ResultInput): Proposed<ResultInput>? = proposal.results.firstOrNull { it.value == current }

    /** La proposition dont la ligne est égale à [current], ou null pour une ligne changée ou ajoutée à la main. */
    fun line(proposal: DocumentProposal, current: PrescriptionLine): Proposed<PrescriptionLine>? = proposal.lines.firstOrNull { it.value == current }

    /** Dose et fréquence vides : « Posologie à compléter ». */
    fun incomplete(line: PrescriptionLine): Boolean = line.dose.isBlank() && line.frequency.isBlank()

    fun kindLine(kind: ReadKind): String = when (kind) {
        ReadKind.LAB -> "Lu comme un bilan"
        ReadKind.PRESCRIPTION -> "Lu comme une ordonnance"
        ReadKind.OTHER -> "Lu comme un autre document"
    }

    /**
     * La ligne de compte de la carte d'en-tête. Un bilan compte ses champs lus (date, laboratoire, résultats) et les
     * [doubts] encore ouverts ; une ordonnance compte ses médicaments et ses lignes [incomplete].
     */
    fun summary(proposal: DocumentProposal, doubts: Int): String = when (proposal.kind) {
        ReadKind.PRESCRIPTION -> {
            val n = proposal.lines.size
            counted(if (n == 1) "1 médicament lu" else "$n médicaments lus", proposal.lines.count { incomplete(it.value) }, "à compléter")
        }
        else -> {
            val n = proposal.proposedCount
            counted(if (n == 1) "1 champ lu" else "$n champs lus", doubts, "à vérifier")
        }
    }

    private fun counted(head: String, count: Int, what: String) = if (count > 0) "$head · $count $what" else head

    /** Noms des champs encore à vérifier, dans l'ordre de la fiche. */
    fun doubts(
        proposal: DocumentProposal, date: String, practitioner: String,
        results: List<ResultInput>, lines: List<PrescriptionLine>, review: ReadReview,
    ): List<String> = buildList {
        if (mark(proposal.date, date, review) == ReadMark.DOUBT) add("Date")
        if (mark(proposal.practitioner, practitioner, review) == ReadMark.DOUBT) add(if (proposal.kind == ReadKind.PRESCRIPTION) "Prescripteur" else "Laboratoire")
        results.forEach { if (mark(result(proposal, it), it, review) == ReadMark.DOUBT) add(it.name) }
        lines.forEach { if (mark(line(proposal, it), it, review) == ReadMark.DOUBT) add(it.medication) }
    }

    /** La phrase du bas de fiche, ou null quand plus rien n'est à vérifier. */
    fun pending(doubts: List<String>): String? = when (doubts.size) {
        0 -> null
        1 -> "Il reste 1 champ à vérifier : ${doubts.single()}"
        else -> "Il reste ${doubts.size} champs à vérifier"
    }

    /** Une rangée non rangée ajoutée comme analyse : son texte pour nom, le reste vide. */
    fun unread(row: ReadRow): ResultInput = ResultInput(row.text)

    /** Nom du PDF classé : type et date lue (AAAA-MM-JJ), sinon [today]. */
    fun fileName(kind: ReadKind, date: String?, today: LocalDate): String {
        val day = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
        val prefix = when (kind) { ReadKind.LAB -> "bilan"; ReadKind.PRESCRIPTION -> "ordonnance"; ReadKind.OTHER -> "document" }
        return "$prefix-$day.pdf"
    }

    /** La première ligne de la carte d'en-tête : le nom du fichier, ou « Photo » pour des photos, et le nombre de pages. */
    fun sourceLine(name: String, pages: Int, photos: Boolean): String =
        "${if (photos) "Photo" else name} · $pages ${if (pages == 1) "page" else "pages"}"
}
