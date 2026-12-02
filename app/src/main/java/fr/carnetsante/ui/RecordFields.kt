package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.*

/**
 * Category-specific fields, drawn from [Vocabulary.fields]: drop-down lists, suggestions, text and dates. A reminder chosen
 * while notifications are off ([notificationsOff]) is followed by a notice that offers to allow them.
 */
@Composable fun DetailFields(category: Category, values: Map<String, String>, notificationsOff: Boolean = false, onAllowNotifications: () -> Unit = {}, onChange: (String, String) -> Unit) {
    Vocabulary.fields(category).forEach { spec ->
        val value = values[spec.key] ?: spec.default
        // An end date only makes sense once a condition is over.
        if (spec.key == "endDate" && category == Category.CONDITION && (values["clinicalStatus"] ?: "active") == "active") return@forEach
        when (spec.kind) {
            FieldKind.CHOICE -> {
                val options = (if (spec.default.isEmpty()) listOf("" to "Non précisé") else emptyList()) + spec.options.map { it.code to it.label }
                // Short lists are shown whole: one tap instead of two, and every option is visible.
                if (options.size <= 5) ChipChoice(spec.label, value, options, alert = spec.key == "criticality" && value == "high") { onChange(spec.key, it) }
                else ChoiceField(spec.label, value, options) { onChange(spec.key, it) }
                if (spec.key == "reminder" && value in Reminders.MODES && notificationsOff)
                    Notice("Les notifications sont désactivées : ce rappel ne s'affichera pas.", icon = Icons.Outlined.NotificationsOff, actionLabel = "Autoriser", onAction = onAllowNotifications)
            }
            FieldKind.SUGGEST -> SuggestField(spec.label, value, { onChange(spec.key, it) }, spec.options.map { it.label }, supporting = spec.supporting)
            FieldKind.TEXT -> Field(spec.label, value, { onChange(spec.key, it) }, supporting = spec.supporting)
            FieldKind.LONG_TEXT -> Field(spec.label, value, { onChange(spec.key, it) }, 3, supporting = spec.supporting)
            FieldKind.SCALE -> ScaleField(spec.label, value, { onChange(spec.key, it) })
            FieldKind.TIMES -> TimesField(spec.label, value, { onChange(spec.key, it) }, supporting = spec.supporting)
            FieldKind.HIDDEN -> Unit
            FieldKind.NAMES -> NamesField(spec.label, value, { onChange(spec.key, it) }, LocalDirectoryNames.current.medications, spec.supporting)
            FieldKind.DATE -> {
                val partial = value.takeIf { it.isNotEmpty() && Dates.parseDay(it) == null }
                DateField(spec.label, Dates.parseDay(value), { onChange(spec.key, it?.toString().orEmpty()) }, allowClear = true, placeholder = "Facultatif",
                    pastOnly = !Dates.futureAllowed(category, spec.key), supporting = partial?.let { "Date enregistrée : $it" })
                if (spec.key == "nextDose" && value.isNotEmpty() && notificationsOff)
                    Notice("Les notifications sont désactivées : ce rappel ne s'affichera pas.", icon = Icons.Outlined.NotificationsOff, actionLabel = "Autoriser", onAction = onAllowNotifications)
            }
        }
    }
}

/** A short list of exclusive options, all visible. The selected one carries a check mark, not only a colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun ChipChoice(label: String, selected: String, options: List<Pair<String, String>>, alert: Boolean = false, onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (id, name) ->
                val on = id == selected
                FilterChip(
                    selected = on, onClick = { onSelect(id) }, label = { Text(name) },
                    leadingIcon = if (on) { { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) } } else null,
                    colors = if (alert) FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.errorContainer, selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) else FilterChipDefaults.filterChipColors(),
                )
            }
        }
    }
}

private val comparatorOptions = listOf("" to "=", "<" to "<", "<=" to "≤", ">=" to "≥", ">" to ">")

/**
 * Results of a lab report or measurements of an exam. Each line shows its name, value and unit; the rest (kind of
 * value, comparator, the lab's reference range, removal) opens on demand, so a full blood count stays short.
 */
@Composable fun ResultsEditor(category: Category, results: List<ResultInput>, onChange: (List<ResultInput>) -> Unit) {
    val lab = category == Category.LAB
    val names = remember { Vocabulary.analytes.map { it.label } }
    // Lines without a name start open: there is nothing to show collapsed.
    var open by remember { mutableStateOf(results.indices.filter { results[it].name.isBlank() }.toSet()) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(if (lab) "Résultats" + (if (results.size > 1) " · ${results.size}" else "") else "Mesures relevées (facultatif)", style = MaterialTheme.typography.titleLarge)
            if (lab) Text("Recopiez les normes de votre compte rendu : elles varient d'un laboratoire à l'autre.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (lab) PanelMenu { panel ->
            val present = results.map { Vocabulary.key(it.name) }.toSet()
            val added = panel.analytes.filter { Vocabulary.key(it) !in present }.mapNotNull(Vocabulary::analyte).map { ResultInput(it.label, unit = it.unit, code = it.code) }
            onChange(results.filterNot { it.isBlank() } + added); open = emptySet()
        }
    }
    if (results.isNotEmpty()) CarnetCard {
        results.forEachIndexed { index, r ->
            if (index > 0) RowDivider()
            ResultRow(r, if (lab) names else emptyList(), lab, expanded = index in open,
                onToggle = { open = if (index in open) open - index else open + index },
                onChange = { next -> onChange(results.toMutableList().also { it[index] = next }) },
                onRemove = {
                    onChange(results.toMutableList().also { it.removeAt(index) })
                    open = open.filter { it != index }.map { if (it > index) it - 1 else it }.toSet()
                })
        }
    }
    OutlinedButton(onClick = { onChange(results + ResultInput("")); open = open + results.size }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(if (lab) "Ajouter une analyse" else "Ajouter une mesure")
    }
}

@Composable private fun PanelMenu(onPick: (Panel) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Bilan type") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Vocabulary.panels.forEach { p ->
                DropdownMenuItem(text = { Column { Text(p.label); Text("${p.analytes.size} analyses", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                    onClick = { open = false; onPick(p) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ResultRow(r: ResultInput, names: List<String>, lab: Boolean, expanded: Boolean, onToggle: () -> Unit, onChange: (ResultInput) -> Unit, onRemove: () -> Unit) {
    val analyte = Vocabulary.analyte(r.name)
    val noun = if (lab) "analyse" else "mesure"
    val range = Clinical.formatRange(r)
    if (!expanded) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.extraSmall).clickable(role = Role.Button, onClickLabel = "Modifier le détail", onClick = onToggle).heightIn(min = 52.dp).padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Text(r.name.ifBlank { "Sans nom" }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    r.abnormal() -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlagTag(r.flag())
                        if (range.isNotEmpty()) Text("norme $range", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    range.isNotEmpty() -> Text("Norme : $range", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    r.kind == ResultKind.NUMBER -> Text("Normes à compléter", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    else -> Text(r.kind.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            if (r.kind == ResultKind.NUMBER) {
                OutlinedTextField(
                    value = r.value, onValueChange = { onChange(r.copy(value = it)) }, singleLine = true, shape = MaterialTheme.shapes.small,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.End),
                    prefix = mapOf("<" to "<", "<=" to "≤", ">=" to "≥", ">" to ">")[r.comparator]?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.width(92.dp).semantics { contentDescription = "${r.name}, valeur${if (r.unit.isNotBlank()) " en ${r.unit}" else ""}" },
                )
                Text(r.unit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(46.dp).padding(start = 6.dp))
            } else Text(r.value.ifBlank { "À saisir" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (r.value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else if (r.abnormal()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(max = 138.dp))
            IconButton(onClick = onToggle) { Icon(Icons.Outlined.ExpandMore, "Afficher le détail : ${r.name.ifBlank { "cette $noun" }}") }
        }
        return
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val nameLabel = if (lab) "Analyse" else "Mesure"
            if (names.isEmpty()) Field(nameLabel, r.name, { onChange(r.copy(name = it)) }, modifier = Modifier.weight(1f))
            else SuggestField(nameLabel, r.name, { name ->
                // Picking a known analyte fills its usual unit, unless the lab printed another one already.
                val known = Vocabulary.analyte(name)
                onChange(r.copy(name = name, code = known?.code.orEmpty(), unit = if (known != null && r.unit.isBlank()) known.unit else r.unit))
            }, names, Modifier.weight(1f))
            IconButton(onClick = onToggle) { Icon(Icons.Outlined.ExpandLess, "Masquer le détail : ${r.name.ifBlank { "cette $noun" }}") }
        }
        Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
            TextButton(onClick = onRemove, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Retirer cette $noun")
            }
        }
    }
}

/** Normal / high / low / abnormal, with a word and an icon so the meaning does not rest on colour alone. */
@Composable fun FlagBadge(flag: String, modifier: Modifier = Modifier) = FlagTag(flag, modifier, showNormal = true)

/** An out-of-range result (or the latest result of an analyte): value, flag, position against the range, the range. */
@Composable fun ResultHighlight(r: ResultInput, modifier: Modifier = Modifier, title: String = r.name, supporting: String? = null, chevron: Boolean = false) {
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = if (chevron) 8.dp else 16.dp, top = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ValueText(Clinical.formatResult(r), alert = r.abnormal(), modifier = Modifier.widthIn(max = 150.dp))
                FlagTag(r.flag())
            }
            if (chevron) Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RangeBar(r, Modifier.padding(end = if (chevron) 8.dp else 0.dp))
        Clinical.formatRange(r).takeIf { it.isNotEmpty() }?.let { Text("Norme du laboratoire : $it ${r.unit}".trim(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Results as a readable table in a record's details: name, reference range, value, and a flag when out of range. */
@Composable fun ResultsTable(results: List<ResultInput>, onOpen: ((ResultInput) -> Unit)? = null) {
    Column {
        results.forEachIndexed { index, r ->
            if (index > 0) RowDivider()
            val range = Clinical.formatRange(r)
            ListRow(r.name, supporting = if (range.isNotEmpty()) "Norme : $range ${r.unit}".trim() else null, onClick = onOpen?.let { open -> { open(r) } }, chevron = false) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ValueText(Clinical.formatResult(r), alert = r.abnormal(), modifier = Modifier.widthIn(max = 150.dp))
                    FlagTag(r.flag())
                }
            }
        }
    }
}

/** One analyte followed across every lab report: last value against its range, chart with the range, history. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun AnalyteScreen(title: String, points: List<HealthData.LabPoint>, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit) {
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    val last = points.first()
    // Only the latest result's unit is charted: values are never converted.
    val plot = remember(points) { HealthData.labPlot(points) }
    val chart = remember(plot) { HealthData.labChart(plot.points) }
    val lastAlert = remember(plot) { HealthData.lastPlottedAlert(plot.points) }
    val otherUnit = HealthData.otherUnitNote(plot.otherUnit)
    val unit = last.result.unit
    fun day(p: HealthData.LabPoint) = Dates.display(p.entry.date, short = true).substringBefore(" ·")
    Column(Modifier.fillMaxSize()) {
        SubHeader(title, onBack, subtitle = "${points.size} résultat${if (points.size > 1) "s" else ""}")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("last") {
                CarnetCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Dernier résultat · ${day(last)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // The value and its unit stay whole: when the tag does not fit beside them it goes to the next line.
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(Clinical.formatResult(last.result), style = MaterialTheme.typography.displayMedium,
                                color = if (last.result.abnormal()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            FlagTag(last.result.flag(), Modifier.align(Alignment.CenterVertically), showNormal = true)
                        }
                        RangeBar(last.result, Modifier.padding(vertical = 4.dp))
                        Clinical.formatRange(last.result).takeIf { it.isNotEmpty() }?.let { Text("Norme du laboratoire : $it $unit".trim(), style = MaterialTheme.typography.bodyLarge) }
                        HealthData.labChange(points)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (chart.size < 2) HealthData.otherUnitNote(plot.otherUnit, charted = false)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (chart.size >= 2) item("chart") {
                CarnetCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Évolution", style = MaterialTheme.typography.titleMedium)
                        val low = last.result.low.replace(',', '.').toDoubleOrNull(); val high = last.result.high.replace(',', '.').toDoubleOrNull()
                        LineChart(chart, unit, format = { HealthData.number(it, 2) }, band = if (low != null || high != null) low to high else null,
                            lineColor = MaterialTheme.colorScheme.onSurface, lastAlert = lastAlert)
                        if (low != null || high != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(width = 16.dp, height = 10.dp).clip(MaterialTheme.shapes.extraSmall).background(rangeBandColor().copy(alpha = 0.35f)))
                            Text("Zone dans les normes du laboratoire", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        otherUnit?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            item("history") { SectionLabel("Historique") }
            item("history-list") {
                CarnetCard {
                    points.forEachIndexed { index, p ->
                        if (index > 0) RowDivider()
                        ListRow(day(p), supporting = p.entry.title, onClick = { detailId = p.entry.id }, chevron = false) {
                            FlagTag(p.result.flag())
                            ValueText(Clinical.formatResult(p.result), alert = p.result.abnormal(), modifier = Modifier.widthIn(max = 132.dp))
                        }
                    }
                }
            }
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null } }
}

/**
 * Several names, one field each, with the directory's suggestions: the other medications of a prescription. [value] holds
 * one name per line; an empty field is kept while typing and dropped when saved.
 */
@Composable fun NamesField(label: String, value: String, onChange: (String) -> Unit, suggestions: List<String>, supporting: String? = null) {
    // Kept here so that an empty field stays while it is being filled.
    var names by remember { mutableStateOf(value.lines().filter { it.isNotBlank() }) }
    fun update(next: List<String>) { names = next; onChange(next.joinToString("\n")) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        names.forEachIndexed { index, name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                SuggestField("Médicament ${index + 2}", name, { text -> update(names.toMutableList().also { it[index] = text.replace('\n', ' ') }) }, suggestions, Modifier.weight(1f))
                IconButton(onClick = { update(names.filterIndexed { i, _ -> i != index }) }) { Icon(Icons.Outlined.Close, "Retirer ${name.ifBlank { "ce médicament" }}") }
            }
        }
        TextButton(onClick = { update(names + "") }) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Ajouter un médicament") }
    }
}
