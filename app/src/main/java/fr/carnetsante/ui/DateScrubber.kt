package fr.carnetsante.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.DateRail
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The date scrubber on the right edge of a dated list (mockup « Liste d'une rubrique », rule 26), as in a photo gallery.
 *
 * Only on a list longer than two screens. At rest, a narrow tab (20 dp seen, 48 dp to touch) sits level with where the list
 * is, so that one can tell it is there. While the list scrolls, or while the tab is held, it becomes the full handle, and the
 * years and one dot per month appear; they fade 2 s after the last movement. Dragging the handle jumps month by month, with
 * a light haptic tick, and a bubble shows « Mois année ».
 *
 * Place it over the list, in the same [Box]: it takes the whole box but only the handle catches touches. [marks] come from
 * [DateRail.marks], with the lazy indexes of the list's items.
 */
@Composable internal fun DateScrubber(state: LazyListState, marks: List<DateRail.Mark>, modifier: Modifier = Modifier) {
    if (marks.size < 2) return
    val long by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            val seen = info.visibleItemsInfo
            if (seen.isEmpty()) false
            else DateRail.isLong(seen.sumOf { it.size }.toFloat() / seen.size * info.totalItemsCount, (info.viewportEndOffset - info.viewportStartOffset).toFloat())
        }
    }
    if (!long) return
    // The number of first visible positions the list can take: the handle is at the top for the first, at the bottom for the last.
    val span by remember(state) { derivedStateOf { (state.layoutInfo.totalItemsCount - state.layoutInfo.visibleItemsInfo.size + 1).coerceAtLeast(1) } }
    val listFraction by remember(state) { derivedStateOf { DateRail.fraction(state.firstVisibleItemIndex, span) } }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var month by remember { mutableStateOf<DateRail.Mark?>(null) }
    var awake by remember { mutableStateOf(false) }
    val scrolling = state.isScrollInProgress
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) awake = true else { delay(2000); awake = false }
    }
    val currentMarks by rememberUpdatedState(marks)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    fun jump(fraction: Float) {
        val mark = DateRail.markAt(currentMarks, fraction, span) ?: return
        if (mark != month) {
            month = mark
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            scope.launch { state.scrollToItem(mark.index) }
        }
    }
    val handle = 48.dp
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val handlePx = with(density) { handle.toPx() }
        val trackPx = (constraints.maxHeight - handlePx).coerceAtLeast(1f)
        val fraction = if (dragging) dragFraction else listFraction
        val shown = DateRail.markAt(marks, fraction, span)

        AnimatedVisibility(awake, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                val ink = MaterialTheme.colorScheme.onSurfaceVariant
                DateRail.dots(marks, span, trackPx, with(density) { 8.dp.toPx() }).forEach { f ->
                    Box(Modifier.align(Alignment.TopEnd).offset { IntOffset(-with(density) { 22.dp.roundToPx() }, (f * trackPx + handlePx / 2).roundToInt()) }
                        .size(4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
                }
                DateRail.yearLabels(marks, span, trackPx, with(density) { 28.dp.toPx() }).forEach { y ->
                    Text(y.year.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = ink,
                        modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(-with(density) { 10.dp.roundToPx() }, (y.fraction * trackPx).roundToInt()) }
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp)
                            .clearAndSetSemantics { })
                }
            }
        }

        if (dragging && shown != null) Surface(
            Modifier.align(Alignment.TopEnd).offset { IntOffset(-with(density) { 56.dp.roundToPx() }, (fraction * trackPx + with(density) { 4.dp.toPx() }).roundToInt()) }
                .clearAndSetSemantics { },
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 3.dp
        ) { Text(DateRail.label(shown.month), style = MaterialTheme.typography.titleSmall, modifier = Modifier.height(40.dp).wrapContentHeight().padding(horizontal = 14.dp)) }

        // The handle: always 48 dp to touch; only its visible part changes, from the narrow tab to the full grip.
        val seen by animateDpAsState(if (awake) handle else 20.dp, label = "scrubber")
        val label = shown?.let { DateRail.label(it.month) }.orEmpty()
        Box(
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (fraction * trackPx).roundToInt()) }.size(handle)
                .pointerInput(trackPx) {
                    detectVerticalDragGestures(
                        onDragStart = { dragFraction = listFraction; dragging = true },
                        onDragEnd = { dragging = false; month = null },
                        onDragCancel = { dragging = false; month = null },
                    ) { change, dy ->
                        change.consume()
                        dragFraction = (dragFraction + dy / trackPx).coerceIn(0f, 1f)
                        jump(dragFraction)
                    }
                }
                .semantics {
                    contentDescription = "Aller à une date"
                    stateDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    // TalkBack moves by small steps: each step goes to the next or the previous month, so that it never stalls.
                    setProgress { value ->
                        val at = marks.indexOf(DateRail.markAt(marks, fraction, span))
                        val target = marks.getOrNull(if (value > fraction) at + 1 else at - 1) ?: return@setProgress false
                        scope.launch { state.scrollToItem(target.index) }
                        true
                    }
                },
            contentAlignment = Alignment.CenterEnd
        ) {
            Surface(Modifier.width(seen).height(if (awake) handle else 44.dp), shape = RoundedCornerShape(topStart = if (awake) 24.dp else 12.dp, bottomStart = if (awake) 24.dp else 12.dp),
                color = if (awake) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                contentColor = if (awake) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                shadowElevation = if (awake) 2.dp else 0.dp) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.UnfoldMore, null, Modifier.size(if (awake) 24.dp else 16.dp)) }
            }
        }
    }
}
