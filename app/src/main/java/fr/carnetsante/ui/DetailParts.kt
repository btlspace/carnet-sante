package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.Entry

/**
 * The head of a record's page (mockup « Consultation », rule 19): a band tinted with its category, its badge and kind, its
 * title, then pills for its date, its practitioner ([onPractitioner] opens the card), its PDFs, its links and, for a lab
 * report, its results. An appointment names itself in [kind] (« Rendez-vous · dans 6 jours ») and ends on its main
 * [action], « Ajouter à l'agenda » (mockup « Rendez-vous à venir »).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun RecordHero(
    entry: Entry, title: String, practitioner: String, onPractitioner: (() -> Unit)?, pdfs: Int, links: Int, results: Int, abnormal: Int,
    kind: String = entry.category.addLabel, action: (@Composable () -> Unit)? = null, dateText: String = Dates.display(entry.date, short = true),
    dashed: Boolean = false, tag: String? = null, badge: (@Composable () -> Unit)? = null,
) {
    val tone = entry.category.tone()
    // Rule 44: what is still to do (an appointment to book) wears a paler band with a dashed outline and an empty badge, never the full band of what is done.
    val ground = if (dashed) tone.container.copy(alpha = 0.35f).compositeOver(MaterialTheme.colorScheme.surfaceContainerLowest) else tone.bandGround()
    val outline = tone.line
    Surface(color = ground, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth().then(if (dashed) Modifier.drawWithContent {
        drawContent()
        val stroke = 2.dp.toPx(); val radius = 24.dp.toPx() - stroke / 2
        drawRoundRect(outline, topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke), cornerRadius = CornerRadius(radius),
            style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
    } else Modifier)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (badge != null) badge() else if (dashed) DashedBadge(entry.category.icon, outline) else CategoryBadge(entry.category, 40.dp)
                Text(kind, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = tone.content, modifier = Modifier.weight(1f))
                // Board Antecedent: a current condition says so at the top right of its band.
                if (tag != null) StatusTag(tag, TagTone.ACTIVE)
            }
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp).semantics { heading() })
            FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(Icons.Outlined.CalendarToday, dateText)
                if (practitioner.isNotBlank()) Pill(Icons.Outlined.PersonOutline, practitioner, onPractitioner, if (onPractitioner != null) "Ouvrir la fiche de $practitioner" else null)
                if (pdfs > 0) Pill(Icons.Outlined.AttachFile, if (pdfs > 1) "$pdfs PDF" else "1 PDF")
                if (links > 0) Pill(Icons.Outlined.Link, if (links > 1) "$links liens" else "1 lien")
                if (results > 0) Pill(Icons.Outlined.Science, if (results > 1) "$results résultats" else "1 résultat")
                if (abnormal > 0) StatusTag("$abnormal hors normes", TagTone.ALERT, Icons.Outlined.ArrowUpward, Modifier.align(Alignment.CenterVertically))
            }
            if (action != null) Box(Modifier.padding(top = 16.dp)) { action() }
        }
    }
}

/** A white pill of the head of a page: an icon and a short text; with [onClick], a chevron and a touch target of 48 dp. */
@Composable fun Pill(icon: ImageVector, text: String, onClick: (() -> Unit)? = null, clickLabel: String? = null) {
    val content: @Composable () -> Unit = {
        Row(Modifier.heightIn(min = 36.dp).padding(start = 12.dp, end = if (onClick != null) 8.dp else 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(16.dp))
            MiddleText(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            if (onClick != null) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val color = MaterialTheme.colorScheme.surfaceContainerLowest
    if (onClick != null) Surface(onClick = onClick, shape = CircleShape, color = color, border = cardBorder(),
        modifier = Modifier.heightIn(min = 36.dp).then(if (clickLabel != null) Modifier.semantics { contentDescription = clickLabel } else Modifier)) { content() }
    else Surface(shape = CircleShape, color = color, border = cardBorder()) { content() }
}

/**
 * The date tile that opens a row of a rubrique list (mockup « Liste d'une rubrique », rule 20): the day over the short
 * month, in the category's tone; a month alone shows the month over the year, a year alone the year. No date: an em dash.
 */
@Composable fun DateTile(entry: Entry, modifier: Modifier = Modifier) {
    val tone = entry.category.tone()
    val (top, bottom) = HealthData.dateTile(entry)
    Surface(modifier.size(48.dp), shape = MaterialTheme.shapes.medium, color = tone.container, contentColor = tone.content) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(top, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            if (bottom.isNotEmpty()) Text(bottom, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

/** A small pill under a row of a list: « PDF », « 2 liens ». */
@Composable fun MiniPill(icon: ImageVector, text: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelSmall)
        }
    }
}
