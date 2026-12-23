package fr.carnetsante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.carnetsante.*
import fr.carnetsante.core.*
import fr.carnetsante.quick.QuickAction
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Everything the page draws, built once per snapshot and minute (its alerts and tiles once per day). [backup] gives the wording
 * of a backup alert; [showMood] and [showNight] switch the mood and the night of « Aujourd'hui » off (for an animal profile).
 */
data class HomeModel(val greeting: String, val date: String, val alerts: List<HomeAlert>, val doses: List<Dose>, val oneOffs: List<Entry>,
    val moods: List<Entry>, val night: Night?, val wakeDate: LocalDate, val tiles: List<HomeTile>, val now: ZonedDateTime,
    val showMood: Boolean = true, val showNight: Boolean = true, val backup: BackupState = BackupState(), val noted: NotedMood? = null,
    val appointments: List<Entry> = emptyList(),
    /** The medications named by « Noter une prise » (rule 35); without any, the row is absent and « Ajouter » keeps « Prise ». */
    val quickIntakes: List<String> = emptyList(),
    /** The ongoing pregnancy of the profile (rule 38): its section sits above « À venir ». */
    val pregnancy: PregnancyHome? = null,
    /** A baby's day (rule 40): its two rows replace the mood and the night, its four buttons those of « Ajouter ». */
    val baby: BabyHome? = null,
    /** The breastfeeding being timed for this profile: its green card heads the page. */
    val nursing: fr.carnetsante.nursing.RunningNursing? = null,
    /** Nothing noted yet in this carnet (rule 46): « Pour commencer » offers three first steps. */
    val empty: Boolean = false,
    /** Whether the profile is an animal's: « Pour commencer » then has no Health Connect. */
    val animal: Boolean = false)

/** A mood just saved by a face of Accueil: its [level] and its time, « 14:32 », shown with « Annuler » and « Détails ». */
data class NotedMood(val level: Int, val time: String)

/** What the page asks for; every callback is a plain lambda so the content can be tested without a view model. */
class HomeActions(val onAlert: (HomeAlert) -> Unit, val onAllowNotifications: () -> Unit, val onBackupLater: () -> Unit,
    val onAnswer: (Dose, String) -> Unit, val onOpenEntry: (String) -> Unit, val onMood: (Int) -> Unit, val onNightNote: () -> Unit,
    val onAddIntake: () -> Unit, val onAddMeasure: () -> Unit, val onAddDocument: () -> Unit, val onAddOther: () -> Unit,
    val onTile: (String) -> Unit, val onAllTracking: () -> Unit, val onMoodDetails: () -> Unit = {}, val onMoodUndo: () -> Unit = {}, val onAddAppointment: () -> Unit = {},
    val baby: BabyActions = BabyActions(), val onStartTreatment: () -> Unit = {}, val onConnectHealth: () -> Unit = {})

/** The model of Accueil for [profileId] at [now]: greeting, today's doses, moods and night, around [alerts] and [tiles] computed once a day. */
private fun homeModel(snapshot: Snapshot, profileId: String, now: ZonedDateTime, zone: ZoneId, backup: BackupState, alerts: List<HomeAlert>, tiles: List<HomeTile>): HomeModel {
    val today = now.toLocalDate()
    val doses = Reminders.dueOn(snapshot, profileId, today, zone)
    // Intakes of today that answer none of today's doses: written by hand, or for another day's dose.
    val answers = doses.mapNotNull { it.intake?.id }.toSet()
    val oneOffs = JournalData.intakes(snapshot, profileId).filter { it.id !in answers && Periods.localDay(it.date, zone) == today }
    val baby = BabyHomeData.of(snapshot, profileId, today, zone)
    val daily = HomeData.daily(snapshot, profileId) && baby == null
    val name = snapshot.profiles.find { it.id == profileId }?.name.orEmpty()
    return HomeModel(
        greeting = if (baby != null) BabyHomeData.title(name) else HomeData.greeting(name), date = HomeData.dateLine(today),
        alerts = alerts, doses = doses, oneOffs = oneOffs,
        moods = JournalData.moodsOn(snapshot, profileId, today, zone), night = Sleep.night(snapshot, profileId, today, zone), wakeDate = today,
        tiles = tiles, now = now, showMood = daily, showNight = daily, backup = backup,
        appointments = Appointments.upcoming(snapshot, profileId, today, zone, now.withZoneSameInstant(zone)),
        quickIntakes = QuickIntakes.list(snapshot, profileId, today).map { it.name },
        pregnancy = PregnancyUi.home(snapshot, profileId, today, zone),
        baby = baby,
        empty = snapshot.entries.none { it.active && it.profileId == profileId },
        animal = snapshot.isAnimal(profileId),
    )
}

/**
 * Accueil: today. What needs attention, what there is to do today and the common additions, without changing tab. It owns
 * the forms and dialogs these open; [onPick] opens the PDF picker, [onOpenSeries] a measure's series in Suivi, [onTracking]
 * the Suivi tab.
 */
@Composable fun HomeScreen(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onAllowNotifications: () -> Unit, onOpenSeries: (String) -> Unit, onTracking: () -> Unit,
    onConnectHealth: () -> Unit = {}) {
    // A face saves the mood at once (level and date); « Détails » then opens the saved note in its form, « Annuler » removes it.
    // The mood saved by the last face: its level, its date, and the id it was saved under, so it is found again exactly.
    var noted by remember { mutableStateOf<Triple<Int, String, String>?>(null) }
    var sleepNote by rememberDraft { mutableStateOf(false) }
    var newIntake by rememberDraft { mutableStateOf(false) }
    var addingMeasure by rememberDraft { mutableStateOf(false) }
    var newType by rememberDraft { mutableStateOf<String?>(null) }
    var adding by rememberDraft { mutableStateOf(false) }
    var newAppointment by rememberDraft { mutableStateOf(false) }
    var newEntry by rememberDraft { mutableStateOf<Category?>(null) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    var newMood by rememberDraft { mutableStateOf(false) }
    var openedKey by rememberDraft { mutableStateOf<String?>(null) }
    // Baby tracking (rule 40): a meal or diaper form (with the bottle type, or filled from the timer), the timer, a list page, a visit to book.
    var babyForm by rememberDraft { mutableStateOf<Pair<Category, String?>?>(null) }
    var finishing by rememberDraft { mutableStateOf<Finishing?>(null) }
    var nursingOpen by rememberDraft { mutableStateOf(false) }
    var babyPage by rememberDraft { mutableStateOf<Category?>(null) }
    var paleBooking by rememberDraft { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val running by remember(context) { fr.carnetsante.nursing.NursingTimers.state(context) }.collectAsStateWithLifecycle()
    // The timer belongs to one profile of one carnet: another profile, or the demo, shows nothing of it.
    val nursing = running?.takeIf { it.profileId == ui.selectedProfile && it.demo == ui.demo }
    // A timer of this carnet whose profile is gone (deleted, or a backup restored) could never be finished: it is dropped.
    LaunchedEffect(running, ui.snapshot.profiles, ui.demo) {
        val r = running ?: return@LaunchedEffect
        if (r.demo == ui.demo && ui.snapshot.profiles.isNotEmpty() && ui.snapshot.profiles.none { it.id == r.profileId })
            fr.carnetsante.nursing.NursingTimers.clear(context, startedAt = r.timer.startedAt)
    }
    // The export of the bar opens on the PDF; the backup alert on the encrypted backup.
    var exportFormat by rememberDraft { mutableStateOf<String?>(null) }
    val zone = ZoneId.systemDefault()
    // Ticks on each minute: « À venir » turns into « À confirmer » on time, and the page moves to the new day after midnight.
    val now by produceState(ZonedDateTime.now(zone)) { while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L); value = ZonedDateTime.now(zone) } }
    val backup by vm.backups.state.collectAsStateWithLifecycle()
    val notificationsOn = ui.reminderAccess.notifications
    // Alerts and tiles change with the day; the doses, the moods and the night with the minute.
    val today = now.toLocalDate()
    // Rule 54: just after midnight, a late dose of yesterday joins « À surveiller » only once it is « Sans réponse ».
    val early = if (now.hour < Reminders.LATE_HOURS + 1) now else null
    val alerts = remember(ui.snapshot, ui.selectedProfile, today, backup, notificationsOn, ui.shares.keys, ui.demo, early) {
        HomeData.alerts(ui.snapshot, ui.selectedProfile, today, zone, notificationsOn, BackupPolicy.advice(backup, today, ui.snapshot.profiles.any { p -> ui.shares[p.id].let { it == null || it.restored != null } } && !ui.demo),
            early ?: today.atStartOfDay(zone).plusHours(Reminders.LATE_HOURS))
    }
    val tiles = remember(ui.snapshot, ui.selectedProfile, today) { HomeData.tiles(ui.snapshot, ui.selectedProfile, today, zone) }
    // The note saved by the last face, once the vault has it (a replacing face revises it under the same id).
    val saved = remember(ui.snapshot, noted) {
        noted?.let { (_, _, id) -> ui.snapshot.entries.find { it.id == id && it.active } }
    }
    // The confirmation shows only once the note is in the vault, so a failed save is never presented as recorded.
    val model = remember(ui.snapshot, ui.selectedProfile, now, backup, alerts, tiles, noted, saved, ui.demo) {
        homeModel(ui.snapshot, ui.selectedProfile, now, zone, backup, alerts, tiles)
            .let { if (ui.demo) it.copy(date = "${it.date} · carnet d'exemple") else it }
            .copy(noted = noted?.takeIf { saved != null }?.let { (level, date, _) -> NotedMood(level, Dates.localDateTime(date)?.toLocalTime()?.let(Dates::time).orEmpty()) })
    }
    // The confirmation stays half a minute, then the faces are free again. A save that failed (its error is shown by the view
    // model) frees them at once.
    LaunchedEffect(noted) { if (noted != null) { delay(30_000); noted = null } }
    LaunchedEffect(ui.message) { if (ui.message != null && saved == null) noted = null }
    val treatments = remember(ui.snapshot, ui.selectedProfile) { HealthData.current(ui.snapshot, ui.selectedProfile, Category.TREATMENT) }
    // A widget button or an app shortcut (rule 27), once the vault is open and the widget's moods merged (not busy): its form.
    // The widget's « Ajouter des détails » opens the mood it shows; « Noter mon humeur » today's last mood, else a new one.
    LaunchedEffect(ui.quickAction, ui.busy, ui.selectedProfile, running) {
        val action = ui.quickAction ?: return@LaunchedEffect
        if (ui.busy || action == QuickAction.SEARCH || action == QuickAction.TODAY) return@LaunchedEffect
        if (action == QuickAction.MOOD && ui.snapshot.isAnimal(ui.selectedProfile)) return@LaunchedEffect
        // The baby widget: wait until the shell has opened a profile whose baby tracking is on (it consumes the action when none is).
        if (action.baby && ui.snapshot.profiles.none { it.id == ui.selectedProfile && BabyLog.enabled(ui.snapshot, it, LocalDate.now()) }) return@LaunchedEffect
        // The timer's notification: wait until the shell has opened the timer's profile (it consumes the action itself when the
        // timer is gone or belongs to the other carnet).
        if ((action == QuickAction.NURSING || action == QuickAction.NURSING_DONE) && nursing == null) return@LaunchedEffect
        // An appointment reminder: wait until the shell has opened the appointment's profile (it consumes the action when the appointment is gone).
        if (action == QuickAction.APPOINTMENT && ui.snapshot.entries.none { it.id == ui.quickEntry && it.profileId == ui.selectedProfile }) return@LaunchedEffect
        vm.consumeQuick()
        when (action) {
            QuickAction.MOOD -> {
                val day = LocalDate.now().toString()
                val shown = ui.quickEntry.takeIf { it.isNotEmpty() }?.let { id -> ui.snapshot.entries.find { it.id == id && it.active && it.category == Category.MOOD } }
                val last = shown ?: ui.snapshot.entries.filter { it.active && it.profileId == ui.selectedProfile && it.category == Category.MOOD && it.date.startsWith(day) }
                    .maxByOrNull { Dates.localDateTime(it.date) ?: java.time.LocalDateTime.MIN }
                if (last != null) editing = last else newMood = true
            }
            QuickAction.MEASURE -> addingMeasure = true
            QuickAction.INTAKE -> newIntake = true
            QuickAction.DOCUMENT -> onPick("pdf")
            QuickAction.NURSING -> if (nursing != null) nursingOpen = true
            QuickAction.NURSING_DONE -> if (nursing != null) finishing = finishNursing(context, zone)
            QuickAction.BABY_BREAST -> babyForm = Category.FEEDING to "breast"
            QuickAction.BABY_BOTTLE -> babyForm = Category.FEEDING to "bottle"
            QuickAction.BABY_DIAPER -> babyForm = Category.DIAPER to null
            QuickAction.APPOINTMENT -> detailId = ui.quickEntry
            else -> {}
        }
    }
    val actions = HomeActions(
        onAlert = { alert ->
            when (alert) {
                is HomeAlert.LowStock -> openedKey = alert.card.key
                is HomeAlert.AbnormalReport -> detailId = alert.report.id
                is HomeAlert.Booster -> detailId = alert.due.entry.id
                HomeAlert.NotificationsOff -> onAllowNotifications()
                is HomeAlert.Backup -> exportFormat = "backup"
                is HomeAlert.PaleStool -> detailId = alert.entry.id
                // Answered from its own buttons.
                is HomeAlert.UnansweredDose -> {}
            }
        },
        onAllowNotifications = onAllowNotifications, onBackupLater = vm::snoozeBackup,
        onAnswer = { dose, status -> vm.saveEntry(JournalData.doseInput(dose, status, nowDateTime())) },
        onOpenEntry = { detailId = it },
        onMood = { level ->
            val current = noted
            val replacing = saved
            if (current != null) {
                // Rule 17: another face touched while the confirmation shows replaces that note, at its own time. Until the vault
                // has the note, a touch waits: it would otherwise save a second one.
                val (_, date, id) = current
                if (replacing != null && level != Journal.level(replacing) &&
                    vm.saveEntry(ClinicalInput(Category.MOOD, "Humeur", replacing.date, value = level.toString()), replacing)) noted = Triple(level, date, id)
            } else {
                val date = nowDateTime()
                val id = newId()
                if (vm.saveEntry(ClinicalInput(Category.MOOD, "Humeur", date, value = level.toString()), extras = fr.carnetsante.EntryExtras(id = id))) noted = Triple(level, date, id)
            }
        },
        // « Annuler » takes the note back: it is removed, and the faces are free again.
        onMoodUndo = { saved?.let { vm.deleteEntry(it.id, false); noted = null } },
        onNightNote = { sleepNote = true },
        onAddIntake = { newIntake = true }, onAddMeasure = { addingMeasure = true }, onAddDocument = { onPick("pdf") }, onAddOther = { adding = true }, onAddAppointment = { newAppointment = true },
        onTile = onOpenSeries, onAllTracking = onTracking,
        onMoodDetails = { saved?.let { editing = it; noted = null } },
        baby = babyActions(ui, vm, context, zone, nursing, onForm = { babyForm = it }, onFinish = { finishing = it }, onOpenNursing = { nursingOpen = true },
            onPage = { babyPage = it }, onBook = { paleBooking = true }),
        onStartTreatment = { newEntry = Category.TREATMENT }, onConnectHealth = onConnectHealth,
    )
    // The same bar on the three tabs: on Accueil, the export is the carnet's.
    TabBarActions { IconButton(onClick = { exportFormat = "" }, enabled = !ui.busy) { Icon(Icons.Outlined.IosShare, "Exporter") } }
    // Rule 14: the one « Ajouter » floats bottom right, as on Suivi and Carnet; it steps aside while the page is read downwards.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    ShareRefresh(ui, vm, Modifier.fillMaxSize()) {
        HomeContent(model.copy(nursing = nursing), ui.busy, actions, listState, chip = { ShareFreshChip(ui) },
            banner = if (shareBannerShown(ui)) ({ ShareBanners(ui, vm) }) else null)
        HidingAddFab({ adding = true }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
    }
    if (adding) AddFlow(ui, vm, onPick, onAllowNotifications) { adding = false }

    // Opened only by « Noter ma nuit », when last night has no note yet.
    if (sleepNote) SleepNoteForm(null, model.wakeDate, model.night, noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note }, onDismiss = { sleepNote = false }) {
        if (vm.saveEntry(it)) sleepNote = false
    }
    if (newMood) MoodForm(null, null, onDismiss = { newMood = false }) { if (vm.saveEntry(it)) newMood = false }
    if (newIntake) IntakeForm(null, treatments, null, onDismiss = { newIntake = false }, warning = { vm.intakeWarning(it, null) }) { if (vm.saveEntry(it)) newIntake = false }
    if (addingMeasure) AddMeasureSheet(onDismiss = { addingMeasure = false }) { addingMeasure = false; newType = it }
    newType?.let { type ->
        EntryForm(null, if (type in HealthData.activityTypes) Category.ACTIVITY else Category.MEASURE, onDismiss = { newType = null }, fixedMeasure = type) { if (vm.saveEntry(it)) newType = null }
    }
    babyForm?.let { (category, type) -> VaultBabyForm(null, category, ui.selectedProfile, ui, vm, onClose = { babyForm = null }, initialType = type, onChronoStarted = { nursingOpen = true }) }
    finishing?.let { f ->
        // The timer is forgotten by the view model once the meal is in the vault, never before (a failed save keeps it).
        VaultBabyForm(null, Category.FEEDING, ui.selectedProfile, ui, vm, onClose = { finishing = null }, preset = f.details, presetStart = f.start,
            endsNursing = f.startedAt, presetNote = f.note)
    }
    if (nursingOpen) {
        val shown = nursing
        // Read from the timers themselves: a timer just started from the bottle form may not have reached [running] yet.
        if (shown == null) LaunchedEffect(Unit) {
            if (fr.carnetsante.nursing.NursingTimers.current(context)?.let { it.profileId == ui.selectedProfile && it.demo == ui.demo } != true) nursingOpen = false
        }
        else if (shown.timer.bottle) BottleScreen(shown, bottleContentLine(ui.snapshot, ui.selectedProfile, shown.content),
            BabyLog.feedings(ui.snapshot, ui.selectedProfile).lastOrNull { !it.second.breast }?.second, actions.baby.nursing, onBack = { nursingOpen = false })
        else NursingScreen(shown, BabyLog.feedings(ui.snapshot, ui.selectedProfile).lastOrNull { it.second.breast }?.second, actions.baby.nursing, onBack = { nursingOpen = false })
    }
    babyPage?.let { c -> BabyListPage(c, ui, vm, onBack = { babyPage = null }, onAllowNotifications = onAllowNotifications) }
    if (paleBooking) VaultEntryForm(null, ui, vm, onClose = { paleBooking = false }, initialCategory = Category.CONSULTATION,
        initialInput = ClinicalInput(Category.CONSULTATION, "", today.plusDays(1).toString(), details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, "reason" to "Selles décolorées")),
        onAllowNotifications = onAllowNotifications)
    if (newAppointment) VaultEntryForm(null, ui, vm, onClose = { newAppointment = false }, initialCategory = Category.CONSULTATION,
        initialInput = ClinicalInput(Category.CONSULTATION, "", today.plusDays(1).toString()), onAllowNotifications = onAllowNotifications)
    newEntry?.let { c ->
        VaultEntryForm(null, ui, vm, onClose = { newEntry = null }, initialCategory = c, onAllowNotifications = onAllowNotifications)
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications) } }
    editing?.let { e ->
        when (e.category) {
            Category.SLEEP -> {
                val day = runCatching { LocalDate.parse(e.date.take(10)) }.getOrDefault(model.wakeDate)
                SleepNoteForm(e, day, Sleep.night(ui.snapshot, ui.selectedProfile, day, zone), noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note },
                    onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null }
            }
            Category.INTAKE -> IntakeForm(e, treatments, null, onDismiss = { editing = null }, warning = { vm.intakeWarning(it, e.id) }) { if (vm.saveEntry(it, e)) editing = null }
            Category.MOOD -> MoodForm(e, null, onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null }
            // A report or a vaccine opened from « À surveiller ».
            else -> VaultEntryForm(e, ui, vm, onClose = { editing = null }, onAllowNotifications = onAllowNotifications)
        }
    }
    // Found again after each change: a rename or a merge gives the card another key. While a save is running the card may
    // have no key yet: the last one shown stays open meanwhile.
    val lastCard = remember { arrayOfNulls<DirectoryCard>(1) }
    openedKey?.let { key ->
        (Directory.cards(ui.snapshot, DirectoryKind.MEDICATION, ui.selectedProfile).find { it.key == key }?.also { lastCard[0] = it } ?: lastCard[0]?.takeIf { ui.busy })
            ?.let { card -> DirectoryDetails(card, ui, vm, onDismiss = { openedKey = null }, onAllowNotifications, onKey = { openedKey = it }) }
    }
    exportFormat?.let { initial -> ExportMenu(ui, vm, { exportFormat = null }, initial = initial.ifEmpty { null }, onQr = vm::openQrSummary) }
}

/**
 * The page itself (mockup boards Accueil, AccueilVide and AccueilBebe), in a fixed order: greeting (with « 3 points à surveiller »
 * when there are alerts), « Aujourd'hui », « À surveiller », « Grossesse », « À venir », « Pour commencer » for an empty carnet,
 * then the backup advice. A section with nothing to show is absent (rule 46); additions go through « Ajouter » (rule 14).
 */
@Composable fun HomeContent(model: HomeModel, busy: Boolean, actions: HomeActions, listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    chip: @Composable () -> Unit = {}, banner: (@Composable () -> Unit)? = null) {
    // The backup advice is not a health point: a neutral card at the end, out of « À surveiller » (rule 1 keeps rust for health).
    val backupAlert = model.alerts.filterIsInstance<HomeAlert.Backup>().firstOrNull()
    val alerts = model.alerts.filterNot { it is HomeAlert.Backup }
    val scope = rememberCoroutineScope()
    // One item per section, 24 dp apart with the top margin of its label (rule 16); a section that comes or goes slides the others instead of jumping.
    // The bottom padding leaves the last card clear of the « Ajouter » button.
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("greeting") {
            TabBand(bleed = 20.dp, top = 8.dp) {
                HomeGreeting(model.greeting, model.date)
                // Rule 50: the freshness of a shared profile, under the date.
                chip()
                // « 3 points à surveiller » on the band: one tap reaches the section, below « Aujourd'hui ».
                if (alerts.isNotEmpty()) AlertPill(alerts.size) { scope.launch { listState.animateScrollToItem(alertsIndex(model) + if (banner != null) 1 else 0) } }
            }
        }
        // Rule 50: what another phone sent, or the store out of reach (nothing for a profile not shared).
        banner?.let { b -> item("share") { Box(Modifier.animateItem()) { b() } } }
        model.nursing?.let { n -> item("nursing") { Box(Modifier.animateItem()) { NursingCard(n, actions.baby.nursing, actions.baby.onOpenNursing) } } }
        item("today") { Box(Modifier.animateItem()) { HomeToday(model, busy, actions) } }
        if (alerts.isNotEmpty()) item("alerts") { Box(Modifier.animateItem()) { HomeAlerts(alerts, model.backup, model.now.toLocalDate(), actions) } }
        model.pregnancy?.let { p -> item("pregnancy") { Box(Modifier.animateItem()) { HomePregnancy(p) { actions.onOpenEntry(p.entryId) } } } }
        // Without appointment, the section is absent: an appointment is added by « Ajouter » (rule 22).
        if (model.appointments.isNotEmpty()) item("appointments") { Box(Modifier.animateItem()) { HomeAppointments(model.appointments, model.now.toLocalDate(), actions, model.pregnancy?.visits.orEmpty()) } }
        if (model.empty && model.baby == null) item("start") { Box(Modifier.animateItem()) { HomeStart(model.animal, busy, actions) } }
        backupAlert?.let { b -> item("backup") { Box(Modifier.animateItem()) { BackupCard(b, model.backup, model.now.toLocalDate(), actions) } } }
    }
}

/** The index of « À surveiller » in the page: after the greeting, the timer's card and « Aujourd'hui ». */
private fun alertsIndex(model: HomeModel): Int = 2 + (if (model.nursing != null) 1 else 0)

/** « 3 points à surveiller » (mockup board Accueil): a white pill on the band, the rust disc of alerts, a chevron down. */
@Composable private fun AlertPill(count: Int, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = Color.White, contentColor = scheme.onErrorContainer, modifier = Modifier.padding(top = 12.dp).heightIn(min = 40.dp)) {
        Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(alertTone().vivid), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = alertTone().onVivid)
            }
            Text(if (count == 1) "1 point à surveiller" else "$count points à surveiller", style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(20.dp))
        }
    }
}

/**
 * « Pour commencer » of an empty carnet (mockup board AccueilVide, rule 46): three first steps, a treatment, a document and
 * Health Connect (not for an animal).
 */
@Composable private fun HomeStart(animal: Boolean, busy: Boolean, actions: HomeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Pour commencer")
        CarnetCard {
            Text("Votre carnet est vide. Commencez par ce qui vous sert le plus, le reste viendra au fil des jours.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp))
            ListRow("Ajouter un traitement", supporting = "Pour recevoir les rappels de prises", chevron = true, leading = { CategoryBadge(Category.TREATMENT) },
                onClick = { if (!busy) actions.onStartTreatment() })
            RowDivider()
            ListRow("Importer un document", supporting = "Ordonnance, compte rendu ou résultat en PDF", chevron = true, leading = { CategoryBadge(Category.DOCUMENT) },
                onClick = { if (!busy) actions.onAddDocument() })
            if (!animal) {
                RowDivider()
                ListRow("Relier Health Connect", supporting = "Pas, sommeil et tension mesurés par vos appareils", chevron = true,
                    leading = { IconBadge(Icons.Outlined.MonitorHeart, Tint.GREEN.tone()) }, onClick = actions.onConnectHealth)
            }
        }
    }
}

/** « Sauvegarde conseillée » (mockup board Accueil): a neutral card at the end, « Sauvegarder » and « Plus tard » under its text (rule 25). */
@Composable private fun BackupCard(alert: HomeAlert.Backup, backup: BackupState, today: LocalDate, actions: HomeActions) {
    CarnetCard {
        ListRow(BackupPolicy.title(backup, alert.advice, today), supporting = BackupPolicy.text(backup, alert.advice), leading = { IconBadge(Icons.Outlined.CloudUpload, Tint.GREY.tone()) })
        Row(Modifier.padding(start = 68.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { actions.onAlert(alert) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Sauvegarder") }
            TextButton(onClick = actions.onBackupLater, modifier = Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) { Text("Plus tard") }
        }
    }
}

/** « Bonjour Sam » and the date in full. */
@Composable private fun HomeGreeting(greeting: String, date: String) {
    Column {
        Text(greeting, style = MaterialTheme.typography.headlineMedium)
        Text(date, style = MaterialTheme.typography.bodyMedium, color = mutedInk())
    }
}

/** The icon of an alert (rule 43): white on a full rust disc, on the alert card. */
@Composable private fun AlertBadge(icon: ImageVector) = IconBadge(icon, alertTone())

/** One row of « À surveiller »: what it says and where a tap leads. */
@Composable private fun AlertRow(alert: HomeAlert, backup: BackupState, today: LocalDate, actions: HomeActions) {
    val open = { actions.onAlert(alert) }
    when (alert) {
        is HomeAlert.LowStock -> {
            // « Doliprane bientôt épuisé » or « Doliprane épuisé », then what is left.
            ListRow("${alert.card.name} ${if (alert.stock.remaining <= 0.0) "épuisé" else "bientôt épuisé"}", supporting = stockLine(alert.card, alert.stock), onClick = open, chevron = true,
                leading = { AlertBadge(Icons.Outlined.Inventory2) })
        }
        is HomeAlert.AbnormalReport -> ListRow(if (alert.count > 1) "${alert.count} résultats hors normes" else "1 résultat hors normes",
            supporting = "${alert.report.title} · ${day(alert.report)}", onClick = open, chevron = true, leading = { AlertBadge(Icons.Outlined.ArrowUpward) })
        is HomeAlert.Booster -> ListRow(alert.due.entry.title, supporting = boosterText(alert.due, today), onClick = open, chevron = true,
            leading = { AlertBadge(Category.VACCINE.icon) })
        // Rule 54 (board AccueilPriseSansReponse): yesterday's dose without answer, its disc ringed in rust, « Pris » and « Pas pris » under it.
        is HomeAlert.UnansweredDose -> Column {
            val dose = alert.dose
            val time = Dates.time(dose.scheduled.toLocalTime())
            ListRow("${dose.treatment.title} : prise sans réponse", supporting = listOfNotNull("Hier à $time", Clinical.details(dose.treatment)["dose"]?.takeIf { it.isNotBlank() }).joinToString(" · "),
                leading = { UnansweredDisc(ring = MaterialTheme.colorScheme.onErrorContainer, glyph = MaterialTheme.colorScheme.onErrorContainer) })
            DoseAnswers("${dose.treatment.title} d'hier $time", busy = false) { status -> actions.onAnswer(dose, status) }
        }
        // Rule 40: the carnet's sentence, then booking a visit or « C'est vu », which ends the alert.
        is HomeAlert.PaleStool -> Column {
            ListRow("Selles décolorées notées", supporting = "${BabyUi.colorLabel(alert.diaper.color.orEmpty())} · ${paleWhen(alert.diaper)}. ${BabyLog.PALE_NOTICE}",
                onClick = open, chevron = true, leading = { AlertBadge(BabyGlyphs.Stool) })
            Row(Modifier.padding(start = 68.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { actions.baby.onPaleBook(alert.entry) }, modifier = Modifier.heightIn(min = 48.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("Rendez-vous à prendre") }
                TextButton(onClick = { actions.baby.onPaleSeen(alert.entry) }, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("C'est vu") }
            }
        }
        // Its action under the text too: beside it, « Autoriser » pushed the title onto two lines (rule 25).
        HomeAlert.NotificationsOff -> Column {
            ListRow("Les notifications sont désactivées", supporting = "Les rappels ne s'afficheront pas", onClick = open, leading = { AlertBadge(Icons.Outlined.NotificationsOff) })
            Row(Modifier.padding(start = 68.dp, end = 16.dp, bottom = 12.dp)) {
                OutlinedButton(onClick = actions.onAllowNotifications, modifier = Modifier.heightIn(min = 48.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("Autoriser") }
            }
        }
        // Its actions under the text, so the title is never cut (rule 25), and the action it asks for, not only « Plus tard ».
        is HomeAlert.Backup -> Column {
            ListRow(BackupPolicy.title(backup, alert.advice, today), supporting = BackupPolicy.text(backup, alert.advice), leading = { AlertBadge(Icons.Outlined.Shield) })
            Row(Modifier.padding(start = 68.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = open, modifier = Modifier.heightIn(min = 48.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("Sauvegarder") }
                TextButton(onClick = actions.onBackupLater, modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text("Plus tard") }
            }
        }
    }
}

/** « À surveiller »: one card, one row per alert; beyond [HomeData.ALERT_ROWS], a last row shows the others in place. */
@Composable private fun HomeAlerts(alerts: List<HomeAlert>, backup: BackupState, today: LocalDate, actions: HomeActions) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = if (expanded || alerts.size <= HomeData.ALERT_ROWS) alerts else alerts.take(HomeData.ALERT_ROWS)
    val hidden = alerts.size - shown.size
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("À surveiller", color = MaterialTheme.colorScheme.error)
        CarnetCard(color = MaterialTheme.colorScheme.errorContainer, border = false) {
            shown.forEachIndexed { index, alert -> if (index > 0) RowDivider(); AlertRow(alert, backup, today, actions) }
            if (hidden > 0) {
                RowDivider()
                ListRow(if (hidden == 1) "Voir l'autre" else "Voir les $hidden autres", strong = false, onClick = { expanded = true }, chevron = true)
            }
        }
    }
}

/**
 * « Aujourd'hui »: the doses and the intakes of the day, the mood faces and today's notes, and last night. Each block is
 * absent on its own: no dose nor intake today, or [HomeModel.showMood] / [HomeModel.showNight] off.
 */
@Composable private fun HomeToday(model: HomeModel, busy: Boolean, actions: HomeActions) {
    // Doses and intakes written by hand, in the order of the day.
    val rows = model.doses.map { it.scheduled.toInstant() to (it as Any) } + model.oneOffs.map { (HealthData.instant(it) ?: Instant.EPOCH) to (it as Any) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Aujourd'hui")
        CarnetCard {
            // A divider before each block but the first.
            var drawn = false
            rows.sortedBy { it.first }.forEach { (_, row) ->
                if (drawn) RowDivider(); drawn = true
                if (row is Dose) DoseRow(row, model.now, busy, onAnswer = { actions.onAnswer(row, it) }, onOpen = { actions.onOpenEntry(it.id) })
                else (row as Entry).let { e -> IntakeRow(e) { actions.onOpenEntry(e.id) } }
            }
            // « Noter une prise » (rule 35): one row naming the usual medications, which opens the intake form with the first one chosen.
            // Always there but for a baby (mockup boards Accueil and AccueilVide): « Ajouter » no longer has its own « Prise » button.
            if (model.baby == null) {
                if (drawn) RowDivider(); drawn = true
                ListRow("Noter une prise", supporting = if (model.quickIntakes.isEmpty()) "Un médicament pris aujourd'hui" else "${model.quickIntakes.joinToString(", ")} ou un autre", chevron = true,
                    leading = { IconBadge(Icons.Outlined.Add, Category.INTAKE.tone()) }, onClick = { if (!busy) actions.onAddIntake() })
            }
            if (model.showMood) {
                if (drawn) RowDivider(); drawn = true
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Comment allez-vous aujourd'hui ?", style = MaterialTheme.typography.titleMedium)
                    // One touch saves the mood; the face stays chosen while the confirmation shows.
                    MoodPicker(model.noted?.level, { if (!busy) actions.onMood(it) }, showPrompt = false)
                    AnimatedVisibility(model.noted != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                        model.noted?.let { NotedMoodStrip(it, busy, actions.onMoodUndo, actions.onMoodDetails) }
                    }
                }
                model.moods.forEach { e -> RowDivider(); MoodRow(e) { actions.onOpenEntry(e.id) } }
            }
            if (model.showNight) {
                if (drawn) RowDivider(); drawn = true
                NightRow(model.night, busy, actions)
            }
            model.baby?.let { baby ->
                if (drawn) RowDivider(); drawn = true
                BabyTodayRows(baby, model.nursing, model.now, actions.baby)
                BabyGestures(baby, model.nursing?.takeIf { !it.timer.bottle } != null, model.nursing?.timer?.bottle == true, busy, actions.baby)
            }
        }
    }
}

/**
 * « Bien, noté à 14:32 » under the faces (board Main, rule 17), with « Annuler » to take the note back and « Détails » to open
 * the full form on it.
 */
@Composable private fun NotedMoodStrip(noted: NotedMood, busy: Boolean, onUndo: () -> Unit, onDetails: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.surfaceContainerHigh)
        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = scheme.primary)
        Text(buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(JournalData.levelLabel(noted.level)) }
            append(if (noted.time.isEmpty()) ", noté" else ", noté à ${noted.time}")
        }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        // Both wait for the save to finish: the note must exist before it is removed or its form opens.
        TextButton(onClick = onUndo, enabled = !busy, contentPadding = PaddingValues(horizontal = 10.dp)) {
            Text("Annuler", fontWeight = FontWeight.SemiBold, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
        }
        TextButton(onClick = onDetails, enabled = !busy, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Détails", fontWeight = FontWeight.SemiBold) }
    }
}

/** Last night as one row: its duration when known, then the note, or « Noter ma nuit » to write it. */
@Composable private fun NightRow(night: Night?, busy: Boolean, actions: HomeActions) {
    val note = night?.note
    val title = if (night != null && night.sessions.isNotEmpty()) "Nuit dernière · ${Sleep.duration(night.asleepMinutes)}" else "Nuit dernière"
    val supporting = if (note == null) "Noter ma nuit" else listOf(Journal.summary(note), note.notes).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "Voir ma note" }
    ListRow(title, supporting = supporting, chevron = true, leading = { IconBadge(Icons.Outlined.Bedtime, Category.SLEEP.tone()) },
        onClick = { if (note != null) actions.onOpenEntry(note.id) else if (!busy) actions.onNightNote() })
}

/**
 * « À venir » (mockup « Accueil », rule 22): « + Rendez-vous » on its label, then the next appointments, those booked soonest
 * first, then those to book, each with when it is and what is left to prepare; beyond [Appointments.HOME_ROWS], a last row
 * shows the others in place. Without appointment, only the label and its action.
 */
@Composable private fun HomeAppointments(appointments: List<Entry>, today: LocalDate, actions: HomeActions, pregnancyVisits: Set<String> = emptySet()) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = if (expanded || appointments.size <= Appointments.HOME_ROWS) appointments else appointments.take(Appointments.HOME_ROWS)
    val hidden = appointments.size - shown.size
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("À venir")
        CarnetCard {
            shown.forEachIndexed { index, e -> if (index > 0) RowDivider(); AppointmentRow(e, today, note = "Suivi de grossesse".takeIf { e.id in pregnancyVisits }) { actions.onOpenEntry(e.id) } }
            if (hidden > 0) {
                RowDivider()
                ListRow(if (hidden == 1) "Voir l'autre rendez-vous" else "Voir les $hidden autres rendez-vous", strong = false, onClick = { expanded = true }, chevron = true)
            }
        }
    }
}

/** The font scale from which a row of the page is laid out for a very large font (Android offers up to 2,0). */
private const val LARGE_FONT = 1.5f

/** A tile: the label, the date on its own line, the last value, and the 30-day sparkline when there are two points. Read as « label, value, date ». */
@Composable internal fun TileCard(tile: HomeTile, modifier: Modifier, onClick: (() -> Unit)?) {
    val label = HealthData.label(tile.type)
    val description = "$label, ${tile.value}, ${tile.date}"
    CarnetCard(modifier, onClick = onClick) {
        Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column {
                MiddleText(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                MiddleText(tile.date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            MiddleText(tile.value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            if (tile.points.size >= 2) Sparkline(tile.points, Modifier.padding(top = 4.dp).fillMaxWidth().height(28.dp), color = measureTone(tile.type).line)
        }
    }
}


/** « sam. 12 déc. à 09:10 »: when a pale stool was noted. */
private fun paleWhen(d: BabyLog.Diaper): String {
    val local = d.at.atZoneSameInstant(ZoneId.systemDefault())
    val day = local.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.FRENCH))
    return "$day à ${Dates.time(local.toLocalTime())}"
}

/**
 * The gestures of a baby's day in « Aujourd'hui » (mockup board AccueilBebe, rule 40): Tétée (the breast to offer under it, or
 * « en cours »), Biberon (« en cours » while a bottle is timed, board AccueilBebeBiberon) and Couche. Tétée starts the timer at
 * once; while a timer runs, its button opens it. The rest goes through « Ajouter ».
 */
@Composable private fun BabyGestures(baby: BabyHome, running: Boolean, bottleRunning: Boolean, busy: Boolean, actions: BabyActions) {
    val nursing = if (running) "en cours" else baby.breastToOffer?.let { "sein ${BabyUi.sideLabel(it)}" }
    val buttons: List<Triple<Pair<String, String?>, Pair<ImageVector, Category>, () -> Unit>> = listOf(
        Triple("Tétée" to nursing, BabyGlyphs.Drop to Category.FEEDING, if (running) actions.onOpenNursing else actions.onBreastfeeding),
        Triple("Biberon" to "en cours".takeIf { bottleRunning }, BabyGlyphs.Bottle to Category.FEEDING, if (bottleRunning) actions.onOpenNursing else actions.onBottle), Triple("Couche" to null, BabyGlyphs.Diaper to Category.DIAPER, actions.onDiaper))
    // With a very large font three buttons side by side cut their words: one per row.
    val perRow = if (LocalDensity.current.fontScale >= LARGE_FONT) 1 else 3
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons.chunked(perRow).forEach { line ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { (label, look, onClick) ->
                    Surface(onClick = { if (!busy) onClick() }, enabled = !busy, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Column(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(horizontal = 4.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconBadge(look.first, look.second.tone())
                            MiddleText(label.first, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2)
                            label.second?.let { MiddleText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}

/** A timed meal being finished: the meal form's fields and start, and the timer they come from (its start, to forget only that one). */
data class Finishing(val details: Map<String, String>, val start: String, val startedAt: Long, val note: String = "")

/**
 * « Terminer »: stops the timer (already stopped when it came from the notification, with its end time) and fills the meal
 * form from it. The timer stays, stopped, until that meal is saved.
 */
private fun finishNursing(context: android.content.Context, zone: ZoneId): Finishing? {
    val timers = fr.carnetsante.nursing.NursingTimers
    timers.finish(context)
    val r = timers.current(context) ?: return null
    val end = r.endAt(System.currentTimeMillis())
    if (!r.timer.bottle) return Finishing(r.timer.details(end, zone), r.timer.start(zone), r.timer.startedAt)
    return bottleFinishing(r, r.timer.bottleDetails(end, zone, r.content ?: "formula"), zone)
}

/** A timed bottle's form: what was typed before its timer started (kept in memory), then the timer's content and times. */
private fun bottleFinishing(r: fr.carnetsante.nursing.RunningNursing, details: Map<String, String>, zone: ZoneId): Finishing {
    val draft = fr.carnetsante.nursing.NursingTimers.bottleDraftOf(r.timer.startedAt, r)
    return Finishing(draft?.details.orEmpty() + details, r.timer.start(zone), r.timer.startedAt, draft?.note.orEmpty())
}

/** « Lait infantile · Lait 1er âge »: what a timed bottle holds, with the name of the last bottle of that milk. */
private fun bottleContentLine(snapshot: Snapshot, profileId: String, content: String?): String {
    val code = content ?: "formula"
    val label = BabyUi.bottleContents.find { it.code == code }?.label ?: "Biberon"
    val name = if (code == "formula" || code == "other") BabyLog.lastMilkName(snapshot, profileId, code) else ""
    return listOf(label, name).filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * The actions of a baby's Accueil (rule 40). Tétée starts the timer on the breast to offer and shows its card; Terminer pauses
 * it and opens the meal form filled from it ([onFinish]: the form's fields and the start); the timer is forgotten once that
 * meal is saved. « C'est vu » marks a pale stool seen; « Rendez-vous à prendre » opens a visit to book ([onBook]).
 */
private fun babyActions(
    ui: UiState, vm: CarnetViewModel, context: android.content.Context, zone: ZoneId, nursing: fr.carnetsante.nursing.RunningNursing?,
    onForm: (Pair<Category, String?>) -> Unit, onFinish: (Finishing) -> Unit, onOpenNursing: () -> Unit,
    onPage: (Category) -> Unit, onBook: () -> Unit,
): BabyActions {
    val timers = fr.carnetsante.nursing.NursingTimers
    return BabyActions(
        onBreastfeeding = {
            // One timer at a time (rule 40), and a real one is never replaced from the demo carnet: it says so rather than doing nothing.
            val other = timers.current(context)
            if (!timers.start(context, ui.selectedProfile, ui.demo, BabyLog.breastToOffer(ui.snapshot, ui.selectedProfile) ?: "left", ui.snapshot.profiles.mapTo(HashSet()) { it.id }) && other != null)
                vm.message(when {
                    ui.demo && !other.demo -> "Un chrono est en cours dans votre carnet : terminez-le avant d'en lancer un dans la démo."
                    other.timer.bottle && other.profileId == ui.selectedProfile -> "Un biberon est chronométré : terminez-le avant de lancer une tétée."
                    other.profileId != ui.selectedProfile -> "Un chrono est en cours sur un autre profil : terminez-le d'abord."
                    else -> "Une tétée est déjà chronométrée."
                })
        },
        onBottle = { onForm(Category.FEEDING to "bottle") }, onDiaper = { onForm(Category.DIAPER to null) },
        onMeals = { onPage(Category.FEEDING) }, onDiapers = { onPage(Category.DIAPER) }, onOpenNursing = onOpenNursing,
        nursing = NursingActions(
            onSwitch = { timers.switch(context) }, onPause = { timers.pause(context) }, onResume = { timers.resume(context) },
            onFinish = { if (nursing != null) finishNursing(context, zone)?.let(onFinish) },
            // « Annuler ce chrono » keeps the bottle (board BiberonEnCours): its form opens again, from its start, without an end.
            onCancel = {
                val r = timers.current(context)
                timers.clear(context)
                if (r != null && r.timer.bottle) onFinish(bottleFinishing(r, r.timer.bottleDetails(System.currentTimeMillis(), zone, r.content ?: "formula") - BabyLog.END, zone))
            },
        ),
        onPaleBook = { onBook() },
        onPaleSeen = { e -> vm.markPaleSeen(e.id) },
    )
}
