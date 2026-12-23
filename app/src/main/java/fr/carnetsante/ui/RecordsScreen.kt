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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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
@Composable fun RecordsScreen(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onAllowNotifications: () -> Unit = {},
    showHistory: Boolean = false, onHistoryShown: () -> Unit = {}) {
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var directoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var history by rememberSaveable { mutableStateOf(false) }
    var dossiers by rememberSaveable { mutableStateOf(false) }
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    // « Voir » of the banner « nouveautés reçues » (rule 50): the whole Historique, from the top.
    LaunchedEffect(showHistory) {
        if (showHistory) { categoryName = null; directoryName = null; dossiers = false; filterName = null; history = true; onHistoryShown() }
    }
    var adding by rememberDraft { mutableStateOf(false) }
    var newEntry by rememberDraft { mutableStateOf<Category?>(null) }
    var choosingDirectory by rememberDraft { mutableStateOf(false) }
    var exportFormat by rememberDraft { mutableStateOf<String?>(null) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    val category = categoryName?.let { Category.valueOf(it) }
    val directory = directoryName?.let { DirectoryKind.valueOf(it) }
    // Kept here, above the pages opened from the list: coming back finds the list where it was left.
    val listState = rememberLazyListState()
    BackHandler(enabled = category != null || dossiers || directory != null) { if (dossiers) dossiers = false else if (directory != null) directoryName = null else categoryName = null }
    when {
        dossiers -> DossiersScreen(ui, vm, onAllowNotifications, onBack = { dossiers = false })
        directory != null -> DirectoryListScreen(ui, vm, directory, onBack = { directoryName = null }, onAllowNotifications)
        category != null -> CategoryScreen(ui, vm, category, onAllowNotifications, onBack = { categoryName = null }, onAdd = { if (category == Category.DOCUMENT) onPick("pdf") else newEntry = category })
        else -> ShareRefresh(ui, vm, Modifier.fillMaxSize()) {
            // The export sits in the shell's bar: no row of icons under it.
            TabBarActions { IconButton(onClick = { exportFormat = "" }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter") } }
            // The bottom padding leaves the last card clear of the "Ajouter" button.
            val filter = filterName?.let { Category.valueOf(it) }
            // The time, to the minute: an appointment joins the past once its time has gone by, or the day after (rule 49).
            val now = rememberNow()
            val timeline = if (history) remember(ui.snapshot, ui.selectedProfile, filter, now) { historyOf(ui, filter, now) } else null
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(BLOCK_GAP)) {
                item("title") { TabBand(bleed = 16.dp, top = 4.dp) { ScreenTitle("Carnet de santé"); ShareFreshChip(ui) } }
                item("view") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = !history, onClick = { history = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Résumé") }
                        SegmentedButton(selected = history, onClick = { history = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Historique") }
                    }
                }
                if (timeline != null) historyItems(timeline, { filterName = it?.name }) { detailId = it }
                else summaryItems(ui, { categoryName = it.name }, { dossiers = true }, { choosingDirectory = true }) { vm.openQrSummary() }
            }
            // Above the title and the Résumé / Historique switch (2 items); the track stops above the « Ajouter » button.
            if (timeline != null) DateScrubber(listState, remember(timeline) { timeline.marks(lead = 2) }, Modifier.padding(bottom = 88.dp))
            HidingAddFab({ adding = true }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
        }
    }
    // Rule 14: the same « Ajouter » sheet as on Accueil and Suivi.
    if (adding) AddFlow(ui, vm, onPick, onAllowNotifications) { adding = false }
    if (choosingDirectory) DirectoryChooser(ui.snapshot.isAnimal(ui.selectedProfile), onDismiss = { choosingDirectory = false }) { choosingDirectory = false; directoryName = it.name }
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

/**
 * « Résumé » (mockup boards Carnet and CarnetVide): « L'essentiel » on three lines (label left, value right) with « Montrer à
 * un soignant », then the twelve rubriques as tiles, three per row, each with its count and what needs attention (« 2 hors
 * normes », « Stock bas »). An empty carnet keeps its tiles without counts, under one sentence (rule 46).
 */
private fun LazyListScope.summaryItems(ui: UiState, onCategory: (Category) -> Unit, onDossiers: () -> Unit, onDirectory: () -> Unit, onShow: () -> Unit) {
    item("essentials") {
        CarnetCard {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("L'essentiel", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onShow) { Text("Montrer à un soignant"); Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp)) }
            }
            HealthData.essentialCategories.forEach { c ->
                RowDivider()
                EssentialRow(c, HealthData.current(ui.snapshot, ui.selectedProfile, c)) { onCategory(c) }
            }
        }
    }
    val today = LocalDate.now()
    val counts = HealthData.browseCategories.associateWith { HealthData.records(ui.snapshot, ui.selectedProfile, it).size } +
        listOf(Category.TREATMENT, Category.ALLERGY, Category.CONDITION).associateWith { HealthData.records(ui.snapshot, ui.selectedProfile, it).size }
    val dossiers = ui.snapshot.dossiers.count { it.profileId == ui.selectedProfile }
    val directory = Directory.cards(ui.snapshot, DirectoryKind.PRACTITIONER, ui.selectedProfile).size + Directory.cards(ui.snapshot, DirectoryKind.ORGANIZATION, ui.selectedProfile).size
    val empty = counts.values.all { it == 0 } && dossiers == 0 && directory == 0
    val abnormal = HealthData.latestAbnormalReport(ui.snapshot, ui.selectedProfile)?.second ?: 0
    val lowStock = Directory.cards(ui.snapshot, DirectoryKind.MEDICATION, ui.selectedProfile).count { Directory.stock(it, today)?.low == true }
    val others = HealthData.records(ui.snapshot, ui.selectedProfile, Category.OTHER).size
    item("categories") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionLabel("Rubriques")
            if (empty) Text("Tout est vide pour l'instant. Touchez une rubrique pour y ajouter un premier élément, ou « Ajouter ».",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
    val tiles: List<RubricTile> = listOf(Category.CONSULTATION, Category.PRESCRIPTION, Category.LAB, Category.EXAM, Category.VACCINE, Category.ALLERGY,
        Category.TREATMENT, Category.CONDITION, Category.FAMILY, Category.DOCUMENT).map { c ->
        RubricTile(c.name, c.label, c.icon, { c.tone() }, counts[c] ?: 0, when {
            c == Category.LAB && abnormal > 0 -> "$abnormal hors norme${if (abnormal > 1) "s" else ""}"
            c == Category.TREATMENT && lowStock > 0 -> if (lowStock > 1) "$lowStock stocks bas" else "Stock bas"
            else -> null
        }) { onCategory(c) }
    } + RubricTile("dossiers", "Dossiers", Icons.Outlined.Folder, { Tint.BLUE.tone() }, dossiers, null, onDossiers) +
        RubricTile("directory", "Répertoire", DirectoryKind.PRACTITIONER.icon, { DirectoryKind.PRACTITIONER.tone() }, directory, null, onDirectory) +
        (if (others > 0) listOf(RubricTile(Category.OTHER.name, Category.OTHER.label, Category.OTHER.icon, { Category.OTHER.tone() }, others, null) { onCategory(Category.OTHER) }) else emptyList())
    items(tiles.chunked(3), key = { "r-" + it.first().key }) { line ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            line.forEach { tile -> RubricTileCard(tile, showCount = !empty, Modifier.weight(1f).fillMaxHeight()) }
            repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** One rubrique of the Résumé: its words, its badge, its count and what needs attention, and where it leads. */
private class RubricTile(val key: String, val label: String, val icon: ImageVector, val tone: @Composable () -> Tone, val count: Int, val flag: String?, val onClick: () -> Unit)

/** A rubrique tile: badge top left (tinted while empty, rule 46), count top right, the label, then an alert tag. */
@Composable private fun RubricTileCard(tile: RubricTile, showCount: Boolean, modifier: Modifier) {
    val empty = tile.count == 0
    val tone = tile.tone()
    CarnetCard(modifier, onClick = tile.onClick) {
        Column(Modifier.fillMaxSize().heightIn(min = 100.dp).padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                IconBadge(tile.icon, if (empty && showCount) tone.copy(vivid = tone.container, onVivid = tone.content) else tone)
                Spacer(Modifier.weight(1f))
                if (showCount && !empty) Text(tile.count.toString(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MiddleText(tile.label, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            tile.flag?.let { StatusTag(it, TagTone.ALERT) }
        }
    }
}

/** One line of « L'essentiel » (mockup board Carnet): the rubrique on the left, what is current on the right, or that nothing is recorded, in words (rule 46). */
@Composable private fun EssentialRow(category: Category, current: List<Entry>, onClick: () -> Unit) {
    val severe = current.filter { category == Category.ALLERGY && Clinical.details(it)["criticality"] == "high" }
    val none = when (category) {
        Category.ALLERGY -> "Aucune allergie enregistrée"
        Category.TREATMENT -> "Aucun traitement en cours"
        else -> "Aucun antécédent actuel"
    }
    val label = when (category) { Category.ALLERGY -> "Allergies"; Category.TREATMENT -> "Traitements"; else -> "Antécédents" }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(92.dp))
        if (current.isEmpty()) Text(none, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        else Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(current.take(3).joinToString(", ") { it.title } + if (current.size > 3) "…" else "", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f, fill = false))
            // Rule 1: a severe allergy says so in rust.
            if (severe.isNotEmpty()) StatusTag("Gravité élevée", TagTone.ALERT)
        }
    }
}

/**
 * What the Historique shows: the categories present (for the filters), the active filter, the appointments still to come on
 * [today] (rule 49, soonest first, on top) and the blocks of the past per year.
 */
private class History(val empty: Boolean, val present: List<Category>, val active: Category?, val today: LocalDate, val upcoming: List<Entry>, val years: List<Pair<String, List<List<Entry>>>>) {
    /** The date scrubber's marks (rule 26), on the lazy indexes of [historyItems] after [lead] items above it: « À venir » first. */
    fun marks(lead: Int): List<DateRail.Mark> {
        if (empty) return emptyList()
        var index = lead + (if (present.size > 1) 1 else 0)
        val soon = index
        if (upcoming.isNotEmpty()) index += 1 + upcoming.size
        return DateRail.withUpcoming(soon, upcoming.map { it.date }, DateRail.marks(years.flatMap { (_, blocks) -> index++; blocks.map { b -> index++ to DateRail.month(b.first().date) } }))
    }
}

private fun historyOf(ui: UiState, filter: Category?, now: java.time.ZonedDateTime): History {
    val today = now.toLocalDate()
    val all = HealthData.timeline(ui.snapshot, ui.selectedProfile)
    if (all.isEmpty()) return History(true, emptyList(), null, today, emptyList(), emptyList())
    val present = HealthData.recordCategories.filter { c -> all.any { (_, list) -> list.any { it.category == c } } }
    // A filter left on a category that has just been emptied falls back to everything.
    val active = filter?.takeIf { it in present }
    return History(false, present, active, today, HealthData.upcoming(ui.snapshot, ui.selectedProfile, active, today, now.zone, now),
        HealthData.timelineBlocks(ui.snapshot, ui.selectedProfile, active, now.zone, today, now))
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
    // Rule 49: what is to come never mixes with what has happened. It comes first, soonest first, on a dashed rail.
    if (history.upcoming.isNotEmpty()) {
        item("history-upcoming") { RuledLabel("${DateRail.UPCOMING} · ${history.upcoming.size}", Category.CONSULTATION.tone().content) }
        itemsIndexed(history.upcoming, key = { _, e -> "history-up-" + e.id }) { index, e ->
            UpcomingTimelineBlock(e, history.today, first = index == 0, last = index == history.upcoming.lastIndex, gap = BLOCK_GAP) { onOpen(e.id) }
        }
    }
    // One lazy item per block, so that a long history is composed as it scrolls and the date scrubber can reach each month.
    history.years.forEach { (year, blocks) ->
        item("history-$year") { RuledLabel(year) }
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
            freshTag(entry.id)?.invoke()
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
            freshTag(entry.id)?.invoke()
        }
    }
}

@Composable private fun CategoryScreen(ui: UiState, vm: CarnetViewModel, category: Category, onAllowNotifications: () -> Unit, onBack: () -> Unit, onAdd: () -> Unit) {
    // B20: worked out again only when the carnet changes, not at each recomposition.
    val records = remember(ui.snapshot, ui.selectedProfile, category) { HealthData.records(ui.snapshot, ui.selectedProfile, category) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    var analyte by rememberSaveable { mutableStateOf<String?>(null) }
    var byReport by rememberSaveable { mutableStateOf(false) }
    // Results referenced by an imported report are not listed on their own, but they still count for each analyte.
    val analytes = remember(ui.snapshot.entries, ui.selectedProfile, category) {
        if (category == Category.LAB) HealthData.labSeries(ui.snapshot.entries.filter { it.profileId == ui.selectedProfile && it.active && it.category == Category.LAB }) else emptyMap()
    }
    val series = analyte?.let { analytes[it] }
    BackHandler(enabled = series != null) { analyte = null }
    if (series != null) {
        AnalyteScreen(HealthData.analyteLabel(analyte!!, series), series, ui, vm, onBack = { analyte = null })
        return
    }
    // Mockup board Traitements: one illustrated card per treatment in progress, today's intakes and the stock put forward.
    if (category == Category.TREATMENT) {
        TreatmentsScreen(ui, vm, onBack, onAdd) { detailId = it.id }
        detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications) } }
        editing?.let { e ->
            // An intake opened from a dose keeps its own form, with its time.
            if (e.category == Category.INTAKE) IntakeForm(e, HealthData.current(ui.snapshot, e.profileId, Category.TREATMENT), null, onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null }
            else VaultEntryForm(e, ui, vm, onClose = { editing = null }, onAllowNotifications = onAllowNotifications)
        }
        return
    }
    var query by rememberSaveable(category) { mutableStateOf("") }
    var sort by rememberSaveable(category) { mutableStateOf(HealthData.RecordSort.RECENT) }
    var practitioner by rememberSaveable(category) { mutableStateOf<String?>(null) }
    var withPdf by rememberSaveable(category) { mutableStateOf(false) }
    val practitioners = remember(records) { HealthData.practitioners(records).take(3) }
    val linkCounts = remember(ui.snapshot) { HealthData.linkCounts(ui.snapshot) }
    // Rule 49: the appointments still to come are not consultations yet; once their time has gone by, they are.
    val zone = remember { java.time.ZoneId.systemDefault() }
    val now = rememberNow(zone)
    val today = now.toLocalDate()
    val soon = if (category == Category.CONSULTATION) records.count { Appointments.isUpcoming(it, today, zone, now) } else 0
    val subtitle = if (analytes.isNotEmpty()) "${count(records.size, "bilan", "bilans")} · ${analytes.size} analyse${if (analytes.size > 1) "s" else ""} suivie${if (analytes.size > 1) "s" else ""}"
        else if (soon > 0) "${(records.size - soon).let { if (it == 0) "Aucune consultation" else "$it consultation${if (it > 1) "s" else ""}" }} · $soon rendez-vous à venir"
        else count(records.size, "enregistrement", "enregistrements")
    // Search, sort and filters (mockup « Liste d'une rubrique », rule 20), once the list is long enough to need them.
    // An active search or filter keeps them, so it can always be cleared.
    val byAnalyte = analytes.isNotEmpty() && !byReport
    val filtered = query.isNotEmpty() || practitioner != null || withPdf
    val tools = !byAnalyte && (records.size >= LIST_TOOLS_FROM || filtered)
    // The group « À venir » comes first whatever the sort, filtered as the rest (rule 49).
    val allGroups = if (byAnalyte) emptyList() else HealthData.listGroups(records, category, query, practitioner, withPdf, sort, today, zone, now)
    val upcoming = allGroups.firstOrNull()?.takeIf { it.first == HealthData.UPCOMING }?.second.orEmpty()
    val groups = if (upcoming.isEmpty()) allGroups else allGroups.drop(1)
    // The date scrubber (rule 26) follows the lazy indexes below: the mode switch, the tools, then per group its heading and rows.
    // A list grouped by practitioner is not in date order: no scrubber.
    val listState = rememberLazyListState()
    val marks = remember(groups, upcoming, tools, byAnalyte, analytes.isNotEmpty(), sort) {
        if (byAnalyte || sort == HealthData.RecordSort.PRACTITIONER) emptyList() else {
            var index = (if (analytes.isNotEmpty()) 1 else 0) + (if (tools) 1 else 0) + (if (allGroups.isEmpty()) 1 else 0)
            // The scrubber starts with « À venir », one item for the whole group.
            val soonAt = index
            if (upcoming.isNotEmpty()) index++
            DateRail.withUpcoming(soonAt, upcoming.map { it.date }, DateRail.marks(groups.flatMap { (_, list) -> index++; list.map { e -> index++ to DateRail.month(e.date) } }))
        }
    }
    Column(Modifier.fillMaxSize()) {
        // Rule 14 (boards ListeRubrique, Biologie): « Ajouter » floats at the bottom right, as on Traitements; no « + » in the bar.
        SubHeader(category.label, onBack, subtitle = subtitle)
        if (records.isEmpty()) {
            EmptyState("Aucun enregistrement", emptyText(category), category.icon) {
                Button(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(if (category == Category.DOCUMENT) "Importer un PDF" else "Ajouter") }
            }
        // No spacing between items: the rows of a group touch to form one card; each other item keeps its gap of 10 above it.
        } else ShareRefresh(ui, vm, Modifier.fillMaxSize()) { LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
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
                if (allGroups.isEmpty()) item("none") {
                    Text("Aucun enregistrement ne correspond.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp))
                }
                if (upcoming.isNotEmpty()) item("g-upcoming") { UpcomingGroup(upcoming, today, Modifier.padding(top = 10.dp)) { detailId = it.id } }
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
            // The track stops above « Ajouter ».
            DateScrubber(listState, marks, Modifier.padding(bottom = 88.dp))
            HidingAddFab(onAdd, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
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
 * the list is grouped by practitioner) and what sets it apart, then « PDF » and « N liens » pills; its value or its alert on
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
                if (links > 0) MiniPill(Icons.Outlined.Link, if (links > 1) "$links liens" else "1 lien")
            }
            freshTag(entry.id)?.invoke()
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

/** « Répertoire »: the practitioners, the facilities and the medications, shared by the family (or by the animals). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun DirectoryChooser(animal: Boolean, onDismiss: () -> Unit, onKind: (DirectoryKind) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Répertoire", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
            // The medications' directory stays reachable here too: it is its only route from the Carnet.
            CarnetCard {
                listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION, DirectoryKind.MEDICATION).forEachIndexed { index, kind ->
                    if (index > 0) RowDivider()
                    ListRow(kind.plural(animal), chevron = true, onClick = { onKind(kind) }, leading = { IconBadge(kind.icon, kind.tone()) })
                }
            }
        }
    }
}
