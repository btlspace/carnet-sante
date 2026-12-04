package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import java.time.LocalDate

/**
 * Export of the journal of [profileId] by period, laid out like [ExportDialog]. [initialFrom] and [initialTo] default to
 * the last 30 days.
 */
@Composable fun JournalExportDialog(
    profileId: String, profileName: String, available: Set<Category>, busy: Boolean, onDismiss: () -> Unit, onExport: (JournalExportRequest, String) -> Unit,
    initialFrom: LocalDate = LocalDate.now().minusDays(29), initialTo: LocalDate = LocalDate.now(),
) {
    if (refusedInDemo(onDismiss)) return
    var kinds by remember { mutableStateOf(available) }
    var granularity by remember { mutableStateOf(Granularity.WEEK) }
    var from by remember { mutableStateOf(initialFrom) }; var to by remember { mutableStateOf(initialTo) }
    var format by remember { mutableStateOf("pdf") }
    val ordered = !from.isAfter(to)
    val valid = !busy && kinds.isNotEmpty() && ordered
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Outlined.IosShare, null) }, title = { Text("Exporter l'humeur, le sommeil et les prises") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(profileName, style = MaterialTheme.typography.bodyMedium)
            Text("Contenu", style = MaterialTheme.typography.labelLarge)
            Column(Modifier.fillMaxWidth()) {
                Category.entries.filter { it in available }.forEach { c -> CheckRow(c.label, c in kinds, { on -> kinds = if (on) kinds + c else kinds - c }) }
            }
            if (Category.MOOD in kinds && Category.INTAKE in kinds) Notice("L'export ajoute un tableau humeur et médicaments, période par période.")
            ChipChoice("Regrouper par", granularity.name, Granularity.entries.map { it.name to it.label }) { granularity = Granularity.valueOf(it) }
            DateField("Du", from, { it?.let { day -> from = day } }, short = true)
            DateField("Au", to, { it?.let { day -> to = day } }, short = true)
            if (!ordered) Notice("La date de fin précède la date de début.", error = true)
            Text("Format", style = MaterialTheme.typography.labelLarge)
            Column(Modifier.fillMaxWidth()) {
                RadioRow("PDF, pour un professionnel", format == "pdf", { format = "pdf" })
                RadioRow("CSV, pour un tableur", format == "csv", { format = "csv" })
            }
            Notice("Ce fichier sera lisible hors du coffre. Choisissez une destination et des destinataires de confiance.", icon = Icons.Outlined.LockOpen)
        }
    }, confirmButton = { TextButton(enabled = valid, onClick = { onExport(JournalExportRequest(profileId, kinds, granularity, from, to), format) }) { Text("Choisir la destination") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
