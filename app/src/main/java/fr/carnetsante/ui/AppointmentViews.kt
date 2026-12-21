package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.core.Appointments
import fr.carnetsante.core.Category
import fr.carnetsante.core.Entry
import fr.carnetsante.core.PrepItem
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val weekday = DateTimeFormatter.ofPattern("EEE", Locale.FRENCH)
private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
private val weekdayDayMonth = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)

/** « 8 déc. à 10:30 · dans 6 jours », « 4 janv. · demain »: when the appointment is, as Accueil reads it. */
fun appointmentWhen(entry: Entry, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
    if (Appointments.day(entry.date, zone) == null) return Dates.display(entry.date, short = true)
    return "${appointmentDay(entry, zone)} · ${Appointments.inDays(Appointments.daysUntil(entry, today, zone))}"
}

/** « 8 déc. à 10:30 », « 4 janv. »; with [weekday], « Mar. 8 déc. à 10:30 » (the line of the Historique, rule 49). */
fun appointmentDay(entry: Entry, zone: ZoneId = ZoneId.systemDefault(), weekday: Boolean = false): String {
    val day = Appointments.day(entry.date, zone) ?: return Dates.display(entry.date, short = true)
    val time = Appointments.time(entry.date, zone)?.let { " à ${Dates.time(it)}" }.orEmpty()
    val text = if (weekday) day.format(weekdayDayMonth).replaceFirstChar { it.titlecase(Locale.FRENCH) } else day.format(dayMonth)
    return text + time
}

/** « 2 points à préparer sur 3 », « Tout est prêt », or nothing when the list is empty. */
fun prepSummary(items: List<PrepItem>): String? {
    if (items.isEmpty()) return null
    val left = items.count { !it.done }
    return when {
        left == 0 -> "Tout est prêt"
        left == 1 -> "1 point à préparer sur ${items.size}"
        else -> "$left points à préparer sur ${items.size}"
    }
}

/**
 * The date tile of an appointment (mockup « Accueil », « À venir », and the lists of rule 49): the short weekday in capitals
 * (12 / 700) over the day (20 / 700), in the consultation's tone, 48 × 56 with 12 dp corners.
 */
@Composable fun AppointmentDateTile(entry: Entry, zone: ZoneId = ZoneId.systemDefault()) {
    val tone = Category.CONSULTATION.tone()
    val day = Appointments.day(entry.date, zone)
    Surface(Modifier.size(width = 48.dp, height = 56.dp).clearAndSetSemantics { }, shape = RoundedCornerShape(12.dp), color = tone.container, contentColor = tone.content) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(day?.format(weekday)?.uppercase(Locale.FRENCH).orEmpty(), style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 14.sp, letterSpacing = 0.5.sp), fontWeight = FontWeight.Bold)
            Text(day?.dayOfMonth?.toString() ?: "—", style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 24.sp), fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * The tile of an appointment to book (mockup « Accueil », rules 22 and 44): an empty tile with a dashed outline around a
 * phone, in the vivid amber of consultations, never the full tile of a booked one; in the error colour once its deadline has passed.
 */
@Composable fun ToBookTile(late: Boolean) {
    val color = if (late) MaterialTheme.colorScheme.error else Category.CONSULTATION.tone().line
    Box(Modifier.size(width = 48.dp, height = 56.dp).clearAndSetSemantics { }.background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(12.dp)).drawBehind {
        val stroke = 2.dp.toPx()
        drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
            size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke), cornerRadius = CornerRadius(12.dp.toPx()),
            style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
    }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Call, null, tint = color, modifier = Modifier.size(22.dp)) }
}

/**
 * One appointment of « À venir »: its tile, « Endocrinologie · Dr Martin », when it is (or « À prendre avant fin janvier »),
 * and what is left to prepare. [note] is a last line saying what it belongs to (« Suivi de grossesse », rule 38).
 */
@Composable fun AppointmentRow(entry: Entry, today: LocalDate, note: String? = null, onClick: () -> Unit) {
    val title = listOf(entry.title, entry.practitioner).filter { it.isNotBlank() }.distinctBy { it.lowercase() }.joinToString(" · ")
    val prep = prepSummary(Appointments.items(entry))
    val toBook = Appointments.toBook(entry)
    val whenText = if (toBook) Appointments.deadlineText(Appointments.deadline(entry), today) else appointmentWhen(entry, today)
    ListRow(title, supporting = listOfNotNull(whenText, prep, note).joinToString("\n"), onClick = onClick,
        leading = { if (toBook) ToBookTile(Appointments.overdue(entry, today)) else AppointmentDateTile(entry) })
}

/**
 * « À préparer · 1 sur 3 » on an appointment's page (mockup « Rendez-vous à venir »): one checkbox per point, done points
 * struck through (a record to bring opens with [onOpen]), « Ajouter une question » and, with [onBring], « Apporter un élément
 * du carnet ». [onChange] saves the whole list; an imported consultation
 * ([editable] false) shows its list read only.
 */
@Composable fun PrepSection(items: List<PrepItem>, editable: Boolean, enabled: Boolean, onOpen: (String) -> Unit = {}, onBring: (() -> Unit)? = null,
    onChange: (List<PrepItem>) -> Unit) {
    var adding by rememberDraft { mutableStateOf(false) }
    val done = items.count { it.done }
    Section(if (items.isEmpty()) "À préparer" else "À préparer · $done sur ${items.size}") {
        items.forEachIndexed { index, item ->
            if (index > 0) RowDivider()
            val tick = { checked: Boolean -> onChange(items.mapIndexed { i, it -> if (i == index) it.copy(done = checked) else it }) }
            // A record to bring opens from its point; its box still ticks it.
            val ref = item.ref
            if (ref != null) ListRow(item.text, supporting = "Toucher pour l'ouvrir", strong = false, chevron = false, onClick = { onOpen(ref) },
                leading = { Checkbox(item.done, tick, enabled = editable && enabled) })
            else CheckRow(item.text, item.done, tick, enabled = editable && enabled)
        }
        if (items.isEmpty()) Text("Notez les questions à poser et les documents à apporter.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        if (editable) { RowDivider(); ActionItem(Icons.Outlined.Add, "Ajouter une question", enabled = enabled) { adding = true } }
        if (editable && onBring != null) { RowDivider(); ActionItem(Icons.Outlined.Link, "Apporter un élément du carnet", enabled = enabled) { onBring() } }
    }
    if (adding) PrepPointDialog(onDismiss = { adding = false }) { text -> onChange(items + PrepItem(text)); adding = false }
}

/** A small dialog to write one point to prepare. */
@Composable private fun PrepPointDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by rememberDraft { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("À préparer") }, text = {
        OutlinedTextField(text, { text = it }, label = { Text("Question ou document") }, placeholder = { Text("Demander si la dose doit changer") },
            singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onAdd(text.trim()) }), shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth())
    }, confirmButton = { TextButton(onClick = { onAdd(text.trim()) }, enabled = text.isNotBlank()) { Text("Ajouter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}

/**
 * « À emporter, suggéré par le carnet »: records the carnet suggests bringing (linked to the appointment, or the latest of
 * the same practitioner), each with « Ajouter », which adds « Apporter : … » to the list. Absent when there is none left.
 */
@Composable fun BringSuggestions(suggestions: List<Pair<Entry, String>>, enabled: Boolean, onAdd: (Entry, String) -> Unit) {
    if (suggestions.isEmpty()) return
    Section("À emporter, suggéré par le carnet") {
        suggestions.forEachIndexed { index, (record, point) ->
            if (index > 0) RowDivider()
            ListRow(record.title, supporting = Dates.display(record.date, short = true), leading = { CategoryBadge(record.category, 36.dp) },
                trailing = { OutlinedButton(onClick = { onAdd(record, point) }, enabled = enabled) { Text("Ajouter") } })
        }
    }
}

/**
 * « Ajouter à l'agenda » (mockup « Ajouter un rendez-vous à l'agenda »): what the event will hold, a switch to add the reason
 * and the list (off: a calendar is often synchronised online), then « Ouvrir l'agenda », which opens the phone's calendar
 * app on the event to save there. [address] comes from the practitioner's card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CalendarSheet(entry: Entry, address: String, onDismiss: () -> Unit, onNoCalendar: () -> Unit) {
    val context = LocalContext.current
    var withDetails by rememberDraft { mutableStateOf(false) }
    val event = remember(entry, address, withDetails) { AppointmentCalendar.event(entry, address, withDetails) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Ajouter à l'agenda", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp))
            Text("L'agenda du téléphone s'ouvre avec ces informations ; vous validez l'événement dans l'agenda.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            if (event != null) {
                FactRow("Titre", event.title)
                FactRow("Quand", calendarWhen(entry))
                if (event.location.isNotEmpty()) FactRow("Lieu", event.location)
            }
            RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Ajouter le motif et la liste à préparer", style = MaterialTheme.typography.titleSmall)
                    Text("Votre agenda peut être synchronisé en ligne : laissez désactivé pour n'y mettre aucune donnée de santé.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(withDetails, { withDetails = it })
            }
            Button(onClick = { if (event != null && !AppointmentCalendar.open(context, event)) onNoCalendar(); onDismiss() }, enabled = event != null,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 52.dp)) { Text("Ouvrir l'agenda") }
        }
    }
}

/** « Mar. 8 déc., 10:30 à 11:00 », or the day alone (« toute la journée ») without a time. */
private fun calendarWhen(entry: Entry, zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Appointments.day(entry.date, zone) ?: return Dates.display(entry.date)
    val text = day.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)).replaceFirstChar { it.titlecase(Locale.FRENCH) }
    val time = Appointments.time(entry.date, zone) ?: return "$text, toute la journée"
    return "$text, ${Dates.time(time)} à ${Dates.time(time.plusMinutes(AppointmentCalendar.MINUTES))}"
}

/**
 * The actions of an appointment to book (mockup « Rendez-vous à prendre »): its practitioner's booking page or site and
 * phone, from their card, then « C'est pris : indiquer la date » ([onBooked]), which opens the form on « Pris ».
 */
@Composable fun ToBookActions(website: String, phone: String, enabled: Boolean, onBooked: () -> Unit) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (website.isNotBlank() || phone.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (website.isNotBlank()) OutlinedButton(onClick = { openOrSay(context, uri, website, "Aucun navigateur pour ouvrir ce lien.") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.EventAvailable, null); Spacer(Modifier.width(8.dp)); Text(fr.carnetsante.core.Directory.siteName(website), maxLines = 1)
            }
            if (phone.isNotBlank()) OutlinedButton(onClick = { openOrSay(context, uri, "tel:" + phone.filter { it.isDigit() || it == '+' }, "Aucune application de téléphone sur cet appareil.") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.Call, null); Spacer(Modifier.width(8.dp)); Text("Appeler", maxLines = 1)
            }
        }
        Button(onClick = onBooked, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("C'est pris : indiquer la date") }
    }
}

/** The primary action of an appointment's band: « Ajouter à l'agenda ». */
@Composable fun CalendarButton(enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Icon(Icons.Outlined.EventAvailable, null); Spacer(Modifier.width(8.dp)); Text("Ajouter à l'agenda")
    }
}

/** An optional time: « Ajouter l'heure » until one is chosen, then the time with a button to remove it. */
@Composable fun OptionalTimeField(label: String, value: LocalTime?, onChange: (LocalTime?) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberDraft { mutableStateOf(false) }
    PickerField(label, value?.let(Dates::time).orEmpty(), "--:--", Icons.Outlined.Schedule, { open = true }, modifier,
        onClear = if (value != null) { { onChange(null) } } else null)
    if (open) TimePickerDialog(label, value ?: LocalTime.of(9, 0), { open = false }) { onChange(it); open = false }
}

/**
 * The « À préparer » list of an appointment's form (mockup « Saisie d'un rendez-vous »): one row per point with a button to
 * remove it, then a field to write a new one ([draft], which the form also saves when it is left unadded). Done marks are
 * kept; they are ticked on the appointment's page.
 */
@Composable fun PrepEditor(items: List<PrepItem>, draft: String, onDraft: (String) -> Unit, onBring: (() -> Unit)? = null, onChange: (List<PrepItem>) -> Unit) {
    fun add() { if (draft.isNotBlank()) { onChange(items + PrepItem(draft.trim())); onDraft("") } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("À préparer", style = MaterialTheme.typography.labelLarge)
        CarnetCard {
            items.forEachIndexed { index, item ->
                if (index > 0) RowDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(item.text, style = MaterialTheme.typography.bodyLarge, textDecoration = if (item.done) TextDecoration.LineThrough else null)
                        if (item.ref != null) Text("Lié au rendez-vous", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onChange(items.filterIndexed { i, _ -> i != index }) }) { Icon(Icons.Outlined.Close, "Retirer : ${item.text}") }
                }
            }
            if (items.isNotEmpty()) RowDivider()
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(draft, onDraft, placeholder = { Text("Une question, un document à apporter…") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
                    colors = TextFieldDefaults.colors(focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.weight(1f))
                IconButton(onClick = ::add, enabled = draft.isNotBlank()) { Icon(Icons.Outlined.Add, "Ajouter ce point") }
            }
            if (onBring != null) { RowDivider(); ActionItem(Icons.Outlined.Link, "Apporter un élément du carnet", onClick = onBring) }
        }
        Text(if (onBring != null) "Un élément du carnet ajouté ici est lié au rendez-vous : il s'ouvre depuis sa page, et le rendez-vous apparaît dans ses éléments liés."
            else "Cochez chaque point le jour venu, depuis la page du rendez-vous.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Opens [link] in another application, or says [missing] in a toast: a full-screen page hides the snackbar, and a silent button looks broken. */
fun openOrSay(context: android.content.Context, uri: androidx.compose.ui.platform.UriHandler, link: String, missing: String) {
    if (runCatching { uri.openUri(link) }.isFailure) android.widget.Toast.makeText(context, missing, android.widget.Toast.LENGTH_LONG).show()
}

/* ---- Rule 49, « Passé et à venir »: what is to come never mixes with what has happened. ---- */

/**
 * The time now, to the minute, as a state: a screen left open moves an appointment into the past once its time has gone by,
 * and the day after midnight (rule 49). It is read again on every minute and each time the app comes back to the front: a
 * wait is not counted while the phone sleeps, so one long wait until midnight could leave a screen on yesterday for hours.
 */
@Composable fun rememberNow(zone: ZoneId = ZoneId.systemDefault()): java.time.ZonedDateTime {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val now by produceState(Clocks.minute(java.time.ZonedDateTime.now(zone)), zone, owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) value = Clocks.minute(java.time.ZonedDateTime.now(zone))
        }
        owner.lifecycle.addObserver(observer)
        try {
            while (true) {
                kotlinx.coroutines.delay(Clocks.untilNextMinute(java.time.ZonedDateTime.now(zone)))
                value = Clocks.minute(java.time.ZonedDateTime.now(zone))
            }
        } finally { owner.lifecycle.removeObserver(observer) }
    }
    return now
}

/** Today, from [rememberNow]: it changes at midnight, and as soon as the app comes back to the front on a new day. */
@Composable fun rememberToday(zone: ZoneId = ZoneId.systemDefault()): LocalDate = rememberNow(zone).toLocalDate()

/** The clock arithmetic of [rememberNow], apart so that it can be tested. */
internal object Clocks {
    /** [t] without its seconds: the state changes once a minute, not on every reading. */
    fun minute(t: java.time.ZonedDateTime): java.time.ZonedDateTime = t.truncatedTo(java.time.temporal.ChronoUnit.MINUTES)

    /** Milliseconds from [t] to just after the next minute starts (a few ms late rather than early); never more than a minute. */
    fun untilNextMinute(t: java.time.ZonedDateTime): Long =
        java.time.Duration.between(t, minute(t).plusMinutes(1)).toMillis().coerceIn(0L, 60_000L) + 50L
}

/** The outline of a card of what is to come: the consultation's tint, a fifth of the way to its vivid tone (#F0C48E in light). */
@Composable fun upcomingOutline(): androidx.compose.ui.graphics.Color = Category.CONSULTATION.tone().let { androidx.compose.ui.graphics.lerp(it.container, it.vivid, 0.2f) }

/** The dashed rail between appointments in the Historique: halfway between tint and vivid tone (#E0A458 in light). */
@Composable fun upcomingRail(): androidx.compose.ui.graphics.Color = Category.CONSULTATION.tone().let { androidx.compose.ui.graphics.lerp(it.container, it.vivid, 0.5f) }

/**
 * The tag of an appointment (rule 49): « Dans 6 jours » on the tint with a clock; for one to book, its deadline in a dashed
 * outline (rule 44), in the error colour once late.
 */
@Composable fun SoonTag(text: String, dashed: Boolean, late: Boolean = false, modifier: Modifier = Modifier) {
    val tone = Category.CONSULTATION.tone()
    val style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
    if (!dashed) Surface(modifier.height(24.dp), shape = RoundedCornerShape(12.dp), color = tone.container, contentColor = tone.content) {
        Row(Modifier.padding(start = 6.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Outlined.Schedule, null, Modifier.size(13.dp)); Text(text, style = style, maxLines = 1)
        }
    } else {
        val line = if (late) MaterialTheme.colorScheme.error else tone.line
        Box(modifier.height(24.dp).background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(12.dp)).drawBehind {
            val stroke = 1.5.dp.toPx()
            drawRoundRect(line, topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2), size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(12.dp.toPx()), style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
        }.padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
            Text(text, style = style, maxLines = 1, color = if (late) MaterialTheme.colorScheme.error else tone.content)
        }
    }
}

/** The tag of [entry] on [today], or none (an appointment to book without a deadline). */
@Composable fun SoonTagOf(entry: Entry, today: LocalDate, modifier: Modifier = Modifier) {
    val toBook = Appointments.toBook(entry)
    Appointments.soonTag(entry, today, ZoneId.systemDefault())?.let { SoonTag(it, dashed = toBook, late = Appointments.overdue(entry, today), modifier) }
}

/**
 * One appointment in a dated list (mockup « Liste d'une rubrique », rule 49): the date tile of Accueil (or the dashed tile of
 * one to book), its title, « Dr Martin · 8 déc. à 10:30 », the tag « Dans 6 jours », a chevron. It opens the appointment's page.
 */
@Composable fun UpcomingRow(entry: Entry, today: LocalDate, overline: String? = null, onClick: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val toBook = Appointments.toBook(entry)
    val who = entry.practitioner.trim().takeIf { it.isNotEmpty() && !it.equals(entry.title.trim(), ignoreCase = true) }
    // « à prendre » stays written even with a deadline tag: the dashed tile is silent for TalkBack (rule 44, states in words).
    val supporting = listOfNotNull(who, if (toBook) "à prendre" else appointmentDay(entry, zone)).joinToString(" · ")
    Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (toBook) ToBookTile(Appointments.overdue(entry, today)) else AppointmentDateTile(entry, zone)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            overline?.let { MiddleText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
            MiddleText(entry.title.ifBlank { "Rendez-vous" }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            if (supporting.isNotEmpty()) MiddleText(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            SoonTagOf(entry, today, Modifier.padding(top = 4.dp))
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The group « À venir » pinned on top of a dated list (rule 49): one card outlined in amber, its band « À venir · N » on the
 * consultation's tint with a calendar and a clock, then one [UpcomingRow] per appointment, soonest first.
 */
@Composable fun UpcomingGroup(entries: List<Entry>, today: LocalDate, modifier: Modifier = Modifier, overline: (Entry) -> String? = { null }, onOpen: (Entry) -> Unit) {
    val tone = Category.CONSULTATION.tone()
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, upcomingOutline())) {
        Column {
            Row(Modifier.fillMaxWidth().height(44.dp).background(tone.container).padding(horizontal = 16.dp).semantics { heading() },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(FormGlyphs.CalendarClock, null, Modifier.size(20.dp), tint = tone.content)
                Text("${fr.carnetsante.core.DateRail.UPCOMING} · ${entries.size}", color = tone.content,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp))
            }
            entries.forEachIndexed { index, e ->
                if (index > 0) RowDivider()
                UpcomingRow(e, today, overline(e)) { onOpen(e) }
            }
        }
    }
}

/** A heading of the Historique with a hairline to its right (mockup « Historique », rule 49): « À venir · 3 » in amber, the years. */
@Composable fun RuledLabel(text: String, color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        SectionLabel(text, color = color)
        Box(Modifier.weight(1f).padding(top = 12.dp, start = 8.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
    }
}

/**
 * An appointment in the Historique (mockup « Historique », rule 49): a tinted disc with a calendar (a dashed one with a phone
 * when to book) on a dashed rail, then a card outlined in amber: « Mar. 8 déc. à 10:30 · Rendez-vous » (« Rendez-vous à
 * prendre »), its title, « Dr Martin · 2 points à préparer sur 3 » and its tag. The card opens the appointment's page.
 */
@Composable fun UpcomingTimelineBlock(entry: Entry, today: LocalDate, first: Boolean, last: Boolean, gap: androidx.compose.ui.unit.Dp, onOpen: () -> Unit) {
    val tone = Category.CONSULTATION.tone()
    val rail = upcomingRail()
    val toBook = Appointments.toBook(entry)
    fun androidx.compose.ui.graphics.drawscope.DrawScope.dashed(top: Float, bottom: Float) {
        if (bottom > top) drawLine(rail, androidx.compose.ui.geometry.Offset(size.width / 2, top), androidx.compose.ui.geometry.Offset(size.width / 2, bottom), strokeWidth = 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(40.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            // As the past blocks: the rail reaches up through the list's gap to the block above, and down to the next one.
            if (!first) Box(Modifier.offset(y = -gap).width(40.dp).height(gap + 12.dp).drawBehind { dashed(0f, size.height) })
            if (!last) Box(Modifier.padding(top = 30.dp).width(40.dp).fillMaxHeight().drawBehind { dashed(0f, size.height) })
            Box(Modifier.padding(top = 10.dp)) {
                if (toBook) DashedBadge(FormGlyphs.Phone, if (Appointments.overdue(entry, today)) MaterialTheme.colorScheme.error else tone.line)
                else Box(Modifier.size(40.dp).background(tone.container, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                    Icon(FormGlyphs.CalendarClock, null, Modifier.size(20.dp), tint = tone.content)
                }
            }
        }
        Surface(onClick = onOpen, modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = androidx.compose.foundation.BorderStroke(1.dp, upcomingOutline())) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MiddleText(if (toBook) "Rendez-vous à prendre" else "${appointmentDay(entry, weekday = true)} · Rendez-vous", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                MiddleText(entry.title.ifBlank { "Rendez-vous" }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                val detail = listOfNotNull(entry.practitioner.trim().takeIf { it.isNotEmpty() }, prepSummary(Appointments.items(entry))).joinToString(" · ")
                if (detail.isNotEmpty()) MiddleText(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                SoonTagOf(entry, today, Modifier.padding(top = 4.dp))
            }
        }
    }
}
