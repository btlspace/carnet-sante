package fr.carnetsante.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** "08:03": local time of an intake or a dose, or empty. */
private fun timeOf(value: String): String = Dates.localDateTime(value)?.toLocalTime()?.let(Dates::time).orEmpty()

/** Now as an ISO date-time with offset, to the minute, for an answer given in the app. */
internal fun nowDateTime(): String = Dates.dateTime(LocalDate.now(), LocalTime.now())

/** The word of a dose state, with its tone and icon: the state never rests on colour alone. */
@Composable private fun DoseTag(dose: Dose, state: DoseState) = when (state) {
    DoseState.TAKEN -> StatusTag("Prise à ${timeOf(dose.intake?.date.orEmpty())}", TagTone.ACTIVE, Icons.Outlined.Check)
    DoseState.SKIPPED -> StatusTag("Non prise")
    DoseState.UNKNOWN -> StatusTag("Statut inconnu")
    DoseState.LATE -> StatusTag("À confirmer", TagTone.ALERT, Icons.Outlined.PriorityHigh)
    DoseState.UPCOMING -> StatusTag("À venir")
}

/** The status of an intake, as in [DoseTag]; an imported intake with another status (in progress, stopped…) is neither taken nor skipped. */
@Composable fun IntakeTag(intake: Entry) = when (Journal.details(intake)["intakeStatus"]) {
    "completed" -> StatusTag("Prise", TagTone.ACTIVE, Icons.Outlined.Check)
    "not-done" -> StatusTag("Non prise")
    else -> StatusTag("Statut inconnu")
}

/** The words of a dose state after its time, as on the mockup « Accueil »: « 8:00 · à confirmer ». */
private fun doseWords(dose: Dose, state: DoseState): String = when (state) {
    DoseState.TAKEN -> "prise à ${timeOf(dose.intake?.date.orEmpty())}"
    DoseState.SKIPPED -> "non prise"
    DoseState.UNKNOWN -> "statut inconnu"
    DoseState.LATE -> "à confirmer"
    DoseState.UPCOMING -> "à venir"
}

/** The pill badge of a dose or an intake row; a late dose takes the alert tone, so the eye finds it, its words say it too. */
@Composable private fun PillBadge(alert: Boolean = false) {
    if (alert) Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.errorContainer), contentAlignment = Alignment.Center) {
        Icon(Category.TREATMENT.icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
    } else CategoryBadge(Category.TREATMENT)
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
            onClick = dose.intake?.let { { onOpen(it) } }, leading = { PillBadge(alert = state == DoseState.LATE) })
        if (dose.intake == null && now.plusHours(1).toInstant() >= dose.scheduled.toInstant())
            Row(Modifier.fillMaxWidth().padding(start = 68.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onAnswer("completed") }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Marquer $name $time comme pris" }) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pris")
                }
                OutlinedButton(onClick = { onAnswer("not-done") }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Marquer $name $time comme non pris" }) { Text("Pas pris") }
            }
    }
}

/** An intake in a list: the medication, then its time, its status and its dose. */
@Composable fun IntakeRow(intake: Entry, onClick: () -> Unit) {
    val words = when (Journal.details(intake)["intakeStatus"]) { "completed" -> "prise"; "not-done" -> "non prise"; else -> "statut inconnu" }
    ListRow(intake.title, supporting = listOfNotNull("${timeOf(intake.date)} · $words", Journal.details(intake)["dose"]?.takeIf { it.isNotBlank() }).joinToString(" · "),
        onClick = onClick, leading = { PillBadge() })
}

/**
 * An intake written by hand: taken now by default, or any other time. Choosing one of the [treatments] in progress fills its
 * dose and links the intake to it; [preset] starts from a treatment. An edited intake keeps its link and planned time.
 */
@Composable fun IntakeForm(prior: Entry?, treatments: List<Entry>, preset: Entry?, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit) {
    val priorDetails = remember(prior) { prior?.let(Clinical::details).orEmpty() }
    var title by remember { mutableStateOf(prior?.title ?: preset?.title.orEmpty()) }
    var dose by remember { mutableStateOf(priorDetails["dose"] ?: preset?.let { Clinical.details(it)["dose"] }.orEmpty()) }
    var status by remember { mutableStateOf(priorDetails["intakeStatus"] ?: "completed") }
    val priorLocal = remember(prior) { prior?.date?.let { Dates.localDateTime(it) } }
    var day by remember { mutableStateOf(priorLocal?.toLocalDate() ?: LocalDate.now()) }
    var time by remember { mutableStateOf(priorLocal?.toLocalTime()?.withSecond(0)?.withNano(0) ?: LocalTime.now().withSecond(0).withNano(0)) }
    var note by remember { mutableStateOf(prior?.notes.orEmpty()) }
    var error by remember { mutableStateOf("") }
    // A new intake is linked to the treatment whose name it carries; an edited one keeps what it had.
    val candidates = remember(treatments, preset) { (listOfNotNull(preset) + treatments).distinctBy { it.id } }
    val linked = if (prior != null) null else candidates.find { it.title == title.trim() }

    fun dateValue(): String =
        if (prior != null && priorLocal != null && day == priorLocal.toLocalDate() && time == priorLocal.toLocalTime().withSecond(0).withNano(0)) prior.date else Dates.dateTime(day, time)
    fun save() {
        if (title.isBlank()) { error = "Indiquez le médicament."; return }
        val hidden = if (prior != null) priorDetails.filterKeys { it == "treatment" || it == "scheduled" } else mapOfNotNull("treatment" to linked?.id)
        val input = ClinicalInput(Category.INTAKE, title.trim(), dateValue(), notes = note.trim(), details = mapOf("dose" to dose.trim(), "intakeStatus" to status) + hidden)
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input); onSave(input) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie." }
    }

    FullScreenDialog(if (prior == null) "Nouvelle prise" else "Modifier la prise", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        if (error.isNotEmpty()) Notice(error, error = true)
        SuggestField("Médicament", title, { text ->
            val match = if (prior == null) candidates.find { it.title == text.trim() } else null
            if (match != null && match.id != linked?.id) Clinical.details(match)["dose"]?.let { dose = it }
            title = text; error = ""
        }, (candidates.map { it.title } + LocalDirectoryNames.current.medications).distinctBy { Directory.key(it) }, supporting = if (linked != null) "Prise liée au traitement" else null)
        Field("Dose", dose, { dose = it; error = "" }, supporting = "Par exemple : 1 comprimé, 500 mg, 2 bouffées")
        CarnetCard {
            Box(Modifier.padding(16.dp)) { ChipChoice("Statut", status, Vocabulary.intakeStatuses.map { it.code to it.label }) { status = it; error = "" } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DateField("Date", day, { if (it != null) { day = it; error = "" } }, Modifier.weight(1.5f), short = true)
            TimeField("Heure", time, { time = it; error = "" }, Modifier.weight(1f))
        }
        Field("Commentaire", note, { note = it; error = "" }, 3)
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
    fun answer(dose: Dose, status: String) { vm.saveEntry(JournalData.doseInput(dose, status, nowDateTime())); close() }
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
                                .semantics { contentDescription = "Marquer ${treatment.title} $time comme pris" }) { Text("Pris") }
                            OutlinedButton(onClick = { answer(single, "not-done") }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .semantics { contentDescription = "Marquer ${treatment.title} $time comme non pris" }) { Text("Pas pris") }
                            TextButton(onClick = close, modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) { Text("Plus tard") }
                        }
                    }
                },
                confirmButton = if (answered != null) closeButton else { {} })
        }
    }
}

private fun stateWord(state: DoseState) = when (state) { DoseState.TAKEN -> "prise"; DoseState.SKIPPED -> "non prise"; DoseState.UNKNOWN -> "statut inconnu"; DoseState.LATE -> "à confirmer"; DoseState.UPCOMING -> "à venir" }

/** Every intake of the profile, grouped by day, most recent first, with one filter per medication. */
@Composable fun IntakeHistoryScreen(ui: UiState, onBack: () -> Unit, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    val all = remember(ui.snapshot, ui.selectedProfile) { JournalData.intakes(ui.snapshot, ui.selectedProfile) }
    val names = remember(all) { all.map { it.title }.distinct().sortedBy { it.lowercase() } }
    var filter by remember { mutableStateOf<String?>(null) }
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
