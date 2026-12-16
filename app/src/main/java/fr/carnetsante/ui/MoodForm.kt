package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.LocalTime

/**
 * Five faces from "Très mal" to "Très bien", each in its own colour ([moodTone]). The chosen one is filled, larger
 * (56 dp drawn over its 52 dp slot) and ringed, and its label is shown below the row, so the choice never rests on
 * colour alone. Without [showPrompt] nothing is shown below the row until a face is chosen, for a card whose title
 * already asks the question.
 */
@Composable fun MoodPicker(selected: Int?, onPick: (Int) -> Unit, showPrompt: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
            Vocabulary.moodLevels.forEach { option ->
                val level = option.code.toInt(); val chosen = level == selected
                val tone = moodTone(level)
                Box(
                    Modifier.size(52.dp)
                        // Drawn before the clip, so the disc and its ring may exceed the slot: the row keeps its spacing.
                        .drawBehind {
                            if (chosen) {
                                drawCircle(tone.vivid, radius = 28.dp.toPx())
                                // A 2 dp ring, 3 dp away from the disc; the gap shows the card behind.
                                drawCircle(tone.vivid, radius = 32.dp.toPx(), style = Stroke(2.dp.toPx()))
                            }
                        }
                        .clip(CircleShape).then(if (chosen) Modifier else Modifier.background(tone.container))
                        .selectable(selected = chosen, role = Role.RadioButton, onClick = { onPick(level) })
                        .semantics { contentDescription = option.label },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(moodIcon(level), null, Modifier.size(if (chosen) 32.dp else 30.dp), tint = if (chosen) moodChosenIcon(level) else tone.content)
                }
            }
        }
        if (selected != null) Text(JournalData.levelLabel(selected), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        else if (showPrompt) Text("Comment vous sentez-vous ?", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** A mood note: the face, when, the factors that matter today (each optional) and a comment. */
@Composable fun MoodForm(prior: Entry?, initialLevel: Int?, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit) {
    var level by rememberDraft { mutableStateOf(prior?.let(Journal::level) ?: initialLevel) }
    val priorLocal = remember(prior) { prior?.date?.let { Dates.localDateTime(it) } }
    var day by rememberDraft { mutableStateOf(priorLocal?.toLocalDate() ?: LocalDate.now()) }
    var time by rememberDraft { mutableStateOf(priorLocal?.toLocalTime()?.withSecond(0)?.withNano(0) ?: LocalTime.now().withSecond(0).withNano(0)) }
    var factors by rememberDraft { mutableStateOf(prior?.let(Journal::details).orEmpty()) }
    var note by rememberDraft { mutableStateOf(prior?.notes.orEmpty()) }
    var error by rememberDraft { mutableStateOf("") }

    // An untouched date keeps its original text.
    fun dateValue(): String =
        if (prior != null && priorLocal != null && day == priorLocal.toLocalDate() && time == priorLocal.toLocalTime().withSecond(0).withNano(0)) prior.date else Dates.dateTime(day, time)
    fun save() {
        val chosen = level ?: run { error = "Choisissez une humeur."; return }
        val input = ClinicalInput(Category.MOOD, prior?.title?.ifBlank { null } ?: "Humeur", dateValue(), notes = note.trim(), value = chosen.toString(), details = factors.filterValues { it.isNotBlank() })
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input); onSave(input) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie." }
    }

    FullScreenDialog(if (prior == null) "Nouvelle humeur" else "Modifier l'humeur", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        if (error.isNotEmpty()) Notice(error, error = true)
        val changed = LocalFormChanged.current
        CarnetCard { Box(Modifier.padding(16.dp)) { MoodPicker(level, { if (it != level) changed(); level = it; error = "" }) } }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DateField("Date", day, { if (it != null) { day = it; error = "" } }, Modifier.weight(1.5f), short = true)
            TimeField("Heure", time, { time = it; error = "" }, Modifier.weight(1f))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("Ce qui pèse ou porte")
            CarnetCard {
                Column(Modifier.padding(16.dp)) {
                    Text("Facultatif : ne réglez que ce qui compte aujourd'hui.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Vocabulary.fields(Category.MOOD).forEachIndexed { index, spec ->
                        if (index > 0) RowDivider()
                        ScaleField(spec.label, factors[spec.key].orEmpty(), { factors = factors + (spec.key to it); error = "" })
                    }
                }
            }
        }
        Field("Commentaire", note, { note = it; error = "" }, 3)
    }
}
