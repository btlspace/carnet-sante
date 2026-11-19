package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*

/** The medical record: one card per category, as in a health app's "medical records" screen. */
@Composable fun RecordsScreen(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit) {
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var newEntry by remember { mutableStateOf<Category?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val category = categoryName?.let { Category.valueOf(it) }
    BackHandler(enabled = category != null || searching) { if (searching) searching = false else categoryName = null }
    when {
        searching -> RecordSearch(ui, vm, onBack = { searching = false })
        category != null -> CategoryScreen(ui, vm, category, onBack = { categoryName = null }, onAdd = { if (category == Category.DOCUMENT) onPick("pdf") else newEntry = category })
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("title") {
                ScreenTitle("Carnet de santé") {
                    IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, "Rechercher dans le carnet") }
                    IconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter le carnet") }
                }
            }
            item("actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    Button(onClick = { adding = true }, enabled = !ui.busy, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Ajouter") }
                    FilledTonalButton(onClick = { onPick("pdf") }, enabled = !ui.busy, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) { Icon(Icons.Outlined.UploadFile, null); Spacer(Modifier.width(8.dp)); Text("Importer un PDF") }
                }
            }
            item("profile") { SectionLabel("Profil médical") }
            items(HealthData.profileCategories, key = { it.name }) { c -> CategoryCard(ui, c) { categoryName = c.name } }
            item("care") { SectionLabel("Consultations et résultats") }
            items(HealthData.careCategories, key = { it.name }) { c -> CategoryCard(ui, c) { categoryName = c.name } }
            item("documents") { SectionLabel("Documents") }
            item(Category.DOCUMENT.name) { CategoryCard(ui, Category.DOCUMENT) { categoryName = Category.DOCUMENT.name } }
            if (HealthData.records(ui.snapshot, ui.selectedProfile, Category.OTHER).isNotEmpty()) {
                item(Category.OTHER.name) { CategoryCard(ui, Category.OTHER) { categoryName = Category.OTHER.name } }
            }
        }
    }
    if (adding) AddRecordSheet(onDismiss = { adding = false }, onPdf = { adding = false; onPick("pdf") }, onCategory = { adding = false; newEntry = it })
    newEntry?.let { c -> EntryForm(null, c, onDismiss = { newEntry = null }) { vm.saveEntry(it); newEntry = null } }
    if (exporting) ExportDialog(Selection(ui.selectedProfile), ui.snapshot, ui.busy, { exporting = false }) { format, password -> vm.export(format, Selection(ui.selectedProfile), password); exporting = false }
}

@Composable fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp))
}

private fun count(n: Int, one: String, many: String) = if (n == 0) "Aucun $one" else "$n ${if (n > 1) many else one}"

@Composable private fun CategoryCard(ui: UiState, category: Category, onClick: () -> Unit) {
    val records = HealthData.records(ui.snapshot, ui.selectedProfile, category)
    val order = HealthData.groupOrder(category)
    // For treatments, allergies and history, what matters is what is current, not how many there were.
    val current = order?.let { o -> records.count { HealthData.group(it) == o.first() } }
    val supporting = when {
        records.isEmpty() -> "Aucun enregistrement"
        current != null && current > 0 -> "${order.first()} : " + records.filter { HealthData.group(it) == order.first() }.take(3).joinToString(", ") { it.title } + if (current > 3) "…" else ""
        else -> "${count(records.size, "enregistrement", "enregistrements")} · ${Dates.display(records.first().date, short = true).substringBefore(" ·")}"
    }
    NavCard(category.label, supporting, onClick, leading = { CategoryBadge(category) })
}

@Composable private fun CategoryScreen(ui: UiState, vm: CarnetViewModel, category: Category, onBack: () -> Unit, onAdd: () -> Unit) {
    val records = HealthData.records(ui.snapshot, ui.selectedProfile, category)
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    var analyte by rememberSaveable { mutableStateOf<String?>(null) }
    // Results referenced by an imported report are not listed on their own, but they still count for each analyte.
    val analytes = if (category == Category.LAB) HealthData.labSeries(ui.snapshot.entries.filter { it.profileId == ui.selectedProfile && it.active && it.category == Category.LAB }) else emptyMap()
    val series = analyte?.let { analytes[it] }
    BackHandler(enabled = series != null) { analyte = null }
    if (series != null) {
        AnalyteScreen(HealthData.analyteLabel(analyte!!, series), series, ui, vm, onBack = { analyte = null })
        return
    }
    Column(Modifier.fillMaxSize()) {
        SubHeader(category.label, onBack, subtitle = count(records.size, "enregistrement", "enregistrements")) {
            IconButton(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, if (category == Category.DOCUMENT) "Importer un PDF" else "Ajouter : ${category.addLabel}") }
        }
        if (records.isEmpty()) {
            EmptyState("Aucun enregistrement", emptyText(category), category.icon) {
                Button(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(if (category == Category.DOCUMENT) "Importer un PDF" else "Ajouter") }
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (analytes.isNotEmpty()) {
                item("analytes") { SectionLabel("Suivi par analyse") }
                items(analytes.entries.sortedBy { Vocabulary.key(HealthData.analyteLabel(it.key, it.value)) }, key = { "a-" + it.key }) { (key, list) ->
                    val last = list.first()
                    NavCard(HealthData.analyteLabel(key, list), "${count(list.size, "résultat", "résultats")} · ${Dates.display(last.entry.date, short = true).substringBefore(" ·")}", { analyte = key },
                        leading = { CategoryBadge(category) },
                        trailing = {
                            Text(Clinical.formatResult(last.result), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                color = if (last.result.abnormal()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        })
                }
                item("all") { SectionLabel("Tous les bilans") }
            }
            val order = HealthData.groupOrder(category)
            records.groupBy(HealthData::group).entries.sortedBy { (g, _) -> order?.indexOf(g) ?: 0 }.forEach { (group, list) ->
                if (analytes.isEmpty()) item("g-$group") { SectionLabel(group) }
                items(list, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }, showCategory = false) { detailId = e.id } }
            }
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null } }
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
            Surface(onClick = onPdf, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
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
                        Surface(onClick = { onCategory(c) }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.weight(1f).heightIn(min = 64.dp)) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CategoryBadge(c, 36.dp); Text(c.addLabel, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text("Les mesures (tension, glycémie…) se saisissent dans l'onglet Mesures, le poids et la taille dans le profil.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun RecordSearch(ui: UiState, vm: CarnetViewModel, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by remember { mutableStateOf<Category?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    val results = ui.snapshot.select(Selection(ui.selectedProfile, category, query = query)).filter(HealthData::isRecord)
    val available = HealthData.recordCategories.filter { c -> ui.snapshot.entries.any { it.profileId == ui.selectedProfile && it.active && it.category == c } }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Rechercher", onBack)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), placeholder = { Text("Titre, note, médecin…") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true, shape = RoundedCornerShape(28.dp),
            trailingIcon = if (query.isNotEmpty()) { { IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Effacer la recherche") } } } else null)
        if (available.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            available.forEach { c -> FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c.label) }, leadingIcon = { Icon(c.icon, null, Modifier.size(18.dp)) }) }
        }
        if (results.isEmpty()) EmptyState("Aucun résultat", if (query.isBlank()) "Le carnet de ce profil est vide." else "Essayez un autre mot.", Icons.Outlined.SearchOff)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(results, key = { it.id }) { e -> EntryCard(e, ui.snapshot.links.count { it.entryId == e.id }) { detailId = e.id } }
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null } }
}
