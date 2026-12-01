package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import java.time.LocalDate

/**
 * The note of one night: its wake-up date, what the phone recorded (read only), the quality and a comment. One note per
 * night: [noteFor] gives the note already saved for a date, and another one than [prior] is refused. [night] describes
 * [wakeDate]; when another date is chosen, the summary is hidden rather than shown for the wrong night.
 */
@Composable fun SleepNoteForm(prior: Entry?, wakeDate: LocalDate, night: Night?, noteFor: (LocalDate) -> Entry?, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit) {
    var day by remember { mutableStateOf(prior?.date?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: wakeDate) }
    var level by remember { mutableStateOf(prior?.let(Journal::level)) }
    var note by remember { mutableStateOf(prior?.notes.orEmpty()) }
    var error by remember { mutableStateOf("") }

    fun save() {
        val chosen = level ?: run { error = "Choisissez la qualité de la nuit."; return }
        if (noteFor(day)?.let { it.id != prior?.id } == true) { error = "Une note existe déjà pour cette nuit : modifiez-la depuis l'historique."; return }
        val input = ClinicalInput(Category.SLEEP, prior?.title?.ifBlank { null } ?: "Nuit", day.toString(), notes = note.trim(), value = chosen.toString())
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input); onSave(input) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie." }
    }

    FullScreenDialog("Ma nuit", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        if (error.isNotEmpty()) Notice(error, error = true)
        DateField("Date du réveil", day, { if (it != null) { day = it; error = "" } }, supporting = JournalData.nightLabel(day), short = true)
        if (day == wakeDate) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("Enregistré par le téléphone")
            CarnetCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NightSummary(night)
                    val sources = night?.sessions.orEmpty().map { it.sourceLabel.ifBlank { it.source.label } }.distinct()
                    if (sources.isNotEmpty()) Text("Source : ${sources.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        CarnetCard {
            Box(Modifier.padding(16.dp)) {
                ChipChoice("Qualité de la nuit", level?.toString().orEmpty(), Vocabulary.sleepQualities.map { it.code to it.label }) { level = it.toInt(); error = "" }
            }
        }
        Field("Commentaire", note, { note = it; error = "" }, 3)
    }
}
