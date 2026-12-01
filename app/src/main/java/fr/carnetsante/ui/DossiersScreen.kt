package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*

@Composable fun DossiersScreen(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit = {}) {
    var form by remember { mutableStateOf(false) }; var editing by remember { mutableStateOf<Dossier?>(null) }
    var opened by remember { mutableStateOf<String?>(null) }; var linking by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }
    var editingEntry by remember { mutableStateOf<Entry?>(null) }; var exporting by remember { mutableStateOf(false) }
    val dossiers = ui.snapshot.dossiers.filter { it.profileId == ui.selectedProfile }.sortedBy { it.title.lowercase() }
    val folder = dossiers.find { it.id == opened }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (folder == null) {
            item("header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Suivis", style = MaterialTheme.typography.headlineSmall)
                        Text("Reliez les étapes d'un même suivi : rendez-vous, documents et résultats.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (dossiers.isEmpty()) item("empty") {
                EmptyState("Un suivi, une vue d'ensemble", "Créez par exemple « Genou droit » ou « Bilan annuel », puis liez-y les éléments du carnet.", Icons.Outlined.FolderOpen) {
                    Button(onClick = { editing = null; form = true }, enabled = !ui.busy) { Icon(Icons.Outlined.CreateNewFolder, null); Spacer(Modifier.width(8.dp)); Text("Créer un dossier") }
                }
            } else {
                item("new") {
                    FilledTonalButton(onClick = { editing = null; form = true }, enabled = !ui.busy) { Icon(Icons.Outlined.CreateNewFolder, null); Spacer(Modifier.width(8.dp)); Text("Nouveau dossier") }
                }
                items(dossiers, key = { it.id }) { d ->
                    val count = ui.snapshot.links.count { it.dossierId == d.id }
                    Card(onClick = { opened = d.id }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder(), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(d.title, style = MaterialTheme.typography.titleMedium)
                                Text(if (count == 0) "Aucun élément lié" else "$count élément${if (count > 1) "s" else ""} lié${if (count > 1) "s" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (d.notes.isNotBlank()) Text(d.notes, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
        } else {
            item("folder-header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { opened = null }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Tous les dossiers") }
                        Text(folder.title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { editing = folder; form = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Edit, "Modifier le dossier") }
                    }
                    if (folder.notes.isNotBlank()) Text(folder.notes, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { linking = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Link, null); Spacer(Modifier.width(8.dp)); Text("Lier des éléments") }
                        OutlinedIconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter le dossier") }
                        OutlinedIconButton(onClick = { deleting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.DeleteOutline, "Supprimer le dossier") }
                    }
                }
            }
            val linked = ui.snapshot.select(Selection(ui.selectedProfile, dossierId = folder.id, includeInactive = true))
            if (linked.isEmpty()) item("folder-empty") {
                EmptyState("Dossier vide", "Liez des consultations, examens, résultats ou documents déjà présents dans le carnet.", Icons.Outlined.Link)
            }
            items(linked, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }) { detail = e.id } }
        }
    }
    if (form) DossierForm(editing, ui.selectedProfile, { form = false }) { vm.saveDossier(it); form = false }
    if (linking && folder != null) FullScreenDialog("Lier à « ${folder.title} »", { linking = false }, confirmLabel = "Terminer", onConfirm = { linking = false }) {
        val candidates = ui.snapshot.entries.filter { it.profileId == ui.selectedProfile && it.active && HealthData.isRecord(it) }.sortedByDescending { it.date }
        if (candidates.isEmpty()) Text("Le carnet de ce profil est vide.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        candidates.forEach { e ->
            val linked = Link(folder.id, e.id) in ui.snapshot.links
            Card(
                onClick = { if (!ui.busy) vm.toggleLink(folder.id, e.id) },
                colors = CardDefaults.cardColors(containerColor = if (linked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CategoryBadge(e.category, 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(Dates.display(e.date, short = true), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Checkbox(checked = linked, onCheckedChange = null)
                }
            }
        }
    }
    if (deleting && folder != null) Confirm("Supprimer ce dossier ?", "Les éléments et documents liés resteront dans le carnet.", { deleting = false }, confirmLabel = "Supprimer", destructive = true) {
        vm.deleteDossier(folder.id); deleting = false; opened = null
    }
    detail?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { e -> EntryDetails(e, ui, vm, { detail = null }, { editingEntry = e; detail = null }) } }
    editingEntry?.let { e -> EntryForm(e, onDismiss = { editingEntry = null }, notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { vm.saveEntry(it, e); editingEntry = null } }
    if (exporting && folder != null) ExportDialog(Selection(ui.selectedProfile, dossierId = folder.id), ui.snapshot, ui.busy, { exporting = false }) { format, password -> vm.export(format, Selection(ui.selectedProfile, dossierId = folder.id), password); exporting = false }
}
