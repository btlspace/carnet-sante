package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The daily journal. Groups keep a stable order: Humeur, Sommeil, Médicaments, then Historique, which opens the full
 * list of each kind of note. [onAllowNotifications] asks Android again when reminders exist but notifications are off.
 */
@Composable fun JournalScreen(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit = {}) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var newMood by remember { mutableStateOf(false) }
    var newLevel by remember { mutableStateOf<Int?>(null) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var sleepNote by remember { mutableStateOf<Pair<Entry?, Night?>?>(null) }
    var newIntake by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    // Ticks on each minute: « À venir » turns into « À confirmer » on time, and the cards move to the new day after midnight.
    val now by produceState(ZonedDateTime.now(zone)) { while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L); value = ZonedDateTime.now(zone) } }
    val today = now.toLocalDate()
    val moods = remember(ui.snapshot, ui.selectedProfile) { JournalData.moods(ui.snapshot, ui.selectedProfile) }
    val todays = remember(ui.snapshot, ui.selectedProfile, today) { JournalData.moodsOn(ui.snapshot, ui.selectedProfile, today, zone) }
    val points = remember(moods, today) { JournalData.moodPoints(moods, zone).filter { !it.first.isBefore(today.minusDays(29)) } }
    val night = remember(ui.snapshot, ui.selectedProfile, today) { Sleep.night(ui.snapshot, ui.selectedProfile, today, zone) }
    val sleepNotice = remember(ui.snapshot, ui.selectedProfile) { sleepSourceNotice(ui.snapshot, ui.selectedProfile) }
    val nightCount = remember(ui.snapshot, ui.selectedProfile, today) { Sleep.nights(ui.snapshot, ui.selectedProfile, today.minusDays(29), today, zone).size }
    val doses = remember(ui.snapshot, ui.selectedProfile, today) { Reminders.dueOn(ui.snapshot, ui.selectedProfile, today, zone) }
    val intakes = remember(ui.snapshot, ui.selectedProfile) { JournalData.intakes(ui.snapshot, ui.selectedProfile) }
    // Intakes of today that answer none of today's doses: written by hand, or for another day's dose.
    val oneOffs = remember(intakes, doses, today) { val answers = doses.mapNotNull { it.intake?.id }.toSet(); intakes.filter { it.id !in answers && Periods.localDay(it.date, zone) == today } }
    val treatments = remember(ui.snapshot, ui.selectedProfile) { HealthData.current(ui.snapshot, ui.selectedProfile, Category.TREATMENT) }
    val reminded = remember(ui.snapshot, ui.selectedProfile) { Reminders.schedules(ui.snapshot).any { it.profileId == ui.selectedProfile } }
    BackHandler(enabled = opened != null) { opened = null }
    if (opened == "mood") MoodHistory(moods, onBack = { opened = null }) { detailId = it }
    else if (opened == "sleep") SleepHistoryScreen(ui, vm, onBack = { opened = null })
    else if (opened == "intake") IntakeHistoryScreen(ui, onBack = { opened = null }, onAdd = { newIntake = true }) { detailId = it }
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("title") {
            ScreenTitle("Journal", "Ce que vous ressentez et ce que vous prenez") {
                IconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter le journal") }
            }
        }
        item("mood-label") { SectionLabel("Humeur") }
        item("mood") { MoodCard(todays, points, onPick = { if (!ui.busy) { newLevel = it; newMood = true } }) { detailId = it } }
        item("sleep-label") { SectionLabel("Sommeil") }
        item("sleep") { NightCard(night, today, ui.busy, onNote = { sleepNote = night?.note to night }) { detailId = it.id } }
        sleepNotice?.let { text -> item("sleep-notice") { Notice(text) } }
        item("intake-label") { SectionLabel("Médicaments") }
        if (reminded && !ui.reminderAccess.notifications) item("intake-notice") {
            Notice("Les notifications sont désactivées : les rappels ne s'afficheront pas.", icon = Icons.Outlined.NotificationsOff, actionLabel = "Autoriser", onAction = onAllowNotifications)
        }
        val low = lowStocks(ui.snapshot, ui.selectedProfile)
        if (low.isNotEmpty()) item("stock-notice") {
            Notice("Stock bas : " + low.joinToString(" ; ") { (card, stock) -> "${card.name} (${stockLine(card, stock)})" } +
                ". Pensez à le renouveler, puis ajoutez la boîte dans Carnet › Répertoire.", error = true, icon = Icons.Outlined.Inventory2)
        }
        item("intake") {
            IntakeCard(doses, oneOffs, now, ui.busy, onAnswer = { dose, status -> vm.saveEntry(JournalData.doseInput(dose, status, nowDateTime())) },
                onAdd = { newIntake = true }) { detailId = it.id }
        }
        item("history-label") { SectionLabel("Historique") }
        item("mood-history") {
            NavCard("Historique de l'humeur", if (moods.isEmpty()) "Aucune note pour l'instant" else "${moods.size} note${if (moods.size > 1) "s" else ""}",
                onClick = { opened = "mood" }, leading = { CategoryBadge(Category.MOOD) })
        }
        item("sleep-history") {
            NavCard("Historique du sommeil", if (nightCount == 0) "Aucune nuit sur 30 jours" else "$nightCount nuit${if (nightCount > 1) "s" else ""} sur 30 jours",
                onClick = { opened = "sleep" }, leading = { CategoryBadge(Category.SLEEP) })
        }
        item("intake-history") {
            NavCard("Historique des prises", if (intakes.isEmpty()) "Aucune prise pour l'instant" else "${intakes.size} prise${if (intakes.size > 1) "s" else ""}",
                onClick = { opened = "intake" }, leading = { CategoryBadge(Category.INTAKE) })
        }
    }
    if (newMood) MoodForm(null, newLevel, onDismiss = { newMood = false }) { vm.saveEntry(it); newMood = false }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e ->
        if (e.category == Category.SLEEP) {
            val day = runCatching { LocalDate.parse(e.date.take(10)) }.getOrDefault(today)
            SleepNoteForm(e, day, Sleep.night(ui.snapshot, ui.selectedProfile, day, zone), noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note },
                onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null }
        } else if (e.category == Category.INTAKE) IntakeForm(e, treatments, null, onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null }
        else MoodForm(e, null, onDismiss = { editing = null }) { vm.saveEntry(it, e); editing = null }
    }
    sleepNote?.let { (prior, last) ->
        SleepNoteForm(prior, today, last, noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note }, onDismiss = { sleepNote = null }) {
            if (prior == null) vm.saveEntry(it) else vm.saveEntry(it, prior); sleepNote = null
        }
    }
    if (newIntake) IntakeForm(null, treatments, null, onDismiss = { newIntake = false }) { vm.saveEntry(it); newIntake = false }
    if (exporting) JournalExportDialog(ui.selectedProfile, ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.name.orEmpty(), setOf(Category.MOOD, Category.SLEEP, Category.INTAKE), ui.busy,
        { exporting = false }, { request, format -> vm.exportJournal(request, format); exporting = false })
}

/** Today's mood: the faces to write a note, the notes of the day and the trend of the last 30 days. */
@Composable private fun MoodCard(todays: List<Entry>, points: List<Pair<LocalDate, List<Double>>>, onPick: (Int) -> Unit, onOpen: (String) -> Unit) {
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Comment allez-vous aujourd'hui ?", style = MaterialTheme.typography.titleMedium)
            MoodPicker(null, onPick, showPrompt = false)
        }
        todays.forEach { e -> RowDivider(); MoodRow(e) { onOpen(e.id) } }
        if (points.size >= 2) {
            RowDivider()
            val values = points.map { it.second.first() }
            val description = "Humeur moyenne par jour sur 30 jours, de ${HealthData.number(values.min(), 1)} à ${HealthData.number(values.max(), 1)} sur 5"
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("30 derniers jours", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Sparkline(points, Modifier.fillMaxWidth().height(44.dp).semantics { contentDescription = description }, color = Category.MOOD.tone().content)
            }
        }
    }
}

/**
 * Today's doses of the treatments with a reminder, then the intakes of the day written by hand, and the action to write
 * one. Without any reminder, a sentence says how to get one.
 */
@Composable private fun IntakeCard(doses: List<Dose>, oneOffs: List<Entry>, now: ZonedDateTime, busy: Boolean, onAnswer: (Dose, String) -> Unit, onAdd: () -> Unit, onOpen: (Entry) -> Unit) {
    CarnetCard {
        val answered = doses.count { it.intake != null }
        ListRow("Prises du jour", supporting = if (doses.isEmpty()) null else "$answered notée${if (answered > 1) "s" else ""} sur ${doses.size}",
            leading = { IconBadge(Category.INTAKE.icon, Category.INTAKE.tone()) })
        if (doses.isEmpty()) Text("Ajoutez des heures de prise à un traitement en cours pour recevoir un rappel.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
        // Doses and intakes written by hand, in the order of the day.
        val rows = doses.map { it.scheduled.toInstant() to (it as Any) } + oneOffs.map { (HealthData.instant(it) ?: java.time.Instant.EPOCH) to (it as Any) }
        rows.sortedBy { it.first }.forEach { (_, row) ->
            RowDivider()
            if (row is Dose) DoseRow(row, now, busy, onAnswer = { onAnswer(row, it) }, onOpen = onOpen) else (row as Entry).let { e -> IntakeRow(e) { onOpen(e) } }
        }
        RowDivider()
        TextButton(onClick = onAdd, enabled = !busy, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Noter une prise ponctuelle")
        }
    }
}

/** One mood note: its face, its level, then the time and the factors that were set. */
@Composable internal fun MoodRow(entry: Entry, onClick: () -> Unit) {
    val level = Journal.level(entry)
    val time = Dates.localDateTime(entry.date)?.toLocalTime()?.let(Dates::time).orEmpty()
    ListRow(JournalData.levelLabel(level), supporting = listOf(time, JournalData.factorsLine(entry)).filter { it.isNotBlank() }.joinToString(" · "), onClick = onClick,
        leading = { IconBadge(moodIcon(level ?: 3), Category.MOOD.tone()) })
}

/** Every mood note, grouped by day, most recent first. */
@Composable private fun MoodHistory(moods: List<Entry>, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    val days = remember(moods) { moods.groupBy { Periods.localDay(it.date, zone) } }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Humeur", onBack, subtitle = if (moods.isEmpty()) null else "${moods.size} note${if (moods.size > 1) "s" else ""}")
        if (moods.isEmpty()) EmptyState("Aucune note pour l'instant", "Choisissez un visage dans l'onglet Journal pour noter votre humeur du jour.", Icons.Outlined.Mood)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            days.forEach { (day, notes) ->
                val key = day?.toString() ?: notes.first().date
                item("label-$key") { SectionLabel(Dates.display(day?.toString() ?: notes.first().date, short = true)) }
                item("day-$key") {
                    CarnetCard { notes.forEachIndexed { index, e -> if (index > 0) RowDivider(); MoodRow(e) { onOpen(e.id) } } }
                }
            }
        }
    }
}
