package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import kotlinx.serialization.json.*
import java.time.LocalDate

@Composable fun TrendsScreen(ui: UiState) {
    val state = ui.snapshot
    val grouped = state.select(Selection(ui.selectedProfile)).filter { Clinical.value(it) != null && it.date.length >= 10 }.groupBy {
        val q = it.resource.obj("valueQuantity")
        "${it.resource.obj("code")}|${q.text("system")}|${q.text("code")}|${q.text("unit")}"
    }
    var series by remember { mutableStateOf(grouped.keys.firstOrNull().orEmpty()) }
    val entries = grouped[series].orEmpty().sortedBy { it.date }.filter { runCatching { LocalDate.parse(it.date.take(10)) }.isSuccess }
    var period by remember { mutableStateOf("day") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Au fil du temps", style = MaterialTheme.typography.headlineMedium)
        Text("Des courbes pour suivre vos mesures. Les sources restent distinctes et consultables.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (grouped.isEmpty()) EmptyState("Pas encore de mesure à tracer", "Saisissez une mesure ou importez les données de Health Connect.")
        else {
            ChoiceField("Mesure et unité", series, grouped.map { (key, items) -> key to "${items.first().title} (${Clinical.unit(items.first())})" }) { series = it }
            if (entries.isNotEmpty()) {
                Card { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(Clinical.summary(entries.last()), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
                    Text("Dernière valeur · ${entries.last().date.take(10)}", style = MaterialTheme.typography.bodySmall)
                    val points = entries.map { LocalDate.parse(it.date.take(10)).toEpochDay().toDouble() to Clinical.value(it)!! }
                    val color = MaterialTheme.colorScheme.primary; val grid = MaterialTheme.colorScheme.outlineVariant
                    val description = "${entries.size} mesures, minimum ${Clinical.format(points.minOf { it.second })}, maximum ${Clinical.format(points.maxOf { it.second })} ${Clinical.unit(entries.first())}"
                    Canvas(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = description }) {
                        val minX = points.minOf { it.first }; val spanX = (points.maxOf { it.first } - minX).coerceAtLeast(1.0)
                        val minY = points.minOf { it.second }; val spanY = (points.maxOf { it.second } - minY).coerceAtLeast(1.0)
                        repeat(4) { i -> val y = 8f + i * (size.height - 16) / 3; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f) }
                        val positions = points.map { (x, y) -> Offset(8f + ((x - minX) / spanX * (size.width - 16)).toFloat(), size.height - 8f - ((y - minY) / spanY * (size.height - 16)).toFloat()) }
                        positions.zipWithNext().forEach { (a, b) -> drawLine(color, a, b, 4f) }
                        positions.forEach { drawCircle(color, 5f, it) }
                    }
                    Text(description, style = MaterialTheme.typography.bodySmall)
                    Text("${entries.first().date.take(10)} → ${entries.last().date.take(10)}", style = MaterialTheme.typography.labelSmall)
                } }
                entries.takeLast(10).reversed().forEach { e -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) { Text(e.date.take(16)); Text(e.sourceLabel.ifBlank { e.source.label }, style = MaterialTheme.typography.bodySmall) }
                    Text(Clinical.summary(e))
                } }
            }
        }
        if (state.sync.profileId == ui.selectedProfile) {
            HorizontalDivider(); Text("Activité · Health Connect", style = MaterialTheme.typography.titleLarge)
            ChoiceField("Période", period, listOf("day" to "Aujourd'hui", "week" to "7 derniers jours", "month" to "30 derniers jours")) { period = it }
            val totals = state.sync.aggregates
            if (totals.isEmpty()) Text("Synchronisez le carnet pour afficher les totaux autorisés.")
            totals["steps_$period"]?.let { Text("${Clinical.format(it)} pas", style = MaterialTheme.typography.headlineSmall) }
            totals["sleep_$period"]?.let { Text("${Clinical.format(it / 60)} h de sommeil", style = MaterialTheme.typography.headlineSmall) }
            Text("Totaux calculés par Health Connect selon la priorité des sources. Dernière synchronisation : ${state.sync.lastSync.ifEmpty { "jamais" }}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
