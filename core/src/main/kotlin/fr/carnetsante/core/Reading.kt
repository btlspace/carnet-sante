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
    /** Pentes essayées pour une page de travers ou une photo inclinée : ± 5 % de la hauteur de page sur la largeur. */
    private val SLOPES = (-20..20).map { it * 0.0025 }
    /** Un segment est bien aligné sur son voisin de gauche quand l'écart vertical reste sous cette part de sa hauteur. */
    private const val TIGHT = 0.3
    /** Une pente n'est retenue que si elle aligne au moins ce nombre de segments de plus que la page droite. */
    private const val SLOPE_GAIN = 2

    /**
     * Regroupe les segments en rangées visuelles, page par page, de haut en bas. Chaque segment, pris de gauche à droite,
     * rejoint la rangée dont le dernier segment placé, à sa gauche et non au-dessus, a un milieu proche du sien : comparer au voisin de gauche, et non
     * à la moyenne de la rangée, fait tenir une pente légère. Une page plus inclinée (photo prise de biais) serait lue
     * avec un décalage d'une rangée : elle est d'abord redressée. La pente retenue est celle qui aligne bien le plus de
     * segments (puis le plus petit écart cumulé), à condition d'en aligner au moins [SLOPE_GAIN] de plus que la page
     * droite : une rencontre isolée ne penche pas la page.
     */
    fun rows(document: ReadDocument): List<ReadRow> =
        document.lines.groupBy { it.page }.toSortedMap().flatMap { (page, lines) ->
            val straight = group(lines, 0.0)
            val tilted = SLOPES.map { group(lines, it) }.minWith(compareBy({ -it.tight }, { it.spread }))
            val best = if (tilted.tight >= straight.tight + SLOPE_GAIN) tilted else straight
            best.rows.sortedBy { it.first().box.middle }.map { ReadRow(page, it) }
        }

    private class Grouping(val rows: List<List<ReadLine>>, val tight: Int, val spread: Double)

    private fun center(line: ReadLine) = (line.box.left + line.box.right) / 2

    /** Deux segments d'une même rangée sont côte à côte : ils se recouvrent sur moins de la moitié du plus étroit. */
    private fun beside(a: ReadLine, b: ReadLine): Boolean =
        minOf(a.box.right, b.box.right) - maxOf(a.box.left, b.box.left) < 0.5 * minOf(a.box.right - a.box.left, b.box.right - b.box.left)

    /** Rangées des segments d'une page pour une pente donnée ; segments bien alignés et somme des écarts des segments réunis. */
    private fun group(lines: List<ReadLine>, slope: Double): Grouping {
        val rows = mutableListOf<MutableList<ReadLine>>()
        var tight = 0; var spread = 0.0
        for (line in lines.sortedWith(compareBy({ it.box.left }, { it.box.top }))) {
            val gap = { row: List<ReadLine> -> abs(row.last().box.middle + slope * (center(line) - center(row.last())) - line.box.middle) }
            val row = rows.filter { gap(it) < ROW_TOLERANCE * line.box.height && beside(it.last(), line) }.minByOrNull(gap)
            if (row == null) { rows += mutableListOf(line); continue }
            val g = gap(row)
            spread += g; if (g < TIGHT * line.box.height) tight++
            row += line
        }
        return Grouping(rows, tight, spread)
    }
}
