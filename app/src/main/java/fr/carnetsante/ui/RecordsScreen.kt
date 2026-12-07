package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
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
    var directoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var history by rememberSaveable { mutableStateOf(false) }
    var dossiers by rememberSaveable { mutableStateOf(false) }
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var newEntry by remember { mutableStateOf<Category?>(null) }
    var newAppointment by remember { mutableStateOf(false) }
    var newPregnancy by remember { mutableStateOf(false) }
    var exportFormat by remember { mutableStateOf<String?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    val category = categoryName?.let { Category.valueOf(it) }
    val directory = directoryName?.let { DirectoryKind.valueOf(it) }
    // Kept here, above the pages opened from the list: coming back finds the list where it was left.
    val listState = rememberLazyListState()
    BackHandler(enabled = category != null || dossiers || directory != null) { if (dossiers) dossiers = false else if (directory != null) directoryName = null else categoryName = null }
    when {
        dossiers -> DossiersScreen(ui, vm, onAllowNotifications, onBack = { dossiers = false })
        directory != null -> DirectoryListScreen(ui, vm, directory, onBack = { directoryName = null }, onAllowNotifications)
        category != null -> CategoryScreen(ui, vm, category, onAllowNotifications, onBack = { categoryName = null }, onAdd = { if (category == Category.DOCUMENT) onPick("pdf") else newEntry = category })
        else -> Box(Modifier.fillMaxSize()) {
            // The export sits in the shell's bar: no row of icons under it.
            TabBarActions { IconButton(onClick = { exportFormat = "" }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter") } }
            // The bottom padding leaves the last card clear of the "Ajouter" button.
            val filter = filterName?.let { Category.valueOf(it) }
            val timeline = if (history) remember(ui.snapshot, ui.selectedProfile, filter) { historyOf(ui, filter) } else null
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(BLOCK_GAP)) {
                item("title") { ScreenTitle("Carnet de santé") }
                item("view") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = !history, onClick = { history = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Résumé") }
                        SegmentedButton(selected = history, onClick = { history = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Historique") }
                    }
                }
                if (timeline != null) historyItems(timeline, { filterName = it?.name }) { detailId = it }
                else summaryItems(ui, { categoryName = it.name }, { dossiers = true }, { directoryName = it.name }) { detailId = it }
            }
            // Above the title and the Résumé / Historique switch (2 items); the track stops above the « Ajouter » button.
            if (timeline != null) DateScrubber(listState, remember(timeline) { timeline.marks(lead = 2) }, Modifier.padding(bottom = 88.dp))
            HidingAddFab({ adding = true }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
        }
    }
    if (adding) AddRecordSheet(onDismiss = { adding = false }, onPdf = { adding = false; onPick("pdf") }, onCategory = { adding = false; newEntry = it },
        onAppointment = { adding = false; newAppointment = true }, onScan = { adding = false; vm.openScanner() },
        onPregnancy = if (pregnancyOffered(ui)) { { adding = false; newPregnancy = true } } else null)
    if (newPregnancy) VaultPregnancyForm(null, ui.selectedProfile, vm) { newPregnancy = false }
    if (newAppointment) VaultEntryForm(null, ui, vm, onClose = { newAppointment = false }, initialCategory = Category.CONSULTATION,
        initialInput = ClinicalInput(Category.CONSULTATION, "", LocalDate.now().plusDays(1).toString()), onAllowNotifications = onAllowNotifications)
    newEntry?.let { c -> VaultEntryForm(null, ui, vm, onClose = { newEntry = null }, initialCategory = c, onAllowNotifications = onAllowNotifications) }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications) } }
    editing?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editing = null }, onAllowNotifications = onAllowNotifications) }
    exportFormat?.let { initial -> ExportMenu(ui, vm, { exportFormat = null }, initial = initial.ifEmpty { null }, onQr = vm::openQrSummary) }
}

private fun count(n: Int, one: String, many: String) = if (n == 0) "Aucun $one" else "$n ${if (n > 1) many else one}"
/** « 12 mars 2026 » from a stored date, without its time. */
internal fun day(entry: Entry) = Dates.display(entry.date, short = true).substringBefore(" ·")
/** « Rappel en retard depuis le 20 oct. 2026 », « Rappel dans 12 jours, le 14 déc. 2026 », « Rappel aujourd'hui ». */
internal fun boosterText(due: VaccineDue, today: LocalDate): String {
    val date = Dates.display(due.date.toString(), short = true)
    val days = java.time.temporal.ChronoUnit.DAYS.between(today, due.date)
    return when {
        days < 0 -> "Rappel en retard depuis le $date"
        days == 0L -> "Rappel prévu aujourd'hui"
        days == 1L -> "Rappel prévu demain"
        else -> "Rappel dans $days jours, le $date"
    }
}

private fun LazyListScope.summaryItems(ui: UiState, onCategory: (Category) -> Unit, onDossiers: () -> Unit, onDirectory: (DirectoryKind) -> Unit, onOpen: (String) -> Unit) {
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
    item("directory-label") { SectionLabel("Répertoire") }
    item("directory") { DirectoryEntryCard(ui, onDirectory) }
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
    // Under « gravité élevée » only the severe allergies are named; the others are counted.
    val named = if (severe) current.filter { Clinical.details(it)["criticality"] == "high" } else current
    val others = current.size - named.size
    val detail = when {
        severe -> "gravité élevée" + if (others > 0) " · $others autre${if (others > 1) "s" else ""}" else ""
        category == Category.TREATMENT && current.size == 1 -> Clinical.details(current.single()).let { d -> listOfNotNull(d["dose"], d["frequency"]).filter { it.isNotBlank() }.joinToString(" · ") }
        else -> ""
    }
    if (current.isEmpty()) ListRow(none, overline = category.label, onClick = onClick, strong = false, leading = { IconBadge(category.icon, tone) })
    else ListRow(
        named.take(3).joinToString(", ") { it.title } + if (named.size > 3) "…" else "", onClick = onClick,
        overline = listOf(heading, detail).filter { it.isNotBlank() }.joinToString(" · "), leading = { IconBadge(category.icon, tone) },
    )
}

@Composable private fun CategoryTile(category: Category, records: List<Entry>, modifier: Modifier, onClick: () -> Unit) {
    val empty = records.isEmpty()
    CarnetCard(modifier, onClick = onClick, color = if (empty) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(category.icon, null, tint = if (empty) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                MiddleText(category.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                MiddleText(if (empty) "Aucun élément" else "${records.size} · ${day(records.first())}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** What the Historique shows: the categories present (for the filters), the active filter, and the blocks per year. */
private class History(val empty: Boolean, val present: List<Category>, val active: Category?, val years: List<Pair<String, List<List<Entry>>>>) {
    /** The date scrubber's marks (rule 26), on the lazy indexes of [historyItems] after [lead] items above it. */
    fun marks(lead: Int): List<DateRail.Mark> {
        if (empty) return emptyList()
        var index = lead + (if (present.size > 1) 1 else 0)
        return DateRail.marks(years.flatMap { (_, blocks) -> index++; blocks.map { b -> index++ to DateRail.month(b.first().date) } })
    }
}

private fun historyOf(ui: UiState, filter: Category?): History {
    val all = HealthData.timeline(ui.snapshot, ui.selectedProfile)
    if (all.isEmpty()) return History(true, emptyList(), null, emptyList())
    val present = HealthData.recordCategories.filter { c -> all.any { (_, list) -> list.any { it.category == c } } }
    // A filter left on a category that has just been emptied falls back to everything.
    val active = filter?.takeIf { it in present }
    return History(false, present, active, HealthData.timelineBlocks(ui.snapshot, ui.selectedProfile, active))
}

private fun LazyListScope.historyItems(history: History, onFilter: (Category?) -> Unit, onOpen: (String) -> Unit) {
    if (history.empty) {
        item("history-empty") { EmptyState("Rien pour l'instant", "Les vaccins, consultations, bilans et documents apparaîtront ici, du plus récent au plus ancien.", Icons.Outlined.Timeline) }
        return
    }
    val present = history.present
    val active = history.active
    if (present.size > 1) item("history-filters") {
        SlidingRow(Modifier.fillMaxWidth()) {
            FilterChip(selected = active == null, onClick = { onFilter(null) }, label = { Text("Tout") }, leadingIcon = if (active == null) { { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) } } else null)
            present.forEach { c ->
                FilterChip(selected = active == c, onClick = { onFilter(if (active == c) null else c) }, label = { Text(c.label) },
                    leadingIcon = { Icon(if (active == c) Icons.Outlined.Check else c.icon, null, Modifier.size(18.dp)) })
            }
        }
    }
    // One lazy item per block, so that a long history is composed as it scrolls and the date scrubber can reach each month.
    history.years.forEach { (year, blocks) ->
        item("history-$year") { SectionLabel(year) }
        itemsIndexed(blocks, key = { _, block -> "history-" + block.first().id }) { index, block ->
            TimelineBlock(block, first = index == 0, last = index == blocks.lastIndex, onOpen = onOpen)
        }
    }
}

/**
 * One block of the timeline: the category badge of its head on a vertical rail, then one card. A lone record is the
 * card itself (date, kind, title and what stands out). Records of the same day linked to it follow as rows of the same
 * card, separated by a thin line, each with a small category badge, its title and a short detail; each row opens alone.
 */
@Composable private fun TimelineBlock(block: List<Entry>, first: Boolean, last: Boolean, onOpen: (String) -> Unit) {
    val rail = MaterialTheme.colorScheme.outlineVariant
    val head = block.first()
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(40.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            // Each block is its own lazy item: the rail reaches up through the list's 12 dp gap to the block above.
            if (!first) Box(Modifier.offset(y = (-BLOCK_GAP)).width(2.dp).height(BLOCK_GAP + 12.dp).background(rail))
            if (!last) Box(Modifier.padding(top = 30.dp).width(2.dp).fillMaxHeight().background(rail))
            Box(Modifier.padding(top = 10.dp)) { CategoryBadge(head.category, 40.dp) }
        }
        val card = Modifier.weight(1f)
        if (block.size == 1) CarnetCard(card, onClick = { onOpen(head.id) }) { TimelineHead(head) }
        else CarnetCard(card) {
            Box(Modifier.clickable(onClickLabel = "Ouvrir", role = Role.Button) { onOpen(head.id) }) { TimelineHead(head) }
            block.drop(1).forEach { entry ->
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                TimelineLinkedRow(entry) { onOpen(entry.id) }
            }
        }
    }
}

/** The card content of a record in the timeline: date, kind, title and what stands out. */
@Composable private fun TimelineHead(entry: Entry) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val abnormal = if (entry.category == Category.LAB) Clinical.results(entry).count { it.abnormal() } else 0
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MiddleText("${day(entry)} · ${entry.category.addLabel}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            MiddleText(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            val detail = listOf(if (entry.category == Category.LAB) "" else HealthData.subtitle(entry), entry.practitioner, if (entry.attachmentIds.isNotEmpty()) "PDF joint" else "").filter { it.isNotBlank() }.joinToString(" · ")
            if (detail.isNotEmpty()) MiddleText(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            if (abnormal > 0) StatusTag("$abnormal hors normes", TagTone.ALERT, Icons.Outlined.ArrowUpward, Modifier.padding(top = 4.dp))
        }
        val value = HealthData.summary(entry)
        if (value.isNotBlank()) MiddleText(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, modifier = Modifier.widthIn(max = 104.dp))
    }
}

/** A record of the same day linked to the head of its block: small category badge, title and a short detail. */
@Composable private fun TimelineLinkedRow(entry: Entry, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = "Ouvrir", role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CategoryBadge(entry.category, 24.dp)
        Column(Modifier.weight(1f)) {
            MiddleText(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            val abnormal = if (entry.category == Category.LAB) Clinical.results(entry).count { it.abnormal() } else 0
            val detail = listOf(if (abnormal > 0) "$abnormal hors normes" else if (entry.category == Category.LAB) "" else HealthData.subtitle(entry), if (entry.attachmentIds.isNotEmpty()) "PDF joint" else "")
                .filter { it.isNotBlank() }.joinToString(" · ")
            if (detail.isNotEmpty()) MiddleText(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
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
    var query by rememberSaveable(category) { mutableStateOf("") }
    var sort by rememberSaveable(category) { mutableStateOf(HealthData.RecordSort.RECENT) }
    var practitioner by rememberSaveable(category) { mutableStateOf<String?>(null) }
    var withPdf by rememberSaveable(category) { mutableStateOf(false) }
    val practitioners = remember(records) { HealthData.practitioners(records).take(3) }
    val linkCounts = remember(ui.snapshot) { HealthData.linkCounts(ui.snapshot) }
    val subtitle = if (analytes.isNotEmpty()) "${count(records.size, "bilan", "bilans")} · ${analytes.size} analyse${if (analytes.size > 1) "s" else ""} suivie${if (analytes.size > 1) "s" else ""}"
        else count(records.size, "enregistrement", "enregistrements")
    // Search, sort and filters (mockup « Liste d'une rubrique », rule 20), once the list is long enough to need them.
    // An active search or filter keeps them, so it can always be cleared.
    val byAnalyte = analytes.isNotEmpty() && !byReport
    val filtered = query.isNotEmpty() || practitioner != null || withPdf
    val tools = !byAnalyte && (records.size >= LIST_TOOLS_FROM || filtered)
    val groups = if (byAnalyte) emptyList() else HealthData.listGroups(records, category, query, practitioner, withPdf, sort)
    // The date scrubber (rule 26) follows the lazy indexes below: the mode switch, the tools, then per group its heading and rows.
    // A list grouped by practitioner is not in date order: no scrubber.
    val listState = rememberLazyListState()
    val marks = remember(groups, tools, byAnalyte, analytes.isNotEmpty(), sort) {
        if (byAnalyte || sort == HealthData.RecordSort.PRACTITIONER) emptyList() else {
            var index = (if (analytes.isNotEmpty()) 1 else 0) + (if (tools) 1 else 0) + (if (groups.isEmpty()) 1 else 0)
            DateRail.marks(groups.flatMap { (_, list) -> index++; list.map { e -> index++ to DateRail.month(e.date) } })
        }
    }
    Column(Modifier.fillMaxSize()) {
        SubHeader(category.label, onBack, subtitle = subtitle) {
            IconButton(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, if (category == Category.DOCUMENT) "Importer un PDF" else "Ajouter : ${category.addLabel}") }
        }
        if (records.isEmpty()) {
            EmptyState("Aucun enregistrement", emptyText(category), category.icon) {
                Button(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(if (category == Category.DOCUMENT) "Importer un PDF" else "Ajouter") }
            }
        // No spacing between items: the rows of a group touch to form one card; each other item keeps its gap of 10 above it.
        } else Box(Modifier.fillMaxSize()) { LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            if (analytes.isNotEmpty()) item("mode") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    SegmentedButton(selected = !byReport, onClick = { byReport = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Par analyse") }
                    SegmentedButton(selected = byReport, onClick = { byReport = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Par bilan") }
                }
            }
            if (byAnalyte) {
                // What is out of range comes first, with its position against the laboratory's range.
                val (out, rest) = analytes.entries.sortedBy { Vocabulary.key(HealthData.analyteLabel(it.key, it.value)) }.partition { it.value.first().result.abnormal() }
                fun supporting(list: List<HealthData.LabPoint>) = "${day(list.first().entry)} · ${count(list.size, "résultat", "résultats")}"
                if (out.isNotEmpty()) {
                    item("out") { SectionLabel("Hors normes · ${out.size}", Modifier.padding(top = 10.dp)) }
                    items(out, key = { "a-" + it.key }) { (key, list) ->
                        CarnetCard(Modifier.padding(top = 10.dp), onClick = { analyte = key }) { ResultHighlight(list.first().result, title = HealthData.analyteLabel(key, list), supporting = supporting(list), chevron = true) }
                    }
                }
                if (rest.isNotEmpty()) {
                    item("rest") { SectionLabel(modifier = Modifier.padding(top = 10.dp), text = (if (rest.all { it.value.first().result.flag() == "N" }) "Dans les normes" else if (out.isEmpty()) "Analyses suivies" else "Autres analyses") + " · ${rest.size}") }
                    item("rest-list") {
                        CarnetCard(Modifier.padding(top = 10.dp)) {
                            rest.forEachIndexed { index, (key, list) ->
                                if (index > 0) RowDivider()
                                ListRow(HealthData.analyteLabel(key, list), supporting = supporting(list), onClick = { analyte = key }) { ValueText(Clinical.formatResult(list.first().result), modifier = Modifier.widthIn(max = 132.dp)) }
                            }
                        }
                    }
                }
            } else {
                if (tools) item("tools") {
                    val chips = practitioners + listOfNotNull(practitioner?.takeIf { p -> practitioners.none { Vocabulary.key(it) == Vocabulary.key(p) } })
                    ListTools(query, { query = it }, sort, { sort = it }, chips, practitioner, { practitioner = it }, withPdf, { withPdf = !withPdf },
                        hasPdf = withPdf || records.any { it.attachmentIds.isNotEmpty() })
                }
                if (groups.isEmpty()) item("none") {
                    Text("Aucun enregistrement ne correspond.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp))
                }
                // The tile gives day and month; the year comes from the heading, else from the row.
                val yearGroups = sort != HealthData.RecordSort.PRACTITIONER && groups.all { (g, _) -> g.length == 4 && g.all(Char::isDigit) }
                groups.forEach { (group, list) ->
                    // One card per group, one row per record, as the lists of the mockup (« Biologie »): each row is its own lazy
                    // item, drawn as a slice of the card, so that a long group is composed only as it scrolls into view.
                    item("g-$group") { SectionLabel("$group · ${list.size}", Modifier.padding(top = 10.dp, bottom = 8.dp)) }
                    itemsIndexed(list, key = { _, e -> e.id }) { index, e ->
                        CardSlice(index == 0, index == list.lastIndex) { RecordRow(e, linkCounts[e.id] ?: 0, showPractitioner = sort != HealthData.RecordSort.PRACTITIONER, showYear = !yearGroups) { detailId = e.id } }
                    }
                }
            }
        }
            DateScrubber(listState, marks)
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications) } }
    editing?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editing = null }, onAllowNotifications = onAllowNotifications) }
}

/**
 * One row of a card split into lazy items: the first carries the top corners, the last the bottom ones. Each slice draws its
 * own outline and overlaps the one above by its width, so the outlines between rows read as the card's dividers.
 */
@Composable internal fun CardSlice(first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    val r = 20.dp
    val shape = RoundedCornerShape(topStart = if (first) r else 0.dp, topEnd = if (first) r else 0.dp, bottomStart = if (last) r else 0.dp, bottomEnd = if (last) r else 0.dp)
    Surface(Modifier.fillMaxWidth().offset(y = if (first) 0.dp else (-1).dp), shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = cardBorder(), content = content)
}

/**
 * A record in the list of its category (mockup « Liste d'une rubrique »): its date tile, its title, its practitioner (unless
 * the list is grouped by practitioner) and what sets it apart, then « PDF » and « N liés » pills; its value or its alert on
 * the right, a chevron.
 */
@Composable private fun RecordRow(entry: Entry, links: Int, showPractitioner: Boolean, showYear: Boolean, onClick: () -> Unit) {
    val abnormal = if (entry.category == Category.LAB) Clinical.results(entry).count { it.abnormal() } else 0
    val year = if (showYear && entry.date.trim().length >= 10) Dates.localDateTime(entry.date.trim())?.year?.toString().orEmpty() else ""
    val supporting = listOf(year, if (showPractitioner) entry.practitioner.trim() else "", if (entry.category == Category.LAB) "" else HealthData.subtitle(entry),
        if (entry.active) "" else "Supprimé à la source").filter { it.isNotBlank() }.distinctBy { Vocabulary.key(it) }.joinToString(" · ")
    val value = HealthData.summary(entry)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        // A family history is dated the day it was noted, which says nothing of it: its badge stands for the date tile.
        if (entry.category == Category.FAMILY) CategoryBadge(entry.category, 48.dp) else DateTile(entry)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MiddleText(entry.title.ifBlank { entry.category.addLabel }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            if (supporting.isNotEmpty()) MiddleText(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (entry.attachmentIds.isNotEmpty() || links > 0) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (entry.attachmentIds.isNotEmpty()) MiniPill(Icons.Outlined.AttachFile, "PDF")
                if (links > 0) MiniPill(Icons.Outlined.Link, if (links > 1) "$links liés" else "1 lié")
            }
        }
        when {
            abnormal > 0 -> StatusTag("$abnormal hors normes", TagTone.ALERT, Icons.Outlined.ArrowUpward)
            value.isNotBlank() -> ValueText(value, modifier = Modifier.widthIn(max = 110.dp))
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The spacing of the Carnet's list, between two blocks of the Historique. */
private val BLOCK_GAP = 12.dp

/** From this many records a rubrique list offers search, sort and filters; below, everything fits on a screen. */
private const val LIST_TOOLS_FROM = 4

/**
 * The search field and the chips above a rubrique list: the sort (« Plus récentes ▾ », a menu), up to three practitioners
 * (one at a time, a second tap clears it) and « Avec PDF » when some record has one.
 */
@Composable private fun ListTools(
    query: String, onQuery: (String) -> Unit, sort: HealthData.RecordSort, onSort: (HealthData.RecordSort) -> Unit,
    practitioners: List<String>, practitioner: String?, onPractitioner: (String?) -> Unit, withPdf: Boolean, onPdf: () -> Unit, hasPdf: Boolean,
) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(query, onQuery, placeholder = { Text("Titre, soignant, motif…") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { onQuery("") }) { Icon(Icons.Outlined.Close, "Effacer la recherche") } }) else null,
            singleLine = true, shape = CircleShape, modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest))
        SlidingRow {
            var menu by remember { mutableStateOf(false) }
            Box {
                FilterChip(selected = false, onClick = { menu = true }, label = { Text(sort.label) },
                    leadingIcon = { Icon(Icons.Outlined.SwapVert, null, Modifier.size(18.dp)) },
                    trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, "Changer le tri", Modifier.size(18.dp)) })
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    HealthData.RecordSort.entries.forEach { s ->
                        DropdownMenuItem(text = { Text(s.label) }, onClick = { menu = false; onSort(s) },
                            trailingIcon = if (s == sort) ({ Icon(Icons.Outlined.Check, null) }) else null)
                    }
                }
            }
            practitioners.forEach { p ->
                val on = practitioner?.let { Vocabulary.key(it) == Vocabulary.key(p) } == true
                FilterChip(selected = on, onClick = { onPractitioner(if (on) null else p) }, label = { Text(p) },
                    leadingIcon = if (on) ({ Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }) else null)
            }
            if (hasPdf) FilterChip(selected = withPdf, onClick = onPdf, label = { Text("Avec PDF") },
                leadingIcon = { Icon(if (withPdf) Icons.Outlined.Check else Icons.Outlined.AttachFile, null, Modifier.size(18.dp)) })
        }
    }
}

private fun emptyText(category: Category) = when (category) {
    Category.VACCINE -> "Ajoutez les vaccins reçus, avec leur date, même approximative."
    Category.ALLERGY -> "Notez les allergies et intolérances connues."
    Category.CONDITION -> "Antécédents médicaux et chirurgicaux, maladies chroniques."
    Category.FAMILY -> "Maladies de vos parents proches : un soignant s'en sert pour évaluer un risque."
    Category.TREATMENT -> "Médicaments pris actuellement ou par le passé, avec dose, fréquence et statut."
    Category.PRESCRIPTION -> "Ordonnances reçues, à saisir ou à importer en PDF."
    Category.CONSULTATION -> "Rendez-vous médicaux et leurs comptes rendus."
    Category.LAB -> "Bilans sanguins et analyses : saisissez les résultats (bilans types disponibles) ou importez le compte rendu en PDF."
    Category.EXAM -> "Imagerie et explorations : radio, IRM, échographie, ECG… avec la conclusion du compte rendu."
    Category.DOCUMENT -> "Importez un PDF : il est chiffré dans le coffre."
    else -> "Rien dans cette rubrique pour l'instant."
}

/** What can be added to the record: a PDF, then each category. Without [showPdf], for Accueil, neither the PDF card nor the sentence about measures. */
@OptIn(ExperimentalMaterial3Api::class)
/**
 * « Ajouter au carnet »: a PDF, a QR code to scan ([onScan]), an upcoming appointment ([onAppointment], a consultation dated
 * ahead), a pregnancy to follow ([onPregnancy], given only for a profile that can have one and has none going on), or a record of a category.
 */
@Composable internal fun AddRecordSheet(onDismiss: () -> Unit, onPdf: () -> Unit, onCategory: (Category) -> Unit, showPdf: Boolean = true, onAppointment: (() -> Unit)? = null,
    onScan: (() -> Unit)? = null, onPregnancy: (() -> Unit)? = null) {
    // Opened whole and scrollable: half open, its last rows sat under the system's navigation bar and could not be reached.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Ajouter au carnet", style = MaterialTheme.typography.titleLarge)
            // With the scanner (mockup board AjouterQr), the PDF and the QR code side by side, each icon above its words.
            if (showPdf && onScan != null) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(Triple(Icons.Outlined.UploadFile, "Importer un PDF", "Compte rendu, ordonnance, résultats") to onPdf,
                    Triple(Icons.Outlined.QrCodeScanner, "Scanner un QR code", "Certificat de vaccination, résumé de santé") to onScan).forEach { (texts, action) ->
                    CarnetCard(Modifier.weight(1f).fillMaxHeight(), onClick = action, color = MaterialTheme.colorScheme.primaryContainer, border = false) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(texts.first, null, Modifier.size(32.dp))
                            Text(texts.second, style = MaterialTheme.typography.titleMedium)
                            Text(texts.third, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            } else if (showPdf) CarnetCard(onClick = onPdf, color = MaterialTheme.colorScheme.primaryContainer, border = false) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.Outlined.UploadFile, null, Modifier.size(32.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Importer un PDF", style = MaterialTheme.typography.titleMedium)
                        Text("Compte rendu, ordonnance, résultats d'analyses…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (onAppointment != null) CarnetCard(onClick = onAppointment) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(Icons.Outlined.EventAvailable, Category.CONSULTATION.tone(), 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Rendez-vous à venir", style = MaterialTheme.typography.bodyLarge)
                        Text("Pour le préparer et l'ajouter à l'agenda", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (onPregnancy != null) CarnetCard(onClick = onPregnancy) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(Icons.Outlined.FavoriteBorder, Category.CONDITION.tone(), 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Grossesse", style = MaterialTheme.typography.bodyLarge)
                        Text("Pour suivre le terme et les étapes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            if (showPdf) Text("Les mesures (tension, glycémie…) se saisissent dans l'onglet Suivi, le poids et la taille dans votre profil (touchez votre nom en haut de l'écran, puis Voir le profil).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
