package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.Duration
import java.time.ZoneId

/** "23:10 – 07:05": from bedtime to wake time, or from the start to the end of one session; empty without a period. */
private fun clockRange(period: Pair<java.time.Instant, java.time.Instant>?, zone: ZoneId): String =
    period?.let { (a, b) -> "${Sleep.clock(a, zone)} – ${Sleep.clock(b, zone)}" }.orEmpty()

/**
 * One night opened from the sleep history: time asleep and in bed with the stages bar, bedtime and wake time, the hypnogram
 * when the source recorded stages, and the sessions it is made of, each opening its details.
 */
@Composable fun NightScreen(night: Night, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    val segments = remember(night) { Sleep.hypnogram(night) }
    val bounds = remember(night) { Sleep.bounds(night, zone) }
    Column(Modifier.fillMaxSize()) {
        SubHeader(JournalData.nightLabel(night.wakeDate), onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("summary") {
                CarnetCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        NightSummary(night)
                        bounds?.let { (a, b) ->
                            Text("Coucher ${Sleep.clock(a, zone)} · Lever ${Sleep.clock(b, zone)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (night.sessions.isNotEmpty()) item("phases") {
                CarnetCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Phases de la nuit", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (night.stages != null && segments.any { it.level != SleepLevel.UNKNOWN }) Hypnogram(segments, zone = zone)
                        else Text("Pas de détail des phases pour cette nuit : l'application source n'enregistre que la durée.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (night.sessions.isNotEmpty()) {
                item("records-label") { SectionLabel("Enregistrements") }
                item("records") {
                    CarnetCard {
                        night.sessions.forEachIndexed { index, session ->
                            if (index > 0) RowDivider()
                            val period = HealthData.period(session)
                            val minutes = period?.let { Duration.between(it.first, it.second).toMinutes() }
                            ListRow(clockRange(period, zone).ifEmpty { Dates.display(session.date, short = true) }, supporting = session.sourceLabel.ifBlank { session.source.label },
                                strong = false, onClick = { detailId = session.id },
                                trailing = if (minutes == null) null else { { ValueText(Sleep.duration(minutes)) } })
                        }
                    }
                }
            }
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null } }
}

/** A night in the sleep history of Suivi: its name, bedtime to wake time, and the time asleep. */
@Composable internal fun NightRow(night: Night, onClick: () -> Unit) {
    val zone = ZoneId.systemDefault()
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder(), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(JournalData.nightLabel(night.wakeDate), style = MaterialTheme.typography.bodyLarge)
                clockRange(Sleep.bounds(night, zone), zone).takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(Sleep.duration(night.asleepMinutes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
    }
}
