package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlin.math.abs

/** Rectangle sur la page, en fractions de sa largeur et de sa hauteur (0.0 à 1.0), origine en haut à gauche. */
@Serializable data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val middle: Double get() = (top + bottom) / 2
    val height: Double get() = bottom - top
}

/** Un segment de texte lu par l'OCR : un mot, une cellule ou une ligne entière. [page] commence à 1. */
@Serializable data class ReadLine(val page: Int, val text: String, val box: Box, val confidence: Double)

@Serializable data class ReadDocument(val pages: Int, val lines: List<ReadLine>)

/** Une rangée visuelle : les segments de même hauteur, de gauche à droite. */
data class ReadRow(val page: Int, val cells: List<ReadLine>) {
    val text: String get() = cells.joinToString(" ") { it.text }
    val confidence: Double get() = cells.minOf { it.confidence }
}

/** D'où vient une proposition. [doubt] = « à vérifier ». [box] est nul quand l'extrait couvre plusieurs segments. */
data class Evidence(val page: Int, val quote: String, val box: Box?, val doubt: Boolean = false)

data class Proposed<T>(val value: T, val evidence: Evidence)

enum class ReadKind { LAB, PRESCRIPTION, OTHER }

/** La fiche proposée à partir d'un document lu ; chaque champ porte son extrait. Les compteurs ne participent pas à l'égalité. */
data class DocumentProposal(
    val kind: ReadKind,
    val date: Proposed<String>? = null,            // AAAA-MM-JJ
    val practitioner: Proposed<String>? = null,
    val results: List<Proposed<ResultInput>> = emptyList(),
    val lines: List<Proposed<PrescriptionLine>> = emptyList(),
    val unread: List<ReadRow> = emptyList(),       // rangées du corps que les règles n'ont pas rangées
) {
    private val evidences: List<Evidence> get() = listOfNotNull(date?.evidence, practitioner?.evidence) + results.map { it.evidence } + lines.map { it.evidence }
    /** Date, soignant, résultats et lignes présents. */
    val proposedCount: Int get() = evidences.size
    /** Ceux qui sont « à vérifier ». */
    val doubtCount: Int get() = evidences.count { it.doubt }
}

object ReadingLayout {
    /** Sous ce score, le champ est « à vérifier ». */
    const val CONFIDENCE_FLOOR = 0.90
    /** Écart vertical toléré entre un segment et son voisin de gauche, en fraction de la hauteur du segment. */
    private const val ROW_TOLERANCE = 0.75

    /**
     * Regroupe les segments en rangées visuelles, page par page, de haut en bas. Chaque segment, pris de gauche à droite,
     * rejoint la rangée dont le dernier segment placé a un milieu proche du sien : comparer au voisin de gauche, et non
     * à la moyenne de la rangée, fait tenir la pente d'une page de travers.
     */
    fun rows(document: ReadDocument): List<ReadRow> =
        document.lines.groupBy { it.page }.toSortedMap().flatMap { (page, lines) ->
            val rows = mutableListOf<MutableList<ReadLine>>()
            for (line in lines.sortedWith(compareBy({ it.box.left }, { it.box.top }))) {
                val gap = { row: List<ReadLine> -> abs(row.last().box.middle - line.box.middle) }
                val row = rows.filter { gap(it) < ROW_TOLERANCE * line.box.height }.minByOrNull(gap)
                if (row != null) row += line else rows += mutableListOf(line)
            }
            rows.sortedBy { it.first().box.middle }.map { ReadRow(page, it) }
        }
}
