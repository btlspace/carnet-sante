package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import fr.carnetsante.*
import fr.carnetsante.core.*

/**
 * The medical record. "Résumé" answers what a carer asks first (allergies, current treatments, history), flags the
 * latest lab report when it has out-of-range results, then lists the categories. "Historique" is the same record
 * as one timeline: vaccines, consultations, reports and documents, most recent first. [onAllowNotifications] asks Android
 * when a treatment's reminder is switched on while notifications are off.
 */
@Composable fun RecordsScreen(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onAllowNotifications: () -> Unit = {}) {
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    var dossiers by rememberSaveable { mutableStateOf(false) }
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var newEntry by remember { mutableStateOf<Category?>(null) }
    var exportFormat by remember { mutableStateOf<String?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    val category = categoryName?.let { Category.valueOf(it) }
    val backup by vm.backups.state.collectAsStateWithLifecycle()
    BackHandler(enabled = category != null || searching || dossiers) { if (searching) searching = false else if (dossiers) dossiers = false else categoryName = null }
    when {
        searching -> RecordSearch(ui, vm, onAllowNotifications, onBack = { searching = false })
        dossiers -> DossiersScreen(ui, vm, onAllowNotifications, onBack = { dossiers = false })
        category != null -> CategoryScreen(ui, vm, category, onAllowNotifications, onBack = { categoryName = null }, onAdd = { if (category == Category.DOCUMENT) onPick("pdf") else newEntry = category })
        else -> Box(Modifier.fillMaxSize()) {
            // The bottom padding leaves the last card clear of the "Ajouter" button.
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("title") {
                    ScreenTitle("Carnet de santé") {
                        IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, "Rechercher dans le carnet") }
                        IconButton(onClick = { exportFormat = "pdf" }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter le carnet") }
                    }
                }
                item("view") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = !history, onClick = { history = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Résumé") }
                        SegmentedButton(selected = history, onClick = { history = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Historique") }
                    }
                }
                if (history) historyItems(ui, filterName?.let { Category.valueOf(it) }, { filterName = it?.name }) { detailId = it }
                else summaryItems(ui, vm, backup, { exportFormat = "backup" }, { categoryName = it.name }, { dossiers = true }) { detailId = it }
            }
            ExtendedFloatingActionButton(
                onClick = { if (!ui.busy) adding = true }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Ajouter") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }
    if (adding) AddRecordSheet(onDismiss = { adding = false }, onPdf = { adding = false; onPick("pdf") }, onCategory = { adding = false; newEntry = it })
    newEntry?.let { c -> EntryForm(null, c, onDismiss = { newEntry = null }, notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { vm.saveEntry(it); newEntry = null } }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }, notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { vm.saveEntry(it, e); editing = null } }
    exportFormat?.let { initial -> ExportDialog(ui.selectedProfile, ui.snapshot, ui.busy, { exportFormat = null }, initialFormat = initial) { format, selection, password -> vm.export(format, selection, password); exportFormat = null } }
}

private fun count(n: Int, one: String, many: String) = if (n == 0) "Aucun $one" else "$n ${if (n > 1) many else one}"
private fun day(entry: Entry) = Dates.display(entry.date, short = true).substringBefore(" ·")

private fun LazyListScope.summaryItems(ui: UiState, vm: CarnetViewModel, backup: BackupState, onBackup: () -> Unit, onCategory: (Category) -> Unit, onDossiers: () -> Unit, onOpen: (String) -> Unit) {
    val today = LocalDate.now(); val advice = BackupPolicy.advice(backup, today, ui.snapshot.profiles.isNotEmpty())
    if (advice != BackupAdvice.NONE) item("backup") { BackupCard(backup, advice, today, onBackup, onLater = vm::snoozeBackup) }
    item("essentials") {
        CarnetCard {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("L'ESSENTIEL", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Text("À montrer à un soignant", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HealthData.essentialCategories.forEachIndexed { index, c ->
                if (index > 0) RowDivider()
                EssentialRow(c, HealthData.current(ui.snapshot, ui.selectedProfile, c)) { onCategory(c) }
            }
        }
    }
    HealthData.latestAbnormalReport(ui.snapshot, ui.selectedProfile)?.let { (report, abnormal) ->
        item("alert") {
            CarnetCard(onClick = { onOpen(report.id) }, color = MaterialTheme.colorScheme.errorContainer, border = false) {
                ListRow(
                    if (abnormal > 1) "$abnormal résultats hors normes" else "1 résultat hors normes", supporting = "${report.title} · ${day(report)}", chevron = true,
                    modifier = Modifier.padding(vertical = 4.dp),
                    leading = {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.error)
                        }
                    },
                )
            }
        }
    }
    item("categories") { SectionLabel("Rubriques") }
    val others = HealthData.records(ui.snapshot, ui.selectedProfile, Category.OTHER).isNotEmpty()
    items((HealthData.browseCategories + if (others) listOf(Category.OTHER) else emptyList()).chunked(2), key = { it.first().name }) { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { c -> CategoryTile(c, HealthData.records(ui.snapshot, ui.selectedProfile, c), Modifier.weight(1f)) { onCategory(c) } }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    item("dossiers-label") { SectionLabel("Dossiers de suivi") }
    item("dossiers") {
        val scheme = MaterialTheme.colorScheme
        CarnetCard { ListRow("Dossiers de suivi", supporting = count(ui.snapshot.dossiers.count { it.profileId == ui.selectedProfile }, "dossier", "dossiers"), onClick = onDossiers, leading = { IconBadge(Icons.Outlined.FolderOpen, Tone(scheme.tertiaryContainer, scheme.onTertiaryContainer)) }) }
    }
}

/** One line of "L'essentiel": what is current in a category, or that nothing is recorded. Always opens the category. */
@Composable private fun EssentialRow(category: Category, current: List<Entry>, onClick: () -> Unit) {
    val severe = category == Category.ALLERGY && current.any { Clinical.details(it)["criticality"] == "high" }
    val scheme = MaterialTheme.colorScheme
    val tone = if (severe) Tone(scheme.errorContainer, scheme.error) else Tone(scheme.surfaceContainerHigh, scheme.primary)
    val (heading, none) = when (category) {
        Category.ALLERGY -> (if (current.size > 1) "Allergies" else "Allergie") to "Aucune allergie enregistrée"
        Category.TREATMENT -> (if (current.size > 1) "Traitements en cours" else "Traitement en cours") to "Aucun traitement en cours"
        else -> (if (current.size > 1) "Antécédents actuels" else "Antécédent actuel") to "Aucun antécédent actuel"
    }
    val detail = when {
        severe -> "gravité élevée"
        category == Category.TREATMENT && current.size == 1 -> Clinical.details(current.single()).let { d -> listOfNotNull(d["dose"], d["frequency"]).filter { it.isNotBlank() }.joinToString(", ") }
        else -> ""
    }
    if (current.isEmpty()) ListRow(none, overline = category.label, onClick = onClick, strong = false, leading = { IconBadge(category.icon, tone) })
    else ListRow(
        current.take(3).joinToString(", ") { it.title } + if (current.size > 3) "…" else "", onClick = onClick,
        overline = listOf(heading, detail).filter { it.isNotBlank() }.joinToString(" · "), leading = { IconBadge(category.icon, tone) },
    )
}

@Composable private fun CategoryTile(category: Category, records: List<Entry>, modifier: Modifier, onClick: () -> Unit) {
    val empty = records.isEmpty()
    CarnetCard(modifier, onClick = onClick, color = if (empty) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(category.icon, null, tint = if (empty) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(category.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (empty) "Aucun élément" else "${records.size} · ${day(records.first())}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun LazyListScope.historyItems(ui: UiState, filter: Category?, onFilter: (Category?) -> Unit, onOpen: (String) -> Unit) {
    val all = HealthData.timeline(ui.snapshot, ui.selectedProfile)
    if (all.isEmpty()) {
        item("history-empty") { EmptyState("Rien pour l'instant", "Les vaccins, consultations, bilans et documents apparaîtront ici, du plus récent au plus ancien.", Icons.Outlined.Timeline) }
        return
    }
    val present = HealthData.recordCategories.filter { c -> all.any { (_, list) -> list.any { it.category == c } } }
    // A filter left on a category that has just been emptied falls back to everything.
    val active = filter?.takeIf { it in present }
    if (present.size > 1) item("history-filters") {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = active == null, onClick = { onFilter(null) }, label = { Text("Tout") }, leadingIcon = if (active == null) { { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) } } else null)
            present.forEach { c ->
                FilterChip(selected = active == c, onClick = { onFilter(if (active == c) null else c) }, label = { Text(c.label) },
                    leadingIcon = { Icon(if (active == c) Icons.Outlined.Check else c.icon, null, Modifier.size(18.dp)) })
            }
        }
    }
    val shown = if (active == null) all else HealthData.timeline(ui.snapshot, ui.selectedProfile, active)
    shown.forEach { (year, list) ->
        item("history-$year") {
            Column {
                SectionLabel(year, Modifier.padding(bottom = 8.dp))
                list.forEachIndexed { index, entry -> TimelineRow(entry, first = index == 0, last = index == list.lastIndex) { onOpen(entry.id) } }
            }
        }
    }
}

/** One event of the timeline: the category badge on a vertical rail, then date, kind, title and what stands out. */
@Composable private fun TimelineRow(entry: Entry, first: Boolean, last: Boolean, onClick: () -> Unit) {
    val rail = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(40.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            if (!first) Box(Modifier.width(2.dp).height(12.dp).background(rail))
            if (!last) Box(Modifier.padding(top = 30.dp).width(2.dp).fillMaxHeight().background(rail))
            Box(Modifier.padding(top = 10.dp)) { CategoryBadge(entry.category, 40.dp) }
        }
        CarnetCard(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 10.dp), onClick = onClick) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val abnormal = if (entry.category == Category.LAB) Clinical.results(entry).count { it.abnormal() } else 0
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${day(entry)} · ${entry.category.addLabel}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val detail = listOf(if (entry.category == Category.LAB) "" else HealthData.subtitle(entry), entry.practitioner, if (entry.attachmentIds.isNotEmpty()) "PDF joint" else "").filter { it.isNotBlank() }.joinToString(" · ")
                    if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (abnormal > 0) StatusTag("$abnormal hors normes", TagTone.ALERT, Icons.Outlined.ArrowUpward, Modifier.padding(top = 4.dp))
                }
                val value = HealthData.summary(entry)
                if (value.isNotBlank()) Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 104.dp))
            }
        }
    }
}

@Composable private fun CategoryScreen(ui: UiState, vm: CarnetViewModel, category: Category, onAllowNotifications: () -> Unit, onBack: () -> Unit, onAdd: () -> Unit) {
    val records = HealthData.records(ui.snapshot, ui.selectedProfile, category)
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    var analyte by rememberSaveable { mutableStateOf<String?>(null) }
    var byReport by rememberSaveable { mutableStateOf(false) }
    // Results referenced by an imported report are not listed on their own, but they still count for each analyte.
    val analytes = if (category == Category.LAB) HealthData.labSeries(ui.snapshot.entries.filter { it.profileId == ui.selectedProfile && it.active && it.category == Category.LAB }) else emptyMap()
    val series = analyte?.let { analytes[it] }
    BackHandler(enabled = series != null) { analyte = null }
    if (series != null) {
        AnalyteScreen(HealthData.analyteLabel(analyte!!, series), series, ui, vm, onBack = { analyte = null })
        return
    }
    val subtitle = if (analytes.isNotEmpty()) "${count(records.size, "bilan", "bilans")} · ${analytes.size} analyse${if (analytes.size > 1) "s" else ""} suivie${if (analytes.size > 1) "s" else ""}"
        else count(records.size, "enregistrement", "enregistrements")
    Column(Modifier.fillMaxSize()) {
        SubHeader(category.label, onBack, subtitle = subtitle) {
            IconButton(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, if (category == Category.DOCUMENT) "Importer un PDF" else "Ajouter : ${category.addLabel}") }
        }
        if (records.isEmpty()) {
            EmptyState("Aucun enregistrement", emptyText(category), category.icon) {
                Button(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(if (category == Category.DOCUMENT) "Importer un PDF" else "Ajouter") }
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (analytes.isNotEmpty()) item("mode") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    SegmentedButton(selected = !byReport, onClick = { byReport = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Par analyse") }
                    SegmentedButton(selected = byReport, onClick = { byReport = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Par bilan") }
                }
            }
            if (analytes.isNotEmpty() && !byReport) {
                // What is out of range comes first, with its position against the laboratory's range.
                val (out, rest) = analytes.entries.sortedBy { Vocabulary.key(HealthData.analyteLabel(it.key, it.value)) }.partition { it.value.first().result.abnormal() }
                fun supporting(list: List<HealthData.LabPoint>) = "${day(list.first().entry)} · ${count(list.size, "résultat", "résultats")}"
                if (out.isNotEmpty()) {
                    item("out") { SectionLabel("Hors normes · ${out.size}") }
                    items(out, key = { "a-" + it.key }) { (key, list) ->
                        CarnetCard(onClick = { analyte = key }) { ResultHighlight(list.first().result, title = HealthData.analyteLabel(key, list), supporting = supporting(list), chevron = true) }
                    }
                }
                if (rest.isNotEmpty()) {
                    item("rest") { SectionLabel((if (rest.all { it.value.first().result.flag() == "N" }) "Dans les normes" else if (out.isEmpty()) "Analyses suivies" else "Autres analyses") + " · ${rest.size}") }
                    item("rest-list") {
                        CarnetCard {
                            rest.forEachIndexed { index, (key, list) ->
                                if (index > 0) RowDivider()
                                ListRow(HealthData.analyteLabel(key, list), supporting = supporting(list), onClick = { analyte = key }) { ValueText(Clinical.formatResult(list.first().result), modifier = Modifier.widthIn(max = 132.dp)) }
                            }
                        }
                    }
                }
            } else {
                val order = HealthData.groupOrder(category)
                records.groupBy(HealthData::group).entries.sortedBy { (g, _) -> order?.indexOf(g) ?: 0 }.forEach { (group, list) ->
                    item("g-$group") { SectionLabel(group) }
                    items(list, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }, showCategory = false) { detailId = e.id } }
                }
            }
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }, notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { vm.saveEntry(it, e); editing = null } }
}

private fun emptyText(category: Category) = when (category) {
    Category.VACCINE -> "Ajoutez les vaccins reçus, avec leur date, même approximative."
    Category.ALLERGY -> "Notez les allergies et intolérances connues."
    Category.CONDITION -> "Antécédents médicaux et chirurgicaux, maladies chroniques."
    Category.TREATMENT -> "Médicaments pris actuellement ou par le passé, avec dose, fréquence et statut."
    Category.PRESCRIPTION -> "Ordonnances reçues, à saisir ou à importer en PDF."
    Category.CONSULTATION -> "Rendez-vous médicaux et leurs comptes rendus."
    Category.LAB -> "Bilans sanguins et analyses : saisissez les résultats (bilans types disponibles) ou importez le compte rendu en PDF."
    Category.EXAM -> "Imagerie et explorations : radio, IRM, échographie, ECG… avec la conclusion du compte rendu."
    Category.DOCUMENT -> "Importez un PDF : il est chiffré dans le coffre."
    else -> "Rien dans cette rubrique pour l'instant."
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AddRecordSheet(onDismiss: () -> Unit, onPdf: () -> Unit, onCategory: (Category) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Ajouter au carnet", style = MaterialTheme.typography.titleLarge)
            CarnetCard(onClick = onPdf, color = MaterialTheme.colorScheme.primaryContainer, border = false) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.Outlined.UploadFile, null, Modifier.size(32.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Importer un PDF", style = MaterialTheme.typography.titleMedium)
                        Text("Compte rendu, ordonnance, résultats d'analyses…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            HealthData.addableCategories.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { c ->
                        CarnetCard(Modifier.weight(1f), onClick = { onCategory(c) }) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CategoryBadge(c, 36.dp); Text(c.addLabel, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text("Les mesures (tension, glycémie…) se saisissent dans l'onglet Mesures, le poids et la taille dans votre profil (touchez votre nom en haut de l'écran, puis Profil et réglages).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun RecordSearch(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by remember { mutableStateOf<Category?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    val results = ui.snapshot.select(Selection(ui.selectedProfile, category, query = query)).filter(HealthData::isRecord)
    val available = HealthData.recordCategories.filter { c -> ui.snapshot.entries.any { it.profileId == ui.selectedProfile && it.active && it.category == c } }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Rechercher", onBack)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("Titre, note, médecin…") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true, shape = RoundedCornerShape(28.dp),
            trailingIcon = if (query.isNotEmpty()) { { IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Effacer la recherche") } } } else null)
        if (available.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            available.forEach { c -> FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c.label) }, leadingIcon = { Icon(c.icon, null, Modifier.size(18.dp)) }) }
        }
        if (results.isEmpty()) EmptyState("Aucun résultat", if (query.isBlank()) "Le carnet de ce profil est vide." else "Essayez un autre mot.", Icons.Outlined.SearchOff)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(results, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }) { detailId = e.id } }
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }, notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { vm.saveEntry(it, e); editing = null } }
}
