package fr.carnetsante.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** The part of a chart's x axis on screen, from [start] to [end], in the chart's own unit (months, days…). */
data class ChartView(val start: Double, val end: Double) {
    val span get() = end - start
}

/**
 * The zoom of a chart along its x axis (mockup board CroissanceZoom): a pinch widens or narrows the view around the fingers,
 * a drag moves it, never past the data ([full]) nor under [minSpan]. Pure arithmetic, tested on its own.
 */
object ChartZoom {
    /** [view] after a pinch of [factor] (above 1 widens what is drawn) centred at [anchor] (0 left edge, 1 right edge), then moved by [pan] of the chart's width. */
    fun transform(view: ChartView, full: ChartView, minSpan: Double, anchor: Float, factor: Float, pan: Float): ChartView {
        val span = (view.span / factor.coerceAtLeast(0.01f)).coerceIn(minOf(minSpan, full.span), full.span)
        // The point under the fingers (after their move) stays under them.
        val pivot = view.start + (anchor - pan) * view.span
        val start = pivot - anchor * span
        return clamp(start, span, full)
    }

    private fun clamp(start: Double, span: Double, full: ChartView): ChartView {
        val s = start.coerceIn(full.start, full.end - span)
        return ChartView(s, s + span)
    }

    /** Whether [view] shows less than [full] (then « Tout voir » is offered). */
    fun zoomed(view: ChartView, full: ChartView): Boolean = view.span < full.span - 1e-6

    /**
     * The value grid for [low]..[high]: the smallest step among 0.1, 0.2, 0.5, 1, 2, 5, 10… that gives at most five intervals,
     * the bounds rounded to it. One value still gets a step of height.
     */
    fun valueTicks(low: Double, high: Double): List<Double> {
        val steps = generateSequence(0.1) { it * 10 }.take(5).flatMap { sequenceOf(it, it * 2, it * 5) }
        for (step in steps) {
            val lo = floor(low / step + 1e-6) * step
            var hi = ceil(high / step - 1e-6) * step
            if (hi <= lo) hi = lo + step
            val n = ((hi - lo) / step).roundToInt()
            if (n <= 5) return (0..n).map { round(lo + it * step) }
        }
        return listOf(low, high)
    }

    private fun round(v: Double) = (v * 1000).roundToInt() / 1000.0

    /** Below this span (in months) the axis of a growth curve speaks in weeks. */
    val WEEKS_BELOW_MONTHS = fr.carnetsante.core.WhoGrowth.months(12 * 7)
    private val perWeek = fr.carnetsante.core.WhoGrowth.months(7)

    /** The age marks of a growth curve on [view] (months): their place in months and their words (« 0 », « 2 sem. » or « 3 »). */
    fun ageMarks(view: ChartView): List<Pair<Double, String>> {
        return if (view.span < WEEKS_BELOW_MONTHS) {
            val step = if (view.span / perWeek <= 6.0 + 1e-6) 1 else 2
            val first = ceil(view.start / perWeek / step - 1e-6).toInt() * step
            generateSequence(first) { it + step }.takeWhile { it * perWeek <= view.end + 1e-6 }
                .map { w -> w * perWeek to if (w == 0) "0" else "$w sem." }.toList()
        } else {
            val step = if (view.span > 24) 6 else if (view.span > 12) 3 else 1
            val first = ceil(view.start / step - 1e-6).toInt() * step
            generateSequence(first) { it + step }.takeWhile { it <= view.end + 1e-6 }.map { m -> m.toDouble() to "$m" }.toList()
        }
    }

    /** « De la naissance à 6 semaines », « De 2 à 9 mois »: the ages a growth curve shows. */
    fun agePeriod(view: ChartView): String {
        val weeks = view.span < WEEKS_BELOW_MONTHS
        fun n(m: Double) = if (weeks) m / perWeek else m
        val from = floor(n(view.start) + 0.05).toInt(); val to = ceil(n(view.end) - 0.05).toInt().coerceAtLeast(from + 1)
        val unit = if (weeks) (if (to > 1) "semaines" else "semaine") else "mois"
        return if (from == 0) "De la naissance à $to $unit" else "De $from à $to $unit"
    }

    /** Which points are drawn small (12 dp or closer to the previous or next one on screen), so that the line between them shows. */
    fun crowded(points: List<Offset>, gap: Float): List<Boolean> = points.indices.map { i ->
        (i > 0 && (points[i] - points[i - 1]).getDistance() < gap) || (i < points.lastIndex && (points[i + 1] - points[i]).getDistance() < gap)
    }
}

/**
 * The gestures of a zoomable chart: two fingers pinch along the x axis; one finger drags the view sideways once it is zoomed,
 * while a vertical drag is left to the page so it keeps scrolling; a double tap calls [onReset]. The gestures restart when
 * one of [keys] changes: pass what the callbacks' state depends on.
 */
fun Modifier.chartZoomGestures(vararg keys: Any?, zoomed: () -> Boolean, onTransform: (anchor: Float, factor: Float, pan: Float) -> Unit, onReset: () -> Unit): Modifier = pointerInput(*keys) {
    var lastTapAt = 0L
    var lastTapAtPos = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        var travel = Offset.Zero
        var moved = false
        var pinched = false
        var panning = false
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            val width = size.width.toFloat().coerceAtLeast(1f)
            if (pressed.size >= 2) {
                pinched = true
                val factor = event.calculateZoom()
                val centroid = event.calculateCentroid(useCurrent = true)
                val pan = event.calculatePan()
                if (factor != 1f || pan.x != 0f) onTransform((centroid.x / width).coerceIn(0f, 1f), factor, pan.x / width)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            } else if (pinched) {
                // The finger left after a pinch neither moves the chart nor scrolls the page.
                pressed.forEach { if (it.positionChanged()) it.consume() }
            } else {
                val change = pressed.first()
                val delta = change.positionChange()
                if (!panning) {
                    travel += delta
                    if (travel.getDistance() > slop) {
                        moved = true
                        if (zoomed() && abs(travel.x) > abs(travel.y)) panning = true
                    }
                }
                if (panning) { onTransform(0f, 1f, delta.x / width); change.consume() }
            }
        }
        if (!moved && !pinched) {
            val now = System.currentTimeMillis()
            if (now - lastTapAt <= viewConfiguration.doubleTapTimeoutMillis && (down.position - lastTapAtPos).getDistance() < 48.dp.toPx()) {
                onReset(); lastTapAt = 0L
            } else { lastTapAt = now; lastTapAtPos = down.position }
        }
    }
}
