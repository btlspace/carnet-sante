package fr.carnetsante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One option of a choice made of tiles: its [label], an optional second line ([supporting], « 14:35 »), its illustration
 * [icon] on a disc of [tint] (or two icons on a half-and-half disc: [secondIcon], [secondTint]). A [warning] option (« Élevée »
 * gravity of an allergy, rule 41) is framed in rust instead of green once chosen. A [dashed] option is what is still to do
 * (an appointment to book, rule 44): an empty disc with a dashed outline, never the full disc of what is done. A [scale] option
 * (the quality of a night, 1 to 5) wears the mood scale from red to teal instead of [tint] (rule 43, its exception). [avatar],
 * when given, is drawn in place of the disc (a profile's initials, mockup board Partage).
 */
data class TileOption(
    val code: String, val label: String, val icon: ImageVector, val tint: Tint, val supporting: String? = null,
    val secondIcon: ImageVector? = null, val secondTint: Tint? = null, val warning: Boolean = false, val dashed: Boolean = false,
    val scale: Int? = null, val avatar: (@Composable () -> Unit)? = null,
)

/**
 * A choice made of tiles (mockup boards SaisieRepas and SaisieCouche, rules 40 and 41): two options side by side as wide tiles
 * (icon at the start), three or more as tall tiles ([columns] per row, icon above); [wide] keeps wide tiles for more options
 * (two per row: four allergens, four medications). The chosen one has a 2 dp primary frame,
 * a light primary fill, a bold label and a check in its corner: never the colour alone. [onSelect] gets the code tapped;
 * with [allowClear], tapping the chosen tile again clears the choice (an optional field); otherwise [onReselect], if given, gets
 * the code of a chosen tile tapped again (« Plus tôt » opens its time picker again).
 */
@Composable fun ChoiceTiles(
    options: List<TileOption>, selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier,
    columns: Int = if (options.size == 2) 2 else minOf(options.size, 4), allowClear: Boolean = false,
    onReselect: ((String) -> Unit)? = null, wide: Boolean = options.size == 2,
) {
    val changed = LocalFormChanged.current
    Column(modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(columns).forEach { line ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { option ->
                    val chosen = option.code == selected
                    ChoiceTile(option, chosen, wide, columns >= 5, Modifier.weight(1f).fillMaxHeight()) {
                        val next = if (chosen && allowClear) null else option.code
                        if (next != selected) { changed(); onSelect(next) } else if (chosen) onReselect?.invoke(option.code)
                    }
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** One tile; [dense] for five per row (the quality of a night): smaller label and side padding, as on the mockup. */
@Composable private fun ChoiceTile(option: TileOption, chosen: Boolean, wide: Boolean, dense: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    // The frame and badge of the chosen tile: green, or rust for a warning (the error colours of the theme).
    val accent = if (option.warning) scheme.error else scheme.primary
    Surface(
        modifier = modifier.selectable(selected = chosen, role = Role.RadioButton, onClick = onClick),
        shape = shape, color = if (!chosen) scheme.surfaceContainerLowest else if (option.warning) scheme.errorContainer else scheme.primaryContainer.copy(alpha = 0.7f),
        border = if (chosen) BorderStroke(2.dp, accent) else BorderStroke(1.dp, scheme.outline),
        contentColor = if (!chosen) scheme.onSurface else if (option.warning) scheme.onErrorContainer else scheme.onPrimaryContainer,
    ) {
        Box {
            if (wide) Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = if (chosen) 9.dp else 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TileDisc(option)
                Column(Modifier.weight(1f).padding(end = 14.dp)) {
                    Text(option.label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 20.sp), fontWeight = if (chosen) FontWeight.Bold else FontWeight.SemiBold)
                    option.supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
                }
            } else Column(Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(horizontal = if (dense) 1.dp else if (chosen) 5.dp else 6.dp, vertical = if (chosen) 9.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TileDisc(option)
                Text(option.label, style = if (dense) MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.sp) else MaterialTheme.typography.bodyMedium, fontWeight = if (chosen) FontWeight.Bold else FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
                option.supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center) }
            }
            if (chosen) Box(Modifier.align(Alignment.TopEnd).padding(if (wide) 6.dp else 4.dp).size(if (wide) 18.dp else 16.dp).clip(CircleShape).background(accent),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, null, Modifier.size(if (wide) 12.dp else 11.dp), tint = if (option.warning) scheme.onError else scheme.onPrimary)
            }
        }
    }
}

/**
 * The disc of a tile, 40 dp in a form (rule 43): its light icon on the vivid tone of its tint, two icons on two halves, or a dashed
 * outline for what is still to do. Read pages and lists show the same disc for what was chosen (rule 59), at their own [size].
 */
@Composable internal fun TileDisc(option: TileOption, size: Dp = 40.dp) {
    val avatar = option.avatar
    if (avatar != null) { Box(Modifier.size(size), contentAlignment = Alignment.Center) { avatar() }; return }
    val tone = option.scale?.let { moodTone(it) } ?: option.tint.tone()
    val second = option.secondIcon
    if (option.dashed) {
        DashedBadge(option.icon, tone.line, size)
    } else if (second == null) {
        IconBadge(option.icon, tone, size)
    } else {
        val other = (option.secondTint ?: option.tint).tone()
        val half = size * 0.375f
        Row(Modifier.size(size).clip(CircleShape).background(Brush.horizontalGradient(0f to tone.vivid, 0.5f to tone.vivid, 0.5f to other.vivid, 1f to other.vivid)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(option.icon, null, Modifier.size(half), tint = tone.onVivid)
            Spacer(Modifier.width(2.dp))
            Icon(second, null, Modifier.size(half), tint = other.onVivid)
        }
    }
}
