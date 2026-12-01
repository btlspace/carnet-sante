package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId

/**
 * The daily journal. Groups keep a stable order: Humeur, then Sommeil and Médicaments (added by their own plans),
 * then Historique, which opens the full list of each kind of note.
 */
@Composable fun JournalScreen(ui: UiState, vm: CarnetViewModel) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var newMood by remember { mutableStateOf(false) }
    var newLevel by remember { mutableStateOf<Int?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val moods = remember(ui.snapshot, ui.selectedProfile) { JournalData.moods(ui.snapshot, ui.selectedProfile) }
    val todays = remember(moods) { moods.filter { Periods.localDay(it.date, zone) == today } }
    val points = remember(moods) { JournalData.moodPoints(moods, zone).filter { !it.first.isBefore(today.minusDays(29)) } }
    BackHandler(enabled = opened != null) { opened = null }
    if (opened == "mood") MoodHistory(moods, onBack = { opened = null }) { detailId = it }
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("title") {
            ScreenTitle("Journal", "Humeur, sommeil et prises au quotidien") {
                IconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter le journal") }
            }
        }
        item("mood-label") { SectionLabel("Humeur") }
        item("mood") { MoodCard(todays, points, onPick = { if (!ui.busy) { newLevel = it; newMood = true } }) { detailId = it } }
        item("history-label") { SectionLabel("Historique") }
        item("mood-history") {
            NavCard("Historique de l'humeur", if (moods.isEmpty()) "Aucune note pour l'instant" else "${moods.size} note${if (moods.size > 1) "s" else ""}",
                onClick = { opened = "mood" }, leading = { CategoryBadge(Category.MOOD) })
        }
    }
    if (newMood) MoodForm(null, newLevel, onDismiss = { newMood = false }) { vm.saveEntry(it); newMood = false }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> MoodForm(e, null, onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null } }
    if (exporting) JournalExportDialog(ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.name.orEmpty(), setOf(Category.MOOD), ui.busy, { exporting = false }, { request, format ->
        vm.exportJournal(request.copy(profileId = ui.selectedProfile), format); exporting = false
    })
}

/** Today's mood: the faces to write a note, the notes of the day and the trend of the last 30 days. */
@Composable private fun MoodCard(todays: List<Entry>, points: List<Pair<LocalDate, List<Double>>>, onPick: (Int) -> Unit, onOpen: (String) -> Unit) {
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Comment allez-vous aujourd'hui ?", style = MaterialTheme.typography.titleMedium)
            MoodPicker(null, onPick, showPrompt = false)
        }
        todays.forEach { e -> RowDivider(); MoodRow(e) { onOpen(e.id) } }
        if (points.size >= 2) {
            RowDivider()
            val values = points.map { it.second.first() }
            val description = "Humeur moyenne par jour sur 30 jours, de ${HealthData.number(values.min(), 1)} à ${HealthData.number(values.max(), 1)} sur 5"
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("30 derniers jours", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Sparkline(points, Modifier.fillMaxWidth().height(44.dp).semantics { contentDescription = description }, color = Category.MOOD.tone().content)
            }
        }
    }
}

/** One mood note: its face, its level, then the time and the factors that were set. */
@Composable private fun MoodRow(entry: Entry, onClick: () -> Unit) {
    val level = Journal.level(entry)
    val time = Dates.localDateTime(entry.date)?.toLocalTime()?.let(Dates::time).orEmpty()
    ListRow(JournalData.levelLabel(level), supporting = listOf(time, JournalData.factorsLine(entry)).filter { it.isNotBlank() }.joinToString(" · "), onClick = onClick,
        leading = { IconBadge(moodIcon(level ?: 3), Category.MOOD.tone()) })
}

/** Every mood note, grouped by day, most recent first. */
@Composable private fun MoodHistory(moods: List<Entry>, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    val days = remember(moods) { moods.groupBy { Periods.localDay(it.date, zone) } }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Humeur", onBack, subtitle = if (moods.isEmpty()) null else "${moods.size} note${if (moods.size > 1) "s" else ""}")
        if (moods.isEmpty()) EmptyState("Aucune note pour l'instant", "Choisissez un visage dans l'onglet Journal pour noter votre humeur du jour.", Icons.Outlined.Mood)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            days.forEach { (day, notes) ->
                val key = day?.toString() ?: notes.first().date
                item("label-$key") { SectionLabel(Dates.display(day?.toString() ?: notes.first().date, short = true)) }
                item("day-$key") {
                    CarnetCard { notes.forEachIndexed { index, e -> if (index > 0) RowDivider(); MoodRow(e) { onOpen(e.id) } } }
                }
            }
        }
    }
}
