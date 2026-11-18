package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import kotlinx.serialization.json.*
import java.time.LocalDate

private val periods = listOf("day" to "Aujourd'hui", "week" to "7 jours", "month" to "30 jours")

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun TrendsScreen(ui: UiState) {
    val state = ui.snapshot
    val grouped = state.select(Selection(ui.selectedProfile)).filter { Clinical.value(it) != null && it.date.length >= 10 }.groupBy {
        val q = it.resource.obj("valueQuantity")
        "${it.resource.obj("code")}|${q.text("system")}|${q.text("code")}|${q.text("unit")}"
    }
    var series by remember { mutableStateOf(grouped.keys.firstOrNull().orEmpty()) }
    val entries = grouped[series].orEmpty().sortedBy { it.date }.filter { runCatching { LocalDate.parse(it.date.take(10)) }.isSuccess }
    var period by remember { mutableStateOf("day") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column {
            Text("Au fil du temps", style = MaterialTheme.typography.headlineSmall)
            Text("Vos mesures en courbes. Chaque source reste distincte.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (grouped.isEmpty()) EmptyState("Pas encore de mesure à tracer", "Saisissez une mesure depuis le carnet ou importez les données de Health Connect.", Icons.AutoMirrored.Outlined.ShowChart)
        else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                grouped.forEach { (key, items) ->
                    val first = items.first()
                    FilterChip(selected = series == key, onClick = { series = key }, label = { Text(Clinical.unit(first).let { u -> if (u.isBlank()) first.title else "${first.title} ($u)" }) },
                        leadingIcon = { Icon(first.category.icon, null, Modifier.size(18.dp)) })
                }
            }
            if (entries.isNotEmpty()) {
                val last = entries.last()
                val points = entries.map { LocalDate.parse(it.date.take(10)).toEpochDay().toDouble() to Clinical.value(it)!! }
                val unit = Clinical.unit(entries.first())
                val min = points.minOf { it.second }; val max = points.maxOf { it.second }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Dernière valeur", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(Clinical.summary(last), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            if (entries.size > 1) {
                                val previous = Clinical.value(entries[entries.size - 2])!!; val delta = Clinical.value(last)!! - previous
                                if (delta != 0.0) Text("${if (delta > 0) "+" else "−"}${Clinical.format(kotlin.math.abs(delta))} $unit", style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                            }
                        }
                        Text(Dates.display(last.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val color = MaterialTheme.colorScheme.primary; val grid = MaterialTheme.colorScheme.outlineVariant
                        val description = "${entries.size} mesures, minimum ${Clinical.format(min)}, maximum ${Clinical.format(max)} $unit"
                        Row {
                            Column(Modifier.height(180.dp).padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                Text(Clinical.format(max), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(Clinical.format(min), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Canvas(Modifier.weight(1f).height(180.dp).semantics { contentDescription = description }) {
                                val minX = points.minOf { it.first }; val spanX = (points.maxOf { it.first } - minX).coerceAtLeast(1.0)
                                val spanY = (max - min).coerceAtLeast(1.0)
                                repeat(4) { i -> val y = 8f + i * (size.height - 16) / 3; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f) }
                                val positions = points.map { (x, y) -> Offset(8f + ((x - minX) / spanX * (size.width - 16)).toFloat(), size.height - 8f - ((y - min) / spanY * (size.height - 16)).toFloat()) }
                                if (positions.size > 1) {
                                    val path = Path().apply { moveTo(positions.first().x, positions.first().y); positions.drop(1).forEach { lineTo(it.x, it.y) } }
                                    drawPath(path, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                                }
                                positions.forEach { drawCircle(color, 4.dp.toPx(), it) }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(Dates.display(entries.first().date.take(10), short = true), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Dates.display(last.date.take(10), short = true), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Section("Dernières mesures") {
                    entries.takeLast(10).reversed().forEach { e ->
                        ListItem(
                            headlineContent = { Text(Dates.display(e.date, short = true)) },
                            supportingContent = { Text(e.sourceLabel.ifBlank { e.source.label }) },
                            trailingContent = { Text(Clinical.summary(e), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                }
            }
        }
        if (state.sync.profileId == ui.selectedProfile) {
            Text("Activité · Health Connect", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                periods.forEachIndexed { index, (id, label) ->
                    SegmentedButton(selected = period == id, onClick = { period = id }, shape = SegmentedButtonDefaults.itemShape(index, periods.size)) { Text(label) }
                }
            }
            val totals = state.sync.aggregates
            if (totals.isEmpty()) Notice("Synchronisez le carnet depuis les réglages pour afficher les totaux autorisés.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                totals["steps_$period"]?.let { StatCard(Icons.AutoMirrored.Outlined.DirectionsWalk, Clinical.format(it), "pas", Modifier.weight(1f)) }
                totals["sleep_$period"]?.let { StatCard(Icons.Outlined.Bedtime, Clinical.format(it / 60), "h de sommeil", Modifier.weight(1f)) }
            }
            Text("Totaux calculés par Health Connect selon la priorité des sources. Dernière synchronisation : ${state.sync.lastSync.ifEmpty { "jamais" }.let { if (it == "jamais") it else Dates.display(it, short = true) }}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable private fun StatCard(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, label: String, modifier: Modifier) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}
