package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*

@OptIn(ExperimentalLayoutApi::class)
@Composable fun DossiersScreen(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit = {}, onBack: () -> Unit) {
    var form by rememberDraft { mutableStateOf(false) }; var editing by rememberDraft { mutableStateOf<Dossier?>(null) }
    var opened by rememberDraft { mutableStateOf<String?>(null) }; var linking by rememberDraft { mutableStateOf(false) }; var deleting by rememberDraft { mutableStateOf(false) }
    var detail by rememberDraft { mutableStateOf<String?>(null) }
    var editingEntry by rememberDraft { mutableStateOf<Entry?>(null) }; var exporting by rememberDraft { mutableStateOf(false) }
    // A record created from a dossier: its category is chosen first, then its form opens already in the dossier.
    var adding by rememberDraft { mutableStateOf(false) }; var newEntry by rememberDraft { mutableStateOf<Category?>(null) }
    val dossiers = ui.snapshot.dossiers.filter { it.profileId == ui.selectedProfile }.sortedBy { it.title.lowercase() }
    val folder = dossiers.find { it.id == opened }
    BackHandler { if (folder != null) opened = null else onBack() }
    Column(Modifier.fillMaxSize()) {
    if (folder == null) SubHeader("Dossiers de suivi", onBack, subtitle = "Rendez-vous, documents et résultats d'un même suivi.")
    else SubHeader(folder.title, { opened = null }) {
        IconButton(onClick = { editing = folder; form = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Edit, "Modifier le dossier") }
        IconButton(onClick = { deleting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.DeleteOutline, "Supprimer le dossier") }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (folder == null) {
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
                                if (d.notes.isNotBlank()) MiddleText(d.notes, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                            }
                            Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
        } else {
            // Board Dossier: a blue band (its name, since when, how many elements), its description, « Exporter ce dossier », then
            // its elements by year, the newest first, and the ways to add one.
            val linked = ui.snapshot.select(Selection(ui.selectedProfile, dossierId = folder.id, includeInactive = true))
            item("folder-header") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val since = linked.minOfOrNull { it.date }?.let { monthYear(it) }
                    DetailBand(Icons.Outlined.Folder, Tint.BLUE.tone(), "Dossier", folder.title, listOfNotNull(
                        since?.let { Icons.Outlined.CalendarToday to "Depuis $it" },
                        Icons.Outlined.Link to if (linked.size == 1) "1 élément" else "${linked.size} éléments"))
                    if (folder.notes.isNotBlank()) Section("Description") { ReadText(folder.notes) }
                    if (linked.isNotEmpty()) CarnetCard {
                        ListRow("Exporter ce dossier", supporting = "Un PDF à montrer ou à envoyer à un soignant", onClick = { exporting = true }.takeIf { !ui.busy },
                            leading = { IconBadge(Icons.Outlined.IosShare, Tint.TEAL.tone().let { it.copy(vivid = it.container, onVivid = it.content) }, 40.dp) })
                    }
                }
            }
            if (linked.isEmpty()) item("folder-empty") {
                EmptyState("Dossier vide", "Liez des consultations, examens, résultats ou documents déjà présents dans le carnet.", Icons.Outlined.Link)
            }
            // One lazy item per year (a card each), so that a long dossier composes only the years on screen.
            item("folder-items-label") { SectionLabel(if (linked.isEmpty()) "Ajouter au dossier" else "Éléments du dossier · ${linked.size}") }
            val years = linked.groupBy { it.date.take(4) }.toSortedMap(compareByDescending { it }).toList()
            items(years, key = { "year-" + it.first }) { (year, inYear) ->
                CarnetCard {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(year.ifBlank { "Sans date" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(if (inYear.size == 1) "1 élément" else "${inYear.size} éléments", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    inYear.forEach { e ->
                        RowDivider()
                        // A record deleted at its source stays in the dossier, and says so.
                        ListRow(e.title, supporting = (listOf(Dates.display(e.date, short = true), e.category.addLabel, e.practitioner) + listOfNotNull("supprimé à la source".takeIf { !e.active }))
                            .filter { it.isNotBlank() }.distinct().joinToString(" · "),
                            onClick = { detail = e.id }, leading = { CategoryBadge(e.category, 40.dp) })
                    }
                }
            }
            item("folder-actions") {
                CarnetCard {
                    ActionItem(Icons.Outlined.Add, "Ajouter un élément au dossier", enabled = !ui.busy) { adding = true }
                    RowDivider()
                    ActionItem(Icons.Outlined.Link, "Lier des éléments du carnet", enabled = !ui.busy) { linking = true }
                }
            }
        }
    }
    }
    if (form) DossierForm(editing, ui.selectedProfile, { form = false }) { if (vm.saveDossier(it)) form = false }
    if (linking && folder != null) FullScreenDialog("Lier à « ${folder.title} »", { linking = false }, confirmLabel = "Terminer", onConfirm = { linking = false }) {
        val candidates = HealthData.linkCandidates(ui.snapshot, ui.selectedProfile, folder.id)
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
                        MiddleText(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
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
    detail?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { e -> EntryDetails(e, ui, vm, { detail = null }, { editingEntry = e; detail = null }, onAllowNotifications = onAllowNotifications) } }
    editingEntry?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editingEntry = null }, onAllowNotifications = onAllowNotifications) }
    if (adding && folder != null) NewRecordSheet(folder.title, onDismiss = { adding = false }) { adding = false; newEntry = it }
    newEntry?.let { c -> folder?.let { f -> VaultEntryForm(null, ui, vm, onClose = { newEntry = null }, initialCategory = c, onAllowNotifications = onAllowNotifications, initialDossier = f.id) } }
    if (exporting && folder != null) {
        // B21: open until the file is handed over; a failure stays here with « Réessayer ».
        val run = rememberExportRun(vm, ui.busy) { exporting = false }
        // A backup stopped by an unreadable document says so here too (board ReglagesSauvegardeDocument); its record opens above.
        ExportDialog(ui.selectedProfile, ui.snapshot, ui.busy, { exporting = false }, dossierId = folder.id, failed = run.failed,
            block = ui.backupBlock.takeIf { blockStillThere(ui.snapshot, it) }, onOpen = { detail = it.id },
        ) { format, selection, password, skip -> run.start { vm.export(format, selection, password, skip) } }
    }
}

/** The categories a record created from the dossier [title] can have. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun NewRecordSheet(title: String, onDismiss: () -> Unit, onCategory: (Category) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Ajouter à « $title »", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            HealthData.addableCategories.forEach { c ->
                ListItem(
                    headlineContent = { Text(c.addLabel) }, leadingContent = { CategoryBadge(c, 36.dp) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(role = Role.Button) { onCategory(c) },
                )
            }
        }
    }
}
