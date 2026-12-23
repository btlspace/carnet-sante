package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/** The daily notes of Suivi: mood, sleep notes and intakes, edited with their own forms. */
private val dailyKinds = setOf(Category.MOOD, Category.SLEEP, Category.INTAKE)

/**
 * Suivi: what changes over time. « Au quotidien » (mood, sleep, intakes), then the measures by type as in a health app; each
 * card opens its history. [target], a measure type, opens that series once and is acknowledged with [onTargetConsumed].
 */
@Composable fun TrackingScreen(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit = {}, target: String? = null, onTargetConsumed: () -> Unit = {},
    onPick: (String) -> Unit = {}, onConnectHealth: () -> Unit = {}) {
    // A measure type, "other:<key>", "mood", "sleep", "sleep-series" or "intake".
    // Seeded with [target] so that the Suivi home does not flash before the series; the effect below only acknowledges it.
    var opened by rememberSaveable { mutableStateOf(target) }
    var adding by rememberDraft { mutableStateOf(false) }
    var newType by rememberDraft { mutableStateOf<String?>(null) }
    var addingMeasure by rememberDraft { mutableStateOf(false) }
    var newMood by rememberDraft { mutableStateOf(false) }
    var sleepNote by rememberDraft { mutableStateOf(false) }
    var newIntake by rememberDraft { mutableStateOf(false) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    var exporting by rememberDraft { mutableStateOf(false) }
    LaunchedEffect(target) { if (target != null) { opened = target; onTargetConsumed() } }
    val zone = ZoneId.systemDefault()
    // Ticks on each minute, as on Accueil: the daily cards move to the new day after midnight.
    val now by produceState(ZonedDateTime.now(zone)) { while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L); value = ZonedDateTime.now(zone) } }
    val today = now.toLocalDate()
    val vitals = remember(ui.snapshot, ui.selectedProfile) { HealthData.vitalTypes.associateWith { HealthData.series(ui.snapshot, ui.selectedProfile, it) } }
    // An animal has no mood nor sleep card, and no such row in the add sheet.
    // A baby's meals and diapers (rule 40) take the place of the mood and the sleep notes.
    val baby = remember(ui.snapshot, ui.selectedProfile, today) { BabyHomeData.of(ui.snapshot, ui.selectedProfile, today, zone) }
    var babyPage by rememberDraft { mutableStateOf<Category?>(null) }
    val daily = HomeData.daily(ui.snapshot, ui.selectedProfile) && baby == null
    val showMood = daily
    val showSleep = daily
    // Measured sleep is reached through the Sommeil card; without that card it keeps its own card under Activité.
    val activityTypes = if (showSleep) HealthData.activityTypes - "SleepSession" else HealthData.activityTypes
    val activity = remember(ui.snapshot, ui.selectedProfile, showSleep) { activityTypes.associateWith { HealthData.series(ui.snapshot, ui.selectedProfile, it) } }
    val others = remember(ui.snapshot, ui.selectedProfile) { HealthData.otherSeries(ui.snapshot, ui.selectedProfile) }
    val observations = remember(ui.snapshot, ui.selectedProfile) { HealthData.otherObservations(ui.snapshot, ui.selectedProfile) }
    val body = remember(ui.snapshot, ui.selectedProfile) { HealthData.bodyTypes.associateWith { HealthData.series(ui.snapshot, ui.selectedProfile, it) } }
    // Rule 46: a section shows the measures that have values; without any, one card says what to do.
    val shownVitals = HealthData.vitalTypes.filter { vitals[it].orEmpty().isNotEmpty() }
    val shownActivity = activityTypes.filter { activity[it].orEmpty().isNotEmpty() }
    val shownBody = HealthData.bodyTypes.filter { body[it].orEmpty().isNotEmpty() }
    val noMeasure = shownVitals.isEmpty() && shownActivity.isEmpty() && shownBody.isEmpty() && others.isEmpty() && observations.isEmpty()
    val moods = remember(ui.snapshot, ui.selectedProfile) { JournalData.moods(ui.snapshot, ui.selectedProfile) }
    val night = remember(ui.snapshot, ui.selectedProfile, today) { Sleep.night(ui.snapshot, ui.selectedProfile, today, zone) }
    val sleepPoints = remember(ui.snapshot, ui.selectedProfile, today) {
        HealthData.chartPoints(HealthData.series(ui.snapshot, ui.selectedProfile, "SleepSession").take(2000), zone, sum = true).filter { !it.first.isBefore(today.minusDays(29)) }
    }
    // Per minute: a dose of today counts as planned once its time has come.
    val week = remember(ui.snapshot, ui.selectedProfile, now) { HomeData.intakeWeek(ui.snapshot, ui.selectedProfile, now) }
    val treatments = remember(ui.snapshot, ui.selectedProfile) { HealthData.current(ui.snapshot, ui.selectedProfile, Category.TREATMENT) }
    // Kept here, above the pages opened from the list: coming back finds the list where it was left.
    val listState = rememberLazyListState()
    BackHandler(enabled = opened != null) { opened = if (opened == "sleep-series") "sleep" else null }
    val page = opened
    val other = page?.takeIf { it.startsWith("other:") }?.let { others[it.removePrefix("other:")] }
    when {
        // Rule 47: the detail pages of mood, intakes and measures (mockup boards Suivi*).
        page == "mood" -> MoodDetailScreen(ui, moods, onBack = { opened = null },
            onMood = { level -> vm.saveEntry(ClinicalInput(Category.MOOD, "Humeur", nowDateTime(), value = level.toString())) },
            onDetails = { editing = it }) { detailId = it }
        page == "sleep" -> SleepHistoryScreen(ui, vm, onBack = { opened = null }, onDurations = { opened = "sleep-series" })
        page == "intake" -> IntakeDetailScreen(ui, now, onBack = { opened = null }, onAdd = { newIntake = true },
            onAnswer = { dose, status -> vm.saveEntry(JournalData.doseInput(dose, status, nowDateTime())) }) { detailId = it }
        page == "sleep-series" -> SeriesScreen(HealthData.label("SleepSession"), measures.firstOrNull { it.type == "SleepSession" }?.unit.orEmpty(),
            HealthData.series(ui.snapshot, ui.selectedProfile, "SleepSession"), ui, vm, onBack = { opened = "sleep" },
            icon = measureIcon("SleepSession"), tone = measureTone("SleepSession"), measureType = "SleepSession")
        other != null -> SeriesScreen(other.first().title, Clinical.unit(other.first()), other, ui, vm, onBack = { opened = null }, icon = Icons.Outlined.Straighten, tone = Category.MEASURE.tone())
        // Rule 40: a baby's weight and length open the growth curve on the WHO standards.
        page != null && page in growthTypes && baby != null -> GrowthScreen(page, ui, vm, onBack = { opened = null }, onAllowNotifications = onAllowNotifications)
        page != null && page in detailTypes -> {
            val list = vitals[page] ?: activity[page] ?: body[page] ?: HealthData.series(ui.snapshot, ui.selectedProfile, page)
            MeasureDetailScreen(page, list, ui, vm, onBack = { opened = null }, onAllowNotifications = onAllowNotifications)
        }
        page != null && !page.startsWith("other:") -> {
            val list = vitals[page] ?: activity[page] ?: HealthData.series(ui.snapshot, ui.selectedProfile, page)
            SeriesScreen(HealthData.label(page), measures.firstOrNull { it.type == page }?.unit.orEmpty(), list, ui, vm, onBack = { opened = null },
                icon = measureIcon(page), tone = measureTone(page), measureType = page)
        }
        else -> ShareRefresh(ui, vm, Modifier.fillMaxSize()) {
          // The export sits in the shell's bar and « Ajouter » floats at the bottom: no row of icons under the bar.
          TabBarActions { IconButton(onClick = { exporting = true }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter") } }
          // The bottom padding leaves the last card clear of the « Ajouter » button.
          LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("title") { TabBand(bleed = 20.dp, top = 8.dp) { ScreenTitle("Suivi", "Ce qui évolue dans le temps"); ShareFreshChip(ui) } }
            item("daily") { SectionLabel("Au quotidien") }
            if (showMood) item("mood") { MoodTrendCard(moods, today, zone, onNote = { if (!ui.busy) newMood = true }) { opened = "mood" } }
            if (showSleep) item("sleep") { SleepTrendCard(night, sleepPoints, onNote = { if (!ui.busy) sleepNote = true }) { opened = "sleep" } }
            baby?.let { b ->
                item("meals") { TrendCard("Repas", if (b.meals == 0) "Aucun repas" else "${b.meals} repas", "aujourd'hui", BabyGlyphs.Drop, Category.FEEDING.tone(), emptyList(),
                    empty = b.meals == 0, under = b.lastFeeding?.let { "Dernier ${BabyUi.since(it.start, now)}" }, onClick = { babyPage = Category.FEEDING }) }
                item("diapers") { TrendCard("Couches", if (b.diapers == 0) "Aucune couche" else "${b.diapers} couche${if (b.diapers > 1) "s" else ""}", "aujourd'hui", BabyGlyphs.Diaper,
                    Category.DIAPER.tone(), emptyList(), empty = b.diapers == 0, under = b.lastDiaper?.let { "Dernière ${BabyUi.since(it.at, now)}" }, onClick = { babyPage = Category.DIAPER }) }
            }
            item("intake") { IntakeTrendCard(week, onNote = { if (!ui.busy) newIntake = true }) { opened = "intake" } }
            if (noMeasure) {
                item("measures") { SectionLabel("Mesures") }
                item("no-measure") { NoMeasureCard(enabled = !ui.busy, onAdd = { addingMeasure = true }, onConnectHealth = onConnectHealth, health = !ui.snapshot.isAnimal(ui.selectedProfile)) }
            }
            if (shownVitals.isNotEmpty()) {
                item("vitals") { SectionLabel("Signes vitaux") }
                items(shownVitals, key = { it }) { type -> MeasureCard(type, vitals[type].orEmpty()) { opened = type } }
            }
            if (others.isNotEmpty()) {
                item("others") { SectionLabel("Autres mesures importées") }
                items(others.entries.sortedBy { it.value.first().title.lowercase() }, key = { "o-" + it.key }) { (key, list) ->
                    MeasureCard(null, list, title = list.first().title, icon = Icons.Outlined.Straighten) { opened = "other:$key" }
                }
            }
            if (shownActivity.isNotEmpty()) {
                item("activity") { SectionLabel("Activité") }
                items(shownActivity, key = { it }) { type -> MeasureCard(type, activity[type].orEmpty(), aggregates = linkedTotals(ui, type)) { opened = type } }
            }
            if (shownBody.isNotEmpty()) {
                item("body") { SectionLabel(if (baby != null) "Croissance" else "Corps") }
                items(shownBody, key = { "b-$it" }) { type -> MeasureCard(type, body[type].orEmpty()) { opened = type } }
            }
            // Imported observations that have no number to chart: listed here so they can be opened and deleted.
            if (observations.isNotEmpty()) {
                item("observations-label") { SectionLabel("Autres observations") }
                item("observations") {
                    CarnetCard {
                        observations.forEachIndexed { index, e ->
                            if (index > 0) RowDivider()
                            ListRow(e.title, supporting = listOf(HealthData.summary(e), Dates.display(e.date, short = true)).filter { it.isNotBlank() }.joinToString(" · "), onClick = { detailId = e.id })
                        }
                    }
                }
            }
          }
          HidingAddFab({ adding = true }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
        }
    }
    // Mood, sleep and intake notes are edited with their own forms; an imported observation is only shown.
    detailId?.let { id ->
        ui.snapshot.entries.find { it.id == id }?.let { entry ->
            EntryDetails(entry, ui, vm, { detailId = null }, { if (entry.category in dailyKinds || entry.category in BabyLog.categories) { editing = entry; detailId = null } }, onAllowNotifications = onAllowNotifications)
        }
    }
    editing?.let { e ->
        when (e.category) {
            Category.SLEEP -> {
                val day = runCatching { LocalDate.parse(e.date.take(10)) }.getOrDefault(today)
                SleepNoteForm(e, day, Sleep.night(ui.snapshot, ui.selectedProfile, day, zone), noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note },
                    onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null }
            }
            Category.INTAKE -> IntakeForm(e, treatments, null, onDismiss = { editing = null }, warning = { vm.intakeWarning(it, e.id) }) { if (vm.saveEntry(it, e)) editing = null }
            Category.FEEDING, Category.DIAPER -> VaultBabyForm(e, e.category, e.profileId, ui, vm, onClose = { editing = null })
            else -> MoodForm(e, null, onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null }
        }
    }
    // Rule 14: the same « Ajouter » sheet as on Accueil and Carnet.
    if (adding) AddFlow(ui, vm, onPick, onAllowNotifications) { adding = false }
    if (addingMeasure) AddMeasureSheet(onDismiss = { addingMeasure = false }) { addingMeasure = false; newType = it }
    babyPage?.let { c -> BabyListPage(c, ui, vm, onBack = { babyPage = null }, onAllowNotifications = onAllowNotifications) }
    newType?.let { type ->
        EntryForm(null, if (type in HealthData.activityTypes) Category.ACTIVITY else Category.MEASURE, onDismiss = { newType = null }, fixedMeasure = type,
            notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { if (vm.saveEntry(it)) newType = null }
    }
    if (newMood) MoodForm(null, null, onDismiss = { newMood = false }) { if (vm.saveEntry(it)) newMood = false }
    if (sleepNote) {
        val prior = night?.note
        SleepNoteForm(prior, today, night, noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note }, onDismiss = { sleepNote = false }) {
            if (vm.saveEntry(it, prior)) sleepNote = false
        }
    }
    if (newIntake) IntakeForm(null, treatments, null, onDismiss = { newIntake = false }, warning = { vm.intakeWarning(it, null) }) { if (vm.saveEntry(it)) newIntake = false }
    if (exporting) ExportMenu(ui, vm, { exporting = false }, onQr = vm::openQrSummary)
}

/** Humeur: the label of the mean level of the last 30 days and the daily means as a sparkline. */
@Composable private fun MoodTrendCard(moods: List<Entry>, today: LocalDate, zone: ZoneId, onNote: () -> Unit, onClick: () -> Unit) {
    val from = today.minusDays(29)
    val recent = remember(moods, today) { moods.filter { Periods.localDay(it.date, zone)?.isBefore(from) == false } }
    val points = remember(recent) { JournalData.moodPoints(recent, zone) }
    val mean = recent.mapNotNull { Journal.level(it) }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
    val label = mean?.let { JournalData.levelLabel(it) }.orEmpty()
    TrendCard("Humeur", label.ifEmpty { "Aucune note" }, "30 jours", Category.MOOD.icon, Category.MOOD.tone(), points, empty = label.isEmpty(), onNote = onNote, onClick = onClick)
}

/** Sommeil: last night's duration, else the quality of its note; the quality under the duration when both exist. */
@Composable private fun SleepTrendCard(night: Night?, points: List<Pair<LocalDate, List<Double>>>, onNote: () -> Unit, onClick: () -> Unit) {
    val duration = night?.takeIf { it.sessions.isNotEmpty() }?.let { Sleep.duration(it.asleepMinutes) }
    val quality = night?.note?.let(Journal::summary).orEmpty()
    val value = duration ?: quality.ifEmpty { null }
    TrendCard("Sommeil", value ?: "Aucune nuit", if (value != null) "cette nuit" else null, Category.SLEEP.icon, Category.SLEEP.tone(), points,
        empty = value == null, under = if (duration != null && quality.isNotEmpty()) quality else null, onNote = onNote, onClick = onClick)
}

/**
 * Prises: the planned doses taken over the planned doses of the last 7 days, said as such (« prévues »); an intake noted
 * outside the plan is counted apart, never in that ratio. Without a plan, the intakes noted.
 */
@Composable private fun IntakeTrendCard(week: IntakeWeek, onNote: () -> Unit, onClick: () -> Unit) {
    val value = when {
        week.planned > 0 -> "${week.taken} sur ${week.planned} prévue${if (week.planned > 1) "s" else ""}"
        week.noted > 0 -> "${week.noted} prise${if (week.noted > 1) "s" else ""} notée${if (week.noted > 1) "s" else ""}"
        else -> null
    }
    val apart = if (week.planned > 0 && week.extra > 0) "et ${week.extra} hors programme" else null
    val tone = Category.INTAKE.tone()
    TrendCard("Prises", value ?: "Aucune prise", "7 jours", Category.INTAKE.icon, tone, emptyList(), empty = value == null, onNote = onNote, onClick = onClick, under = apart,
        chart = if (week.planned > 0) ({ DoseBars(week.days, tone.line, Modifier.width(76.dp).height(28.dp)) }) else null)
}

/** One bar per day: its height says how many planned doses were taken; a day with none planned, or none taken, leaves a low mark. */
@Composable private fun DoseBars(days: List<Pair<Int, Int>>, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier.clearAndSetSemantics { }) {
        if (days.isEmpty()) return@Canvas
        val gap = 3.dp.toPx(); val bar = (size.width - gap * (days.size - 1)) / days.size
        days.forEachIndexed { index, (taken, planned) ->
            val share = if (planned == 0) 0f else taken.toFloat() / planned
            val height = maxOf(2.dp.toPx(), size.height * share)
            drawRoundRect(color.copy(alpha = if (share >= 1f) 1f else if (share > 0f) 0.6f else 0.25f), topLeft = androidx.compose.ui.geometry.Offset(index * (bar + gap), size.height - height),
                size = androidx.compose.ui.geometry.Size(bar, height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
        }
    }
}

/**
 * « Pas encore de mesure » (mockup board SuiviVide, rule 46): what this section will hold, « Ajouter une mesure » and, for a
 * person, « Relier Health Connect ».
 */
@Composable private fun NoMeasureCard(enabled: Boolean, onAdd: () -> Unit, onConnectHealth: () -> Unit, health: Boolean) {
    CarnetCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(Icons.Outlined.ShowChart, Tint.BLUE.tone().let { it.copy(vivid = it.container, onVivid = it.content) }, 56.dp)
            Text("Pas encore de mesure", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text("Tension, pouls, glycémie, poids : chaque mesure a sa carte ici, et sa courbe dès la deuxième valeur.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            FilledTonalButton(onClick = onAdd, enabled = enabled, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Ajouter une mesure")
            }
            if (health) TextButton(onClick = onConnectHealth) { Text("Relier Health Connect") }
        }
    }
}
