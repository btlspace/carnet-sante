package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.Clinical
import fr.carnetsante.core.Sleep
import fr.carnetsante.core.SleepLevel
import fr.carnetsante.core.SleepSegment
import fr.carnetsante.health.HeartPoint
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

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
    // The unit once: a [format] that already writes it (« 45 min ») does not get it twice; one value is not said as a range.
    fun spoken(v: Double) = format(v).let { if (unit.isBlank() || it.endsWith(unit)) it else "$it $unit" }
    val description = "${points.size} jour${if (points.size > 1) "s" else ""} de mesures, " + (if (all.min() == all.max()) spoken(all.min()) else "de ${format(all.min())} à ${spoken(all.max())}") +
        (if (band != null) ", norme ${listOfNotNull(band.first?.let { "à partir de ${format(it)}" }, band.second?.let { "jusqu'à ${format(it)}" }).joinToString(" et ")}" else "") +
        (if (lastAlert) ", dernière valeur hors norme" else "")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            // One value only: its label sits at mid-height, where its point is drawn.
            Column(Modifier.height(height).padding(end = 8.dp), verticalArrangement = if (max > min) Arrangement.SpaceBetween else Arrangement.Center) {
                Text(format(max), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (max > min) Text(format((max + min) / 2), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (max > min) Text(format(min), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** Small trend line for overview cards (rule 43): a round stroke in the vivid tone of its measure, over an area of the same colour that fades to nothing. */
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
        val area = Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0f))))
        drawPath(path, color, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Row of a stage on the hypnogram, from the top; UNKNOWN has no row of its own. */
private fun hypnogramRow(level: SleepLevel): Int? = when (level) { SleepLevel.AWAKE -> 0; SleepLevel.REM -> 1; SleepLevel.LIGHT -> 2; SleepLevel.DEEP -> 3; SleepLevel.UNKNOWN -> null }

/**
 * Stages over a night as a step chart: four rows, Éveil, Paradoxal, Léger and Profond from top to bottom, each stretch a
 * rounded bar on its row joined to the next by a thin line. A stretch without stage detail (UNKNOWN) is a neutral band across
 * the two middle rows. Times under the axis: bedtime, wake time and up to three round hours in between.
 */
@Composable fun Hypnogram(segments: List<SleepSegment>, modifier: Modifier = Modifier, height: Dp = 140.dp, zone: ZoneId = ZoneId.systemDefault()) {
    if (segments.isEmpty()) return
    val stageColors = sleepStageColors() // deep, light, REM, awake, other
    val unknown = stageColors[4]
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val connector = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    fun color(level: SleepLevel) = when (level) {
        SleepLevel.DEEP -> stageColors[0]; SleepLevel.LIGHT -> stageColors[1]; SleepLevel.REM -> stageColors[2]; SleepLevel.AWAKE -> stageColors[3]; SleepLevel.UNKNOWN -> unknown
    }
    val start = segments.minOf { it.start }; val end = segments.maxOf { it.end }
    val span = Duration.between(start, end).toMillis().coerceAtLeast(1L).toFloat()
    fun fraction(t: java.time.Instant) = (Duration.between(start, t).toMillis() / span).coerceIn(0f, 1f)
    val rows = listOf("Éveil", "Paradoxal", "Léger", "Profond")
    val asleep = segments.firstOrNull { it.level != SleepLevel.AWAKE }?.start ?: start
    val totals = listOf(SleepLevel.AWAKE to "éveil", SleepLevel.REM to "paradoxal", SleepLevel.LIGHT to "léger", SleepLevel.DEEP to "profond", SleepLevel.UNKNOWN to "sans détail des phases")
        .mapNotNull { (level, label) ->
            val minutes = segments.filter { it.level == level }.sumOf { Duration.between(it.start, it.end).seconds } / 60
            if (minutes > 0) "$label ${Sleep.duration(minutes)}" else null
        }
    val description = (listOf("Hypnogramme : endormi à ${Sleep.clock(asleep, zone)}", "réveil à ${Sleep.clock(end, zone)}") + totals).joinToString(", ")
    val labels = listOf(0f to Sleep.clock(start, zone), 1f to Sleep.clock(end, zone)) + Sleep.hourTicks(start, end, zone).map { fraction(it) to Sleep.clock(it, zone) }
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }) {
        Column(Modifier.height(height).padding(end = 8.dp)) {
            rows.forEach { label ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.fillMaxWidth().height(height)) {
                val band = size.height / rows.size
                val bar = minOf(10.dp.toPx(), band * 0.6f)
                fun y(row: Int) = band * (row + 0.5f)
                fun x(t: java.time.Instant) = fraction(t) * size.width
                rows.indices.forEach { i -> drawLine(grid, Offset(0f, y(i)), Offset(size.width, y(i)), 1f) }
                // Thin connectors first, so that the bars cover their ends.
                segments.zipWithNext().forEach { (a, b) ->
                    val from = hypnogramRow(a.level); val to = hypnogramRow(b.level)
                    // Only between stretches that follow each other; a gap between two sessions is left open.
                    if (from != null && to != null && from != to && Duration.between(a.end, b.start).abs() <= Duration.ofMinutes(5)) {
                        drawLine(connector, Offset(x(b.start), y(from)), Offset(x(b.start), y(to)), 1.dp.toPx())
                    }
                }
                segments.forEach { s ->
                    val left = x(s.start); val width = (x(s.end) - left).coerceAtLeast(2.dp.toPx())
                    val row = hypnogramRow(s.level)
                    if (row == null) {
                        val top = y(1) - bar / 2; val bottom = y(2) + bar / 2
                        drawRoundRect(unknown, Offset(left, top), Size(width, bottom - top), CornerRadius(bar / 2))
                    } else drawRoundRect(color(s.level), Offset(left, y(row) - bar / 2), Size(width, bar), CornerRadius(minOf(bar, width) / 2))
                }
            }
            TimeAxis(labels, Modifier.fillMaxWidth())
        }
    }
}

/**
 * Heart rate over a stretch of time ([from]..[to], usually one local day): the average of each slice as a line, its minimum
 * to maximum as a band of the same colour behind it, bpm on the left and the local hours under the axis (every 6 hours).
 * Slices more than 30 minutes apart are not joined: the line and band stop where no data was recorded.
 */
@Composable fun TimeChart(points: List<HeartPoint>, from: Instant, to: Instant, zone: ZoneId, modifier: Modifier = Modifier) {
    if (points.isEmpty() || !from.isBefore(to)) return
    val color = measureTone("HeartRate").line
    val grid = MaterialTheme.colorScheme.outlineVariant
    val height = 180.dp
    val sorted = points.sortedBy { it.start }
    val low = sorted.minOf { it.min }; val high = sorted.maxOf { it.max }
    val min = kotlin.math.floor(low - 2).coerceAtLeast(0.0); val max = kotlin.math.ceil(high + 2)
    val span = Duration.between(from, to).toMillis().toFloat()
    fun fraction(t: Instant) = (Duration.between(from, t).toMillis() / span).coerceIn(0f, 1f)
    // A point stands for its slice: drawn at its middle, the next slice's start telling its length (10 minutes by default).
    val slice = sorted.zipWithNext { a, b -> Duration.between(a.start, b.start) }.filter { !it.isNegative && !it.isZero }.minOrNull() ?: Duration.ofMinutes(10)
    val gap = maxOf(Duration.ofMinutes(30), slice.multipliedBy(2))
    val runs = mutableListOf<MutableList<HeartPoint>>()
    sorted.forEach { p -> if (runs.isEmpty() || Duration.between(runs.last().last().start, p.start) > gap) runs.add(mutableListOf(p)) else runs.last().add(p) }
    fun bpm(v: Double) = "${v.roundToInt()} bpm"
    val endLabel = to.atZone(zone).let { end -> if (end.toLocalTime() == java.time.LocalTime.MIDNIGHT && end.toLocalDate().isAfter(from.atZone(zone).toLocalDate())) "24:00" else Sleep.clock(to, zone) }
    val ticks = generateSequence(from.atZone(zone).truncatedTo(ChronoUnit.HOURS).plusHours(1)) { it.plusHours(1) }.takeWhile { it.toInstant().isBefore(to) }
        .filter { it.hour % 6 == 0 }.map { it.toInstant() }.toList()
    val labels = listOf(0f to Sleep.clock(from, zone), 1f to endLabel) + ticks.map { fraction(it) to Sleep.clock(it, zone) }
    val description = "Fréquence cardiaque de ${Sleep.clock(sorted.first().start, zone)} à ${Sleep.clock(sorted.last().start.plus(slice), zone)} : " +
        "moyenne ${bpm(sorted.map { it.avg }.average())}, de ${bpm(low)} à ${bpm(high)}"
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }) {
        Column(Modifier.height(height).padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(bpm(max), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(bpm((max + min) / 2), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(bpm(min), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.fillMaxWidth().height(height)) {
                val spanY = (max - min).takeIf { it > 0 } ?: 1.0
                fun y(v: Double) = size.height - 8f - ((v - min) / spanY * (size.height - 16)).toFloat()
                fun x(p: HeartPoint) = fraction(p.start.plus(slice.dividedBy(2))) * size.width
                repeat(3) { i -> val gy = 8f + i * (size.height - 16) / 2; drawLine(grid, Offset(0f, gy), Offset(size.width, gy), 1f) }
                ticks.forEach { t -> val tx = fraction(t) * size.width; drawLine(grid.copy(alpha = 0.5f), Offset(tx, 0f), Offset(tx, size.height), 1f) }
                runs.forEach { run ->
                    if (run.size == 1) {
                        val p = run.single()
                        drawLine(color.copy(alpha = 0.25f), Offset(x(p), y(p.max)), Offset(x(p), y(p.min)), 4.dp.toPx(), cap = StrokeCap.Round)
                        drawCircle(color, 2.5.dp.toPx(), Offset(x(p), y(p.avg)))
                    } else {
                        val band = Path().apply {
                            moveTo(x(run[0]), y(run[0].max)); run.drop(1).forEach { lineTo(x(it), y(it.max)) }
                            run.asReversed().forEach { lineTo(x(it), y(it.min)) }; close()
                        }
                        drawPath(band, color.copy(alpha = 0.2f))
                        val line = Path().apply { moveTo(x(run[0]), y(run[0].avg)); run.drop(1).forEach { lineTo(x(it), y(it.avg)) } }
                        drawPath(line, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    }
                }
            }
            TimeAxis(labels, Modifier.fillMaxWidth())
        }
    }
}

/**
 * Time labels placed under a chart at a fraction of its width, centred and kept inside it. The first two (start and end)
 * are always shown; a further label that would run into one already placed is left out.
 */
@Composable private fun TimeAxis(labels: List<Pair<Float, String>>, modifier: Modifier = Modifier) {
    Layout(content = { labels.forEach { (_, text) -> Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) } }, modifier = modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val width = constraints.maxWidth
        val height = placeables.maxOfOrNull { it.height } ?: 0
        val gap = 8.dp.roundToPx()
        layout(width, height) {
            val taken = mutableListOf<IntRange>()
            placeables.forEachIndexed { i, p ->
                val x = (labels[i].first * width - p.width / 2f).roundToInt().coerceIn(0, (width - p.width).coerceAtLeast(0))
                val range = (x - gap)..(x + p.width + gap)
                if (i < 2 || taken.none { it.first <= range.last && range.first <= it.last }) { p.placeRelative(x, 0); taken += range }
            }
        }
    }
}
