package fr.carnetsante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.core.Clinical
import fr.carnetsante.core.ResultInput
import fr.carnetsante.core.Vocabulary

/*
 * Building blocks of the design system. Rules they encode:
 * - white cards with a hairline border on a grey-green ground;
 * - the rust "error" colour only marks what needs attention, always with a word and an icon, never colour alone;
 * - a value never appears without its unit, nor a deviation without the laboratory's range.
 */

@Composable fun cardBorder() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

/** White card with a hairline border: the surface of every list and group. */
@Composable fun CarnetCard(
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    border: Boolean = true, content: @Composable ColumnScope.() -> Unit,
) {
    val stroke = if (border) cardBorder() else null
    if (onClick != null) Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color, border = stroke) { Column(content = content) }
    else Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color, border = stroke) { Column(content = content) }
}

/** Heading above a group: sentence case, 15 / 700, never spaced capitals (mockup « Système », rule 23); in ink on the light ground so the page reads in sections (rule 43), in secondary ink in the dark theme. */
@Composable fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Text(
        text, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
        color = color.takeOrElse { if (LocalDarkTheme.current) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface }, modifier = modifier.padding(start = 8.dp, top = 12.dp, bottom = 2.dp).semantics { heading() },
    )
}

/** A row inside a [CarnetCard]: optional overline, title, supporting text, [below] it (a tag), trailing content and chevron. */
@Composable fun ListRow(
    title: String, modifier: Modifier = Modifier, supporting: String? = null, overline: String? = null, onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null, strong: Boolean = true, supportingLines: Int = 2,
    leading: (@Composable () -> Unit)? = null, trailing: (@Composable RowScope.() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 60.dp).padding(start = 16.dp, end = if (chevron) 8.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            overline?.let { MiddleText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
            if (strong) MiddleText(title, style = MaterialTheme.typography.titleMedium, maxLines = 2) else MiddleText(title, style = MaterialTheme.typography.bodyLarge, maxLines = 12)
            supporting?.let { MiddleText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = supportingLines) }
            below?.invoke()
        }
        trailing?.invoke(this)
        if (chevron) Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A fact of a detail page: its label on the left, its value on the right; a long value goes under its label. */
@Composable fun FactRow(label: String, value: String) {
    if (value.length > 28 || '\n' in value) { ListRow(value, overline = label, strong = false); return }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
    }
}

/** Written text of a record (a conclusion, notes), read as a paragraph inside its card. */
@Composable fun ReadText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().padding(16.dp))
}

@Composable fun RowDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

/** A value with its unit; rust when it needs attention. */
@Composable fun ValueText(text: String, alert: Boolean = false, modifier: Modifier = Modifier) {
    MiddleText(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, modifier = modifier,
        color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
}

/** [DONE] and [SKIPPED] are the two results of an action (rule 44): green and grey, each with its own icon. */
enum class TagTone { CRITICAL, ALERT, ACTIVE, NEUTRAL, DONE, SKIPPED }

/** Status pill: a word, and an icon when the status matters, so the meaning never rests on colour alone. [description], when given, is read instead of the short visible word. */
@Composable fun StatusTag(text: String, tone: TagTone = TagTone.NEUTRAL, icon: ImageVector? = null, modifier: Modifier = Modifier, description: String? = null) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (tone) {
        TagTone.CRITICAL -> scheme.error to scheme.onError
        TagTone.ALERT -> scheme.errorContainer to scheme.onErrorContainer
        TagTone.ACTIVE -> scheme.secondaryContainer to scheme.onSecondaryContainer
        TagTone.NEUTRAL -> scheme.surfaceContainerHigh to scheme.onSurface
        TagTone.DONE -> Tint.GREEN.tone().let { it.container to it.content }
        TagTone.SKIPPED -> Tint.GREY.tone().let { it.container to it.content }
    }
    Surface(color = container, contentColor = content, shape = CircleShape, modifier = if (description != null) modifier.clearAndSetSemantics { contentDescription = description } else modifier) {
        Row(Modifier.padding(start = if (icon != null) 6.dp else 10.dp, end = 10.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            icon?.let { Icon(it, null, Modifier.size(14.dp)) }
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

private fun interpretationLabel(code: String) = Vocabulary.interpretations.first { it.code == code }.label

/** Tag of an HL7 flag: Élevé, Bas or Anormal, and Très élevé, Très bas or Anormal on the solid fill when critical. Results within range show nothing unless [showNormal]. */
@Composable fun FlagTag(flag: String, modifier: Modifier = Modifier, showNormal: Boolean = false) {
    when (flag) {
        "H" -> StatusTag("Élevé", TagTone.ALERT, Icons.Outlined.ArrowUpward, modifier)
        "L" -> StatusTag("Bas", TagTone.ALERT, Icons.Outlined.ArrowDownward, modifier)
        "A" -> StatusTag("Anormal", TagTone.ALERT, Icons.Outlined.PriorityHigh, modifier)
        // Critical codes from an imported file: a short word so the value keeps its room, the solid error fill for severity,
        // and the full wording of the PDF (Vocabulary.interpretations) read out by TalkBack.
        "HH" -> StatusTag("Très élevé", TagTone.CRITICAL, Icons.Outlined.ArrowUpward, modifier, interpretationLabel("HH"))
        "LL" -> StatusTag("Très bas", TagTone.CRITICAL, Icons.Outlined.ArrowDownward, modifier, interpretationLabel("LL"))
        "AA" -> StatusTag("Anormal", TagTone.CRITICAL, Icons.Outlined.PriorityHigh, modifier, interpretationLabel("AA"))
        "N" -> if (showNormal) StatusTag("Dans les normes", TagTone.ACTIVE, Icons.Outlined.Check, modifier)
    }
}

/**
 * Where a numeric result sits against the laboratory's reference range: the green zone is the range, the dot the
 * result. Draws nothing when the result has no usable range.
 */
@Composable fun RangeBar(result: ResultInput, modifier: Modifier = Modifier) {
    val position = HealthData.rangePosition(result) ?: return
    val scheme = MaterialTheme.colorScheme
    val track = scheme.surfaceContainerHighest; val band = rangeBandColor(); val ring = scheme.surfaceContainerLowest
    val dot = if (result.abnormal()) scheme.error else scheme.onSurface
    val where = when (result.flag()) { "H", "HH" -> "au-dessus de la norme"; "L", "LL" -> "en dessous de la norme"; else -> "dans la norme" }
    val description = "${Clinical.formatResult(result)}, $where ${Clinical.formatRange(result)}"
    Canvas(modifier.fillMaxWidth().height(14.dp).semantics { contentDescription = description }) {
        val bar = 6.dp.toPx(); val top = (size.height - bar) / 2; val radius = CornerRadius(bar / 2)
        drawRoundRect(track, Offset(0f, top), Size(size.width, bar), radius)
        drawRoundRect(band, Offset(size.width * position.bandStart, top), Size(size.width * (position.bandEnd - position.bandStart), bar), radius)
        val x = (size.width * position.value).coerceIn(7.dp.toPx(), size.width - 7.dp.toPx())
        drawCircle(ring, 7.dp.toPx(), Offset(x, size.height / 2))
        drawCircle(dot, 5.dp.toPx(), Offset(x, size.height / 2))
    }
}
