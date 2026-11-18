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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.Clinical
import java.time.LocalDate

/** Line chart of daily points; two values per point (blood pressure) draw two lines. */
@Composable fun LineChart(points: List<Pair<LocalDate, List<Double>>>, unit: String, modifier: Modifier = Modifier, height: Dp = 180.dp, format: (Double) -> String = Clinical::format) {
    if (points.isEmpty()) return
    val all = points.flatMap { it.second }
    val min = all.min(); val max = all.max()
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val description = "${points.size} jour${if (points.size > 1) "s" else ""} de mesures, de ${format(min)} à ${format(max)} $unit"
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Column(Modifier.height(height).padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(format(max), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(format(min), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Canvas(Modifier.weight(1f).height(height).semantics { contentDescription = description }) {
                val minX = points.first().first.toEpochDay().toDouble(); val spanX = (points.last().first.toEpochDay() - minX).coerceAtLeast(1.0)
                val spanY = (max - min).takeIf { it > 0 } ?: 1.0
                repeat(4) { i -> val y = 8f + i * (size.height - 16) / 3; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f) }
                val series = points.first().second.indices
                for (s in series) {
                    val color = colors[s % colors.size]
                    val positions = points.map { (day, values) ->
                        val x = if (points.size == 1) size.width / 2 else 8f + ((day.toEpochDay() - minX) / spanX * (size.width - 16)).toFloat()
                        val y = if (max == min) size.height / 2 else size.height - 8f - ((values[s] - min) / spanY * (size.height - 16)).toFloat()
                        Offset(x, y)
                    }
                    if (positions.size > 1) drawPath(Path().apply { moveTo(positions[0].x, positions[0].y); positions.drop(1).forEach { lineTo(it.x, it.y) } }, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                    if (positions.size <= 60) positions.forEach { drawCircle(color, 3.5.dp.toPx(), it) }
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
