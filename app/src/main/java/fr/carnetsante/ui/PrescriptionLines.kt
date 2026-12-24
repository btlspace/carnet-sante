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
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*

/**
 * The medications of a prescription, one card each, as on the paper. One line is open at a time: medication, then dose and
 * duration side by side, frequency, renewals and instructions; the others fold into one sentence.
 */
/**
 * Rule 61, for a prescription filled from a document read: [mark] is the mark of a line (null for one typed or changed),
 * [onMark] opens its extract. A read line with neither dose nor frequency says, folded, what was read of its posology.
 */
@Composable fun PrescriptionLinesEditor(
    lines: List<PrescriptionLine>, medications: List<String>,
    mark: (PrescriptionLine) -> ReadMark? = { null }, onMark: (PrescriptionLine) -> Unit = {},
    onChange: (List<PrescriptionLine>) -> Unit,
) {
    // One stable id per line, so that removing a line in the middle does not hand its field and menu state to the next one.
    val ids = remember { mutableListOf<Int>() }
    val nextId = remember { intArrayOf(0) }
    while (ids.size < lines.size) ids.add(nextId[0]++)
    while (ids.size > lines.size) ids.removeAt(ids.lastIndex)
    // A new prescription starts on its blank line; an edited one starts folded.
    var open by rememberDraft { mutableStateOf(ids.getOrNull(lines.indexOfFirst { it.isBlank() })) }
    val frequencies = remember { Vocabulary.frequencies.map { it.label } }
    val renewals = remember { Vocabulary.renewals.map { it.code to it.label } }
    SectionLabel("Médicaments · ${lines.size}")
    lines.forEachIndexed { index, line ->
        val id = ids[index]
        key(id) {
            fun update(next: PrescriptionLine) = onChange(lines.toMutableList().also { it[index] = next })
            val expanded = id == open
            val read = mark(line)
            val unfinished = read != null && ReadingForm.incomplete(line) && line.instructions.isNotBlank()
            CarnetCard {
                // A folded line opens with a tap anywhere on it; an open one folds only with its chevron.
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                        .then(if (expanded) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Modifier", onClick = { open = id }))
                        .heightIn(min = 60.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CategoryBadge(Category.PRESCRIPTION, 36.dp)
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        MiddleText(line.medication.ifBlank { "Nouveau médicament" }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        if (!expanded && !line.isBlank()) MiddleText(if (unfinished) "Posologie à compléter. Lu : « ${line.instructions} »" else Prescriptions.summary(line),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                    }
                    // Rule 61 (board SaisieOrdonnanceLue): « Lu » on the open line, the glyph alone on a folded one.
                    if (read != null && (expanded || read == ReadMark.DOUBT)) ReadPill(read) { onMark(line) }
                    else if (read != null && !unfinished) ReadGlyphButton { onMark(line) }
                    if (lines.size > 1) LineMenu(line) {
                        ids.removeAt(index)
                        onChange(lines.toMutableList().also { it.removeAt(index) })
                    }
                    val name = line.medication.ifBlank { "ce médicament" }
                    IconButton(onClick = { open = if (expanded) null else id }) {
                        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (expanded) "Replier : $name" else "Modifier : $name")
                    }
                }
                if (expanded) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SuggestField("Médicament", line.medication, { update(line.copy(medication = it)) }, medications)
                    // Only the short values share a row; the others take the full width, so no value is cut on a narrow phone.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field("Dose", line.dose, { update(line.copy(dose = it)) }, modifier = Modifier.weight(1f))
                        Field("Durée", line.duration, { update(line.copy(duration = it)) }, modifier = Modifier.weight(1f))
                    }
                    SuggestField("Fréquence", line.frequency, { update(line.copy(frequency = it)) }, frequencies)
                    ChoiceField("Renouvellement", line.renewals.coerceIn(0, 12).toString(), renewals) { update(line.copy(renewals = it.toInt())) }
                    Field("Consigne (facultatif)", line.instructions, { update(line.copy(instructions = it)) })
                }
            }
        }
    }
    OutlinedButton(onClick = {
        val id = nextId[0]++
        ids.add(id); open = id
        onChange(lines + PrescriptionLine(""))
    }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Ajouter un médicament")
    }
}

@Composable private fun LineMenu(line: PrescriptionLine, onRemove: () -> Unit) {
    var open by rememberDraft { mutableStateOf(false) }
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

/**
 * The lines of a saved [prescription], each opening the page of its medication (mockup « Détail d'une ordonnance »). A
 * medication taken now says « En cours »; one not started offers « Commencer », on a prescription entered by hand.
 */
@Composable fun PrescriptionLinesList(lines: List<PrescriptionLine>, snapshot: Snapshot, prescription: Entry, enabled: Boolean, onOpen: (DirectoryCard) -> Unit, onStart: (PrescriptionLine) -> Unit) {
    val pages = remember(snapshot, prescription) { lines.map { MedicationPage.cardOf(snapshot, prescription.profileId, it.medication) } }
    lines.forEachIndexed { index, line ->
        if (index > 0) RowDivider()
        val page = pages[index]
        val taken = page != null && MedicationPage.treatments(page).first.isNotEmpty()
        val startable = !taken && prescription.source == Source.MANUAL && line.medication.isNotBlank()
        ListRow(line.medication, supporting = Prescriptions.summary(line), onClick = page?.let { p -> { onOpen(p) } }, leading = { CategoryBadge(Category.TREATMENT, 36.dp) },
            trailing = when {
                // Rule 44: « en cours » is a play mark, never the check of what is done.
                taken -> { { StatusTag("En cours", TagTone.ACTIVE, Icons.Outlined.PlayArrow) } }
                startable -> { { OutlinedButton(onClick = { onStart(line) }, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Commencer") } } }
                else -> null
            })
    }
}
