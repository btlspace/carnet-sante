package fr.carnetsante.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import fr.carnetsante.core.Category
import fr.carnetsante.core.Clinical
import fr.carnetsante.core.Hours
import fr.carnetsante.core.Profile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/**
 * Full-screen form or detail page, used instead of cramped alert dialogs for anything longer than two fields. A form closes
 * with a cross and rises into view; a page opened from a list ([back]) goes back with an arrow and slides in from the side
 * (mockup « Système », rules 6, 10 and 19).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun FullScreenDialog(
    title: String, onDismiss: () -> Unit, confirmLabel: String? = null, confirmEnabled: Boolean = true, onConfirm: () -> Unit = {},
    dismissible: Boolean = true, actions: @Composable RowScope.() -> Unit = {}, back: Boolean = false,
    // false when the content holds its own lazy list (given the remaining height with weight(1f)): it must not scroll twice.
    scroll: Boolean = true,
    // false for a page of options (an export): nothing typed is lost by leaving it, so it closes without asking.
    confirmLeave: Boolean = true,
    // true for a page that shows a secret (a share invitation): no screenshot, whatever the settings allow.
    secure: Boolean = false,
    // Above the confirm button: what remains to do before saving (rule 61, « Il reste 1 champ à vérifier : Ferritine »).
    footer: (@Composable () -> Unit)? = null,
    // true for a form that opens already filled with something not kept elsewhere (a document read, rule 61): it asks before
    // it is left, and a lock keeps it, even before a field is touched.
    startsChanged: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // A form (it has a confirm button) whose fields were changed asks before it is left: nothing typed is lost by a stray back.
    var dirty by rememberDraft { mutableStateOf(startsChanged) }
    var leaving by remember { mutableStateOf(false) }
    var confirmTick by remember { mutableIntStateOf(0) }
    // Always the latest [onConfirm]: a reference to a form's local function (« ::save ») is equal to the one of the composition
    // before, so a lambda remembered on it would keep calling the old one, with the values the form had then.
    val confirm = remember { arrayOf(onConfirm) }.also { it[0] = onConfirm }
    val leave: () -> Unit = { if (confirmLabel != null && dirty && confirmLeave) { leaving = true } else onDismiss() }
    // B1: a changed form is not lost under a reminder, a widget or a lock.
    CountChangedForm(confirmLabel != null && dirty && confirmLeave)
    val registry = androidx.compose.runtime.saveable.LocalSaveableStateRegistry.current
    Dialog(onDismissRequest = { if (dismissible) leave() }, properties = DialogProperties(
        securePolicy = if (secure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit, usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        KeepDraftsInWindow(registry) {
        KeyboardFirstBack { if (dismissible) leave() }
        if (leaving) AlertDialog(
            onDismissRequest = { leaving = false }, title = { Text("Abandonner la saisie ?") }, text = { Text("Ce que vous avez saisi ne sera pas enregistré.") },
            confirmButton = { TextButton(onClick = { leaving = false; onDismiss() }) { Text("Abandonner", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Continuer la saisie") } },
        )
        CompositionLocalProvider(LocalFormChanged provides { dirty = true }, LocalConfirmTick provides confirmTick) {
        // Shown at once to accessibility services; only the drawing eases in.
        val shown = remember { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(shown, enter = fadeIn(tween(180)) + if (back) slideInHorizontally(tween(240)) { it / 6 } else slideInVertically(tween(240)) { it / 10 }) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { MiddleText(title, maxLines = 1) },
                    navigationIcon = {
                        IconButton(onClick = leave, enabled = dismissible) {
                            if (back) Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") else Icon(Icons.Outlined.Close, "Fermer")
                        }
                    },
                    actions = { actions() },
                )
            },
            // Rule 10: « Enregistrer » at the bottom, the full width, always visible above the keyboard; nothing right of the title.
            bottomBar = {
                if (confirmLabel != null) Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 3.dp) {
                    val insets = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).imePadding()
                    val button: @Composable (Modifier) -> Unit = { placed ->
                        Button(onClick = { confirmTick++; confirm[0]() }, enabled = confirmEnabled,
                            modifier = placed.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp)) {
                            Text(confirmLabel, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    if (footer == null) button(insets)
                    else Column(insets) {
                        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) { footer() }
                        button(Modifier)
                    }
                }
            },
            // Rule 56: the « Annuler » bar of a deletion shows over the page on top.
            snackbarHost = { RemovalBar() },
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { padding ->
            // The keyboard is part of safeDrawing: the scrolling area ends above it, so the focused field can be scrolled into view.
            Column(
                Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
            )
        }
        }
        }
        }
    }
}

/** Called by a field or a control of a form (text, date, choice, check box, mood face) when the person changes it: the form then asks before being left (see [FullScreenDialog]). */
val LocalFormChanged = staticCompositionLocalOf<() -> Unit> { {} }
/** The 18th birthday of the profile shown when it is a person whose birth date is known: from that day, a form refuses a weight no adult has. */
val LocalAdultSince = compositionLocalOf<java.time.LocalDate?> { null }

/** The 18th birthday of [profileId], or null for an animal or without a full birth date. */
fun adultSince(snapshot: fr.carnetsante.core.Snapshot, profileId: String): java.time.LocalDate? =
    snapshot.profiles.find { it.id == profileId }?.takeIf { it.kind == fr.carnetsante.core.ProfileKind.HUMAN }?.let { Dates.parseDay(it.birthDate) }?.plusYears(18)
/** Whether the profile shown is an animal: a height of a few centimetres is then accepted. */
val LocalAnimalProfile = compositionLocalOf { false }

/** Whether [profileId] is an animal's profile. */
fun isAnimal(snapshot: fr.carnetsante.core.Snapshot, profileId: String): Boolean =
    snapshot.profiles.find { it.id == profileId }?.kind == fr.carnetsante.core.ProfileKind.ANIMAL
/** Counts the presses on a form's confirm button: an error message scrolls back into view at each press. */
val LocalConfirmTick = compositionLocalOf { 0 }

/**
 * Back while the keyboard is open only closes the keyboard: some devices hand that back press to the dialog too,
 * which then left the form. The press is also kept when it arrives just after the keyboard went away by itself.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun KeyboardFirstBack(onBack: () -> Unit) {
    val imeVisible = WindowInsets.isImeVisible
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // Plain holder written right after composition: the back press can come in the same frame as the keyboard leaving.
    val tracker = remember { KeyboardTracker() }
    SideEffect {
        if (tracker.wasVisible && !imeVisible) tracker.hiddenAt = SystemClock.uptimeMillis()
        tracker.wasVisible = imeVisible
    }
    BackHandler {
        if (imeVisible || SystemClock.uptimeMillis() - tracker.hiddenAt < KEYBOARD_BACK_GRACE_MS) { keyboard?.hide(); focus.clearFocus(force = true) }
        else onBack()
    }
}

private class KeyboardTracker { var wasVisible = false; var hiddenAt = Long.MIN_VALUE / 2 }

private const val KEYBOARD_BACK_GRACE_MS = 400L

@Composable fun Field(
    label: String, value: String, onChange: (String) -> Unit, lines: Int = 1, modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text, suffix: String? = null, supporting: String? = null,
    /** Outlined in the error colour (rule 48): its sentence goes under it with [FieldError]. */
    wrong: Boolean = false,
) {
    val changed = LocalFormChanged.current
    OutlinedTextField(
        value = value, onValueChange = { changed(); onChange(it) }, label = { Text(label) }, singleLine = lines == 1, minLines = lines, isError = wrong,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        suffix = suffix?.let { { Text(it) } }, supportingText = supporting?.let { { Text(it) } },
        shape = MaterialTheme.shapes.small, modifier = modifier.fillMaxWidth(),
    )
}

/**
 * A 0 to 10 slider that can stay unset ([value] blank). While unset it is dimmed and the first touch sets the value;
 * "Effacer" brings it back to unset, because "not filled in" is different from 0.
 */
@Composable fun ScaleField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val level = value.toIntOrNull()?.coerceIn(0, 10)
    val colors = MaterialTheme.colorScheme
    // A tap calls onValueChange then onValueChangeFinished in the same event, before [level] is recomposed: the flag says a value was given.
    var touched by rememberDraft { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (level == null) Text("Non renseigné", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            else Text("$level/10", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            if (level != null) IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Close, "Effacer $label") }
        }
        Slider(
            value = (level ?: 0).toFloat(), onValueChange = { touched = true; changed(); onChange(it.toInt().toString()) }, valueRange = 0f..10f, steps = 9,
            // A tap that lands on 0 while unset does not change the value: finishing the gesture still sets it.
            onValueChangeFinished = { if (!touched && level == null) onChange("0"); touched = false },
            colors = if (level == null) SliderDefaults.colors(
                thumbColor = colors.outline, activeTrackColor = colors.outlineVariant, inactiveTrackColor = colors.outlineVariant,
                activeTickColor = colors.outlineVariant, inactiveTickColor = colors.outlineVariant,
            ) else SliderDefaults.colors(),
            modifier = Modifier.semantics { contentDescription = if (level == null) "$label : non renseigné" else "$label : $level sur 10" },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ChoiceField(label: String, selected: String, options: List<Pair<String, String>>, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = options.find { it.first == selected }?.second ?: "Choisir", onValueChange = {}, readOnly = true, singleLine = true,
            label = { Text(label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            shape = MaterialTheme.shapes.small, modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) }, onClick = { expanded = false; changed(); onSelect(id) },
                    trailingIcon = if (id == selected) { { Icon(Icons.Outlined.Check, null) } } else null,
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

/**
 * Free text with a list of suggestions filtered as you type (accents and case ignored). Keeps wording consistent
 * (same analyte, same specialty) without forbidding anything outside the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun SuggestField(
    label: String, value: String, onChange: (String) -> Unit, suggestions: List<String>, modifier: Modifier = Modifier,
    supporting: String? = null, keyboard: KeyboardType = KeyboardType.Text, fieldModifier: Modifier = Modifier,
    /** Outlined in the error colour (rule 48): its sentence goes under it with [FieldError]. */
    wrong: Boolean = false, onNext: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    // The list opens under the field: the field is first brought well clear of the keyboard, or the list would have no room.
    val bringer = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var fieldSize by remember { mutableStateOf(IntSize.Zero) }
    val room = with(LocalDensity.current) { 168.dp.toPx() }
    val typed = fr.carnetsante.core.Vocabulary.key(value)
    val shown = remember(typed, suggestions) {
        if (typed.isEmpty() || suggestions.any { fr.carnetsante.core.Vocabulary.key(it) == typed }) suggestions
        else suggestions.filter { fr.carnetsante.core.Vocabulary.key(it).contains(typed) }
    }
    ExposedDropdownMenuBox(expanded = expanded && shown.isNotEmpty(), onExpandedChange = { expanded = it }, modifier = modifier.bringIntoViewRequester(bringer).onSizeChanged { fieldSize = it }) {
        OutlinedTextField(
            value = value, onValueChange = { changed(); onChange(it); expanded = true }, singleLine = true, label = { Text(label) }, isError = wrong,
            // No arrow when there is nothing to offer: it would open nothing.
            trailingIcon = if (suggestions.isEmpty()) null else { { ExposedDropdownMenuDefaults.TrailingIcon(expanded && shown.isNotEmpty()) } },
            // [onNext] turns the keyboard's action into « Suivant »: a field inside a chain of fields (the results editor).
            keyboardOptions = if (onNext != null) KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next) else KeyboardOptions(keyboardType = keyboard),
            keyboardActions = if (onNext != null) KeyboardActions(onNext = { expanded = false; onNext() }) else KeyboardActions.Default,
            supportingText = supporting?.let { { Text(it) } },
            shape = MaterialTheme.shapes.small, modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable).fillMaxWidth().then(fieldModifier)
                .onFocusChanged { if (it.isFocused && suggestions.isNotEmpty()) scope.launch { delay(350); bringer.bringIntoView(Rect(0f, 0f, fieldSize.width.toFloat(), fieldSize.height + room)) } },
        )
        ExposedDropdownMenu(expanded = expanded && shown.isNotEmpty(), onDismissRequest = { expanded = false }) {
            shown.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) }, onClick = { expanded = false; changed(); onChange(option) },
                    trailingIcon = if (option == value) { { Icon(Icons.Outlined.Check, null) } } else null,
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

/** A read-only field that opens a field-specific picker; the text field itself does not report clicks. */
@Composable internal fun PickerField(
    label: String, text: String, placeholder: String, icon: ImageVector, onOpen: () -> Unit, modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null, supporting: String? = null, wrong: Boolean = false,
) {
    Box(modifier) {
        OutlinedTextField(
            value = text, onValueChange = {}, readOnly = true, singleLine = true, label = { Text(label) }, isError = wrong,
            placeholder = { Text(placeholder) }, leadingIcon = { Icon(icon, null) },
            trailingIcon = onClear?.let { clear -> { IconButton(onClick = clear) { Icon(Icons.Outlined.Close, "Effacer : $label") } } },
            supportingText = supporting?.let { { Text(it) } }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth(),
        )
        Box(
            Modifier.matchParentSize().padding(top = 8.dp, end = if (onClear != null) 48.dp else 0.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .semantics { contentDescription = "$label : ${text.ifEmpty { placeholder }}" }
                .clickable(role = Role.Button, onClickLabel = "Modifier", onClick = onOpen),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private object PastOrToday : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= Dates.toPickerMillis(LocalDate.now())
    override fun isSelectableYear(year: Int) = year <= LocalDate.now().year
}

/** Calendar picker. Year selection is one tap away from the header, which suits birth dates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun DateField(
    label: String, value: LocalDate?, onChange: (LocalDate?) -> Unit, modifier: Modifier = Modifier,
    allowClear: Boolean = false, pastOnly: Boolean = true, supporting: String? = null, placeholder: String = "Choisir une date", short: Boolean = false,
    /** Outlined in the error colour (rule 48): its sentence goes under it with [FieldError]. */
    wrong: Boolean = false,
) {
    var open by rememberDraft { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    PickerField(
        label, value?.let { Dates.display(it.toString(), short) }.orEmpty(), placeholder, Icons.Outlined.CalendarMonth, { open = true }, modifier,
        onClear = if (allowClear && value != null) { { changed(); onChange(null) } } else null, supporting = supporting, wrong = wrong,
    )
    if (open) {
        val now = LocalDate.now().year
        val years = minOf(1900, value?.year ?: now)..maxOf(now + if (pastOnly) 0 else 25, value?.year ?: now) // an adult dTP booster comes 20 years later
        val state = rememberDatePickerState(
            initialSelectedDateMillis = value?.let(Dates::toPickerMillis), yearRange = years,
            selectableDates = if (pastOnly) PastOrToday else DatePickerDefaults.AllDates,
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = { state.selectedDateMillis?.let { changed(); onChange(Dates.fromPickerMillis(it)) }; open = false }, enabled = state.selectedDateMillis != null) { Text("Valider") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Annuler") } },
        ) {
            DatePicker(state = state, title = { Text(label, Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) })
        }
    }
}

@Composable fun TimeField(label: String, value: LocalTime, onChange: (LocalTime) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberDraft { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    PickerField(label, Dates.time(value), "--:--", Icons.Outlined.Schedule, { open = true }, modifier)
    if (open) TimePickerDialog(label, value, { open = false }) { changed(); onChange(it); open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TimePickerDialog(title: String, initial: LocalTime, onDismiss: () -> Unit, dismissLabel: String = "Annuler", onConfirm: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state = state) } },
        confirmButton = { TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) { Text("Valider") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

/**
 * Times of day of an intake, stored as "08:00,20:00" (sorted, no duplicate, at most 8): one removable chip per time and
 * an "Ajouter une heure" action that opens the same time picker as [TimeField].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun TimesField(label: String, value: String, onChange: (String) -> Unit, supporting: String? = null) {
    val times = value.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    var adding by rememberDraft { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            times.forEach { t ->
                InputChip(
                    selected = false, onClick = { changed(); onChange((times - t).joinToString(",")) }, label = { Text(Hours.text(t)) },
                    trailingIcon = { Icon(Icons.Outlined.Close, null, Modifier.size(18.dp)) },
                    modifier = Modifier.semantics { contentDescription = "Retirer ${Hours.text(t)}" },
                )
            }
            if (times.size < Clinical.MAX_TIMES) AssistChip(onClick = { adding = true }, label = { Text("Ajouter une heure") }, leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)) })
        }
        supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (adding) TimePickerDialog(label, LocalTime.of(8, 0), { adding = false }) { picked ->
        changed(); onChange((times + picked.withSecond(0).withNano(0).toString()).distinct().sorted().joinToString(",")); adding = false
    }
}

/** Whole row toggles the checkbox: a 48 dp target instead of the box alone. */
@Composable fun CheckRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, supporting: String? = null) {
    val changed = LocalFormChanged.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { changed(); onChange(it) }).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable fun RadioRow(text: String, selected: Boolean, onSelect: () -> Unit, supporting: String? = null) {
    val changed = LocalFormChanged.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
            .selectable(selected = selected, role = Role.RadioButton, onClick = { if (!selected) changed(); onSelect() }).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable fun CategoryBadge(category: Category, size: Dp = 40.dp) = IconBadge(category.icon, category.tone(), size)

fun initials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

@Composable fun ProfileAvatar(name: String, size: Dp = 40.dp, container: Color = MaterialTheme.colorScheme.primaryContainer, content: Color = MaterialTheme.colorScheme.onPrimaryContainer, icon: String = "") {
    Box(Modifier.size(size).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        // An emoji chosen for the profile, drawn at about half the circle; the initials otherwise.
        if (icon.isNotBlank()) Text(icon, fontSize = (size.value * 0.52f).sp, lineHeight = (size.value * 0.6f).sp, modifier = Modifier.clearAndSetSemantics { })
        else Text(initials(name), color = content, style = if (size >= 56.dp) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}
/** The avatar of [profile]: an animal's line icon, or the initials (rule 9). */
@Composable fun ProfileAvatar(profile: Profile, size: Dp = 40.dp) = ProfileBadge(profile, size)

/** Titled group of settings or details. */
@Composable fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel(title)
        CarnetCard(content = content)
    }
}

@Composable fun ActionItem(icon: ImageVector, title: String, supporting: String? = null, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    val base = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val color = if (enabled) base else base.copy(alpha = 0.38f)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant.let { if (enabled) it else it.copy(alpha = 0.38f) }
    ListItem(
        headlineContent = { Text(title, color = color) },
        supportingContent = supporting?.let { { Text(it, color = secondary) } },
        leadingContent = { Icon(icon, null, tint = if (destructive || !enabled) color else MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}

/** A short message on a tinted panel; [actionLabel] adds the one action that resolves it ("Autoriser"), inside the panel. */
@Composable fun Notice(text: String, error: Boolean = false, icon: ImageVector = if (error) Icons.Outlined.ErrorOutline else Icons.Outlined.Info, actionLabel: String? = null, onAction: () -> Unit = {}) {
    val container = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val content = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    // An error is scrolled into view when it appears and at each new press on « Enregistrer »: the button never seems dead.
    val bringer = remember { BringIntoViewRequester() }
    val tick = LocalConfirmTick.current
    if (error) LaunchedEffect(text, tick) { withFrameNanos { }; bringer.bringIntoView() }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(bringer).then(if (error) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = if (actionLabel == null) 12.dp else 0.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(icon, null, Modifier.size(20.dp))
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
            if (actionLabel != null) TextButton(onClick = onAction, modifier = Modifier.align(Alignment.End)) { Text(actionLabel) }
        }
    }
}

@Composable fun EmptyState(title: String, text: String, icon: ImageVector = Icons.Outlined.Spa, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        action()
    }
}

@Composable fun Confirm(title: String, text: String, onDismiss: () -> Unit, confirmLabel: String = "Confirmer", destructive: Boolean = false, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable fun SecretField(secret: String, onChange: (String) -> Unit, label: String = "Phrase secrète") {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = secret, onValueChange = onChange, label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (visible) "Masquer" else "Afficher")
            }
        },
    )
}

/**
 * Header of a screen opened from a list, with a back arrow.
 * Must not be called inside a `Dialog` or bottom sheet opened from the shell: it would register in the bar behind it.
 */
@Composable fun SubHeader(title: String, onBack: () -> Unit, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    // Inside the shell, the page shows in the shell's one top bar; elsewhere (a test, a preview) it draws itself here.
    if (rememberBarPage(TitledPage(title, subtitle, onBack, actions))) return
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            MiddleText(title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            subtitle?.let { MiddleText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        }
        actions()
    }
}

/**
 * The lower part of the green band of a tab (rule 43): the first item of the tab's list, under the bar of the same
 * green, so the two read as one band with a round bottom that scrolls away with the title. It spreads over the list's
 * side padding ([bleed]) and its top padding ([top]). Text in it is white, secondary text [tabBandMuted].
 */
@Composable fun TabBand(bleed: Dp, top: Dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.layout { measurable, constraints ->
            val side = bleed.roundToPx(); val up = top.roundToPx()
            val width = constraints.maxWidth + side * 2
            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, (placeable.height - up).coerceAtLeast(0)) { placeable.place(-side, -up) }
        }.background(tabBandColor(), RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).padding(start = bleed + 4.dp, end = bleed, top = top + 4.dp, bottom = 20.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White, LocalOnBand provides true) { content() }
    }
}

@Composable fun ScreenTitle(title: String, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = mutedInk()) }
        }
        actions()
    }
}

/** A tappable row card: icon badge, title, supporting text, optional trailing content, chevron. */
@Composable fun NavCard(title: String, supporting: String, onClick: () -> Unit, leading: @Composable () -> Unit, trailing: @Composable (() -> Unit)? = null) {
    CarnetCard(onClick = onClick) {
        ListRow(title, supporting = supporting, chevron = true, leading = leading, trailing = if (trailing != null) { { trailing() } } else null, modifier = Modifier.padding(vertical = 4.dp))
    }
}

/** The badge of a category, of a measure or of an action (rule 43): a full disc in the vivid tone under a light glyph, never running text. */
@Composable fun IconBadge(icon: ImageVector, tone: Tone, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(tone.vivid), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = tone.onVivid)
    }
}

/**
 * The badge of what is still to do (rule 44, an appointment to book): an empty disc with a dashed outline and its glyph
 * in [color], never the full disc of what is done.
 */
@Composable fun DashedBadge(icon: ImageVector, color: Color, size: Dp = 40.dp) {
    Box(Modifier.size(size).background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape).drawBehind {
        val stroke = 2.dp.toPx()
        drawCircle(color, radius = (this.size.minDimension - stroke) / 2, style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
    }, contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.5f), tint = color)
    }
}

/** The one « Ajouter » button of a tab (Suivi, Carnet): bottom right, above the content; a list under it keeps 96 dp of bottom padding. */
@Composable fun AddFab(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    ExtendedFloatingActionButton(
        onClick = { if (enabled) onClick() }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Ajouter") },
        containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        // The label is stated on the button itself: some versions of the component leave it out of the accessibility tree.
        modifier = modifier.padding(16.dp).semantics { contentDescription = "Ajouter" },
    )
}
