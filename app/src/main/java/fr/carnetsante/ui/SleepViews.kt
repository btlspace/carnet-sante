package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId

/**
 * Stages of a night as one proportional bar (deep, light, REM, awake, other) with a legend that names each stage and
 * its duration. The bar is sized by the sum of the stage minutes, which can be slightly below the time in bed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun SleepStagesBar(stages: SleepStages, modifier: Modifier = Modifier) {
    val colors = sleepStageColors()
    val parts = listOf("Profond" to stages.deep, "Léger" to stages.light, "Paradoxal" to stages.rem, "Éveil" to stages.awake, "Autre" to stages.other)
        .mapIndexed { index, (label, minutes) -> Triple(label, minutes, colors[index]) }.filter { it.second > 0 }
    if (parts.isEmpty()) return
    val total = parts.sumOf { it.second }.toFloat()
    val description = "Phases de sommeil : " + parts.joinToString(", ") { "${it.first.lowercase()} ${Sleep.duration(it.second)}" }
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
            val gap = 2.dp.toPx(); val usable = size.width - gap * (parts.size - 1); var x = 0f
            parts.forEach { (_, minutes, color) -> val w = usable * minutes / total; drawRect(color, Offset(x, 0f), Size(w, size.height)); x += w + gap }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            parts.forEach { (label, minutes, color) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                    Text("$label ${Sleep.duration(minutes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Time asleep in large, time in bed and the stages; without any session, a sentence instead of "0 min". */
@Composable fun NightSummary(night: Night?) {
    if (night == null || night.sessions.isEmpty()) {
        Text("Aucune donnée de sommeil pour cette nuit.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(Sleep.duration(night.asleepMinutes), style = MaterialTheme.typography.headlineMedium)
            Text(if (night.stages != null) "de sommeil · au lit ${Sleep.duration(night.inBedMinutes)}" else "au lit, sans détail des phases",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        night.stages?.let { SleepStagesBar(it) }
    }
}

/** Quality label of a sleep note ("Bonne"), or empty. */
private fun quality(note: Entry?): String = note?.let(Journal::summary).orEmpty()

/** Where the night of a profile comes from, when it does not come from Health Connect; null when nothing needs saying. */
fun sleepSourceNotice(snapshot: Snapshot, profileId: String): String? = when (Sleep.source(snapshot, profileId)) {
    SleepSource.NOT_LINKED -> "Pour retrouver les nuits de votre téléphone ou de votre montre, associez ce profil à Health Connect : touchez votre nom en haut de l'écran, puis Réglages, puis Health Connect."
    SleepSource.OTHER_PROFILE -> "Health Connect est associé à ${snapshot.profiles.find { it.id == snapshot.sync.profileId }?.name ?: "un autre profil"}."
    SleepSource.NOT_READ -> "Activez la lecture du sommeil dans les réglages Health Connect du carnet."
    SleepSource.HEALTH_CONNECT -> null
}

/**
 * The last 30 nights, most recent first: the noted hours, quality and the start of the notes, the measured duration, and a last row that goes further back
 * while older nights exist. A tap on a night with a note opens its details, as for mood and intake notes: edit (a note written
 * in the app) and delete from there. A night without a note opens the form to write one. With [onDurations], a first card
 * opens the curve of the measured nights; where the nights come from, when not from Health Connect, is said under the header.
 * The sleep diary shows as the agenda of the last seven nights, and the bar exports it as a PDF (mockup « Suivi › Sommeil »).
 */
@Composable fun SleepHistoryScreen(ui: UiState, vm: CarnetViewModel, onBack: () -> Unit, onDurations: (() -> Unit)? = null) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val start = today.minusDays(JournalData.SLEEP_PERIOD - 1)
    // Kept across rotation as text ("" for the last 30 nights, so that the window follows the day).
    var fromText by rememberSaveable { mutableStateOf("") }
    val from = runCatching { LocalDate.parse(fromText) }.getOrNull() ?: start
    val window = remember(ui.snapshot, ui.selectedProfile, from) { JournalData.sleepWindow(ui.snapshot, ui.selectedProfile, from, today, zone) }
    val nights = window.nights
    var target by rememberDraft { mutableStateOf<Pair<LocalDate, Night?>?>(null) }
    var detail by rememberDraft { mutableStateOf<Pair<LocalDate, String>?>(null) }
    var exporting by rememberDraft { mutableStateOf(false) }
    // The agenda of the last seven nights, shown as soon as one of them was noted or measured.
    val agenda = remember(ui.snapshot, ui.selectedProfile, today) { SleepDiaryReport.nights(ui.snapshot, ui.selectedProfile, today.minusDays(6), today, zone) }
    val notice = remember(ui.snapshot, ui.selectedProfile) { sleepSourceNotice(ui.snapshot, ui.selectedProfile) }
    fun open(day: LocalDate, night: Night?) { val note = night?.note; if (note != null) detail = day to note.id else target = day to night }
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SubHeader("Sommeil", onBack, subtitle = if (from == start) "30 dernières nuits" else "Depuis le ${Dates.display(from.toString())}") {
                IconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter le carnet du sommeil en PDF") }
            }
            notice?.let { text -> Box(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp)) { Notice(text) } }
            val empty = nights.isEmpty() && window.older == null
            val emptyState: @Composable () -> Unit = {
                EmptyState("Aucune nuit pour l'instant", "Notez votre nuit depuis l'Accueil ou associez ce profil à Health Connect pour retrouver les nuits de votre téléphone.", Icons.Outlined.Bedtime)
            }
            if (empty && onDurations == null) emptyState()
            else LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                onDurations?.let { onClick -> item("durations") { NavCard("Durées et moyennes", "Courbe des nuits mesurées", onClick = onClick, leading = { CategoryBadge(Category.SLEEP) }) } }
                if (agenda.any { it.diary != null || it.measured != null }) item("agenda") { SleepAgendaCard(agenda) }
                if (empty) item("empty") { emptyState() }
                else item("nights") {
                    CarnetCard {
                        nights.forEachIndexed { index, night ->
                            if (index > 0) RowDivider()
                            val supporting = listOf(sleepDiaryLine(SleepDiaries.of(night.note), zone), quality(night.note), night.note?.notes.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "Aucune note" }
                            ListRow(JournalData.nightLabel(night.wakeDate), supporting = supporting, onClick = { open(night.wakeDate, night) },
                                trailing = if (night.sessions.isEmpty()) null else { { ValueText(Sleep.duration(night.asleepMinutes)) } })
                        }
                        window.older?.let { older ->
                            if (nights.isNotEmpty()) RowDivider()
                            ListRow("Voir les nuits plus anciennes", supporting = "Jusqu'au ${Dates.display(older.toString())}", strong = false, onClick = { fromText = older.toString() })
                        }
                    }
                }
            }
        }
        // Rule 14 (board Sommeil): « Ajouter » floats at the bottom right and notes the night just ended; no « + » in the bar.
        HidingAddFab({ open(today, nights.find { it.wakeDate == today }) }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
    }
    if (exporting) {
        // B21: open until the file is handed over; a failure stays here with « Réessayer ».
        val run = rememberExportRun(vm, ui.busy) { exporting = false }
        SleepDiaryExportDialog(ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.name.orEmpty(), ui.busy,
            noted = { from, to -> SleepDiaryReport.nights(ui.snapshot, ui.selectedProfile, from, to, zone).count { it.diary != null } }, onDismiss = { exporting = false }, failed = run.failed) { from, to ->
            run.start { vm.exportSleepDiary(ui.selectedProfile, from, to) }
        }
    }
    detail?.let { (day, id) ->
        ui.snapshot.entries.find { it.id == id }?.let { entry ->
            EntryDetails(entry, ui, vm, { detail = null }, { detail = null; target = day to Sleep.night(ui.snapshot, ui.selectedProfile, day, zone) })
        }
    }
    target?.let { (day, night) ->
        val prior = night?.note
        SleepNoteForm(prior, day, night, noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note }, onDismiss = { target = null }) {
            if (vm.saveEntry(it, prior)) target = null
        }
    }
}
