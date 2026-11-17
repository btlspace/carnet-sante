package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*

@Composable fun DossiersScreen(ui: UiState, vm: CarnetViewModel) {
    var form by remember { mutableStateOf(false) }; var editing by remember { mutableStateOf<Dossier?>(null) }
    var opened by remember { mutableStateOf<String?>(null) }; var linking by remember { mutableStateOf(false) }; var deleting by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Entry?>(null) }
    var editingEntry by remember { mutableStateOf<Entry?>(null) }; var exporting by remember { mutableStateOf(false) }
    val dossiers = ui.snapshot.dossiers.filter { it.profileId == ui.selectedProfile }
    val folder = dossiers.find { it.id == opened }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (folder != null) IconButton(onClick = { opened = null }) { Icon(Icons.Outlined.ArrowBack, "Tous les dossiers") }
            Text(folder?.title ?: "Vos dossiers de suivi", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = { editing = folder; form = true }, enabled = !ui.busy) { Icon(if (folder == null) Icons.Outlined.CreateNewFolder else Icons.Outlined.Edit, if (folder == null) "Créer un dossier" else "Modifier le dossier") }
        }
        if (folder == null) {
            Text("Reliez les étapes d'un même suivi : rendez-vous, documents et résultats.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            if (dossiers.isEmpty()) EmptyState("Un suivi, une vue d'ensemble", "Créez par exemple « Genou droit » ou « Bilan annuel ».") { Button(onClick = { editing = null; form = true }) { Text("Créer un dossier") } }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) { items(dossiers, key = { it.id }) { d ->
                Card(onClick = { opened = d.id }, modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
                    Text(d.title, style = MaterialTheme.typography.titleLarge)
                    Text("${ui.snapshot.links.count { it.dossierId == d.id }} élément(s) lié(s)", style = MaterialTheme.typography.bodySmall)
                    if (d.notes.isNotBlank()) Text(d.notes)
                } }
            } }
        } else {
            if (folder.notes.isNotBlank()) Text(folder.notes)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { linking = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Link, null); Text("Lier des éléments") }
                IconButton(onClick = { deleting = true }) { Icon(Icons.Outlined.DeleteOutline, "Supprimer le dossier") }
                IconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter le dossier") }
            }
            val linked = ui.snapshot.select(Selection(ui.selectedProfile, dossierId = folder.id, includeInactive = true))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) { items(linked, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }) { detail = e } } }
        }
    }
    if (form) DossierForm(editing, ui.selectedProfile, { form = false }) { vm.saveDossier(it); form = false }
    if (linking && folder != null) AlertDialog(onDismissRequest = { linking = false }, title = { Text("Lier à ${folder.title}") }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) { items(ui.snapshot.entries.filter { it.profileId == ui.selectedProfile }, key = { it.id }) { e ->
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(Link(folder.id, e.id) in ui.snapshot.links, { vm.toggleLink(folder.id, e.id) }, enabled = !ui.busy); Column { Text(e.title); Text(e.date.take(10), style = MaterialTheme.typography.bodySmall) } }
        } }
    }, confirmButton = { TextButton(onClick = { linking = false }) { Text("Terminer") } })
    if (deleting && folder != null) Confirm("Supprimer ce dossier ?", "Les données et les documents resteront dans le carnet.", { deleting = false }) { vm.deleteDossier(folder.id); deleting = false; opened = null }
    detail?.let { old -> ui.snapshot.entries.find { it.id == old.id }?.let { e -> EntryDetails(e, ui, vm, { detail = null }, { editingEntry = e; detail = null }) } }
    editingEntry?.let { e -> EntryForm(e, onDismiss = { editingEntry = null }) { vm.saveEntry(it, e); editingEntry = null } }
    if (exporting && folder != null) ExportDialog(Selection(ui.selectedProfile, dossierId = folder.id), ui.snapshot, ui.busy, { exporting = false }) { format, password -> vm.export(format, Selection(ui.selectedProfile, dossierId = folder.id), password); exporting = false }
}
