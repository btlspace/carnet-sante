package fr.carnetsante.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Movement in the app (mockup « Système », rule 31): short (150 to 300 ms), never a bounce, and only to say something — a
 * page arrives, a row can be slid, a button steps aside. Compose follows the phone's « Supprimer les animations » setting.
 */
object Motion {
    const val QUICK = 150
    const val PAGE = 240
}

/** A page that eases in when it replaces another one in the same place (a tab, a list opened from a tab). */
@Composable fun Entering(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // Shown at once to accessibility services; only the drawing eases in.
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(shown, modifier, enter = fadeIn(tween(Motion.PAGE)) + slideInVertically(tween(Motion.PAGE)) { it / 24 }) { content() }
}

/**
 * A text too long for its place, cut in the middle (rule 30): « Ordonnance · Ritaline LI 10 mg, … Sertraline 50 mg » keeps
 * its start and its end, which are what tells two long texts apart. Screen readers get the whole [text].
 * The norm everywhere in the app: no text is cut at the end (`TextOverflow.Ellipsis` is used here only).
 */
@Composable fun MiddleText(
    text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, maxLines: Int = 2,
    fontWeight: FontWeight? = null, textAlign: TextAlign? = null,
) {
    val measurer = rememberTextMeasurer()
    // Laid out whole first; when it overflows, the longest middle cut that fits its width takes its place (and again when the width changes).
    // [keep] is the number of characters of the cut shown, the whole text when it equals its length.
    var keep by remember(text, maxLines) { mutableStateOf(text.length) }
    var fitted by remember(text, maxLines) { mutableStateOf(-1) }
    val shown = middleCut(text, keep)
    Text(shown, style = style, color = color, fontWeight = fontWeight, textAlign = textAlign, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        modifier = if (shown == text) modifier else modifier.semantics { contentDescription = text },
        onTextLayout = { result ->
            val width = result.layoutInput.constraints.maxWidth
            if (width != Constraints.Infinity) when {
                // The cut chosen for this width is still cut at the end by the real layout, which can differ from the measure
                // by a hair: a few characters less, until the only ellipsis left is the one in the middle.
                result.hasVisualOverflow && width == fitted && keep < text.length -> keep = (keep - 2).coerceAtLeast(2)
                result.hasVisualOverflow || (keep < text.length && width != fitted) -> {
                    // Measured as the text is drawn (same lines, same ellipsis), so that what fits here fits there.
                    fun fits(candidate: String) = !measurer.measure(candidate, result.layoutInput.style, overflow = TextOverflow.Ellipsis, maxLines = maxLines,
                        constraints = Constraints(maxWidth = width)).hasVisualOverflow
                    fitted = width
                    keep = if (fits(text)) text.length else {
                        var low = 2; var high = text.length - 1
                        while (low < high) { val mid = (low + high + 1) / 2; if (fits(middleCut(text, mid))) low = mid else high = mid - 1 }
                        low
                    }
                }
            }
        })
}

/** [text] reduced to [keep] characters around an ellipsis, the start getting the odd one. */
fun middleCut(text: String, keep: Int): String {
    if (keep >= text.length) return text
    val head = (keep + 1) / 2
    return text.take(head).trimEnd() + " … " + text.takeLast(keep - head).trimStart()
}

/**
 * A row of filters that slides sideways (rule 32): its edge fades on each side where more is hidden, and the first time
 * it shows, it moves a little and comes back, so that the hidden filters are found without a hint in words.
 */
@Composable fun SlidingRow(
    modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(0.dp), spacing: Dp = 8.dp,
    state: ScrollState = rememberScrollState(), content: @Composable RowScope.() -> Unit,
) {
    var nudged by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (nudged) return@LaunchedEffect
        delay(500)
        val room = state.maxValue
        if (room in 1 until Int.MAX_VALUE && state.value == 0) {
            nudged = true
            state.animateScrollTo(minOf(room, 96), tween(320))
            state.animateScrollTo(0, tween(420))
        }
    }
    Row(
        modifier.fadingEdges(state).horizontalScroll(state).padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

/** Fades the content out towards each side that can still be scrolled. */
private fun Modifier.fadingEdges(state: ScrollState, width: Dp = 32.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val fade = width.toPx()
        if (state.canScrollBackward) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = fade), blendMode = BlendMode.DstIn)
        if (state.canScrollForward) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width), blendMode = BlendMode.DstIn)
    }

/**
 * The rows of a list inside a card (rule 33): the first [shown] only, then « Voir les N [noun] », which unfolds the rest
 * in place. What is linked to a record grows with the years; its card must not push the rest of the page away.
 */
@Composable fun <T> LimitedRows(items: List<T>, noun: String, shown: Int = 3, row: @Composable (T) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    androidx.compose.foundation.layout.Column(Modifier.animateContentSize(tween(Motion.PAGE))) {
        (if (all) items else items.take(shown)).forEachIndexed { index, item ->
            if (index > 0) RowDivider()
            row(item)
        }
        if (items.size > shown) {
            RowDivider()
            ActionItem(if (all) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (all) "Réduire la liste" else "Voir les ${items.size} $noun", onClick = { all = !all })
        }
    }
}

/** True while « Ajouter » may float over a list: it steps aside while the list is read downwards, and is back at both ends (rule 31). */
@Composable fun fabVisible(state: LazyListState): Boolean {
    val visible by remember(state) { derivedStateOf { !state.lastScrolledForward || !state.canScrollForward || !state.canScrollBackward } }
    return visible
}

/** « Ajouter » as [AddFab], leaving and coming back with a short scale. */
@Composable fun HidingAddFab(onClick: () -> Unit, visible: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    AnimatedVisibility(visible, modifier, enter = scaleIn(tween(Motion.QUICK)) + fadeIn(tween(Motion.QUICK)), exit = scaleOut(tween(Motion.QUICK)) + fadeOut(tween(Motion.QUICK))) {
        AddFab(onClick, Modifier, enabled)
    }
}
