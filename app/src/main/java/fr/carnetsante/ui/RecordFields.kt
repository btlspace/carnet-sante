package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.*

/**
 * Category-specific fields, drawn from [Vocabulary.fields]: drop-down lists, suggestions, text and dates. A reminder chosen
 * while notifications are off ([notificationsOff]) is followed by a notice that offers to allow them.
 */
/** [errors]: the sentence of a wrong field by its key (rule 48), said under that field, which is outlined. */
@Composable fun DetailFields(category: Category, values: Map<String, String>, notificationsOff: Boolean = false, onAllowNotifications: () -> Unit = {}, hidden: Set<String> = emptySet(),
    errors: Map<String, String> = emptyMap(), onChange: (String, String) -> Unit) {
    Vocabulary.fields(category).filterNot { it.key in hidden }.forEach { spec ->
        val value = values[spec.key] ?: spec.default
        // An end date only makes sense once a condition is over.
        if (spec.key == "endDate" && category == Category.CONDITION && (values["clinicalStatus"] ?: "active") == "active") return@forEach
        when (spec.kind) {
            FieldKind.CHOICE -> {
                val options = (if (spec.default.isEmpty()) listOf("" to "Non précisé") else emptyList()) + spec.options.map { it.code to it.label }
                // Rule 41: a fixed choice of the mockup is a row of illustrated tiles; a field without default is cleared by tapping its tile again.
                val shown = if (category == Category.TREATMENT && spec.key == "status") spec.options.filter { it.code != "on-hold" || value == "on-hold" } else spec.options
                val tiles = FormTiles.detail(category, spec.key, shown)
                if (tiles != null) {
                    TileField(spec.label, tiles, value.ifEmpty { null }, { onChange(spec.key, it.orEmpty()) }, allowClear = spec.default.isEmpty(),
                        columns = if (spec.key == "allergyCategory") 2 else if (tiles.size == 2) 2 else 3, wide = tiles.size == 2 || spec.key == "allergyCategory")
                    if (spec.key == "criticality" && value == "high") Text("Élevée : une réaction grave est possible.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Short lists are shown whole: one tap instead of two, and every option is visible.
                else if (options.size <= 5) ChipChoice(spec.label, value, options, alert = spec.key == "criticality" && value == "high") { onChange(spec.key, it) }
                else ChoiceField(spec.label, value, options) { onChange(spec.key, it) }
                if (spec.key == "reminder" && value in Reminders.MODES && notificationsOff)
                    Notice("Les notifications sont désactivées : ce rappel ne s'affichera pas.", icon = Icons.Outlined.NotificationsOff, actionLabel = "Autoriser", onAction = onAllowNotifications)
            }
            FieldKind.SUGGEST -> if (category == Category.TREATMENT && spec.key == "frequency") key(spec.key) { FrequencyField(spec.label, value, spec.options.map { it.label }) { onChange(spec.key, it) } }
                else SuggestField(spec.label, value, { onChange(spec.key, it) }, spec.options.map { it.label }, supporting = spec.supporting)
            FieldKind.TEXT -> Field(spec.label, value, { onChange(spec.key, it) }, supporting = spec.supporting)
            FieldKind.LONG_TEXT -> Field(spec.label, value, { onChange(spec.key, it) }, 3, supporting = spec.supporting)
            FieldKind.SCALE -> ScaleField(spec.label, value, { onChange(spec.key, it) })
            FieldKind.TIMES -> TimesField(spec.label, value, { onChange(spec.key, it) }, supporting = spec.supporting)
            FieldKind.HIDDEN -> Unit
            FieldKind.NAMES -> NamesField(spec.label, value, { onChange(spec.key, it) }, LocalDirectoryNames.current.medications, spec.supporting)
            FieldKind.DATE -> {
                val partial = value.takeIf { it.isNotEmpty() && Dates.parseDay(it) == null }
                DateField(spec.label, Dates.parseDay(value), { onChange(spec.key, it?.toString().orEmpty()) }, allowClear = true, placeholder = "Facultatif",
                    pastOnly = !Dates.futureAllowed(category, spec.key), supporting = partial?.let { "Date enregistrée : $it" }, wrong = spec.key in errors)
                errors[spec.key]?.let { FieldError(it) }
                if (spec.key == "nextDose" && value.isNotEmpty() && notificationsOff)
                    Notice("Les notifications sont désactivées : ce rappel ne s'affichera pas.", icon = Icons.Outlined.NotificationsOff, actionLabel = "Autoriser", onAction = onAllowNotifications)
            }
        }
    }
}

/**
 * The frequency of a treatment (mockup board SaisieTraitement, rule 41): the five usual ones as tiles, any other typed
 * under « Autre » with the other suggestions. A frequency typed before that matches no tile opens on « Autre ».
 */
@Composable private fun FrequencyField(label: String, value: String, suggestions: List<String>, onChange: (String) -> Unit) {
    val usual = FormTiles.frequencies.map { it.code }.filter { it != FormTiles.OTHER }
    var other by rememberDraft { mutableStateOf(value.isNotBlank() && usual.none { Vocabulary.key(it) == Vocabulary.key(value) }) }
    val selected = if (other) FormTiles.OTHER else usual.find { Vocabulary.key(it) == Vocabulary.key(value) }
    TileField(label, FormTiles.frequencies, selected, { code ->
        when (code) {
            null -> { other = false; onChange("") }
            FormTiles.OTHER -> { other = true; if (value in usual) onChange("") }
            else -> { other = false; onChange(code) }
        }
    }, columns = 3, allowClear = true)
    if (other) SuggestField("Autre fréquence", value, onChange, suggestions.filter { it !in usual }, supporting = "Par exemple : 1 jour sur 2, au coucher")
}

/** A short list of exclusive options, all visible. The selected one carries a check mark, not only a colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun ChipChoice(label: String, selected: String, options: List<Pair<String, String>>, alert: Boolean = false, onSelect: (String) -> Unit) {
    val changed = LocalFormChanged.current
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (id, name) ->
                val on = id == selected
                FilterChip(
                    selected = on, onClick = { if (!on) changed(); onSelect(id) }, label = { Text(name) },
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

/** Gap between the four boxes of a result, and between the column headings above them. */
private val boxGap = 6.dp

/**
 * A box of row [index] of [ResultsEditor] to take the cursor, asked from outside the editor: its name (opened for typing,
 * [name] true) or its value. A form filled from a document read uses it for « Corriger », « Vérifier » and a line added
 * from « Lignes non rangées ».
 */
class ResultFocusRequest(val index: Int, val name: Boolean)

/** The boxes of a result, in the order « Suivant » visits them after the name. */
private class ResultFocus { val name = FocusRequester(); val value = FocusRequester(); val unit = FocusRequester(); val low = FocusRequester(); val high = FocusRequester() }

/**
 * Results of a lab report or measurements of an exam, as an aligned table: the column headings once, then for each
 * result its name (tap to rename), its flag and a ⋮ menu, and below four boxes of the same size (value, unit, lowest and
 * highest of the range). « Suivant » on the keyboard goes from box to box, then to the next result; on the last box of
 * the last result it adds one and places the cursor on its name. [suggestions] are the names offered for an exam's
 * measurements; a lab report offers the known analytes.
 */
/**
 * Rule 61, for a form filled from a document read: [mark] is the mark of a result (« Lu » or « À vérifier », null for one
 * typed or changed), [onMark] opens its extract; [request] places the cursor in a box, then [onRequest] says it is done;
 * [below] goes under the table, above « Ajouter une analyse ».
 */
@Composable fun ResultsEditor(
    category: Category, results: List<ResultInput>, onChange: (List<ResultInput>) -> Unit, suggestions: List<String> = emptyList(),
    mark: (ResultInput) -> ReadMark? = { null }, onMark: (ResultInput) -> Unit = {},
    request: ResultFocusRequest? = null, onRequest: () -> Unit = {}, below: @Composable () -> Unit = {},
) {
    // Any change of the table (a box typed, a row added or removed, a menu choice) is a change of the form, like any field.
    val changed = LocalFormChanged.current
    val edit: (List<ResultInput>) -> Unit = { next -> changed(); onChange(next) }
    val lab = category == Category.LAB
    val names = remember(lab, suggestions) { if (lab) Vocabulary.analytes.map { it.label } else suggestions }
    // One stable id per row, so that removing a row in the middle does not hand its focus and name state to the next one.
    val ids = remember { mutableListOf<Int>() }
    val nextId = remember { intArrayOf(0) }
    while (ids.size < results.size) ids.add(nextId[0]++)
    while (ids.size > results.size) ids.removeAt(ids.lastIndex)
    val requesters = remember { mutableMapOf<Int, ResultFocus>() }
    fun focusOf(id: Int) = requesters.getOrPut(id) { ResultFocus() }
    // Rows whose name field is open although they have a name: being renamed, or being typed (the field stays while it has the focus).
    var naming by rememberDraft { mutableStateOf(emptySet<Int>()) }
    // A row just added (or being renamed) whose name field takes the cursor once it is composed.
    var nameToFocus by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(nameToFocus) {
        val id = nameToFocus ?: return@LaunchedEffect
        // The field scrolls itself into view above the keyboard when it takes the focus.
        runCatching { focusOf(id).name.requestFocus() }
        nameToFocus = null
    }
    LaunchedEffect(request) {
        val asked = request ?: return@LaunchedEffect
        ids.getOrNull(asked.index)?.let { id ->
            if (asked.name) { naming = naming + id; nameToFocus = id }
            else { withFrameNanos { }; runCatching { focusOf(id).value.requestFocus() } }
        }
        onRequest()
    }
    fun addRow() {
        val id = nextId[0]++
        ids.add(id); naming = naming + id; nameToFocus = id
        edit(results + ResultInput(""))
    }
    /** After the last box of row [index]: the next row (its name if it has none yet), or a new row. */
    fun after(index: Int) {
        val next = results.getOrNull(index + 1) ?: return addRow()
        val id = ids[index + 1]
        if (next.name.isBlank()) { naming = naming + id; focusOf(id).name.requestFocus() } else focusOf(id).value.requestFocus()
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(if (lab) "Résultats" + (if (results.size > 1) " · ${results.size}" else "") else "Mesures relevées (facultatif)", style = MaterialTheme.typography.titleLarge)
            if (lab) Text("Recopiez les normes de votre compte rendu : elles varient d'un laboratoire à l'autre.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (lab) PanelMenu { panel ->
            val present = results.map { Vocabulary.key(it.name) }.toSet()
            val added = panel.analytes.filter { Vocabulary.key(it) !in present }.mapNotNull(Vocabulary::analyte).map { ResultInput(it.label, unit = it.unit, code = it.code) }
            // Blank rows go away with their ids; the added analytes get new ones.
            val kept = results.indices.filterNot { results[it].isBlank() }.map { ids[it] }
            ids.clear(); ids.addAll(kept)
            naming = emptySet()
            edit(results.filterNot { it.isBlank() } + added)
        }
    }
    if (results.isNotEmpty()) CarnetCard {
        // Headings of the four boxes, with the same weights and gaps so that each one sits above its column.
        if (results.any { it.kind == ResultKind.NUMBER }) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(boxGap)) {
            listOf("Valeur", "Unité", "Norme min", "Norme max").forEach {
                MiddleText(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    modifier = Modifier.weight(1f).padding(start = 4.dp))
            }
        }
        results.forEachIndexed { index, r ->
            val id = ids[index]
            if (index > 0) RowDivider()
            key(id) {
                ResultRow(index, r, lab, names, focusOf(id), naming = r.name.isBlank() || id in naming, mark = mark(r), onMark = { onMark(r) },
                    onChange = { next -> edit(results.toMutableList().also { it[index] = next }) },
                    onNaming = { naming = naming + id },
                    onRename = { naming = naming + id; nameToFocus = id },
                    onNamed = { naming = naming - id },
                    onNext = { after(index) },
                    onRemove = {
                        ids.removeAt(index); requesters.remove(id); naming = naming - id
                        edit(results.toMutableList().also { it.removeAt(index) })
                    })
            }
        }
    }
    below()
    OutlinedButton(onClick = { addRow() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(if (lab) "Ajouter une analyse" else "Ajouter une mesure")
    }
    if (results.isNotEmpty()) Text("⋮ : changer le nom, passer en « positif / négatif » ou en texte, supprimer la ligne.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun PanelMenu(onPick: (Panel) -> Unit) {
    var open by rememberDraft { mutableStateOf(false) }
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

private val comparatorSymbols = mapOf("<" to "<", "<=" to "≤", ">=" to "≥", ">" to ">")

/**
 * One result: its name, flag and menu, then its boxes. A number has four boxes of the same width and height; a
 * positive/negative or text result has one full-width box.
 */
@Composable private fun ResultRow(
    index: Int, r: ResultInput, lab: Boolean, names: List<String>, focus: ResultFocus, naming: Boolean, mark: ReadMark?, onMark: () -> Unit,
    onChange: (ResultInput) -> Unit, onNaming: () -> Unit, onRename: () -> Unit, onNamed: () -> Unit, onNext: () -> Unit, onRemove: () -> Unit,
) {
    val title = r.name.ifBlank { if (lab) "cette analyse" else "cette mesure" }
    // The ⋮ button reaches the card's edge, so that its dots line up with the right edge of the boxes; nothing else does.
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (naming) {
                // The field stays open while it has the focus, so that typing a name does not close it; leaving it ends the naming.
                val hadFocus = remember { booleanArrayOf(false) }
                SuggestField(if (lab) "Analyse" else "Mesure", r.name, { name ->
                    // Picking a known analyte fills its usual unit, unless the lab printed another one already.
                    val known = if (lab) Vocabulary.analyte(name) else null
                    onChange(if (lab) r.copy(name = name, code = known?.code.orEmpty(), unit = if (known != null && r.unit.isBlank()) known.unit else r.unit) else r.copy(name = name))
                }, names, Modifier.weight(1f).padding(top = 8.dp, bottom = 4.dp),
                    fieldModifier = Modifier.focusRequester(focus.name).testTag("result-$index-name").onFocusChanged { state ->
                        if (state.isFocused) { hadFocus[0] = true; onNaming() } else if (hadFocus[0]) { hadFocus[0] = false; onNamed() }
                    },
                    onNext = { focus.value.requestFocus(); onNamed() })
            } else MiddleText(
                r.name, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                modifier = Modifier.weight(1f).clip(MaterialTheme.shapes.extraSmall).clickable(role = Role.Button, onClickLabel = "Renommer", onClick = onRename)
                    .heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
            )
            // The name keeps its room: the tag never takes more than a short word's width.
            val flag = r.flag()
            // Rule 61: a value read in doubt shows « À vérifier » in place of its flag; one read for sure, the glyph before it.
            if (mark == ReadMark.DOUBT) ReadPill(ReadMark.DOUBT, onMark)
            else {
                if (mark == ReadMark.READ) ReadGlyphButton(onMark)
                if (flag == "N") StatusTag("Normal", TagTone.ACTIVE, Icons.Outlined.Check, Modifier.widthIn(max = 112.dp))
                else FlagTag(flag, Modifier.widthIn(max = 112.dp))
            }
            ResultMenu(r, title, onRename, onChange, onRemove)
        }
        Row(Modifier.fillMaxWidth().padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(boxGap)) {
            if (r.kind == ResultKind.NUMBER) {
                val units = remember(r.name, lab) { if (lab) (Vocabulary.analyte(r.name)?.units.orEmpty() + Vocabulary.labUnits).filter { it.isNotEmpty() }.distinct() else emptyList() }
                ResultBox(r.value, { onChange(r.copy(value = it)) }, focus.value, "result-$index-value", if (mark == ReadMark.DOUBT) "$title, valeur, à vérifier" else "$title, valeur",
                    KeyboardType.Decimal, numeric = true, prefix = comparatorSymbols[r.comparator], doubt = mark == ReadMark.DOUBT) { focus.unit.requestFocus() }
                ResultBox(r.unit, { onChange(r.copy(unit = it)) }, focus.unit, "result-$index-unit", "$title, unité", KeyboardType.Text, numeric = false, suggestions = units) { focus.low.requestFocus() }
                ResultBox(r.low, { onChange(r.copy(low = it)) }, focus.low, "result-$index-low", "$title, norme min", KeyboardType.Decimal, numeric = true) { focus.high.requestFocus() }
                ResultBox(r.high, { onChange(r.copy(high = it)) }, focus.high, "result-$index-high", "$title, norme max", KeyboardType.Decimal, numeric = true, onNext = onNext)
            } else ResultBox(r.value, { onChange(r.copy(value = it)) }, focus.value, "result-$index-value", if (mark == ReadMark.DOUBT) "$title, résultat, à vérifier" else "$title, résultat",
                KeyboardType.Text, numeric = false, suggestions = if (r.kind == ResultKind.QUALITATIVE) Vocabulary.qualitativeValues else emptyList(), doubt = mark == ReadMark.DOUBT, onNext = onNext)
        }
    }
}

/**
 * A box of the results table. Every box has the same text style, no label, no icon and a single line, so that all of
 * them share one height; their width comes from the row's weights. A comparator (« < 0,5 ») is shown before the value.
 * [suggestions] open below the box while typing (units, positive/negative), filtered like [SuggestField].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun RowScope.ResultBox(
    value: String, onChange: (String) -> Unit, requester: FocusRequester, tag: String, description: String, keyboard: KeyboardType, numeric: Boolean,
    prefix: String? = null, suggestions: List<String> = emptyList(),
    /** A value read in doubt (rule 61): an amber outline on a pale amber ground. */
    doubt: Boolean = false, onNext: () -> Unit,
) {
    val style = MaterialTheme.typography.bodyMedium
    var expanded by remember { mutableStateOf(false) }
    val typed = Vocabulary.key(value)
    val shown = remember(typed, suggestions) {
        if (typed.isEmpty() || suggestions.any { Vocabulary.key(it) == typed }) suggestions else suggestions.filter { Vocabulary.key(it).contains(typed) }
    }
    // Every box sits in the same menu box, with or without suggestions, so that all of them are built and sized alike.
    ExposedDropdownMenuBox(expanded = expanded && shown.isNotEmpty(), onExpandedChange = { expanded = it }, modifier = Modifier.weight(1f)) {
        OutlinedTextField(
            value = value, onValueChange = { onChange(it); expanded = true }, singleLine = true, shape = MaterialTheme.shapes.small,
            textStyle = style.copy(textAlign = if (numeric) TextAlign.End else TextAlign.Start),
            prefix = prefix?.let { { Text(it, style = style) } },
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { expanded = false; onNext() }),
            colors = if (doubt) doubtFieldColors() else OutlinedTextFieldDefaults.colors(),
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable).fillMaxWidth()
                .focusRequester(requester).testTag(tag).semantics { contentDescription = description },
        )
        ExposedDropdownMenu(expanded = expanded && shown.isNotEmpty(), onDismissRequest = { expanded = false }) {
            shown.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option, maxLines = 1) }, onClick = { expanded = false; onChange(option) },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

private val comparatorChoices = listOf("<" to "Valeur inférieure à…", ">" to "Valeur supérieure à…", "" to "Valeur exacte")
private val kindChoices = listOf(ResultKind.NUMBER to "Nombre", ResultKind.QUALITATIVE to "Positif / négatif", ResultKind.TEXT to "Texte")

/** ⋮ of a result: rename, comparator of a number, kind of value, interpretation of a non-number, removal. */
@Composable private fun ResultMenu(r: ResultInput, title: String, onRename: () -> Unit, onChange: (ResultInput) -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    var open by rememberDraft { mutableStateOf(false) }
    val checked: @Composable () -> Unit = { Icon(Icons.Outlined.Check, "Choisi") }
    Box(modifier) {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, "Options : $title") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Renommer") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { open = false; onRename() })
            if (r.kind == ResultKind.NUMBER) {
                HorizontalDivider()
                // « ≤ » and « ≥ » (imported, or typed) count as « inférieure » and « supérieure »: choosing them again keeps them.
                val current = r.comparator.take(1)
                comparatorChoices.forEach { (code, label) ->
                    DropdownMenuItem(text = { Text(label) }, trailingIcon = if (current == code) checked else null,
                        onClick = { open = false; if (current != code) onChange(r.copy(comparator = code)) })
                }
            }
            HorizontalDivider()
            kindChoices.forEach { (kind, label) ->
                DropdownMenuItem(text = { Text(label) }, trailingIcon = if (r.kind == kind) checked else null, onClick = {
                    open = false
                    // A number's flag comes from its range; a comparator only qualifies a number.
                    if (kind != r.kind) onChange(r.copy(kind = kind, comparator = if (kind == ResultKind.NUMBER) r.comparator else "", interpretation = if (kind == ResultKind.NUMBER) "" else r.interpretation))
                })
            }
            if (r.kind != ResultKind.NUMBER) {
                HorizontalDivider()
                Text("Interprétation", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                Vocabulary.interpretations.filter { it.code in setOf("", "N", "A") }.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, trailingIcon = if (r.interpretation == option.code) checked else null,
                        onClick = { open = false; onChange(r.copy(interpretation = option.code)) })
                }
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Supprimer") }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                colors = MenuDefaults.itemColors(textColor = MaterialTheme.colorScheme.error, leadingIconColor = MaterialTheme.colorScheme.error),
                onClick = { open = false; onRemove() })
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
                MiddleText(title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                supporting?.let { MiddleText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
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
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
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
    editing?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editing = null }) }
}

/**
 * Several names, one field each, with the directory's suggestions: the other medications of a prescription. [value] holds
 * one name per line; an empty field is kept while typing and dropped when saved.
 */
@Composable fun NamesField(label: String, value: String, onChange: (String) -> Unit, suggestions: List<String>, supporting: String? = null) {
    // Kept here so that an empty field stays while it is being filled.
    var names by rememberDraft { mutableStateOf(value.lines().filter { it.isNotBlank() }) }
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
