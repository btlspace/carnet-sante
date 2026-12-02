package fr.carnetsante.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.Dossier
import fr.carnetsante.core.Dossiers

/**
 * The dossiers of a record, in the form and in its detail: each one a chip whose ✕ takes the record out of it, then
 * « Ajouter à un dossier », which opens a sheet listing the profile's other dossiers (with a search field when there are
 * many) and « Nouveau dossier… », where a title alone creates the dossier and puts the record in it ([onCreate]).
 * [all] are the profile's dossiers; [selected] ids missing from it (a dossier still being created) show no chip.
 * [addable] false only lets the record leave the dossiers it is in.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable fun DossierPicker(
    all: List<Dossier>, selected: Set<String>, enabled: Boolean, onChange: (Set<String>) -> Unit, onCreate: (String) -> Unit,
    addable: Boolean = true,
) {
    var sheet by remember { mutableStateOf(false) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        all.filter { it.id in selected }.sortedBy { it.title.lowercase() }.forEach { d ->
            InputChip(
                selected = true, onClick = { onChange(selected - d.id) }, enabled = enabled,
                label = { Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = { Icon(Icons.Outlined.Close, "Retirer du dossier ${d.title}", Modifier.size(InputChipDefaults.IconSize)) },
                modifier = Modifier.align(Alignment.CenterVertically),
            )
        }
        if (addable) AddToDossierButton(enabled, Modifier.align(Alignment.CenterVertically)) { sheet = true }
    }
    if (sheet) DossierSheet(all, selected, enabled, onDismiss = { sheet = false }, onPick = { onChange(selected + it); sheet = false },
        onCreate = { onCreate(it); sheet = false })
}

/** The dashed « + Ajouter à un dossier » pill, drawn like the « Joindre un PDF » row. */
@Composable private fun AddToDossierButton(enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val outline = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val content = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Row(
        modifier.clip(CircleShape)
            .drawBehind {
                // Inset by half the stroke, so that the whole dash shows inside the clip.
                val stroke = 1.dp.toPx()
                drawRoundRect(outline, topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius((size.height - stroke) / 2),
                    style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp), tint = content)
        Text("Ajouter à un dossier", style = MaterialTheme.typography.labelLarge, color = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun DossierSheet(all: List<Dossier>, selected: Set<String>, enabled: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit, onCreate: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    val offered = Dossiers.offered(all, selected, query)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Ajouter à un dossier", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp))
            if (!creating && Dossiers.searchable(all)) OutlinedTextField(
                query, { query = it }, placeholder = { Text("Chercher un dossier") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                singleLine = true, shape = CircleShape, modifier = Modifier.fillMaxWidth(),
            )
            if (creating) {
                fun create() { if (enabled && title.isNotBlank()) onCreate(title.trim()) }
                OutlinedTextField(
                    title, { title = it }, label = { Text("Titre du dossier") }, supportingText = { Text("Par exemple : Genou droit, Bilan annuel") },
                    singleLine = true, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { create() }),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClick = { creating = false; title = "" }) { Text("Annuler") }
                    Button(onClick = ::create, enabled = enabled && title.isNotBlank()) { Text("Créer") }
                }
            } else {
                // Only the list scrolls: the search field above and « Nouveau dossier… » below stay in view however many dossiers.
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    offered.forEach { d ->
                        ListItem(
                            headlineContent = { Text(d.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            // While another operation runs, a pick would be dropped: the rows wait, as the chips do.
                            modifier = Modifier.clickable(enabled = enabled, role = Role.Button) { onPick(d.id) },
                        )
                    }
                    if (offered.isEmpty()) Text(
                        if (query.isNotBlank()) "Aucun dossier ne correspond." else if (all.isEmpty()) "Aucun dossier pour l'instant." else "Déjà dans tous les dossiers.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text("Nouveau dossier…", color = MaterialTheme.colorScheme.primary) },
                    leadingContent = { Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.primary) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    // A search that found nothing becomes the new dossier's title.
                    modifier = Modifier.clickable(role = Role.Button) { creating = true; title = query.trim() },
                )
            }
        }
    }
}
