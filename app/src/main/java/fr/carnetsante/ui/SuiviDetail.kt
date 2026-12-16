package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.layout.layout
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** The period of a Suivi detail page (rule 47): a week, a month (30 days) or a year, ending today or [SuiviPeriods.window]'s offset earlier. */
enum class Span(val label: String, val days: Long) { WEEK("Semaine", 7), MONTH("Mois", 30), YEAR("Année", 365) }

/** The days a period covers, both included. */
data class Window(val from: LocalDate, val to: LocalDate) {
    operator fun contains(day: LocalDate?): Boolean = day != null && !day.isBefore(from) && !day.isAfter(to)
    val days: List<LocalDate> get() = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
}

/** Pure arithmetic of the periods, testable without a view. */
object SuiviPeriods {
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
    private val weekDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)

    /** The [span] ending [offset] periods before [today] (0: the one that ends today). */
    fun window(span: Span, offset: Int, today: LocalDate): Window {
        val to = today.minusDays(span.days * offset)
        return Window(to.minusDays(span.days - 1), to)
    }

    /** « Du 3 nov. au 2 déc. », « Du jeu. 26 nov. au mer. 2 déc. » for a week. */
    fun label(span: Span, window: Window): String {
        val f = if (span == Span.WEEK) weekDay else dayMonth
        return "Du ${dot(window.from.format(f))} au ${dot(window.to.format(f))}"
    }

    /** The French short months and days end with a dot only when cut (« nov. », « mai »): the formatter gives them already. */
    private fun dot(text: String) = if (text.startsWith("1 ")) "1er " + text.removePrefix("1 ") else text

    /** The Mondays of the weeks that meet [window], for a chart by week. */
    fun weeks(window: Window): List<LocalDate> {
        val first = window.from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return generateSequence(first) { it.plusWeeks(1) }.takeWhile { !it.isAfter(window.to) }.toList()
    }

    /** One letter word of a day for a week chart: « jeu. », or « auj. » for today. */
    fun shortDay(day: LocalDate, today: LocalDate): String =
        if (day == today) "auj." else day.format(DateTimeFormatter.ofPattern("EEE", Locale.FRENCH))
}

/**
 * The period picker of a Suivi detail page (mockup boards Suivi*): Semaine, Mois, Année, then the arrows and the days
 * covered. The right arrow stops at the period that ends today.
 */
@Composable fun PeriodPicker(span: Span, offset: Int, window: Window, onSpan: (Span) -> Unit, onOffset: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Span.entries.forEachIndexed { index, s ->
                SegmentedButton(selected = span == s, onClick = { onSpan(s) }, shape = SegmentedButtonDefaults.itemShape(index, Span.entries.size)) { Text(s.label) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onOffset(offset + 1) }) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Période précédente") }
            Text(SuiviPeriods.label(span, window), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            IconButton(onClick = { onOffset(offset - 1) }, enabled = offset > 0) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Période suivante") }
        }
    }
}

/** The head card of a detail page: the badge of the category, a small line (« Hier à 8:10 · au repos »), the value in large with its unit, then [content] (chart, legend, sentence). */
@Composable fun DetailHero(icon: ImageVector, tone: Tone, overline: String?, value: String, unit: String = "", after: String? = null, content: @Composable ColumnScope.() -> Unit = {}) {
    CarnetCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBadge(icon, tone, 48.dp)
                Column(Modifier.weight(1f)) {
                    overline?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(value) }
                        if (unit.isNotBlank()) withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.SemiBold)) { append(" $unit") }
                        after?.let { withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.SemiBold)) { append(" · $it") } }
                    }, style = MaterialTheme.typography.headlineMedium)
                }
            }
            content()
        }
    }
}

/** The sentence that says in words where the value stands (rule 47), on a neutral strip with a check or an alert. */
@Composable fun DetailSentence(text: String, alert: Boolean = false) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val tone = if (alert) alertTone() else Tint.GREEN.tone()
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                IconBadge(if (alert) Icons.Outlined.ArrowUpward else Icons.Outlined.Check, tone, 24.dp)
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
    }
}

/** A key of a chart's legend: a short bar of [color] (dashed for a reference) and its words. */
@Composable fun LegendKey(text: String, color: Color, dashed: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.width(18.dp).height(6.dp)) {
            if (dashed) drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
            else drawRoundRect(color, cornerRadius = CornerRadius(size.height / 2))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One bar of [BarChart]: its value, its label under it, the words written above it, and whether it is the one put forward (today). */
data class Bar(val value: Double, val label: String, val above: String = "", val strong: Boolean = false)

/**
 * Bars on a baseline (mockup boards SuiviPas and SuiviSeances): light bars in the tone's container, the [Bar.strong] one in
 * its vivid tone, [above] written over each, [reference] as a grey dashed line (an average).
 */
@Composable fun BarChart(bars: List<Bar>, tone: Tone, description: String, modifier: Modifier = Modifier, height: Dp = 140.dp, reference: Double? = null, allVivid: Boolean = false) {
    if (bars.isEmpty()) return
    val max = (bars.maxOf { it.value }.coerceAtLeast(reference ?: 0.0)).takeIf { it > 0 } ?: 1.0
    val grid = MaterialTheme.colorScheme.outlineVariant
    val dash = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.semantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(height + 20.dp)) {
            Canvas(Modifier.fillMaxWidth().height(height).align(Alignment.BottomStart)) {
                val slot = size.width / bars.size
                val w = slot * 0.66f
                bars.forEachIndexed { i, b ->
                    val h = (b.value / max * (size.height - 4)).toFloat()
                    if (h > 0) drawRoundRect(if (b.strong || allVivid) tone.vivid else tone.container, Offset(i * slot + (slot - w) / 2, size.height - h), Size(w, h), CornerRadius(6.dp.toPx()))
                }
                drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1f)
                reference?.let { r ->
                    val y = size.height - (r / max * (size.height - 4)).toFloat()
                    drawLine(dash, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                }
            }
            // The words above each bar, placed on its top.
            Row(Modifier.fillMaxWidth().height(height + 20.dp)) {
                bars.forEach { b ->
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                        val h = (b.value / max).toFloat()
                        if (b.above.isNotEmpty()) Text(b.above, style = MaterialTheme.typography.labelSmall, fontWeight = if (b.strong) FontWeight.Bold else null, maxLines = 1,
                            modifier = Modifier.padding(bottom = height * h + 2.dp))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            bars.forEach { b ->
                Text(b.label, style = MaterialTheme.typography.labelSmall, fontWeight = if (b.strong) FontWeight.Bold else null, color = if (b.strong) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f))
            }
        }
    }
}

/**
 * A dated list in one card, [limit] rows first, then « Voir les N autres … » ([onExpand]) which shows them all. Shown in
 * full, the card is cut into lazy items of [CHUNK] rows (B20): only those on screen are composed, so a list of thousands
 * of readings opens at once. The pieces are drawn as one card: [gap] is the spacing of the surrounding list, taken back
 * between two pieces.
 */
fun <T> LazyListScope.datedListCard(
    key: String, rows: List<T>, limit: Int, expanded: Boolean, onExpand: () -> Unit, more: (Int) -> String,
    gap: Dp = 12.dp, row: @Composable (T) -> Unit,
) {
    if (!expanded || rows.size <= limit) {
        item(key) {
            val shown = rows.take(limit)
            CarnetCard {
                shown.forEachIndexed { index, r -> if (index > 0) RowDivider(); row(r) }
                if (rows.size > shown.size) {
                    RowDivider()
                    TextButton(onClick = onExpand, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)) {
                        Text(more(rows.size - shown.size), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        return
    }
    val chunks = (rows.size + CHUNK - 1) / CHUNK
    items(chunks, key = { if (it == 0) key else "$key-$it" }) { c ->
        val first = c == 0
        val last = c == chunks - 1
        CardPiece(top = first, bottom = last, gap = if (first) 0.dp else gap) {
            rows.subList(c * CHUNK, minOf(rows.size, (c + 1) * CHUNK)).forEachIndexed { index, r -> if (index > 0 || !first) RowDivider(); row(r) }
        }
    }
}

/** Rows shown per lazy item once a dated list is open in full. */
internal const val CHUNK = 20

/**
 * A piece of a card cut across: rounded and bordered on top when [top], at the bottom when [bottom], only on the sides
 * otherwise; pulled up by [gap] so that it touches the piece above.
 */
@Composable private fun CardPiece(top: Boolean, bottom: Boolean, gap: Dp, content: @Composable ColumnScope.() -> Unit) {
    val whole = MaterialTheme.shapes.medium
    val none = CornerSize(0.dp)
    val shape = whole.copy(
        topStart = if (top) whole.topStart else none, topEnd = if (top) whole.topEnd else none,
        bottomStart = if (bottom) whole.bottomStart else none, bottomEnd = if (bottom) whole.bottomEnd else none,
    )
    val stroke = MaterialTheme.colorScheme.outlineVariant
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = shape,
        modifier = Modifier.fillMaxWidth()
            .layout { measurable, constraints ->
                val pull = gap.roundToPx()
                val placeable = measurable.measure(constraints)
                layout(placeable.width, (placeable.height - pull).coerceAtLeast(0)) { placeable.place(0, -pull) }
            }
            .drawWithContent {
                drawContent()
                // The card's hairline, without the edges where two pieces meet.
                val w = 1.dp.toPx()
                clipRect(top = if (top) 0f else w, bottom = if (bottom) size.height else size.height - w) {
                    val outline = shape.createOutline(Size(size.width - w, size.height - w), layoutDirection, this)
                    translate(w / 2, w / 2) { drawOutline(outline, stroke, style = Stroke(w)) }
                }
            },
    ) { Column(content = content) }
}

/** A row of a dated list: when on the first line, how on the second, the value on the right, an optional tag before it. */
@Composable fun DatedRow(title: String, supporting: String, value: String, onClick: (() -> Unit)?, tag: (@Composable () -> Unit)? = null) {
    ListRow(title, supporting = supporting, onClick = onClick, trailing = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tag?.invoke()
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    })
}

/** The source and the reminder under a page (rule 47): small grey text. */
@Composable fun DetailFootnote(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
