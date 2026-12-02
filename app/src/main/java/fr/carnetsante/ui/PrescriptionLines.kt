package fr.carnetsante.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*

/**
 * The medications of a prescription, one card each, as on the paper. One line is open at a time: medication, then dose and
 * frequency side by side, duration and renewals side by side, then the instructions; the others fold into one sentence.
 */
@Composable fun PrescriptionLinesEditor(lines: List<PrescriptionLine>, medications: List<String>, onChange: (List<PrescriptionLine>) -> Unit) {
    // A new prescription starts on its blank line; an edited one starts folded.
    var open by remember { mutableStateOf(lines.indexOfFirst { it.isBlank() }) }
    val frequencies = remember { Vocabulary.frequencies.map { it.label } }
    val renewals = remember { Vocabulary.renewals.map { it.code to it.label } }
    SectionLabel("Médicaments · ${lines.size}")
    lines.forEachIndexed { index, line ->
        fun update(next: PrescriptionLine) = onChange(lines.toMutableList().also { it[index] = next })
        val expanded = index == open
        CarnetCard {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button, onClickLabel = if (expanded) "Replier" else "Modifier", onClick = { open = if (expanded) -1 else index })
                    .heightIn(min = 60.dp).padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CategoryBadge(Category.PRESCRIPTION, 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(line.medication.ifBlank { "Nouveau médicament" }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!expanded && !line.isBlank()) Text(Prescriptions.summary(line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (lines.size > 1) LineMenu(line) {
                    onChange(lines.toMutableList().also { it.removeAt(index) })
                    open = when { open == index -> -1; open > index -> open - 1; else -> open }
                }
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 12.dp, start = if (lines.size > 1) 0.dp else 12.dp))
            }
            if (expanded) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SuggestField("Médicament", line.medication, { update(line.copy(medication = it)) }, medications)
                // Two equal columns, so every box has the same width and height.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Dose", line.dose, { update(line.copy(dose = it)) }, modifier = Modifier.weight(1f))
                    SuggestField("Fréquence", line.frequency, { update(line.copy(frequency = it)) }, frequencies, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Durée", line.duration, { update(line.copy(duration = it)) }, modifier = Modifier.weight(1f))
                    ChoiceField("Renouvellement", line.renewals.coerceIn(0, 12).toString(), renewals, Modifier.weight(1f)) { update(line.copy(renewals = it.toInt())) }
                }
                Field("Consigne (facultatif)", line.instructions, { update(line.copy(instructions = it)) })
            }
        }
    }
    OutlinedButton(onClick = { onChange(lines + PrescriptionLine("")); open = lines.size }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Ajouter un médicament")
    }
}

@Composable private fun LineMenu(line: PrescriptionLine, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, "Options : ${line.medication.ifBlank { "ce médicament" }}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Supprimer ce médicament") }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) }, onClick = { open = false; onRemove() })
        }
    }
}

/** The lines of a saved prescription, one row each: medication, then its rules in one sentence. For a [CarnetCard]. */
@Composable fun PrescriptionLinesList(lines: List<PrescriptionLine>) {
    lines.forEachIndexed { index, line ->
        if (index > 0) RowDivider()
        ListRow(line.medication, supporting = Prescriptions.summary(line), leading = { CategoryBadge(Category.PRESCRIPTION, 36.dp) })
    }
}
