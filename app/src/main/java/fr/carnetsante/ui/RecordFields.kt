package fr.carnetsante.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.*

/** Category-specific fields, drawn from [Vocabulary.fields]: drop-down lists, suggestions, text and dates. */
@Composable fun DetailFields(category: Category, values: Map<String, String>, onChange: (String, String) -> Unit) {
    Vocabulary.fields(category).forEach { spec ->
        val value = values[spec.key] ?: spec.default
        // An end date only makes sense once a condition is over.
        if (spec.key == "endDate" && category == Category.CONDITION && (values["clinicalStatus"] ?: "active") == "active") return@forEach
        when (spec.kind) {
            FieldKind.CHOICE -> ChoiceField(spec.label, value, (if (spec.default.isEmpty()) listOf("" to "Non précisé") else emptyList()) + spec.options.map { it.code to it.label }) { onChange(spec.key, it) }
            FieldKind.SUGGEST -> SuggestField(spec.label, value, { onChange(spec.key, it) }, spec.options.map { it.label }, supporting = spec.supporting)
            FieldKind.TEXT -> Field(spec.label, value, { onChange(spec.key, it) }, supporting = spec.supporting)
            FieldKind.LONG_TEXT -> Field(spec.label, value, { onChange(spec.key, it) }, 3, supporting = spec.supporting)
            FieldKind.DATE -> {
                val partial = value.takeIf { it.isNotEmpty() && Dates.parseDay(it) == null }
                DateField(spec.label, Dates.parseDay(value), { onChange(spec.key, it?.toString().orEmpty()) }, allowClear = true, placeholder = "Facultatif",
                    supporting = partial?.let { "Date enregistrée : $it" })
            }
        }
    }
}

private val comparatorOptions = listOf("" to "=", "<" to "<", "<=" to "≤", ">=" to "≥", ">" to ">")

/**
 * Results of a lab report or measurements of an exam. Each line has a name (catalogue of analytes, or free text),
 * a kind of value (number with unit and comparator, qualitative, text), the lab's reference range and a flag.
 */
@Composable fun ResultsEditor(category: Category, results: List<ResultInput>, onChange: (List<ResultInput>) -> Unit) {
    val lab = category == Category.LAB
    val names = remember { Vocabulary.analytes.map { it.label } }
    Text(if (lab) "Résultats" else "Mesures relevées (facultatif)", style = MaterialTheme.typography.titleMedium)
    if (lab) Text("Choisissez un bilan type pour préremplir les analyses, ou ajoutez-les une à une. Recopiez les normes du laboratoire : elles varient d'un labo à l'autre.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    results.forEachIndexed { index, r ->
        fun update(next: ResultInput) = onChange(results.toMutableList().also { it[index] = next })
        ResultRow(r, if (lab) names else emptyList(), lab, ::update) { onChange(results.toMutableList().also { it.removeAt(index) }) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { onChange(results + ResultInput("")) }) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(if (lab) "Analyse" else "Mesure") }
        if (lab) PanelMenu { panel ->
            val present = results.map { Vocabulary.key(it.name) }.toSet()
            val added = panel.analytes.filter { Vocabulary.key(it) !in present }.mapNotNull(Vocabulary::analyte).map { ResultInput(it.label, unit = it.unit, code = it.code) }
            onChange(results.filterNot { it.isBlank() } + added)
        }
    }
}

@Composable private fun PanelMenu(onPick: (Panel) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilledTonalButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, null); Spacer(Modifier.width(8.dp)); Text("Bilan type") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Vocabulary.panels.forEach { p ->
                DropdownMenuItem(text = { Column { Text(p.label); Text("${p.analytes.size} analyses", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                    onClick = { open = false; onPick(p) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ResultRow(r: ResultInput, names: List<String>, lab: Boolean, onChange: (ResultInput) -> Unit, onRemove: () -> Unit) {
    val analyte = Vocabulary.analyte(r.name)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val nameLabel = if (lab) "Analyse" else "Mesure"
                if (names.isEmpty()) Field(nameLabel, r.name, { onChange(r.copy(name = it)) }, modifier = Modifier.weight(1f))
                else SuggestField(nameLabel, r.name, { name ->
                    // Picking a known analyte fills its usual unit, unless the lab printed another one already.
                    val known = Vocabulary.analyte(name)
                    onChange(r.copy(name = name, code = known?.code.orEmpty(), unit = if (known != null && r.unit.isBlank()) known.unit else r.unit))
                }, names, Modifier.weight(1f))
                IconButton(onClick = onRemove) { Icon(Icons.Outlined.DeleteOutline, "Retirer ${r.name.ifBlank { "cette ligne" }}") }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ResultKind.entries.forEachIndexed { i, k ->
                    SegmentedButton(selected = r.kind == k, onClick = { onChange(r.copy(kind = k, comparator = if (k == ResultKind.NUMBER) r.comparator else "", value = if (k == r.kind) r.value else "")) },
                        shape = SegmentedButtonDefaults.itemShape(i, ResultKind.entries.size), label = { Text(k.label) })
                }
            }
            when (r.kind) {
                ResultKind.NUMBER -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChoiceField("", r.comparator, comparatorOptions, Modifier.width(84.dp)) { onChange(r.copy(comparator = it)) }
                        Field("Valeur", r.value, { onChange(r.copy(value = it)) }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                        SuggestField("Unité", r.unit, { onChange(r.copy(unit = it)) }, (analyte?.units.orEmpty() + Vocabulary.labUnits).distinct().filter { it.isNotEmpty() }, Modifier.weight(1.1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Field("Norme basse", r.low, { onChange(r.copy(low = it)) }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                        Field("Norme haute", r.high, { onChange(r.copy(high = it)) }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                    }
                    FlagBadge(r.flag())
                }
                ResultKind.QUALITATIVE, ResultKind.TEXT -> {
                    if (r.kind == ResultKind.QUALITATIVE) SuggestField("Résultat", r.value, { onChange(r.copy(value = it)) }, Vocabulary.qualitativeValues)
                    else Field("Résultat", r.value, { onChange(r.copy(value = it)) }, 2)
                    ChoiceField("Interprétation", r.interpretation, Vocabulary.interpretations.filter { it.code in setOf("", "N", "A") }.map { it.code to it.label }) { onChange(r.copy(interpretation = it)) }
                }
            }
        }
    }
}

/** Normal / high / low / abnormal, with an arrow so the meaning does not rest on colour alone. */
@Composable fun FlagBadge(flag: String, modifier: Modifier = Modifier) {
    if (flag.isEmpty()) return
    val (text, alert) = when (flag) { "H" -> "↑ Élevé" to true; "L" -> "↓ Bas" to true; "A" -> "! Anormal" to true; else -> "✓ Dans les normes" to false }
    Surface(color = if (alert) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small, modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (alert) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

/** Results as a readable table in a record's details: name, value, reference range, flag. */
@Composable fun ResultsTable(results: List<ResultInput>, onOpen: ((ResultInput) -> Unit)? = null) {
    Column {
        results.forEachIndexed { index, r ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val alert = r.abnormal()
            ListItem(
                headlineContent = { Text(r.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = Clinical.formatRange(r).takeIf { it.isNotEmpty() }?.let { range -> { Text("Normes : $range ${r.unit}".trim()) } },
                trailingContent = {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Clinical.formatResult(r), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        when (r.flag()) { "H" -> "↑ élevé"; "L" -> "↓ bas"; "A" -> "anormal"; else -> null }?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = if (onOpen != null) Modifier.clickableRow { onOpen(r) } else Modifier,
            )
        }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(role = Role.Button, onClick = onClick)

/** One analyte followed across every lab report: last value with its range, chart and history. */
@Composable fun AnalyteScreen(title: String, points: List<HealthData.LabPoint>, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit) {
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    val last = points.first()
    val chart = remember(points) { HealthData.labChart(points) }
    val unit = last.result.unit
    Column(Modifier.fillMaxSize()) {
        SubHeader(title, onBack, subtitle = "${points.size} résultat${if (points.size > 1) "s" else ""}")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("last") {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Dernier résultat · ${Dates.display(last.entry.date, short = true)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(Clinical.formatResult(last.result), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Clinical.formatRange(last.result).takeIf { it.isNotEmpty() }?.let { Text("Normes du laboratoire : $it $unit".trim(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                        FlagBadge(last.result.flag())
                    }
                }
            }
            if (chart.size >= 2) item("chart") {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Évolution", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LineChart(chart, unit, format = { HealthData.number(it, 2) })
                    }
                }
            }
            item("history") { SectionLabel("Historique") }
            itemsIndexed(points, key = { i, p -> "$i-${p.entry.id}" }) { _, p ->
                Card(onClick = { detailId = p.entry.id }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Dates.display(p.entry.date, short = true), style = MaterialTheme.typography.bodyLarge)
                            Text(p.entry.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Clinical.formatResult(p.result), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                color = if (p.result.abnormal()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            when (p.result.flag()) { "H" -> "↑ élevé"; "L" -> "↓ bas"; "A" -> "anormal"; else -> null }?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null } }
}
