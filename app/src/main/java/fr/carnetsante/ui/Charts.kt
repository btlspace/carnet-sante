package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.Clinical
import java.time.LocalDate

/**
 * Line chart of daily points; two values per point (blood pressure) draw two lines. [band] is a reference range
 * (low, high; either may be missing): it is shaded behind the line with a dashed limit, and kept in view when it is
 * close to the values. [lastAlert] draws the latest point in the alert colour.
 */
@Composable fun LineChart(
    points: List<Pair<LocalDate, List<Double>>>, unit: String, modifier: Modifier = Modifier, height: Dp = 180.dp, format: (Double) -> String = Clinical::format,
    band: Pair<Double?, Double?>? = null, lineColor: Color? = null, lastAlert: Boolean = false,
) {
    if (points.isEmpty()) return
    val all = points.flatMap { it.second }
    // A limit of the range is shown when it lies within one span of the values; a far-away limit would flatten the line.
    val reach = (all.max() - all.min()).takeIf { it > 0 } ?: (kotlin.math.abs(all.max()) * 0.2).takeIf { it > 0 } ?: 1.0
    val limits = listOfNotNull(band?.first, band?.second).filter { it >= all.min() - reach && it <= all.max() + reach }
    val min = (all + limits).min(); val max = (all + limits).max()
    val colors = listOf(lineColor ?: MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val zone = rangeBandColor(); val alert = MaterialTheme.colorScheme.error; val ground = MaterialTheme.colorScheme.surfaceContainerLowest
    val description = "${points.size} jour${if (points.size > 1) "s" else ""} de mesures, de ${format(all.min())} à ${format(all.max())} $unit" +
        (if (band != null) ", norme ${listOfNotNull(band.first?.let { "à partir de ${format(it)}" }, band.second?.let { "jusqu'à ${format(it)}" }).joinToString(" et ")}" else "") +
        (if (lastAlert) ", dernière valeur hors norme" else "")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Column(Modifier.height(height).padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(format(max), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (max > min) Text(format((max + min) / 2), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(format(min), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Canvas(Modifier.weight(1f).height(height).semantics { contentDescription = description }) {
                val minX = points.first().first.toEpochDay().toDouble(); val spanX = (points.last().first.toEpochDay() - minX).coerceAtLeast(1.0)
                val spanY = (max - min).takeIf { it > 0 } ?: 1.0
                fun yOf(v: Double) = if (max == min) size.height / 2 else size.height - 8f - ((v - min) / spanY * (size.height - 16)).toFloat()
                if (band != null && max > min) {
                    val top = band.second?.let { yOf(it.coerceIn(min, max)) } ?: 0f
                    val bottom = band.first?.let { yOf(it.coerceIn(min, max)) } ?: size.height
                    if (bottom > top) drawRect(zone.copy(alpha = 0.14f), Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, bottom - top))
                    limits.forEach { limit ->
                        drawLine(zone, Offset(0f, yOf(limit)), Offset(size.width, yOf(limit)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                    }
                }
                repeat(3) { i -> val y = 8f + i * (size.height - 16) / 2; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f) }
                val series = points.first().second.indices
                for (s in series) {
                    val color = colors[s % colors.size]
                    val positions = points.map { (day, values) ->
                        val x = if (points.size == 1) size.width / 2 else 8f + ((day.toEpochDay() - minX) / spanX * (size.width - 16)).toFloat()
                        Offset(x, yOf(values[s]))
                    }
                    if (positions.size > 1) drawPath(Path().apply { moveTo(positions[0].x, positions[0].y); positions.drop(1).forEach { lineTo(it.x, it.y) } }, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                    if (positions.size <= 60) positions.forEach { drawCircle(color, 3.5.dp.toPx(), it) }
                    if (lastAlert && s == 0) { drawCircle(ground, 7.5.dp.toPx(), positions.last()); drawCircle(alert, 5.5.dp.toPx(), positions.last()) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(Dates.display(points.first().first.toString(), short = true), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (points.size > 1) Text(Dates.display(points.last().first.toString(), short = true), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Small trend line for overview cards. */
@Composable fun Sparkline(points: List<Pair<LocalDate, List<Double>>>, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    if (points.size < 2) return
    val values = points.map { it.second.first() }
    val min = values.min(); val span = (values.max() - min).takeIf { it > 0 } ?: 1.0
    Canvas(modifier) {
        val step = size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * step; val y = size.height - ((v - min) / span * size.height).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}
