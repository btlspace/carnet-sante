package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.QuestionMark
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** "08:03": local time of an intake or a dose, or empty. */
private fun timeOf(value: String): String = Dates.localDateTime(value)?.toLocalTime()?.let(Dates::time).orEmpty()

/** Now as an ISO date-time with offset, to the minute, for an answer given in the app. */
internal fun nowDateTime(): String = Dates.dateTime(LocalDate.now(), LocalTime.now())

/** The word of a dose state, with its tone and icon (rule 44): taken is green with a check, skipped grey with a cross, never the same pair. */
@Composable private fun DoseTag(dose: Dose, state: DoseState) = when (state) {
    DoseState.TAKEN -> StatusTag("Prise à ${timeOf(dose.intake?.date.orEmpty())}", TagTone.DONE, Icons.Outlined.Check)
    DoseState.SKIPPED -> StatusTag("Non prise", TagTone.SKIPPED, Icons.Outlined.Close)
    DoseState.UNKNOWN -> StatusTag("Statut inconnu")
    DoseState.UNANSWERED -> StatusTag("Sans réponse", icon = Icons.Outlined.QuestionMark)
    DoseState.LATE -> StatusTag("À confirmer", TagTone.ALERT, Icons.Outlined.PriorityHigh)
    DoseState.UPCOMING -> StatusTag("À venir")
}

/** The status of an intake, as in [DoseTag]; an imported intake with another status (in progress, stopped…) is neither taken nor skipped. */
@Composable fun IntakeTag(intake: Entry) = when (Journal.details(intake)["intakeStatus"]) {
    "completed" -> StatusTag("Prise", TagTone.DONE, Icons.Outlined.Check)
    "not-done" -> StatusTag("Non prise", TagTone.SKIPPED, Icons.Outlined.Close)
    else -> StatusTag("Statut inconnu")
}

/** The words of a dose state after its time, as on the mockup « Accueil »: « 8:00 · à confirmer ». */
private fun doseWords(dose: Dose, state: DoseState): String = when (state) {
    DoseState.TAKEN -> "prise à ${timeOf(dose.intake?.date.orEmpty())}"
    DoseState.SKIPPED -> "non prise"
    DoseState.UNKNOWN -> "statut inconnu"
    DoseState.UNANSWERED -> "sans réponse"
    DoseState.LATE -> "à confirmer"
    DoseState.UPCOMING -> "à venir"
}

/**
 * The disc of a dose « Sans réponse » (rule 54, rule 44): white, ringed with [ring] (grey, or rust in « À surveiller »), with
 * a question mark: never the green of taken nor the grey disc of not taken.
 */
@Composable fun UnansweredDisc(size: androidx.compose.ui.unit.Dp = 40.dp, ring: Color = MaterialTheme.colorScheme.outline, glyph: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .border(androidx.compose.foundation.BorderStroke(2.dp, ring), CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.QuestionMark, null, Modifier.size(size * 0.5f), tint = glyph)
    }
}

/**
 * « Pris » and « Pas pris » under a dose's row, aligned with its text ([start]); [what] names the dose for a screen reader,
 * « Lévothyrox 8:00 ». Offered on a dose to confirm and on one « Sans réponse », without time limit (rule 54).
 */
@Composable fun DoseAnswers(what: String, busy: Boolean, start: androidx.compose.ui.unit.Dp = 68.dp, onAnswer: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = start, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onAnswer("completed") }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Marquer $what comme pris" }) {
            Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pris")
        }
        OutlinedButton(onClick = { onAnswer("not-done") }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Marquer $what comme non pris" }) {
            Icon(Icons.Outlined.Close, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pas pris")
        }
    }
}

/**
 * The badge of a dose or an intake row (rule 44): each state has its own disc, never the same icon and colour for two
 * of them. Taken is a green disc with a check, skipped a grey disc with a cross, a dose to confirm the full green
 * pill of actions, a dose to come or of unknown status a tinted pill. The words of the row say the state too.
 */
@Composable private fun DoseBadge(state: DoseState) {
    val scheme = MaterialTheme.colorScheme
    // Only the disc and its glyph are drawn: the tinted pair of these tones is not used.
    fun disc(ground: Color, glyph: Color) = Tone(scheme.surface, scheme.onSurface, ground, glyph)
    when (state) {
        DoseState.TAKEN -> IconBadge(Icons.Outlined.Check, disc(DoneGreen, Color.White))
        DoseState.SKIPPED -> IconBadge(Icons.Outlined.Close, disc(SkippedGrey, Color.White))
        DoseState.UNANSWERED -> UnansweredDisc()
        DoseState.LATE -> IconBadge(Category.INTAKE.icon, Category.INTAKE.tone())
        DoseState.UPCOMING -> IconBadge(Category.INTAKE.icon, if (LocalDarkTheme.current) disc(scheme.surfaceContainerHigh, scheme.primary) else disc(scheme.primaryContainer, scheme.onPrimaryContainer))
        DoseState.UNKNOWN -> IconBadge(Category.INTAKE.icon, disc(scheme.surfaceContainerHigh, scheme.onSurfaceVariant))
    }
}

/**
 * One planned dose of the day (mockup « Accueil », « Aujourd'hui »): the medication, then its time, its state and its dose
 * on one line that wraps with a large font. Without an answer, once its time is passed or less than an hour away,
 * « Pris » and « Pas pris » answer it. An answered dose opens its intake.
 */
@Composable fun DoseRow(dose: Dose, now: ZonedDateTime, busy: Boolean, onAnswer: (String) -> Unit, onOpen: (Entry) -> Unit) {
    val state = JournalData.doseState(dose, now)
    val time = Dates.time(dose.scheduled.toLocalTime())
    val name = dose.treatment.title
    Column {
        ListRow(name, supporting = listOfNotNull("$time · ${doseWords(dose, state)}", Clinical.details(dose.treatment)["dose"]?.takeIf { it.isNotBlank() }).joinToString(" · "),
            onClick = dose.intake?.let { { onOpen(it) } }, leading = { DoseBadge(state) }, below = freshTag(dose.intake?.id))
        if (dose.intake == null && now.plusHours(1).toInstant() >= dose.scheduled.toInstant()) DoseAnswers("$name $time", busy, onAnswer = onAnswer)
    }
}

/** An intake in a list: the medication, then its time, its status and its dose. */
@Composable fun IntakeRow(intake: Entry, onClick: () -> Unit) {
    val status = Journal.details(intake)["intakeStatus"]
    val words = when (status) { "completed" -> "prise"; "not-done" -> "non prise"; else -> "statut inconnu" }
    ListRow(intake.title, supporting = listOfNotNull("${timeOf(intake.date)} · $words", Journal.details(intake)["dose"]?.takeIf { it.isNotBlank() }).joinToString(" · "),
        onClick = onClick, leading = { DoseBadge(when (status) { "completed" -> DoseState.TAKEN; "not-done" -> DoseState.SKIPPED; else -> DoseState.UNKNOWN }) },
        below = freshTag(intake.id))
}

/**
 * An intake written by hand (mockup « Saisie d'une prise », rule 35): the medication picked among those of « Noter une prise »
 * and the treatments in progress, or typed after « Autre »; its quantity alone, the unit coming from the form of the
 * medication's card (« 1 » is saved « 1 comprimé »), or a free dose when the form is unknown; taken now, or « Plus tôt » at
 * another date and time. A new intake is taken: « Non prise » is only offered when an intake is edited. Choosing one of the
 * [treatments] in progress fills its dose and links the intake to it; [preset] starts from a treatment. An edited intake
 * keeps its link and planned time. Before saving, [warning] may name an intake of the same treatment noted on the other phone of a
 * shared profile within the hour (mockup board SaisiePriseAlerte, rule 42): the form then asks, « Annuler » first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun IntakeForm(
    prior: Entry?, treatments: List<Entry>, preset: Entry?, onDismiss: () -> Unit,
    warning: suspend (ClinicalInput) -> String? = { null }, onSave: (ClinicalInput) -> Unit,
) {
    val names = LocalDirectoryNames.current
    val changed = LocalFormChanged.current
    val priorDetails = remember(prior) { prior?.let(Clinical::details).orEmpty() }
    // A new intake is linked to the treatment whose name it carries; an edited one keeps what it had.
    val candidates = remember(treatments, preset) { (listOfNotNull(preset) + treatments).distinctBy { it.id } }
    // The usual dose of a medication: its last one on « Noter une prise », else its treatment's.
    fun usualDose(name: String): String? = names.quickIntakes.find { Directory.key(it.name) == Directory.key(name) }?.dose?.takeIf { it.isNotBlank() }
        ?: candidates.find { Directory.key(it.title) == Directory.key(name) }?.let { Clinical.details(it)["dose"] }
    val picks = remember(names.quickIntakes, candidates) {
        (names.quickIntakes.map { it.name } + candidates.map { it.title }).distinctBy { Directory.key(it) }.take(6)
    }
    fun formOf(name: String) = names.medicationForms[Directory.key(name)].orEmpty()
    // The dose a new intake starts with: the treatment it was opened from, else the usual dose, else one unit of the form.
    fun startDose(name: String) = preset?.takeIf { Directory.key(it.title) == Directory.key(name) }?.let { Clinical.details(it)["dose"] }?.takeIf { it.isNotBlank() }
        ?: usualDose(name) ?: formOf(name).takeIf { it.isNotEmpty() }?.let { QuickIntakes.dose("1", it) }.orEmpty()
    // The quantity alone when the form gives the unit and [dose] is written in it, else null: the dose is then free text.
    fun quantityOf(dose: String, name: String): String? = formOf(name).takeIf { it.isNotEmpty() }?.let { f -> if (dose.isBlank()) "" else QuickIntakes.quantity(dose, f) }
    var title by rememberDraft { mutableStateOf(prior?.title ?: preset?.title ?: picks.firstOrNull().orEmpty()) }
    // An edited intake keeps its own dose, even none: a dose never recorded is not made up.
    var dose by rememberDraft { mutableStateOf(if (prior != null) priorDetails["dose"].orEmpty() else startDose(title)) }
    // Non-null while the quantity is asked alone (rule 35); kept apart from [dose] so that « 0, » typed on the way to « 0,5 » stays.
    var quantity by rememberDraft { mutableStateOf(quantityOf(dose, title)) }
    fun setDose(value: String, name: String) { dose = value; quantity = quantityOf(value, name) }
    var status by rememberDraft { mutableStateOf(priorDetails["intakeStatus"] ?: "completed") }
    // « Autre »: the name is typed; an edited intake, or one whose name is not offered, shows the field at once.
    var typing by rememberDraft { mutableStateOf(prior != null || picks.none { Directory.key(it) == Directory.key(title) }) }
    val priorLocal = remember(prior) { prior?.date?.let { Dates.localDateTime(it) } }
    var earlier by rememberDraft { mutableStateOf(prior != null) }
    var day by rememberDraft { mutableStateOf(priorLocal?.toLocalDate() ?: LocalDate.now()) }
    var time by rememberDraft { mutableStateOf(priorLocal?.toLocalTime()?.withSecond(0)?.withNano(0) ?: LocalTime.now().withSecond(0).withNano(0)) }
    var note by rememberDraft { mutableStateOf(prior?.notes.orEmpty()) }
    var error by rememberDraft { mutableStateOf("") }
    // The double-intake alert waiting for an answer, with the intake it is about; [checking] while it is looked up.
    var alert by rememberDraft { mutableStateOf<Pair<ClinicalInput, String>?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val linked = if (prior != null) null else candidates.find { it.title == title.trim() }
    val form = formOf(title)
    fun finalDose(): String = quantity?.let { q -> if (form.isEmpty()) q.trim() else QuickIntakes.dose(q, form) } ?: dose.trim()

    fun pick(name: String) {
        if (prior == null && Directory.key(name) != Directory.key(title)) setDose(startDose(name), name)
        title = name; error = ""
    }
    fun dateValue(): String = when {
        !earlier -> nowDateTime()
        prior != null && priorLocal != null && day == priorLocal.toLocalDate() && time == priorLocal.toLocalTime().withSecond(0).withNano(0) -> prior.date
        else -> Dates.dateTime(day, time)
    }
    fun save() {
        if (title.isBlank()) { error = "Indiquez le médicament."; return }
        val hidden = if (prior != null) priorDetails.filterKeys { it == "treatment" || it == "scheduled" } else mapOfNotNull("treatment" to linked?.id)
        val input = ClinicalInput(Category.INTAKE, title.trim(), dateValue(), notes = note.trim(), details = mapOf("dose" to finalDose(), "intakeStatus" to status) + hidden)
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie."; return }
        if (checking) return
        checking = true
        scope.launch {
            // The alert only advises: a lookup that fails (the vault closing) lets the intake be saved as without it.
            val text = try { warning(input) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } finally { checking = false }
            if (text == null) onSave(input) else alert = input to text
        }
    }

    FullScreenDialog(if (prior == null) "Nouvelle prise" else "Modifier la prise", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        if (error.isNotEmpty()) Notice(error, error = true)
        // Rule 41 (mockup board SaisiePrise): the usual medications and « Autre » as wide illustrated tiles, two per row.
        if (prior == null && picks.isNotEmpty()) {
            val chosen = if (typing) OTHER_PICK else picks.find { Directory.key(it) == Directory.key(title) }
            TileField("Médicament", picks.map { TileOption(it, it, FormGlyphs.Pill, Tint.VIOLET) } + TileOption(OTHER_PICK, "Autre", FormGlyphs.Plus, Tint.GREY, "chercher"),
                chosen, { code ->
                    when (code) {
                        null -> {}
                        OTHER_PICK -> { typing = true; title = ""; setDose("", ""); error = "" }
                        else -> { typing = false; pick(code) }
                    }
                }, columns = 2, wide = true)
        }
        if (typing || picks.isEmpty() || prior != null) SuggestField("Médicament", title, { text ->
            val match = if (prior == null) candidates.find { it.title == text.trim() } else null
            // The dose follows the medication: its treatment's, else one unit of its form; an edited intake keeps its dose, in the new unit when it is one.
            val current = finalDose()
            when {
                match != null && match.id != linked?.id -> setDose(Clinical.details(match)["dose"].orEmpty(), text)
                prior == null && current.isBlank() -> setDose(startDose(text), text)
                else -> setDose(current, text)
            }
            title = text; error = ""
        }, (candidates.map { it.title } + names.medications).distinctBy { Directory.key(it) }, supporting = if (linked != null) "Prise liée au traitement" else null)
        val q = quantity
        if (q != null && form.isNotEmpty()) QuantityStepper(q, form) { quantity = it; error = "" }
        else Field("Dose", dose, { dose = it; error = "" }, supporting = "Par exemple : 1 comprimé, 500 mg, 2 bouffées")
        // Only an edited intake says it was not taken: a new one is noted because it was taken (a skipped dose is answered on its reminder).
        if (prior != null) CarnetCard {
            Box(Modifier.padding(16.dp)) { ChipChoice("Statut", status, Vocabulary.intakeStatuses.map { it.code to it.label }) { status = it; error = "" } }
        }
        if (prior == null) TileField("Quand", FormTiles.moment(Dates.time(LocalTime.now())), if (earlier) "earlier" else "now", { earlier = it == "earlier"; error = "" })
        if (earlier) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DateField("Date", day, { if (it != null) { day = it; error = "" } }, Modifier.weight(1.5f), short = true)
            TimeField("Heure", time, { time = it; error = "" }, Modifier.weight(1f))
        }
        Field("Commentaire", note, { note = it; error = "" }, 3)
    }
    alert?.let { (input, text) -> DoubleIntakeAlert(text, onCancel = { alert = null }) { alert = null; onSave(input) } }
}

/**
 * Board SaisiePriseAlerte (rule 42): an intake of the same medication already noted on the other phone. The only rust of sharing:
 * the alert disc. « Annuler » comes first and is the filled button; « Enregistrer quand même » saves.
 */
@Composable fun DoubleIntakeAlert(text: String, onCancel: () -> Unit, onSave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        // The disc sits above the title, both on the left as on the board (the icon slot would centre them).
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error), contentAlignment = Alignment.Center) {
                    Icon(FormGlyphs.Alert, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onError)
                }
                Text("Prise déjà notée")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                // The actions sit in the content, stacked, so that « Annuler » reads first (the button slots would put it last).
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Annuler") }
                    OutlinedButton(onClick = onSave, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Enregistrer quand même") }
                }
            }
        },
        confirmButton = {},
    )
}

/** The code of the « Autre » tile among the medications of an intake (a medication name never is). */
private const val OTHER_PICK = "\u0000other"

/** « 2 » for 2.0, « 0,5 » for 0.5: a quantity as it is typed in French. */
private fun quantityText(value: Double): String =
    if (value == Math.floor(value)) value.toLong().toString() else value.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')

/**
 * The quantity of an intake as a number between « − » and « + » (steps of one, half a unit below one), typed freely in
 * the middle, followed by the unit of the medication's [form] (rule 35).
 */
@Composable private fun QuantityStepper(quantity: String, form: String, onChange: (String) -> Unit) {
    val changed = LocalFormChanged.current
    val value = Directory.units(quantity)
    val unit = QuickIntakes.unit(form, value ?: 1.0)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Quantité", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedIconButton(onClick = { changed(); value?.let { v -> onChange(quantityText(if (v > 1) v - 1 else 0.5)) } }, enabled = value != null && value > 0.5,
                modifier = Modifier.size(56.dp)) { Icon(Icons.Outlined.Remove, "Un de moins") }
            OutlinedTextField(quantity, { changed(); onChange(it.trim()) }, singleLine = true, modifier = Modifier.width(96.dp),
                textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), shape = MaterialTheme.shapes.small)
            OutlinedIconButton(onClick = { changed(); onChange(quantityText(if (value == null) 1.0 else if (value < 1) 1.0 else value + 1)) },
                modifier = Modifier.size(56.dp)) { Icon(Icons.Outlined.Add, "Un de plus") }
            Text(unit, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun mapOfNotNull(vararg pairs: Pair<String, String?>): Map<String, String> = pairs.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()

/**
 * Opened from a reminder notification: the planned dose of [prompt], answered here once. « Plus tard » only closes; the
 * notification keeps its own snooze. An occurrence that matches no dose of the day shows the treatment's doses of today.
 */
@Composable fun ReminderPromptDialog(prompt: ReminderPrompt, ui: UiState, vm: CarnetViewModel) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val treatment = ui.snapshot.entries.find { it.id == prompt.treatmentId && it.category == Category.TREATMENT && it.active }
    val doses = remember(ui.snapshot, prompt, today) {
        if (treatment == null) emptyList() else {
            val at = runCatching { OffsetDateTime.parse(prompt.occurrence) }.getOrNull()
            val exact = at?.let { o -> Reminders.dueOn(ui.snapshot, treatment.profileId, o.atZoneSameInstant(zone).toLocalDate(), zone).filter { it.treatment.id == treatment.id && it.scheduled.toInstant() == o.toInstant() } }.orEmpty()
            exact.ifEmpty { JournalData.promptDoses(Reminders.dueOn(ui.snapshot, treatment.profileId, today, zone), treatment.id, prompt.occurrence) }
        }
    }
    val close = { vm.dismissReminderPrompt() }
    fun answer(dose: Dose, status: String) { if (vm.saveEntry(JournalData.doseInput(dose, status, nowDateTime()))) close() }
    val now = ZonedDateTime.now(zone)
    // Without an exact match, the dose to answer is the last one due without an answer, else the next one.
    val single = doses.singleOrNull() ?: doses.lastOrNull { it.intake == null && !it.scheduled.isAfter(now) } ?: doses.firstOrNull { it.intake == null } ?: doses.lastOrNull()
    val others = doses.filter { it !== single }
    val closeButton: @Composable () -> Unit = { TextButton(onClick = close) { Text("Fermer") } }
    when {
        treatment == null -> AlertDialog(onDismissRequest = close, icon = { IconBadge(Category.INTAKE.icon, Category.INTAKE.tone()) }, title = { Text("Rappel de prise") }, text = { Text("Ce traitement n'existe plus.") }, confirmButton = closeButton)
        single == null -> AlertDialog(onDismissRequest = close, icon = { IconBadge(Category.INTAKE.icon, Category.INTAKE.tone()) }, title = { Text("Rappel de prise") },
            text = { Text("Aucune prise de ${treatment.title} n'est prévue aujourd'hui.") }, confirmButton = closeButton)
        else -> {
            val line = listOf(treatment.title, Clinical.details(treatment)["dose"].orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
            val answered = single.intake
            AlertDialog(onDismissRequest = close, icon = { IconBadge(Category.INTAKE.icon, Category.INTAKE.tone()) },
                title = { Text("Prise de ${Dates.time(single.scheduled.toLocalTime())}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(line, style = MaterialTheme.typography.bodyLarge)
                        if (answered != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Déjà notée :", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            DoseTag(single, JournalData.doseState(single, now))
                        }
                        if (others.isNotEmpty()) Text("Aujourd'hui : " + others.joinToString(" · ") { "${Dates.time(it.scheduled.toLocalTime())} ${stateWord(JournalData.doseState(it, now))}" },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // The actions sit in the content, stacked, so that the primary one reads first (the button slots would wrap them).
                        if (answered == null) Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val time = Dates.time(single.scheduled.toLocalTime())
                            Button(onClick = { answer(single, "completed") }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .semantics { contentDescription = "Marquer ${treatment.title} $time comme pris" }) { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pris") }
                            OutlinedButton(onClick = { answer(single, "not-done") }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .semantics { contentDescription = "Marquer ${treatment.title} $time comme non pris" }) { Icon(Icons.Outlined.Close, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pas pris") }
                            TextButton(onClick = close, modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) { Text("Plus tard") }
                        }
                    }
                },
                confirmButton = if (answered != null) closeButton else { {} })
        }
    }
}

private fun stateWord(state: DoseState) = when (state) { DoseState.TAKEN -> "prise"; DoseState.SKIPPED -> "non prise"; DoseState.UNKNOWN -> "statut inconnu"; DoseState.UNANSWERED -> "sans réponse"; DoseState.LATE -> "à confirmer"; DoseState.UPCOMING -> "à venir" }

/** Every intake of the profile, grouped by day, most recent first, with one filter per medication. */
@Composable fun IntakeHistoryScreen(ui: UiState, onBack: () -> Unit, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    val all = remember(ui.snapshot, ui.selectedProfile) { JournalData.intakes(ui.snapshot, ui.selectedProfile) }
    val names = remember(all) { all.map { it.title }.distinct().sortedBy { it.lowercase() } }
    var filter by rememberDraft { mutableStateOf<String?>(null) }
    // A filter whose medication has no intake left (deleted, renamed) falls back to every intake.
    val active = filter?.takeIf { it in names }
    val shown = remember(all, active) { all.filter { active == null || it.title == active } }
    val days = remember(shown) { shown.groupBy { Periods.localDay(it.date, zone) } }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Prises", onBack, subtitle = if (all.isEmpty()) null else "${all.size} prise${if (all.size > 1) "s" else ""}") {
            IconButton(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, "Noter une prise") }
        }
        if (all.isEmpty()) EmptyState("Aucune prise pour l'instant", "Notez une prise depuis l'Accueil ou répondez à un rappel de traitement.", Category.INTAKE.icon)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (names.size > 1) item("filters") {
                SlidingRow(Modifier.fillMaxWidth()) {
                    (listOf<String?>(null) + names).forEach { name ->
                        val on = active == name
                        FilterChip(selected = on, onClick = { filter = name }, label = { Text(name ?: "Tous") },
                            leadingIcon = if (on) { { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) } } else null)
                    }
                }
            }
            days.forEach { (day, intakes) ->
                val key = day?.toString() ?: intakes.first().date
                item("label-$key") { SectionLabel(Dates.display(day?.toString() ?: intakes.first().date, short = true)) }
                item("day-$key") { CarnetCard { intakes.forEachIndexed { index, e -> if (index > 0) RowDivider(); IntakeRow(e) { onOpen(e.id) } } } }
            }
        }
    }
}
