package fr.carnetsante

/** Colours of every PDF the app writes (ARGB), the same as the theme: see rule 36 of the mockup. No Android dependency. */
object PdfStyle {
    const val INK: Int = 0xFF14211D.toInt()
    const val MUTED: Int = 0xFF55635E.toInt()
    const val RULE: Int = 0xFFDCE4E0.toInt()
    const val RULE_STRONG: Int = 0xFFAEBAB5.toInt()
    const val ACCENT: Int = 0xFF0B6B58.toInt()
    const val ACCENT_SOFT: Int = 0xFFEAF1EE.toInt()
    const val WARN: Int = 0xFFB3400E.toInt()
    /** Width of the text area of an A4 page (595 pt wide, margins of 40 pt). */
    const val WIDTH: Float = 515f
    const val FOOTNOTE = "Informations saisies par la personne ou importées dans son carnet. Ce document n'est pas un avis médical."
}

enum class PdfAlign { START, CENTER, END }

/** One column of a [PdfBlock.Table]: its [title], its share of the width ([weight]) and whether its text is set at the end ([end]). */
data class PdfColumn(val title: String, val weight: Float, val end: Boolean = false)

/**
 * What a [PdfBlock.Figure] draws with: points, from the top left corner of the block; [text] is set on its baseline [y],
 * in the document's font.
 */
interface PdfFigure {
    val width: Float
    fun rect(x: Float, y: Float, w: Float, h: Float, color: Int, radius: Float = 0f)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, stroke: Float = 0.5f)
    fun text(text: String, x: Float, y: Float, size: Float = 8f, color: Int = PdfStyle.INK, bold: Boolean = false, align: PdfAlign = PdfAlign.START)
}

/** One element of a laid-out PDF; [fr.carnetsante.storage.Documents.blocksPdf] draws them (rule 36 of the mockup). */
sealed interface PdfBlock {
    /**
     * Top of the first page: the person's [name] in large type, the [lines] of their identity under it, and at the right
     * the kind of [document] and the day it was [issued]. [name] is repeated in the footer of every page.
     */
    data class Header(val document: String, val name: String, val lines: List<String> = emptyList(), val issued: String = "") : PdfBlock
    /** A document title for a PDF without a [Header]. */
    data class Title(val text: String) : PdfBlock
    /** A section title, in the theme's green over a rule; never the last line of a page. */
    data class Heading(val text: String) : PdfBlock
    data class Text(val text: String, val bold: Boolean = false, val muted: Boolean = false) : PdfBlock
    /** A label and its value on one line. */
    data class Row(val label: String, val value: String, val bold: Boolean = false) : PdfBlock
    /**
     * A table with fixed columns: the header is repeated at the top of each page and a row is never cut. The first
     * column is set in semi-bold. [warn] names the cells (row, column) written in the alert colour.
     */
    data class Table(val columns: List<PdfColumn>, val rows: List<List<String>>, val warn: Set<Pair<Int, Int>> = emptySet()) : PdfBlock
    /** A quiet framed remark. */
    data class Note(val text: String) : PdfBlock
    /** A drawing of [height] points over the whole width, never cut between two pages. */
    class Figure(val height: Float, val draw: (PdfFigure) -> Unit) : PdfBlock
    data object Space : PdfBlock
}
