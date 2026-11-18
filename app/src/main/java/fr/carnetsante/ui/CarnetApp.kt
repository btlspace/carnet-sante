package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Input
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.carnetsante.*
import fr.carnetsante.core.*

private data class Tab(val title: String, val icon: ImageVector)
private val tabs = listOf(
    Tab("Carnet", Icons.Outlined.MedicalInformation), Tab("Dossiers", Icons.Outlined.FolderOpen),
    Tab("Tendances", Icons.AutoMirrored.Outlined.ShowChart), Tab("Réglages", Icons.Outlined.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CarnetApp(vm: CarnetViewModel, onUnlock: () -> Unit, onPick: (String) -> Unit, onHealthPermission: () -> Unit, onHealthSettings: () -> Unit, onPrivacy: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    if (!ui.unlocked) { LockScreen(ui, onUnlock); return }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var profileSheet by remember { mutableStateOf(false) }
    var addSheet by remember { mutableStateOf(false) }
    var profileForm by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    var newEntry by remember { mutableStateOf<Category?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }
    LaunchedEffect(ui.message) {
        val message = ui.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Long)
        vm.message(null)
    }
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        if (profile != null) ProfileSwitcher(profile) { profileSheet = true }
                        else Text("Carnet Santé", fontWeight = FontWeight.SemiBold)
                    },
                    actions = { IconButton(onClick = vm::lock) { Icon(Icons.Outlined.Lock, "Verrouiller le carnet") } },
                )
                if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
            }
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, item ->
                    NavigationBarItem(selected = tab == index, onClick = { tab = index }, icon = { Icon(item.icon, null) }, label = { Text(item.title) })
                }
            }
        },
        floatingActionButton = {
            if (tab == 0 && profile != null) ExtendedFloatingActionButton(
                onClick = { addSheet = true }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Ajouter") },
                expanded = true,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (profile == null && tab != 3) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                    EmptyState("Bienvenue dans votre carnet", "Commencez par votre profil, puis ajoutez ceux des membres de votre famille.", Icons.Outlined.FamilyRestroom) {
                        Button(onClick = { editingProfile = null; profileForm = true }) { Icon(Icons.Outlined.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text("Créer un profil") }
                    }
                }
            } else key(ui.selectedProfile, tab) {
                when (tab) {
                    0 -> JournalScreen(ui, vm, onAdd = { addSheet = true })
                    1 -> DossiersScreen(ui, vm)
                    2 -> TrendsScreen(ui)
                    3 -> SettingsScreen(ui, vm, onPick, onHealthPermission, onHealthSettings, onPrivacy,
                        onEditProfile = { editingProfile = profile; profileForm = true })
                }
            }
        }
    }
    if (profileSheet) ProfileSheet(ui, onDismiss = { profileSheet = false }, onSelect = { profileSheet = false; vm.selectProfile(it) },
        onAdd = { profileSheet = false; editingProfile = null; profileForm = true },
        onEdit = { profileSheet = false; editingProfile = profile; profileForm = true })
    if (addSheet) AddSheet(onDismiss = { addSheet = false }, onPdf = { addSheet = false; onPick("pdf") }, onCategory = { addSheet = false; newEntry = it })
    newEntry?.let { category -> EntryForm(null, category, onDismiss = { newEntry = null }) { vm.saveEntry(it); newEntry = null } }
    if (profileForm) ProfileForm(editingProfile, { profileForm = false }) { vm.saveProfile(it); profileForm = false }
    ui.pendingPdf?.let { pending -> PdfImportDialog(pending, ui.busy, ui.snapshot.profiles.find { it.id == pending.profileId }?.name.orEmpty(), vm::discardImport, vm::savePdf) }
    ui.preview?.let { preview -> ImportDialog(preview, ui.snapshot.profiles, ui.busy, vm::discardImport, vm::importFhir) }
    if (ui.restoreBytes != null) RestoreDialog(ui.busy, vm::discardImport, vm::restore)
    ui.viewer?.let { file -> PdfViewer(file, vm::closeViewer) }
}

@Composable private fun LockScreen(ui: UiState, onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.HealthAndSafety, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text("Carnet Santé", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
            Text("Documents, mesures et suivis de toute la famille, réunis dans un coffre sur ce téléphone.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    LockFeature(Icons.Outlined.EnhancedEncryption, "Données chiffrées", "Rien ne quitte le téléphone sans votre accord.")
                    LockFeature(Icons.Outlined.CloudOff, "Sans compte ni serveur", "Fonctionne entièrement hors ligne.")
                    LockFeature(Icons.Outlined.Fingerprint, "Votre empreinte ou votre code", "Le déverrouillage Android ouvre tous les profils.")
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onUnlock, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Icon(Icons.Outlined.LockOpen, null); Spacer(Modifier.width(10.dp)); Text("Ouvrir mon carnet", style = MaterialTheme.typography.titleMedium)
            }
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.message?.let { Notice(it, error = true) }
        }
    }
}

@Composable private fun LockFeature(icon: ImageVector, title: String, text: String) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
        supportingContent = { Text(text) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    )
}

@Composable private fun ProfileSwitcher(profile: Profile, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(28.dp)).clickable(role = Role.Button, onClickLabel = "Changer de profil", onClick = onClick).padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfileAvatar(profile.name, 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(profile.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Dates.age(profile.birthDate).ifEmpty { "Changer de profil" }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ExpandMore, null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ProfileSheet(ui: UiState, onDismiss: () -> Unit, onSelect: (String) -> Unit, onAdd: () -> Unit, onEdit: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Profils du carnet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            ui.snapshot.profiles.sortedBy { it.name.lowercase() }.forEach { p ->
                val selected = p.id == ui.selectedProfile
                ListItem(
                    headlineContent = { Text(p.name, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                    supportingContent = {
                        val count = ui.snapshot.entries.count { it.profileId == p.id && it.active }
                        Text(listOf(Dates.age(p.birthDate), "$count élément${if (count > 1) "s" else ""}").filter { it.isNotEmpty() }.joinToString(" · "))
                    },
                    leadingContent = { ProfileAvatar(p.name) },
                    trailingContent = if (selected) { { Icon(Icons.Outlined.CheckCircle, "Profil affiché", tint = MaterialTheme.colorScheme.primary) } } else null,
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.clickable(role = Role.Button) { onSelect(p.id) }.padding(horizontal = 8.dp),
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            if (ui.snapshot.profiles.any { it.id == ui.selectedProfile }) ActionItem(Icons.Outlined.Edit, "Modifier ce profil", onClick = onEdit)
            ActionItem(Icons.Outlined.PersonAdd, "Ajouter un membre de la famille", onClick = onAdd)
        }
    }
}

private val addable = listOf(Category.MEASURE, Category.CONSULTATION, Category.VACCINE, Category.LAB, Category.TREATMENT, Category.PRESCRIPTION, Category.EXAM, Category.ALLERGY, Category.CONDITION, Category.ACTIVITY)

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AddSheet(onDismiss: () -> Unit, onPdf: () -> Unit, onCategory: (Category) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Ajouter au carnet", style = MaterialTheme.typography.titleLarge)
            Surface(onClick = onPdf, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.Outlined.UploadFile, null, Modifier.size(32.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Importer un PDF", style = MaterialTheme.typography.titleMedium)
                        Text("Compte rendu, ordonnance, résultats d'analyses…", style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.Outlined.ChevronRight, null)
                }
            }
            Text("Saisir", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
            addable.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { category ->
                        Surface(onClick = { onCategory(category) }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.weight(1f).heightIn(min = 64.dp)) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CategoryBadge(category, 36.dp)
                                Text(category.addLabel, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable fun JournalScreen(ui: UiState, vm: CarnetViewModel, onAdd: () -> Unit, fixedDossier: String? = null) {
    var search by rememberSaveable { mutableStateOf("") }; var category by remember { mutableStateOf<Category?>(null) }
    var source by remember { mutableStateOf<Source?>(null) }; var from by remember { mutableStateOf<java.time.LocalDate?>(null) }; var to by remember { mutableStateOf<java.time.LocalDate?>(null) }
    var filters by remember { mutableStateOf(false) }; var groups by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }; var exporting by remember { mutableStateOf(false) }
    val selection = Selection(ui.selectedProfile, category, from?.toString().orEmpty(), to?.toString().orEmpty(), fixedDossier, source, search)
    val entries = ui.snapshot.select(selection)
    val available = remember(ui.snapshot.entries, ui.selectedProfile) { ui.snapshot.entries.filter { it.profileId == ui.selectedProfile && it.active }.map { it.category }.distinct().sortedBy { it.ordinal } }
    val advanced = listOfNotNull(source, from, to).size
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 104.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (fixedDossier == null) "Le fil de votre santé" else "Éléments du dossier", style = MaterialTheme.typography.headlineSmall)
                    Text("${entries.size} élément${if (entries.size > 1) "s" else ""}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter la sélection") }
            }
        }
        item("search") {
            OutlinedTextField(
                search, { search = it }, Modifier.fillMaxWidth(), placeholder = { Text("Rechercher dans le carnet") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true, shape = RoundedCornerShape(28.dp),
                trailingIcon = if (search.isNotEmpty()) { { IconButton(onClick = { search = "" }) { Icon(Icons.Outlined.Close, "Effacer la recherche") } } } else null,
            )
        }
        item("chips") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filters || advanced > 0, onClick = { filters = !filters }, label = { Text(if (advanced > 0) "Filtres ($advanced)" else "Filtres") },
                    leadingIcon = { Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp)) })
                FilterChip(selected = groups, onClick = { groups = !groups }, label = { Text("Par rubrique") })
                if (available.size > 1) available.forEach { c ->
                    FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c.label) },
                        leadingIcon = { Icon(c.icon, null, Modifier.size(18.dp)) })
                }
            }
        }
        if (filters) item("filters") {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceField("Rubrique", category?.name ?: "all", listOf("all" to "Toutes les rubriques") + Category.entries.map { it.name to it.label }) { category = if (it == "all") null else Category.valueOf(it) }
                    ChoiceField("Source", source?.name ?: "all", listOf("all" to "Toutes les sources") + Source.entries.map { it.name to it.label }) { source = if (it == "all") null else Source.valueOf(it) }
                    DateField("Depuis le", from, { from = it }, allowClear = true, placeholder = "Toutes dates")
                    DateField("Jusqu'au", to, { to = it }, allowClear = true, placeholder = "Aujourd'hui")
                    if (advanced > 0 || category != null) TextButton(onClick = { category = null; source = null; from = null; to = null }) { Text("Réinitialiser les filtres") }
                }
            }
        }
        if (entries.isEmpty()) item("empty") {
            if (search.isNotEmpty() || category != null || advanced > 0) EmptyState("Aucun résultat", "Modifiez la recherche ou les filtres.", Icons.Outlined.SearchOff)
            else EmptyState("Votre histoire de santé commence ici", "Ajoutez une mesure, un vaccin, une consultation ou un document PDF.", Icons.Outlined.AutoStories) {
                Button(onClick = onAdd) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Ajouter un élément") }
            }
        } else {
            val sections = if (groups) entries.groupBy { it.category }.toList().sortedBy { it.first.ordinal }.map { (c, list) -> c.label to list }
                else entries.groupBy { Dates.monthHeading(it.date) }.toList()
            sections.forEach { (heading, records) ->
                item("header-$heading") { Text(heading, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 10.dp, start = 4.dp)) }
                items(records, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }) { detailId = e.id } }
            }
        }
    }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null } }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    if (exporting) ExportDialog(selection, ui.snapshot, ui.busy, { exporting = false }) { format, password -> vm.export(format, selection, password); exporting = false }
}

@Composable fun EntryCard(entry: Entry, links: Int, onClick: () -> Unit) {
    Card(onClick = onClick, shape = MaterialTheme.shapes.medium, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(entry.category)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(Dates.display(entry.date, short = true), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val meta = buildList {
                    add(entry.category.label)
                    if (entry.attachmentIds.isNotEmpty()) add("PDF")
                    if (links > 0) add("$links dossier${if (links > 1) "s" else ""}")
                    if (entry.source != Source.MANUAL) add(entry.source.label)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entry.attachmentIds.isNotEmpty()) Icon(Icons.Outlined.AttachFile, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!entry.active) Text("Supprimé à la source", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            val value = Clinical.summary(entry)
            if (value.isNotBlank()) Text(value, style = if (value.length > 9) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.End, modifier = Modifier.padding(start = 12.dp).widthIn(max = 128.dp))
        }
    }
}

@Composable fun EntryDetails(entry: Entry, ui: UiState, vm: CarnetViewModel, onDismiss: () -> Unit, onEdit: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }; var removeHealth by remember { mutableStateOf(false) }; var raw by remember { mutableStateOf(false) }
    FullScreenDialog(entry.category.addLabel, onDismiss, actions = {
        if (entry.source == Source.MANUAL) IconButton(onClick = onEdit, enabled = !ui.busy) { Icon(Icons.Outlined.Edit, "Modifier") }
        IconButton(onClick = { confirm = true }, enabled = !ui.busy) { Icon(Icons.Outlined.DeleteOutline, "Supprimer du carnet") }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CategoryBadge(entry.category, 52.dp)
            Column(Modifier.weight(1f)) {
                Text(entry.title, style = MaterialTheme.typography.headlineSmall)
                Text(Dates.display(entry.date), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val value = Clinical.summary(entry)
        if (value.isNotBlank()) Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Valeur", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        if (!entry.active) Notice("Supprimé à la source : l'historique est conservé dans le carnet.", error = true)
        Section("Informations") {
            DetailRow(Icons.Outlined.Category, "Rubrique", entry.category.label)
            if (entry.practitioner.isNotBlank()) DetailRow(Icons.Outlined.Person, "Professionnel", entry.practitioner)
            DetailRow(Icons.AutoMirrored.Outlined.Input, "Source", listOf(entry.source.label, entry.sourceLabel).filter { it.isNotBlank() }.distinct().joinToString(" · "))
            if (entry.notes.isNotBlank()) DetailRow(Icons.AutoMirrored.Outlined.Notes, "Notes", entry.notes)
        }
        if (entry.attachmentIds.isNotEmpty()) Section("Documents") {
            entry.attachmentIds.forEach { id ->
                val name = ui.snapshot.documents.find { it.id == id }?.name ?: "Document"
                ActionItem(Icons.Outlined.PictureAsPdf, name, "Ouvrir dans le lecteur sécurisé", enabled = !ui.busy) { vm.viewDocument(id, entry.profileId) }
            }
        }
        Section("Dossiers de suivi") {
            val folders = ui.snapshot.dossiers.filter { it.profileId == entry.profileId }
            if (folders.isEmpty()) Text("Créez un dossier dans l'onglet Dossiers pour y regrouper cet élément.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            folders.forEach { d -> CheckRow(d.title, Link(d.id, entry.id) in ui.snapshot.links, { vm.toggleLink(d.id, entry.id) }, enabled = !ui.busy) }
        }
        TextButton(onClick = { raw = !raw }) {
            Icon(Icons.Outlined.Code, null); Spacer(Modifier.width(8.dp))
            Text(if (raw) "Masquer les données techniques" else "Voir la ressource FHIR")
        }
        if (raw) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
            Text(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), entry.resource),
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp))
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, icon = { Icon(Icons.Outlined.DeleteOutline, null) }, title = { Text("Supprimer cet élément ?") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("L'élément et ses liens seront retirés du carnet.")
            if (entry.source == Source.MANUAL && entry.publishedVersion > 0 && entry.publishedId.isNotBlank()) CheckRow("Supprimer aussi la mesure publiée dans Health Connect", removeHealth, { removeHealth = it })
            else if (entry.source == Source.HEALTH_CONNECT) Text("La source Health Connect est conservée ; une lecture complète pourra l'importer à nouveau.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { vm.deleteEntry(entry.id, removeHealth); onDismiss() }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuler") } })
}

@Composable private fun DetailRow(icon: ImageVector, label: String, value: String) {
    ListItem(
        overlineContent = { Text(label) }, headlineContent = { Text(value) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    )
}

