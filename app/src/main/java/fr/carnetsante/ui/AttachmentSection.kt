package fr.carnetsante.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.FileSizes

/**
 * Opens the Android file picker for a target: "pdf", "fhir", "restore", "attach" (a PDF for the open form) or
 * "attach:<entryId>" (a PDF added to a stored record from its detail). Provided by [CarnetApp].
 */
val LocalPicker = staticCompositionLocalOf<(String) -> Unit> { {} }

private val dashedShape = RoundedCornerShape(12.dp)

/**
 * The PDFs of a record: one row per file (name, size, ✕), then a dashed « Joindre un PDF » row, marked « Facultatif »
 * while there is none: a PDF is never required. [onOpen] makes the file rows open the file; [removable] false hides the ✕.
 */
@Composable fun AttachmentSection(
    files: List<Pair<String, Long>>, onAdd: () -> Unit, onRemove: (Int) -> Unit, label: String = "Joindre un PDF",
    enabled: Boolean = true, removable: Boolean = true, onOpen: ((Int) -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        files.forEachIndexed { index, (name, size) ->
            CarnetCard(onClick = onOpen?.takeIf { enabled }?.let { open -> { open(index) } }) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(FileSizes.label(size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (removable) IconButton(onClick = { onRemove(index) }, enabled = enabled) { Icon(Icons.Outlined.Close, "Retirer $name") }
                }
            }
        }
        val outline = MaterialTheme.colorScheme.outline
        val content = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        Row(
            Modifier.fillMaxWidth().clip(dashedShape)
                .drawBehind {
                    val stroke = 1.dp.toPx()
                    drawRoundRect(outline, cornerRadius = CornerRadius(12.dp.toPx()),
                        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
                }
                .clickable(enabled = enabled, role = Role.Button, onClick = onAdd)
                .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.AttachFile, null, tint = content)
            Column {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = content)
                if (files.isEmpty()) Text("Facultatif", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
