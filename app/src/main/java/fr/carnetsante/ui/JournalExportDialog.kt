package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import java.time.LocalDate

/**
 * Export of the journal of [profileId] by period, laid out like [ExportDialog]. [initialFrom] and [initialTo] default to
 * the last 30 days. [back] when it was opened from the « Exporter » page.
 */
@Composable fun JournalExportDialog(
    profileId: String, profileName: String, available: Set<Category>, busy: Boolean, onDismiss: () -> Unit, onExport: (JournalExportRequest, String) -> Unit,
    initialFrom: LocalDate = LocalDate.now().minusDays(29), initialTo: LocalDate = LocalDate.now(), back: Boolean = false, failed: Boolean = false,
) {
    if (refusedInDemo(onDismiss)) return
    var kinds by rememberDraft { mutableStateOf(available) }
    var granularity by rememberDraft { mutableStateOf(Granularity.WEEK) }
    var from by rememberDraft { mutableStateOf(initialFrom) }; var to by rememberDraft { mutableStateOf(initialTo) }
    var format by rememberDraft { mutableStateOf("pdf") }
    val ordered = !from.isAfter(to)
    val valid = !busy && kinds.isNotEmpty() && ordered
    FullScreenDialog("Humeur, sommeil et prises", onDismiss, confirmLabel = if (failed) ExportProgress.RETRY else "Choisir la destination", confirmEnabled = valid,
        onConfirm = { if (valid) onExport(JournalExportRequest(profileId, kinds, granularity, from, to), format) }, back = back, confirmLeave = false) {
        if (failed) Notice(ExportProgress.FAILED, error = true)
        Text(profileName, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        Section("Contenu") {
            Column(Modifier.padding(vertical = 4.dp)) {
                Category.entries.filter { it in available }.forEach { c -> CheckRow(c.label, c in kinds, { on -> kinds = if (on) kinds + c else kinds - c }) }
            }
        }
        if (Category.MOOD in kinds && Category.INTAKE in kinds) Notice("L'export ajoute un tableau humeur et médicaments, période par période.")
        Section("Période") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ChipChoice("Regrouper par", granularity.name, Granularity.entries.map { it.name to it.label }) { granularity = Granularity.valueOf(it) }
                DateField("Du", from, { it?.let { day -> from = day } }, short = true)
                DateField("Au", to, { it?.let { day -> to = day } }, short = true)
            }
        }
        if (!ordered) Notice("La date de fin précède la date de début.", error = true)
        Section("Format") {
            Column(Modifier.padding(vertical = 4.dp)) {
                RadioRow("PDF, pour un soignant", format == "pdf", { format = "pdf" })
                RadioRow("CSV, pour un tableur", format == "csv", { format = "csv" })
            }
        }
        Notice("Ce fichier sera lisible hors du coffre. Choisissez une destination et des destinataires de confiance.", icon = Icons.Outlined.LockOpen)
    }
}
