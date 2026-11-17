package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.carnetsante.*
import fr.carnetsante.core.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CarnetApp(vm: CarnetViewModel, onUnlock: () -> Unit, onPick: (String) -> Unit, onHealthPermission: () -> Unit, onHealthSettings: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    if (!ui.unlocked) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Spacer(Modifier.height(48.dp))
                Icon(Icons.Outlined.HealthAndSafety, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Votre santé,\nà vos côtés.", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Text("Carnet Santé", style = MaterialTheme.typography.titleLarge)
                Text("Vos documents, vos mesures et les suivis de votre famille, réunis dans un coffre sur ce téléphone.", style = MaterialTheme.typography.bodyLarge)
                Card { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Privé, par nature", style = MaterialTheme.typography.titleMedium)
                    Text("Données chiffrées · Sans compte · Disponible hors ligne")
                    Text("Le code ou la biométrie Android ouvre tous les profils de ce coffre.", style = MaterialTheme.typography.bodySmall)
                } }
                Button(onClick = onUnlock, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Icon(Icons.Outlined.LockOpen, null); Spacer(Modifier.width(10.dp)); Text("Ouvrir mon carnet") }
                if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        return
    }
    var tab by remember { mutableIntStateOf(0) }
    var profilesMenu by remember { mutableStateOf(false) }
    var profileForm by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }
    val titles = listOf("Carnet", "Dossiers", "Tendances", "Réglages")
    val icons = listOf(Icons.Outlined.MedicalInformation, Icons.Outlined.FolderOpen, Icons.Outlined.ShowChart, Icons.Outlined.Settings)
    Scaffold(topBar = {
        TopAppBar(title = { Text("Carnet Santé", fontWeight = FontWeight.SemiBold) }, actions = {
            IconButton(onClick = vm::lock) { Icon(Icons.Outlined.Lock, "Verrouiller le coffre") }
        })
    }, bottomBar = {
        NavigationBar { titles.forEachIndexed { index, title -> NavigationBarItem(selected = tab == index, onClick = { tab = index }, icon = { Icon(icons[index], null) }, label = { Text(title) }) } }
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    FilledTonalButton(onClick = { profilesMenu = true }) { Icon(Icons.Outlined.AccountCircle, null); Spacer(Modifier.width(8.dp)); Text(profile?.name ?: "Choisir un profil"); Icon(Icons.Outlined.ExpandMore, null) }
                    DropdownMenu(expanded = profilesMenu, onDismissRequest = { profilesMenu = false }) {
                        ui.snapshot.profiles.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { profilesMenu = false; vm.selectProfile(p.id) }) }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Ajouter un profil") }, onClick = { profilesMenu = false; editingProfile = null; profileForm = true })
                        if (profile != null) DropdownMenuItem(text = { Text("Modifier ce profil") }, onClick = { profilesMenu = false; editingProfile = profile; profileForm = true })
                    }
                }
                Text("COFFRE LOCAL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            ui.message?.let { message ->
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(message, Modifier.weight(1f).padding(vertical = 10.dp), style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { vm.message(null) }) { Icon(Icons.Outlined.Close, "Fermer le message") }
                }
            }
            if (profile == null && tab != 3) {
                EmptyState("Bienvenue dans votre carnet", "Créez votre profil, puis ceux des membres de votre famille.") {
                    Button(onClick = { editingProfile = null; profileForm = true }) { Text("Créer un profil") }
                }
            } else key(ui.selectedProfile, tab) {
                when (tab) {
                    0 -> JournalScreen(ui, vm, onPick)
                    1 -> DossiersScreen(ui, vm)
                    2 -> TrendsScreen(ui)
                    3 -> SettingsScreen(ui, vm, onPick, onHealthPermission, onHealthSettings)
                }
            }
        }
    }
    if (profileForm) ProfileForm(editingProfile, { profileForm = false }) { vm.saveProfile(it); profileForm = false }
    ui.pendingPdf?.let { pending -> PdfImportDialog(pending, ui.busy, ui.snapshot.profiles.single { it.id == pending.profileId }.name, vm::discardImport, vm::savePdf) }
    ui.preview?.let { preview -> ImportDialog(preview, ui.snapshot.profiles, ui.busy, vm::discardImport, vm::importFhir) }
    if (ui.restoreBytes != null) RestoreDialog(ui.busy, vm::discardImport, vm::restore)
    ui.viewer?.let { file -> PdfViewer(file, vm::closeViewer) }
}

@Composable fun EmptyState(title: String, text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Outlined.Spa, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action()
    }
}

@Composable fun JournalScreen(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, fixedDossier: String? = null) {
    var search by remember { mutableStateOf("") }; var category by remember { mutableStateOf<Category?>(null) }
    var source by remember { mutableStateOf<Source?>(null) }; var from by remember { mutableStateOf("") }; var to by remember { mutableStateOf("") }
    var filters by remember { mutableStateOf(false) }; var groups by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf(false) }; var editing by remember { mutableStateOf<Entry?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }; var exporting by remember { mutableStateOf(false) }
    val selection = Selection(ui.selectedProfile, category, from, to, fixedDossier, source, search)
    val entries = ui.snapshot.select(selection)
    Column {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(if (fixedDossier == null) "Le fil de votre santé" else "Éléments du dossier", style = MaterialTheme.typography.headlineSmall); Text("${entries.size} élément${if (entries.size > 1) "s" else ""}", style = MaterialTheme.typography.bodySmall) }
            IconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter la sélection") }
        }
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), placeholder = { Text("Rechercher dans le carnet") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true)
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = filters, onClick = { filters = !filters }, label = { Text("Filtres") }, leadingIcon = { Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp)) })
            FilterChip(selected = groups, onClick = { groups = !groups }, label = { Text("Par rubrique") })
        }
        if (filters) Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceField("Rubrique", category?.name ?: "all", listOf("all" to "Toutes les rubriques") + Category.entries.map { it.name to it.label }) { category = if (it == "all") null else Category.valueOf(it) }
            ChoiceField("Source", source?.name ?: "all", listOf("all" to "Toutes les sources") + Source.entries.map { it.name to it.label }) { source = if (it == "all") null else Source.valueOf(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Field("Du (AAAA-MM-JJ)", from, { from = it }) }; Box(Modifier.weight(1f)) { Field("Au (AAAA-MM-JJ)", to, { to = it }) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { editing = null; form = true }, enabled = !ui.busy, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.Add, null); Text("Saisie") }
            OutlinedButton(onClick = { onPick("pdf") }, enabled = !ui.busy, modifier = Modifier.weight(1f)) { Icon(Icons.Outlined.AttachFile, null); Text("PDF") }
        }
        if (entries.isEmpty()) EmptyState("Votre histoire de santé commence ici", "Ajoutez une mesure, un événement ou un document. Vous pourrez ensuite les réunir dans un dossier de suivi.")
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (groups) {
                entries.groupBy { it.category }.forEach { (cat, records) ->
                    item("header-${cat.name}") { Text(cat.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                    items(records, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }) { detailId = e.id } }
                }
            } else items(entries, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }) { detailId = e.id } }
        }
    }
    if (form) EntryForm(editing, onDismiss = { form = false }) { vm.saveEntry(it, editing); form = false }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null; form = true }) } }
    if (exporting) ExportDialog(selection, ui.snapshot, ui.busy, { exporting = false }) { format, password -> vm.export(format, selection, password); exporting = false }
}

@Composable fun EntryCard(entry: Entry, links: Int, onClick: () -> Unit) {
    Card(onClick = onClick, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (entry.attachmentIds.isNotEmpty()) Icons.Outlined.Description else Icons.Outlined.FavoriteBorder, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium)
                Text("${entry.date.take(16).replace('T', ' ')} · ${entry.category.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val value = Clinical.summary(entry)
                if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Text(entry.source.label + if (links > 0) " · $links dossier(s)" else "", style = MaterialTheme.typography.labelSmall)
            }
            Icon(Icons.Outlined.ChevronRight, null)
        }
    }
}

@Composable fun EntryDetails(entry: Entry, ui: UiState, vm: CarnetViewModel, onDismiss: () -> Unit, onEdit: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }; var removeHealth by remember { mutableStateOf(false) }; var raw by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(entry.title) }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(entry.date.ifBlank { "Date non renseignée" }); Text(Clinical.summary(entry), style = MaterialTheme.typography.headlineSmall)
            Text("${entry.source.label} · ${entry.sourceLabel}", style = MaterialTheme.typography.bodySmall)
            if (!entry.active) Text("Supprimé à la source — historique conservé", color = MaterialTheme.colorScheme.error)
            if (entry.practitioner.isNotBlank()) Text(entry.practitioner)
            if (entry.notes.isNotBlank()) Text(entry.notes)
            entry.attachmentIds.forEach { id -> OutlinedButton(onClick = { vm.viewDocument(id, entry.profileId) }, enabled = !ui.busy) { Icon(Icons.Outlined.PictureAsPdf, null); Text(ui.snapshot.documents.single { it.id == id }.name) } }
            Text("Dossiers de suivi", style = MaterialTheme.typography.titleSmall)
            val folders = ui.snapshot.dossiers.filter { it.profileId == entry.profileId }
            if (folders.isEmpty()) Text("Créez un dossier dans l'onglet Dossiers.", style = MaterialTheme.typography.bodySmall)
            folders.forEach { d -> Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = Link(d.id, entry.id) in ui.snapshot.links, onCheckedChange = { vm.toggleLink(d.id, entry.id) }, enabled = !ui.busy)
                Text(d.title)
            } }
            TextButton(onClick = { raw = !raw }) { Text(if (raw) "Masquer les données structurées" else "Voir la ressource FHIR") }
            if (raw) Text(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), entry.resource), style = MaterialTheme.typography.bodySmall)
            if (entry.source == Source.MANUAL) OutlinedButton(onClick = onEdit, enabled = !ui.busy) { Text("Modifier") }
            TextButton(onClick = { confirm = true }, enabled = !ui.busy) { Text("Supprimer du carnet", color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } })
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Supprimer cet élément ?") }, text = {
        Column {
            Text("L'élément et ses liens seront retirés du carnet.")
            if (entry.source == Source.MANUAL && entry.publishedVersion > 0 && entry.publishedId.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(removeHealth, { removeHealth = it }); Text("Supprimer aussi la mesure publiée dans Health Connect.")
            } else if (entry.source == Source.HEALTH_CONNECT) Text("La source Health Connect est conservée ; une lecture complète pourra l'importer à nouveau.")
        }
    }, confirmButton = { TextButton(onClick = { vm.deleteEntry(entry.id, removeHealth); onDismiss() }) { Text("Supprimer") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuler") } })
}
