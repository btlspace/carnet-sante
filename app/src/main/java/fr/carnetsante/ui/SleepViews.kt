package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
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

/**
 * Last night on the Journal tab: what the phone recorded and the note of the night. [onOpenNote] shows the saved note,
 * [onNote] writes it, or edits it when it was written in the app (an imported note keeps its source).
 */
@Composable fun NightCard(night: Night?, wakeDate: LocalDate, busy: Boolean, onNote: () -> Unit, onOpenNote: (Entry) -> Unit) {
    val note = night?.note
    CarnetCard {
        ListRow(JournalData.nightLabel(wakeDate), overline = "Nuit dernière", leading = { IconBadge(Icons.Outlined.Bedtime, Category.SLEEP.tone()) })
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) { NightSummary(night) }
        RowDivider()
        if (note == null) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Comment avez-vous dormi ?", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onNote, enabled = !busy) { Text("Noter ma nuit") }
        } else Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 56.dp).clickable(role = Role.Button, onClickLabel = "Voir la note", onClick = { onOpenNote(note) }).padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusTag(quality(note))
                Text(note.notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (note.source == Source.MANUAL) TextButton(onClick = onNote, enabled = !busy) { Text("Modifier ma note") }
        }
    }
}

/** Where the night of a profile comes from, when it does not come from Health Connect; null when nothing needs saying. */
fun sleepSourceNotice(snapshot: Snapshot, profileId: String): String? = when (Sleep.source(snapshot, profileId)) {
    SleepSource.NOT_LINKED -> "Pour retrouver les nuits de votre téléphone ou de votre montre, associez ce profil à Health Connect : touchez votre nom en haut de l'écran, puis Profil et réglages, puis Réglages."
    SleepSource.OTHER_PROFILE -> "Health Connect est associé à ${snapshot.profiles.find { it.id == snapshot.sync.profileId }?.name ?: "un autre profil"}."
    SleepSource.NOT_READ -> "Activez la lecture du sommeil dans les réglages Health Connect du carnet."
    SleepSource.HEALTH_CONNECT -> null
}

/**
 * The last 30 nights, most recent first: duration, quality and the start of the comment, and a last row that goes further back
 * while older nights exist. A tap on a night with a note opens its details, as for mood and intake notes: edit (a note written
 * in the app) and delete from there. A night without a note opens the form to write one.
 */
@Composable fun SleepHistoryScreen(ui: UiState, vm: CarnetViewModel, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val start = today.minusDays(JournalData.SLEEP_PERIOD - 1)
    // Kept across rotation as text ("" for the last 30 nights, so that the window follows the day).
    var fromText by rememberSaveable { mutableStateOf("") }
    val from = runCatching { LocalDate.parse(fromText) }.getOrNull() ?: start
    val window = remember(ui.snapshot, ui.selectedProfile, from) { JournalData.sleepWindow(ui.snapshot, ui.selectedProfile, from, today, zone) }
    val nights = window.nights
    var target by remember { mutableStateOf<Pair<LocalDate, Night?>?>(null) }
    var detail by remember { mutableStateOf<Pair<LocalDate, String>?>(null) }
    fun open(day: LocalDate, night: Night?) { val note = night?.note; if (note != null) detail = day to note.id else target = day to night }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Sommeil", onBack, subtitle = if (from == start) "30 dernières nuits" else "Depuis le ${Dates.display(from.toString())}") {
            IconButton(onClick = { open(today, nights.find { it.wakeDate == today }) }, enabled = !ui.busy) { Icon(Icons.Outlined.Add, "Noter une nuit") }
        }
        if (nights.isEmpty() && window.older == null) EmptyState("Aucune nuit pour l'instant", "Notez votre nuit depuis l'onglet Journal ou associez ce profil à Health Connect pour retrouver les nuits de votre téléphone.", Icons.Outlined.Bedtime)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("nights") {
                CarnetCard {
                    nights.forEachIndexed { index, night ->
                        if (index > 0) RowDivider()
                        val supporting = listOf(quality(night.note), night.note?.notes.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "Aucune note" }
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
    detail?.let { (day, id) ->
        ui.snapshot.entries.find { it.id == id }?.let { entry ->
            EntryDetails(entry, ui, vm, { detail = null }, { detail = null; target = day to Sleep.night(ui.snapshot, ui.selectedProfile, day, zone) })
        }
    }
    target?.let { (day, night) ->
        val prior = night?.note
        SleepNoteForm(prior, day, night, noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note }, onDismiss = { target = null }) {
            if (prior == null) vm.saveEntry(it) else vm.saveEntry(it, prior); target = null
        }
    }
}
