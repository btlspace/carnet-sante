package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.Clinical
import fr.carnetsante.core.Entry
import fr.carnetsante.health.HeartPoint
import java.time.LocalDate
import java.time.ZoneId

private const val NO_DETAIL = "Aucune donnée détaillée pour cette journée dans Health Connect."

/**
 * Heart rate of one day, read on demand from Health Connect: the curve of the day (average with its minimum–maximum band)
 * and its average, minimum and maximum. When Health Connect gives nothing for the day, the reason is said and the stored
 * daily [summary], if any, still gives the figures.
 */
@Composable fun HeartDayScreen(day: LocalDate, summary: Entry?, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit) {
    val zone = ZoneId.systemDefault()
    var result by remember(day) { mutableStateOf<Result<List<HeartPoint>>?>(null) }
    // Read again when the profile or the lock changes: the answer depends on them.
    LaunchedEffect(day, ui.selectedProfile, ui.unlocked) { result = null; result = vm.heartRateDay(day) }
    Column(Modifier.fillMaxSize()) {
        SubHeader(Dates.display(day.toString()), onBack, subtitle = "Fréquence cardiaque")
        val loaded = result
        if (loaded == null) Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val points = loaded.getOrNull().orEmpty()
            if (points.isNotEmpty()) {
                CarnetCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Moyenne par tranche de 10 minutes, entre le minimum et le maximum", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TimeChart(points, day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant(), zone)
                    }
                }
                HeartTiles(points.map { it.avg }.average(), points.minOf { it.min }, points.maxOf { it.max })
            } else {
                val message = loaded.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: NO_DETAIL
                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                summary?.let { s ->
                    val avg = Clinical.value(s)
                    val range = HealthData.heartRange(s)
                    if (avg != null) {
                        Text("Résumé du jour enregistré lors de la dernière synchronisation :", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                        HeartTiles(avg, range?.first, range?.second)
                    }
                }
            }
        }
    }
}

/** Average, minimum and maximum of the day, in whole bpm; a missing one is left out. */
@Composable private fun HeartTiles(avg: Double, min: Double?, max: Double?) {
    fun bpm(v: Double) = HealthData.display("HeartRate", v, "bpm", decimals = 0)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Moyenne", bpm(avg), Modifier.weight(1f))
        min?.let { StatTile("Min.", bpm(it), Modifier.weight(1f)) }
        max?.let { StatTile("Max.", bpm(it), Modifier.weight(1f)) }
    }
}
