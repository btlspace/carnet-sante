package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Input
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.carnetsante.*
import fr.carnetsante.core.*
import fr.carnetsante.quick.QuickAction

private data class Tab(val title: String, val icon: ImageVector)
private val tabs = ShellTabs.titles.zip(listOf(Icons.Outlined.Home, Icons.Outlined.Insights, Icons.Outlined.MedicalInformation)) { title, icon -> Tab(title, icon) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CarnetApp(
    vm: CarnetViewModel, onUnlock: () -> Unit, onUnlockWithCode: () -> Unit = onUnlock, onRecoverLost: () -> Unit = {}, onPick: (String) -> Unit, onHealthPermission: () -> Unit, onHealthSettings: () -> Unit, onPrivacy: () -> Unit,
    onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit, onSystemFlow: (Boolean) -> Unit = {},
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    if (!ui.unlocked) { LockScreen(ui, onUnlock, onUnlockWithCode, onRestoreLost = { onPick("lostrestore") }, onRecoverLost = onRecoverLost); return }
    // B1: what the forms hold outlives a rebuilt screen, and a lock while a changed form is open.
    KeepDrafts(vm.drafts, keepAll = { vm.ui.value.unlocked }) {
        // A trip to the phone's settings from a refused camera (rule 57) is not leaving the app.
        // Rule 56: the « Annuler » bar of a deletion, for the shell and every page or dialog opened over it.
        val removal = ui.removal
        val removalBar = remember(removal) { removal?.let { r -> RemovalBarState(r) { vm.undoRemoval(r.key) } } }
        CompositionLocalProvider(LocalSystemFlow provides onSystemFlow, LocalRemovalBar provides removalBar) {
            UnlockedCarnet(vm, onPick, onHealthPermission, onHealthSettings, onPrivacy, onAllowNotifications, onAllowExactAlarms, onSystemFlow)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun UnlockedCarnet(
    vm: CarnetViewModel, onPick: (String) -> Unit, onHealthPermission: () -> Unit, onHealthSettings: () -> Unit, onPrivacy: () -> Unit,
    onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit, onSystemFlow: (Boolean) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val drafts = vm.drafts
    val onboarded by vm.onboarding.done.collectAsStateWithLifecycle()
    // The demo carnet (rule 29) is opened from the tour, which comes back once it is quit. A document received meanwhile is
    // shown, read and classified first, as an import is (a reading, its form or « Classer le document »).
    if (!onboarded && !ui.demo && ui.pendingPdf == null && ui.scan == null && ui.read == null && ui.importFailure == null && ui.preview == null && ui.reminderPrompt == null) { Onboarding(ui, vm, onPick, onAllowNotifications, onAllowExactAlarms, onSystemFlow); return }
    // In the demo, nothing comes in from a file, not even a PDF joined to a record: it would vanish with the demo.
    val pick: (String) -> Unit = remember(ui.demo, onPick) { { kind -> if (ui.demo && kind.substringBefore(':') in setOf("pdf", "fhir", "restore", "attach", "qrimage", "paperpdf", "paperphotos")) vm.message(DemoLimits.IMPORT) else onPick(kind) } }
    var quittingDemo by rememberDraft { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(ShellTabs.HOME) }
    // The profile page (identity, body metrics, Health Connect) and the settings page: both opened from the profile menu, full
    // screen, without tabs (maquette, rule 28). Only one of them is open at a time.
    var profilePage by rememberSaveable { mutableStateOf(false) }
    var settingsPage by rememberSaveable { mutableStateOf(false) }
    // Réglages opened on « Partage du profil » (the shared line of the profile menu).
    var shareStart by rememberSaveable { mutableStateOf(false) }
    // « Voir » of the banner « nouveautés reçues » (rule 50): the Carnet tab opens on its Historique.
    var historyRequested by rememberSaveable { mutableStateOf(false) }
    val page = profilePage || settingsPage
    // The search replaces the tab's content and turns the bar into its field.
    var searching by rememberSaveable { mutableStateOf(false) }
    // Back on the home of Suivi or Carnet shows Accueil; on Accueil it leaves the app. Registered before the tab content, so a
    // page opened inside a tab, whose handler is registered later, closes first; the profile page and the search never overlap it.
    TabHomeBack(tab, enabled = !page && !searching) { tab = it }
    BackHandler(enabled = page) { profilePage = false; settingsPage = false }
    // Declared after the profile page's handler so it wins.
    BackHandler(enabled = searching) { searching = false }
    // A page of Suivi asked from Accueil (a tile's series): consumed by Suivi once shown.
    var seriesTarget by rememberDraft { mutableStateOf<String?>(null) }
    // The tab home's state (Résumé or Historique, open page, scroll) is kept while the search or the profile page covers it,
    // and dropped when another tab or profile is shown, which still opens on its home.
    val tabStates = rememberSaveableStateHolder()
    val tabKey = "${ui.selectedProfile}/$tab"
    var shownTabKey by rememberSaveable { mutableStateOf(tabKey) }
    // Rule 56: another tab or profile validates a deletion still waiting for « Annuler ».
    LaunchedEffect(tabKey) { if (shownTabKey != tabKey) { vm.commitRemoval(); tabStates.removeState(shownTabKey); shownTabKey = tabKey } }
    // Every change of profile (sheet, profile page, new profile, reminder) lands on Accueil; the sheet also sets it at once,
    // so the other tab of the new profile never shows. Saved, so neither the first composition nor a rotation counts as a change.
    var shownProfile by rememberSaveable { mutableStateOf(ui.selectedProfile) }
    LaunchedEffect(ui.selectedProfile) { if (shownProfile != ui.selectedProfile) { shownProfile = ui.selectedProfile; tab = ShellTabs.HOME } }
    var profileSheet by rememberDraft { mutableStateOf(false) }
    var sendingPapers by rememberDraft { mutableStateOf(false) }
    var profileForm by rememberDraft { mutableStateOf(false) }
    var editingProfile by rememberDraft { mutableStateOf<Profile?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val bar = remember { ShellBarState() }
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }
    // A reminder notification was tapped: its dose is answered from Accueil.
    // B1: a changed form stays where it is, the dose is answered over it.
    LaunchedEffect(ui.reminderPrompt) { if (ui.reminderPrompt != null && !drafts.changed) { profilePage = false; settingsPage = false; searching = false; tab = ShellTabs.HOME } }
    // A widget button or an app shortcut (rule 27): the search here; the forms on Accueil, which consumes the action. The mood
    // is a person's: on an animal's carnet, the person's Accueil opens instead.
    val context = androidx.compose.ui.platform.LocalContext.current
    // B1: while a changed form is open, the action waits until it is saved or left, so nothing typed is lost under it.
    LaunchedEffect(ui.quickAction, drafts.changed) {
        val action = ui.quickAction ?: return@LaunchedEffect
        if (drafts.changed) return@LaunchedEffect
        profilePage = false; settingsPage = false; searching = action == QuickAction.SEARCH; tab = ShellTabs.HOME
        if (action == QuickAction.SEARCH || action == QuickAction.TODAY) vm.consumeQuick()
        // The timer's notification opens the profile it is for.
        if (action == QuickAction.NURSING || action == QuickAction.NURSING_DONE) {
            val running = fr.carnetsante.nursing.NursingTimers.current(context)
            if (running == null || running.demo != ui.demo || ui.snapshot.profiles.none { it.id == running.profileId }) vm.consumeQuick()
            else if (running.profileId != ui.selectedProfile) vm.selectProfile(running.profileId)
        }
        // An appointment reminder (rule 54): the appointment opens on its profile's Accueil.
        if (action == QuickAction.APPOINTMENT) {
            val entry = ui.snapshot.entries.find { it.id == ui.quickEntry && it.active && fr.carnetsante.core.Appointments.isVisit(it) }
            if (entry == null) { vm.consumeQuick(); vm.message(if (ui.demo) "Ce rappel concerne votre carnet : quittez la démo pour voir le rendez-vous." else "Ce rendez-vous n'est plus dans le carnet.") }
            else if (entry.profileId != ui.selectedProfile) vm.selectProfile(entry.profileId)
        }
        if (action == QuickAction.MOOD) {
            val person = QuickAccess.moodProfile(ui.snapshot, ui.selectedProfile)
            if (person.isEmpty()) vm.consumeQuick() else if (person != ui.selectedProfile) vm.selectProfile(person)
        }
        // The baby widget: the selected baby, else the first profile whose baby tracking is on; without one, it says where to turn it on.
        if (action.baby) {
            val baby = QuickAccess.babyProfile(ui.snapshot, ui.selectedProfile, java.time.LocalDate.now())
            if (baby.isEmpty()) { vm.consumeQuick(); vm.message("Aucun profil n'a le suivi bébé : activez-le sur la page Profil du bébé.") }
            else if (baby != ui.selectedProfile) vm.selectProfile(baby)
        }
    }
    // A share invitation read by the scanner of « Ajouter au carnet » is answered on Réglages › Partage du profil.
    LaunchedEffect(ui.invite != null) { if (ui.invite != null) { profilePage = false; searching = false; settingsPage = true } }
    LaunchedEffect(ui.restored != null) { if (ui.restored != null) { profilePage = false; searching = false; settingsPage = true } }
    // A recovery key read by the scanner (rule 51) is answered on Réglages: « Retrouver mon carnet ».
    LaunchedEffect(ui.recovery != null) { if (ui.recovery != null) { profilePage = false; searching = false; settingsPage = true } }
    LaunchedEffect(ui.message) {
        val message = ui.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Long)
        vm.message(null)
    }
    // A task that succeeded says so briefly, with a check: « Mesure enregistrée ».
    LaunchedEffect(ui.notice) {
        val notice = ui.notice ?: return@LaunchedEffect
        snackbar.showSnackbar(Confirmation(notice))
        vm.notice(null)
    }
    // The home of a tab wears the green band (rule 43): the bar and what sits under it, down to the title in the tab's list.
    val band = profile != null && !page && !searching && bar.page == null
    DisposableEffect(band) { bandUnderStatusBar.value = band; onDispose { bandUnderStatusBar.value = false } }
    // The one top bar: the tab's home, or the last page opened (SubHeader registers it through LocalShellBar).
    CompositionLocalProvider(LocalShellBar provides bar, LocalPicker provides pick, LocalDemoRefusal provides if (ui.demo) vm::message else null) { Scaffold(
        topBar = {
            Column(if (band) Modifier.background(tabBandColor()) else Modifier) { CompositionLocalProvider(LocalOnBand provides band) {
                ShellTopBar(
                    bar, band,
                    home = {
                        if (profile != null) ProfileSwitcher(profile, shared = profile.id in ui.shares) { profileSheet = true }
                        else Text("Carnet Santé", fontWeight = FontWeight.SemiBold)
                    },
                    homeActions = {
                        if (profile != null) IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, "Rechercher dans le carnet") }
                        if (profile != null && !searching && !page) bar.tabActions?.invoke(this)
                        IconButton(onClick = vm::lock) { Icon(Icons.Outlined.Lock, "Verrouiller le carnet") }
                    },
                )
                if (ui.demo) DemoBanner(ui.busy) { quittingDemo = true }
                TaskBanner(ui.busy, ui.task)
                if (ui.syncing) SyncBanner(ui.syncStep)
            } }
        },
        bottomBar = {
            if (!page) NavigationBar {
                tabs.forEachIndexed { index, item ->
                    val on = ShellTabs.valid(tab) == index
                    // Rule 43: the tab shown wears a full green pill under a light icon, and its name in bold.
                    NavigationBarItem(selected = on, onClick = { tab = index; searching = false }, icon = { Icon(item.icon, null) },
                        label = { Text(item.title, fontWeight = if (on) FontWeight.Bold else null) },
                        colors = MaterialTheme.colorScheme.let { NavigationBarItemDefaults.colors(indicatorColor = it.primary, selectedIconColor = it.onPrimary, selectedTextColor = it.onPrimaryContainer) })
                }
            }
        },
        snackbarHost = { Column { RemovalBar(); SnackbarHost(snackbar) { data -> CarnetSnackbar(data) } } },
    ) { padding ->
        val names = remember(ui.snapshot, ui.selectedProfile) {
            val forms = ui.snapshot.directory.filter { it.kind == DirectoryKind.MEDICATION && it.profileId == ui.selectedProfile && it.form.isNotBlank() }
                .flatMap { item -> Directory.keys(item).map { it to item.form } }.toMap()
            DirectoryNames(Directory.practitionerNames(ui.snapshot, ui.selectedProfile), Directory.medicationNames(ui.snapshot, ui.selectedProfile), HealthData.examMeasureNames(ui.snapshot, ui.selectedProfile),
                forms, QuickIntakes.list(ui.snapshot, ui.selectedProfile, java.time.LocalDate.now()))
        }
        val adultSince = remember(ui.snapshot.profiles, ui.selectedProfile) { adultSince(ui.snapshot, ui.selectedProfile) }
        val fresh = remember(ui.shareFresh, ui.selectedProfile, ui.snapshot) { ui.shareFresh[ui.selectedProfile]?.entries(ui.snapshot).orEmpty() }
        val shareNav = remember {
            ShareNav(openShare = { profileSheet = false; searching = false; profilePage = false; shareStart = true; settingsPage = true },
                openHistory = { searching = false; historyRequested = true; tab = ShellTabs.RECORD }, openResume = vm::openResume)
        }
        CompositionLocalProvider(LocalDirectoryNames provides names, LocalAdultSince provides adultSince, LocalAnimalProfile provides isAnimal(ui.snapshot, ui.selectedProfile), LocalShareNav provides shareNav, LocalFreshEntries provides fresh) { Box(Modifier.padding(padding).fillMaxSize()) {
            if (settingsPage) SettingsScreen(ui, vm, pick, onHealthPermission, onHealthSettings, onPrivacy, onAllowNotifications, onAllowExactAlarms, onBack = { settingsPage = false }, onSystemFlow = onSystemFlow, openShare = shareStart)
            else if (profilePage) key(ui.selectedProfile) {
                ProfileScreen(ui, vm, onEditProfile = { editingProfile = it; profileForm = true }, onBack = { profilePage = false })
            } else if (profile == null) {
                // Without a profile, the page still leads to the settings: restoring a backup, importing.
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                    EmptyState("Bienvenue dans votre carnet", "Commencez par votre profil, puis ajoutez ceux des membres de votre famille.", Icons.Outlined.FamilyRestroom) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { editingProfile = null; profileForm = true }) { Icon(Icons.Outlined.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text("Créer un profil") }
                            OutlinedButton(onClick = { settingsPage = true }) { Icon(Icons.Outlined.Settings, null); Spacer(Modifier.width(8.dp)); Text("Réglages et sauvegardes") }
                        }
                    }
                }
            } else key(ui.selectedProfile, tab) {
                if (searching) RecordSearch(ui, vm, onAllowNotifications, onBack = { searching = false })
                else tabStates.SaveableStateProvider(tabKey) { Entering(Modifier.fillMaxSize()) {
                    when (ShellTabs.valid(tab)) {
                        // Health Connect is set in Réglages (mockup): « Relier Health Connect » of an empty tab opens them.
                        ShellTabs.HOME -> HomeScreen(ui, vm, pick, onAllowNotifications, onOpenSeries = { seriesTarget = it; tab = ShellTabs.TRACKING }, onTracking = { tab = ShellTabs.TRACKING },
                            onConnectHealth = { settingsPage = true })
                        ShellTabs.TRACKING -> TrackingScreen(ui, vm, onAllowNotifications, target = seriesTarget, onTargetConsumed = { seriesTarget = null },
                            onPick = pick, onConnectHealth = { settingsPage = true })
                        else -> RecordsScreen(ui, vm, pick, onAllowNotifications, showHistory = historyRequested, onHistoryShown = { historyRequested = false })
                    }
                } }
            }
        } }
    } }
    if (profileSheet) ProfileSheet(ui, onDismiss = { profileSheet = false }, onSendPaper = { profileSheet = false; vm.sharePapers(listOf(it)) },
        onSendPapers = { profileSheet = false; sendingPapers = true },
        onOpenProfile = { profileSheet = false; searching = false; settingsPage = false; profilePage = true },
        onSelect = { profileSheet = false; searching = false; vm.selectProfile(it); tab = ShellTabs.HOME },
        onAdd = { profileSheet = false; editingProfile = null; profileForm = true },
        onSettings = { profileSheet = false; searching = false; profilePage = false; shareStart = false; settingsPage = true },
        shareDetails = { vm.shareDetails(it) }, onShare = { profileSheet = false; searching = false; profilePage = false; shareStart = true; settingsPage = true })
    // « Envoyer une carte » of the menu when the profile has several papers (rule 39): « Envoyer des papiers », one tap more.
    if (sendingPapers) ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.let { profile ->
        val papers = remember(ui.snapshot, profile.id) { Papers.list(ui.snapshot, profile.id) }
        PaperSendSheet(papers, profile, onDismiss = { sendingPapers = false }) { ids -> sendingPapers = false; vm.sharePapers(ids) }
    }
    if (profileForm) ProfileForm(editingProfile, { profileForm = false }) { if (vm.saveProfile(it)) profileForm = false }
    if (quittingDemo && ui.demo) QuitDemoSheet(ui.busy, onDismiss = { quittingDemo = false }) { quittingDemo = false; vm.quitDemo() }
    ui.importFailure?.let { failure -> ImportErrorScreen(failure, vm::dismissImportFailure) { vm.dismissImportFailure(); pick("pdf") } }
    ui.pendingPdf?.let { pending ->
        // A document read that opened no form (board LectureEchec): why, and what the reading proposed.
        PdfImportDialog(pending, ui.busy, ui.snapshot.profiles.find { it.id == pending.profileId }?.name.orEmpty(), vm::discardImport, vm::savePdf,
            read = ui.read?.takeIf { it.pdf === pending }, onRetake = vm::retakeRead)
    }
    if (ui.scanning) QrScannerDialog(ui, vm, onPickImage = { pick("qrimage") })
    if (ui.qrSummary) QrSummaryDialog(ui, vm)
    ui.preview?.let { preview -> ImportDialog(preview, ui.snapshot.profiles, ui.busy, vm::discardImport, vm::importFhir, qr = ui.previewQr) }
    if (ui.restoreFile != null) RestoreFilePage(ui, vm)
    // Rule 60: « Carnet restauré » opens in Réglages (Health Connect is there); a key read elsewhere opens « Retrouver mon carnet ».
    if (!settingsPage && ui.recovery != null && ui.invite == null) RecoverCarnetDialog(ui, vm)
    ResumeSharePage(ui, vm)
    ui.viewer?.let { file -> PdfViewer(file, vm::closeViewer) }
    if (ui.paperDraft?.camera == true) PaperCameraDialog(ui, vm, onPickPhotos = { pick("paperphotos") })
    // « Scanner un document » (rule 61): where it comes from, the camera, then the reading on the phone.
    when (val scan = ui.scan) {
        is Scan.Source -> ScanSourceSheet(ui.snapshot.profiles.find { it.id == scan.profileId }?.name.orEmpty(), onCamera = vm::scanFromCamera,
            onPhotos = { pick("scanphotos") },
            // The PDF opens once the sheet is closed: a file received while a scan is open waits for it.
            onPdf = { vm.closeScan(); pick("pdf") }, onDismiss = vm::closeScan)
        is Scan.Camera -> ScanCameraDialog(ui, vm, onPickPhotos = { pick("scanphotos") })
        is Scan.Reading -> ReadingDialog(scan, onStop = vm::stopReading)
        is Scan.Analysing -> ReadingDialog(scan, onStop = vm::skipAnalysis)
        null -> {}
    }
    // A document read opens its form filled, each field read with its mark and its extract (rule 61).
    ui.read?.takeIf { it.outcome == ReadOutcome.READ }?.let { read -> ReadEntryForm(read, ui, vm, onAllowNotifications) }
    PaperShareEffect(ui, vm)
    ui.reminderPrompt?.let { prompt -> ReminderPromptDialog(prompt, ui, vm) }
}

@Composable private fun LockScreen(ui: UiState, onUnlock: () -> Unit, onUnlockWithCode: () -> Unit, onRestoreLost: () -> Unit = {}, onRecoverLost: () -> Unit = {}) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.HealthAndSafety, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text("Carnet Santé", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
            Text("Documents, mesures et suivis de toute la famille, réunis dans un coffre sur ce téléphone.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder()) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    LockFeature(Icons.Outlined.EnhancedEncryption, "Données chiffrées", "Rien ne quitte le téléphone sans votre accord.")
                    LockFeature(Icons.Outlined.CloudOff, "Sans compte à créer", "Hors ligne, sauf le partage d'un profil si vous l'activez.")
                    LockFeature(Icons.Outlined.Fingerprint, "Votre empreinte ou votre code", "Le déverrouillage Android ouvre tous les profils.")
                }
            }
            Spacer(Modifier.height(8.dp))
            // Board VerrouillageCleEffacee (B3, rules 48 and 51): the phone's lock was removed and Android erased the carnet's key.
            // Only a copy brings the carnet back: « Restaurer une sauvegarde » picks a backup file, then a new key and an empty
            // carnet receive it; « Utiliser ma clé de secours » opens the new carnet on the scanner of the recovery key.
            if (ui.keyLost) {
                ErrorPanel("Le carnet ne peut plus s'ouvrir sur ce téléphone",
                    "Le verrouillage du téléphone a été retiré : Android a effacé la clé du carnet. Vos sauvegardes restent lisibles.")
                Button(onClick = onRestoreLost, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Icon(Icons.Outlined.SettingsBackupRestore, null); Spacer(Modifier.width(10.dp))
                    Text("Restaurer une sauvegarde", style = MaterialTheme.typography.titleMedium)
                }
                OutlinedButton(onClick = onRecoverLost, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Icon(Icons.Outlined.Key, null); Spacer(Modifier.width(10.dp))
                    Text("Utiliser ma clé de secours", style = MaterialTheme.typography.titleMedium)
                }
                TaskBanner(ui.busy, ui.task)
                // The panel above already says what the unlock's own message would.
                ui.message?.takeUnless { fr.carnetsante.storage.VaultKeyLost.MESSAGE in it }?.let { Notice(it, error = true) }
                return@Column
            }
            // Board VerrouillageEchec (rule 48): what happened, in a rust frame, then « Réessayer » and the phone's code.
            ui.lockFailure?.let { ErrorPanel(LockFailures.TITLE, it) }
            Button(onClick = onUnlock, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Icon(Icons.Outlined.LockOpen, null); Spacer(Modifier.width(10.dp))
                Text(if (ui.lockFailure != null) "Réessayer" else "Ouvrir mon carnet", style = MaterialTheme.typography.titleMedium)
            }
            if (ui.lockFailure != null) TextButton(onClick = onUnlockWithCode, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Utiliser le code du téléphone", style = MaterialTheme.typography.titleSmall)
            }
            TaskBanner(ui.busy, ui.task)
            ui.message?.let { Notice(it, error = true) }
        }
    }
}

@Composable private fun LockFeature(icon: ImageVector, title: String, text: String) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
        supportingContent = { Text(text) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    )
}

@Composable private fun ProfileSwitcher(profile: Profile, shared: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(28.dp)).clickable(role = Role.Button, onClickLabel = "Ouvrir le menu du profil", onClick = onClick).padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Board MenuProfilPartage (rule 42): a shared profile carries the mark on its avatar and says so under its name.
        SharedMark(shared, 36.dp) { ProfileAvatar(profile, 36.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f, fill = false)) {
            MiddleText(profile.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(if (shared) listOf(Dates.age(profile.birthDate), "partagé").filter { it.isNotBlank() }.joinToString(" · ") else Dates.age(profile.birthDate).ifEmpty { "Changer de profil" }, style = MaterialTheme.typography.labelMedium, color = mutedInk())
        }
        Icon(Icons.Outlined.ExpandMore, null)
    }
}

@Composable fun EntryCard(entry: Entry, links: Int, showCategory: Boolean = true, onClick: () -> Unit) {
    CarnetCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Inside a category every badge would be the same: it is only shown in mixed lists.
            if (showCategory) { CategoryBadge(entry.category); Spacer(Modifier.width(14.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MiddleText(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                val detail = HealthData.subtitle(entry)
                MiddleText(listOf(Dates.display(entry.date, short = true), detail).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                val meta = buildList {
                    if (showCategory) add(entry.category.label)
                    if (entry.attachmentIds.isNotEmpty()) add("PDF")
                    if (links > 0) add("$links dossier${if (links > 1) "s" else ""}")
                    if (entry.source != Source.MANUAL) add(entry.source.label)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entry.attachmentIds.isNotEmpty()) Icon(Icons.Outlined.AttachFile, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!entry.active) Text("Supprimé à la source", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }
            val value = HealthData.summary(entry)
            if (value.isNotBlank()) Text(value, style = if (value.length > 9) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End, modifier = Modifier.padding(start = 12.dp).widthIn(max = 128.dp))
        }
    }
}

/** How many intakes a treatment's details show before « Voir les N prises ». */
private const val RECENT_INTAKES = 5

/**
 * The details of [entry]. A treatment opens the page of its medication (mockup « Page d'un médicament »), where it reads
 * as « Comment je le prends »; [asRecord] shows the treatment itself instead, for its documents, dossiers and links.
 */
@Composable fun EntryDetails(entry: Entry, ui: UiState, vm: CarnetViewModel, onDismiss: () -> Unit, onEdit: () -> Unit, asRecord: Boolean = false, onAllowNotifications: () -> Unit = {}) {
    // A pregnancy reads on its follow-up page (mockup « Suivi de grossesse », rule 38), which edits itself.
    if (Pregnancy.data(entry) != null) { PregnancyPage(entry, ui, vm, onDismiss, onAllowNotifications); return }
    if (entry.category == Category.TREATMENT && !asRecord) {
        val page = remember(ui.snapshot, entry) { MedicationPage.cardOf(ui.snapshot, entry.profileId, entry.title) }
        if (page != null) { OpenedCard(page, entry.profileId, ui, vm, onDismiss, onAllowNotifications); return }
    }
    var confirm by rememberDraft { mutableStateOf(false) }; var removeHealth by rememberDraft { mutableStateOf(false) }; var raw by rememberDraft { mutableStateOf(false) }
    val publishedToHealth = entry.source == Source.MANUAL && entry.publishedVersion > 0 && entry.publishedId.isNotBlank()
    var noteIntake by rememberDraft { mutableStateOf(false) }; var allIntakes by rememberDraft { mutableStateOf(false) }
    var opened by rememberDraft { mutableStateOf<DirectoryCard?>(null) }
    var newTreatment by rememberDraft { mutableStateOf<PrescriptionLine?>(null) }
    var removing by rememberDraft { mutableStateOf<String?>(null) }
    // An appointment (a consultation still to come, rule 22): its calendar sheet.
    var calendar by rememberDraft { mutableStateOf(false) }
    val zone = remember { java.time.ZoneId.systemDefault() }
    val now = rememberNow(zone)
    val today = now.toLocalDate()
    val upcoming = Appointments.isUpcoming(entry, today, zone, now)
    // An appointment to book: no date yet, its deadline instead, and « C'est pris » opens the form on its date ([booking]).
    val toBook = Appointments.toBook(entry)
    var booking by rememberDraft { mutableStateOf(false) }; var bringing by rememberDraft { mutableStateOf(false) }
    val prepItems = remember(entry) { Appointments.items(entry) }
    // Linked records: one opened from the section (and edited from there), a new one being entered, the search for one to link.
    var openedRelated by rememberDraft { mutableStateOf<String?>(null) }; var editingRelated by rememberDraft { mutableStateOf<Entry?>(null) }
    var newRelated by rememberDraft { mutableStateOf<Category?>(null) }; var linking by rememberDraft { mutableStateOf(false) }
    val pick = LocalPicker.current
    val type = HealthData.measureType(entry)
    val journal = entry.category in Journal.categories
    val mood = Journal.level(entry)?.takeIf { entry.category == Category.MOOD }
    // A sleep note is named after its night ("Nuit du 30/11 au 01/12") rather than its stored title.
    val sleep = entry.category == Category.SLEEP
    // An intake shows its status alone in the value card; the dose and the rest stay under "Informations".
    val intake = entry.category == Category.INTAKE
    // A session read with the generic title of Health Connect is named after its activity, as in the lists.
    val title = if (sleep) runCatching { JournalData.nightLabel(java.time.LocalDate.parse(entry.date.take(10))) }.getOrDefault(entry.title)
        else if (type == "ExerciseSession") HealthData.exerciseName(entry) else entry.title
    // A mood note is titled "Humeur" and a sleep note names its night under the "Note de sommeil" bar: the category line would repeat it.
    val overline = type == null && !(journal && (entry.title == entry.category.addLabel || sleep))
    // A diaper reads everything its form noted (boards Couche, CoucheDecoloree, CoucheSimple, rule 59): its band names it, its cards follow.
    val diaper = if (entry.category == Category.DIAPER) BabyLog.diaper(entry) else null
    // The page names its kind once: in the line above the title, or in the bar when there is no such line.
    FullScreenDialog(if (overline || diaper != null) "" else type?.let(HealthData::label) ?: entry.category.addLabel, onDismiss, back = true, actions = {
        if (entry.source == Source.MANUAL) IconButton(onClick = onEdit, enabled = !ui.busy) { Icon(Icons.Outlined.Edit, "Modifier") }
        // Rule 19: « Supprimer » and the technical data behind « ⋮ ».
        Box {
            var menu by remember { mutableStateOf(false) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Plus d'actions : supprimer, données techniques") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                // Board SuppressionMenu: « Supprimer » first, then the technical data.
                DropdownMenuItem(text = { Text("Supprimer", color = MaterialTheme.colorScheme.error) }, enabled = !ui.busy,
                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) }, onClick = {
                        menu = false
                        // Rule 56: no question, « Annuler » in the bar instead. Only a measure published to Health Connect
                        // still asks, to choose whether it leaves Health Connect too.
                        if (publishedToHealth) confirm = true else { vm.removeEntry(entry.id, false); onDismiss() }
                    })
                DropdownMenuItem(text = { Text(if (raw) "Masquer les données techniques" else "Voir les données techniques (FHIR)") },
                    leadingIcon = { Icon(Icons.Outlined.Code, null) }, onClick = { menu = false; raw = !raw })
            }
        }
    }) {
        // Board ConsultationConflit (rule 42): a record changed on two phones says so first, with its actions.
        EntryConflictBanner(entry, ui, vm, onAllowNotifications)
        val results = Clinical.results(entry)
        val nested = if (entry.resource.text("resourceType") == "DiagnosticReport") HealthData.referencedResults(ui.snapshot, entry) else emptyList()
        val report = results.size > 1 || (results.size == 1 && entry.resource.text("resourceType") == "DiagnosticReport")
        val (out, within) = results.partition { it.abnormal() }
        val practitionerCard = remember(ui.snapshot, entry) { Directory.practitionerOf(ui.snapshot, entry) }
        val related = remember(ui.snapshot, entry) { ui.snapshot.relatedTo(entry.id) }
        val prescribed = remember(entry) { if (entry.category == Category.PRESCRIPTION && entry.resource.text("resourceType") == "MedicationRequest") Prescriptions.lines(entry) else emptyList() }
        // A record opens on a band tinted with its category (mockup « Consultation », rule 19): its date, its practitioner (which
        // opens its card), its PDFs and links as pills. A prescription names its prescriber there too (board Ordonnance).
        if (diaper != null) RecordHero(entry, BabyPagesData.diaperTitle(diaper), practitioner = "", onPractitioner = null, pdfs = 0, links = 0, results = 0, abnormal = 0,
            kind = listOfNotNull("Couche", ui.snapshot.profiles.find { it.id == entry.profileId }?.name?.takeIf { it.isNotBlank() }).joinToString(" · "),
            badge = { DiaperDisc(diaper.content) })
        else if (overline && !journal) RecordHero(entry, title, practitioner = entry.practitioner,
            onPractitioner = practitionerCard?.let { c -> { opened = c } },
            pdfs = entry.attachmentIds.size, links = related.size, results = if (report) results.size else 0, abnormal = if (report) out.size else 0,
            dashed = toBook,
            tag = if (entry.category == Category.CONDITION && Clinical.details(entry)["clinicalStatus"] == "active") "Actuel" else null,
            kind = if (toBook) Appointments.deadlineText(Appointments.deadline(entry), today)
                else if (upcoming) "Rendez-vous · ${Appointments.inDays(Appointments.daysUntil(entry, today, zone))}" else entry.category.addLabel,
            dateText = if (toBook || entry.category == Category.FAMILY) "Noté le ${Dates.display(entry.date, short = true)}"
                else if (entry.category == Category.CONDITION) monthYear(entry.date)?.let { "Depuis $it" } ?: Dates.display(entry.date, short = true)
                else Dates.display(entry.date, short = true),
            action = if (toBook) { { ToBookActions(practitionerCard?.item?.website.orEmpty(), practitionerCard?.item?.phone.orEmpty(),
                enabled = !ui.busy && entry.source == Source.MANUAL) { booking = true } } }
                else if (upcoming) { { CalendarButton(enabled = true) { calendar = true } } } else null)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (type != null) IconBadge(measureIcon(type), measureTone(type), 52.dp)
            else if (journal) IconBadge(if (mood != null) moodIcon(mood) else entry.category.icon, entry.category.tone(), 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (overline) Text(entry.category.addLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                // A very long title (250 characters were typed in the test) keeps its start and its end, on four lines at most.
                MiddleText(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, maxLines = 4)
                Text(listOf(Dates.display(entry.date), entry.practitioner).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Rule 52 (board ConsultationAuteur): who noted it, and how often it changed since; a tap opens its « Modifications ».
        EntryAuthorRow(entry, ui, vm)
        val value = if (intake) Vocabulary.intakeStatuses.find { it.code == Clinical.details(entry)["intakeStatus"] }?.label ?: "Statut inconnu" else HealthData.summary(entry)
        if (diaper != null) DiaperDetailCards(entry, diaper, ui, vm, onEdit = if (entry.source == Source.MANUAL) onEdit else null, onAllowNotifications = onAllowNotifications)
        else if (value.isNotBlank() && results.size <= 1 && nested.isEmpty()) CarnetCard {
            Column(Modifier.padding(16.dp)) {
                Text(if (mood != null) "Ressenti" else if (sleep) "Qualité de la nuit" else if (intake) "Statut" else "Valeur", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.displaySmall)
            }
        }
        if (!entry.active) Notice("Supprimé à la source : l'historique est conservé dans le carnet.", error = true)
        // The hours of the sleep diary kept in a sleep note, one fact per line.
        if (sleep) remember(entry) { SleepDiaries.of(entry) }?.let { diary -> Section("Carnet du sommeil") { SleepDiaryFacts(diary) } }
        // An appointment's « À préparer » list, then what the carnet suggests bringing; a past consultation keeps its list.
        if (Appointments.isVisit(entry) && (upcoming || prepItems.isNotEmpty())) {
            val editable = entry.source == Source.MANUAL
            // A record brought from the carnet is linked to the appointment with the list.
            val save = { items: List<PrepItem>, link: String? -> vm.saveEntry(Appointments.withItems(entry, items), entry, EntryExtras(links = setOfNotNull(link))); Unit }
            PrepSection(prepItems, editable, enabled = !ui.busy, onOpen = { ref -> Appointments.resolve(ui.snapshot, entry.profileId, ref)?.let { openedRelated = it.id } ?: vm.message("Cet élément n'est plus dans le carnet.") }, onBring = if (upcoming) { { bringing = true } } else null) { save(it, null) }
            if (upcoming && editable) {
                val points = prepItems.map { it.text }.toSet(); val refs = Appointments.refs(prepItems)
                val bring = remember(ui.snapshot, entry) { Appointments.suggestions(ui.snapshot, entry).map { it to Appointments.bringText(it, Dates.display(it.date, short = true)) } }
                BringSuggestions(bring.filter { it.second !in points && it.first.id !in refs }, enabled = !ui.busy) { record, point -> save(prepItems + PrepItem(point, ref = Appointments.refOf(record)), record.id) }
            }
        }
        if (report) {
            // What is out of range comes first, placed against the laboratory's range.
            if (out.isNotEmpty()) Section("Hors normes") { out.forEachIndexed { index, r -> if (index > 0) RowDivider(); ResultHighlight(r) } }
            if (within.isNotEmpty()) Section(if (out.isEmpty()) "Résultats" else if (within.all { it.flag() == "N" }) "Dans les normes" else "Autres résultats") { ResultsTable(within) }
        }
        if (nested.isNotEmpty()) Section("Résultats") { ResultsTable(nested.flatMap { Clinical.results(it).ifEmpty { listOf(ResultInput(it.title, HealthData.summary(it), kind = ResultKind.TEXT)) } }) }
        // Rule 18 of the mockup: a name that has its card opens where it is shown, and no section repeats it as a link.
        val prescription = prescribed.isNotEmpty()
        if (prescription) Section("Médicaments · ${prescribed.size}") {
            PrescriptionLinesList(prescribed, ui.snapshot, entry, enabled = !ui.busy, onOpen = { opened = it }, onStart = { newTreatment = it })
        }
        // What was written (a conclusion, the notes) reads as text in its own card; the short facts follow, label and value on
        // one line. The date and the practitioner are under the title, and a record entered by hand does not say so.
        val written = Vocabulary.fields(entry.category).filter { it.kind == FieldKind.LONG_TEXT }.map { it.label }.toSet()
        val (texts, facts) = Clinical.detailLines(entry).filterNot { intake && it.first == "Statut" }
            .filterNot { Vocabulary.key(it.second) == Vocabulary.key(entry.title) }.partition { it.first in written }
        texts.forEach { (label, text) -> Section(label) { ReadText(text) } }
        // An intake's medication and a record's practitioner open their card from their row (rule 18); the other facts are read only.
        val medicationCard = if (intake) Directory.medicationOf(ui.snapshot, entry) else null
        val cards = listOfNotNull(medicationCard?.let { "Médicament" to it }, practitionerCard?.takeUnless { prescription || overline && !journal }?.let { it.kind.label to it })
        // Rule 54: an appointment to come says which reminders it will get (« Aucun » when its switch is off).
        val reminderSettings by vm.reminderSettings.appointments.collectAsState()
        val reminderFact = if (upcoming && Appointments.isVisit(entry) && !Appointments.toBook(entry))
            "Rappel" to AppointmentReminders.summary(Appointments.reminded(entry), Appointments.time(entry.date, zone) != null, reminderSettings) else null
        val shown = facts + listOfNotNull(reminderFact, if (entry.source == Source.MANUAL) null else "Source" to listOf(entry.source.label, entry.sourceLabel).filter { it.isNotBlank() }.distinct().joinToString(" · "))
        if (cards.isNotEmpty() || shown.isNotEmpty()) Section("Informations") {
            cards.forEachIndexed { index, (label, c) -> if (index > 0) RowDivider(); ListRow(c.name, overline = label, strong = false, onClick = { opened = c }) }
            shown.forEachIndexed { index, (label, text) -> if (index > 0 || cards.isNotEmpty()) RowDivider(); FactRow(label, text) }
        }
        if (entry.notes.isNotBlank() && diaper == null) Section("Notes") { ReadText(entry.notes) }
        if (upcoming && !toBook) Text("Après le ${Dates.display(entry.date.take(10), short = true)}, ce rendez-vous devient une consultation : vous pourrez y joindre le compte rendu et l'ordonnance.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        if (entry.category == Category.TREATMENT) Section("Prises") {
            val intakes = remember(ui.snapshot, entry) { JournalData.intakesOf(ui.snapshot, entry) }
            (if (allIntakes) intakes else intakes.take(RECENT_INTAKES)).forEach { e -> ListRow(Dates.display(e.date, short = true), supporting = Journal.details(e)["dose"], strong = false,
                trailing = { IntakeTag(e) }); RowDivider() }
            if (intakes.isEmpty()) { Text("Aucune prise notée pour ce traitement.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)); RowDivider() }
            if (intakes.size > RECENT_INTAKES) { ActionItem(Icons.Outlined.History, if (allIntakes) "Afficher les $RECENT_INTAKES dernières" else "Voir les ${intakes.size} prises") { allIntakes = !allIntakes }; RowDivider() }
            ActionItem(Icons.Outlined.Add, "Noter une prise", enabled = !ui.busy) { noteIntake = true }
        }
        // Rule 19 (boards Consultation, LienAjouter): one block « Liens et documents », the linked records then the PDFs, with one
        // action. A record links freely to the profile's other records, read both ways: a new one entered from here starts on its
        // day with its practitioner; an existing one comes from a search, same day first. Only a Carnet record adds links; anything
        // else linked to one (an imported measure) shows its links, to open or remove them. Every record can receive PDFs after
        // the fact; each one opens in the secure viewer, and is removed after a confirmation.
        val linkable = HealthData.isRecord(entry) && relatable(entry)
        // A diaper's photos are in its own card, above.
        val files = if (diaper != null) emptyList() else entry.attachmentIds.map { id -> ui.snapshot.documents.find { it.id == id }.let { (it?.name ?: "Document") to (it?.size ?: 0L) } }
        // An imported document is its PDF: its only one is not removed, the document itself is deleted instead.
        val removable = !(entry.resource.text("resourceType") == "DocumentReference" && entry.attachmentIds.size <= 1)
        // Board Document: a document is its file, shown first as a page with « Ouvrir » and « Envoyer ».
        val asFile = entry.category == Category.DOCUMENT && files.isNotEmpty()
        if (asFile) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("Fichier")
            files.forEachIndexed { i, (name, size) ->
                DocumentFileCard(name, size, enabled = !ui.busy, onOpen = { vm.viewDocument(entry.attachmentIds[i], entry.profileId) },
                    onSend = { vm.shareDocument(entry.attachmentIds[i]) }, onRemove = if (removable) { { removing = entry.attachmentIds[i] } } else null)
            }
        }
        val listed = if (asFile) emptyList() else files
        if (linkable || related.isNotEmpty() || listed.isNotEmpty() || HealthData.isRecord(entry) && diaper == null) RelatedSection(entry, related, onOpen = { openedRelated = it.id },
            onUnlink = { vm.unrelate(entry.id, it.id) }, onAddNew = { newRelated = it }, onLinkExisting = { linking = true }, enabled = !ui.busy,
            addable = linkable, files = listed, onOpenFile = { vm.viewDocument(entry.attachmentIds[it], entry.profileId) },
            onRemoveFile = if (removable) { { removing = entry.attachmentIds[it] } } else null,
            onAttach = if (HealthData.isRecord(entry) && diaper == null) { { pick("attach:${entry.id}") } } else null)
        // A record goes in any dossier of its profile, or in a new one; anything else can only leave those it is in.
        val folders = HealthData.dossierChoices(ui.snapshot, entry)
        if (HealthData.isRecord(entry) || folders.isNotEmpty()) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("Dossiers")
            val inside = ui.snapshot.links.filter { it.entryId == entry.id }.map { it.dossierId }.toSet()
            DossierPicker(folders, inside, enabled = !ui.busy, onChange = { vm.setDossiers(entry.id, it) },
                onCreate = { vm.createDossier(it, entry.profileId, entryId = entry.id) }, addable = HealthData.isRecord(entry))
        }
        // Unfolded under the button, often below the screen: its top is brought into view.
        val rawBringer = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
        LaunchedEffect(raw) { if (raw) { kotlinx.coroutines.delay(100); rawBringer.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, 1f, 600f)) } }
        if (raw) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().bringIntoViewRequester(rawBringer)) {
            Text(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), entry.resource),
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp))
        }
    }
    newTreatment?.let { line ->
        // Prefilled from the line: medication, dose, frequency, the prescription's date and, when the duration reads, the end date.
        VaultEntryForm(null, ui, vm, onClose = { newTreatment = null }, initialCategory = Category.TREATMENT, initialInput = Prescriptions.treatmentInput(entry, line))
    }
    newRelated?.let { c ->
        VaultEntryForm(null, ui, vm, onClose = { newRelated = null }, initialCategory = c, initialInput = HealthData.linkedInput(entry, c),
            relatedTo = entry.id, profileId = entry.profileId)
    }
    if (linking) RelatedPicker(remember(ui.snapshot, entry) { HealthData.relatedCandidates(ui.snapshot, entry) },
        onPick = { vm.relate(entry.id, it.id); linking = false }, onDismiss = { linking = false }, enabled = !ui.busy,
        suggestions = remember(ui.snapshot, entry) { HealthData.linkSuggestions(ui.snapshot, entry) })
    openedRelated?.let { id ->
        ui.snapshot.entries.find { it.id == id }?.let { other -> EntryDetails(other, ui, vm, onDismiss = { openedRelated = null }, onEdit = { editingRelated = other; openedRelated = null }, onAllowNotifications = onAllowNotifications) }
    }
    editingRelated?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editingRelated = null }) }
    if (booking) VaultEntryForm(entry, ui, vm, onClose = { booking = false }, bookNow = true)
    if (bringing) {
        val refs = Appointments.refs(prepItems)
        RelatedPicker(remember(ui.snapshot, entry) { HealthData.carnetRecords(ui.snapshot, entry.profileId, entry.id) }.filter { it.id !in refs }, title = "Apporter un élément du carnet",
            onDismiss = { bringing = false }, enabled = !ui.busy, onPick = { record ->
                vm.saveEntry(Appointments.withItems(entry, prepItems + PrepItem(Appointments.bringText(record, Dates.display(record.date, short = true)), ref = Appointments.refOf(record))), entry,
                    EntryExtras(links = setOf(record.id))).let { saved -> if (saved) bringing = false }
            })
    }
    if (calendar) CalendarSheet(entry, address = Directory.practitionerOf(ui.snapshot, entry)?.item?.address.orEmpty(), onDismiss = { calendar = false },
        onNoCalendar = { vm.message("Aucune application d'agenda n'a été trouvée sur ce téléphone.") })
    opened?.let { c -> OpenedCard(c, entry.profileId, ui, vm, onDismiss = { opened = null }, onAllowNotifications = onAllowNotifications) }
    if (noteIntake) IntakeForm(null, HealthData.current(ui.snapshot, entry.profileId, Category.TREATMENT), preset = entry, onDismiss = { noteIntake = false }, warning = { vm.intakeWarning(it, null, entry.profileId) }) { if (vm.saveEntry(it)) noteIntake = false }
    removing?.let { id ->
        val name = ui.snapshot.documents.find { it.id == id }?.name ?: "Ce document"
        Confirm("Retirer ce PDF ?", "« $name » ne sera plus joint à cet élément. Le fichier chiffré est effacé s'il n'est joint à aucun autre élément.",
            onDismiss = { removing = null }, confirmLabel = "Retirer", destructive = true) { vm.detach(entry.id, id); removing = null }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, icon = { Icon(Icons.Outlined.DeleteOutline, null) }, title = { Text("Supprimer cet élément ?") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("L'élément et ses liens seront retirés du carnet.")
            if (publishedToHealth) CheckRow("Supprimer aussi la mesure publiée dans Health Connect", removeHealth, { removeHealth = it })
        }
    }, confirmButton = { TextButton(onClick = { vm.removeEntry(entry.id, removeHealth); onDismiss() }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuler") } })
}

/**
 * The form of a document read ([ReadOutcome.READ]): a new lab report or prescription filled by [DocumentReader.input], the
 * PDF read first of its documents. Closed without saving, nothing is kept, the document neither ([CarnetViewModel.closeRead]).
 */
@Composable private fun ReadEntryForm(read: ReadResult, ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit) {
    val proposal = read.proposal ?: return
    val input = remember(proposal) { DocumentReader.input(proposal) } ?: return
    // « Lecture avancée » offered (board SaisieOrdonnanceLue): on a phone that can run it, outside the demo, the model not there,
    // never again once refused. « En savoir plus » opens its page above the form, which stays behind.
    val context = androidx.compose.ui.platform.LocalContext.current
    val eligible = remember { fr.carnetsante.advanced.AdvancedSettings.eligible(context) }
    val dismissed by vm.advancedSettings.offerDismissed.collectAsStateWithLifecycle()
    val modelState = vm.modelDownloader?.takeIf { eligible }?.state?.collectAsStateWithLifecycle()?.value
    var advancedPage by rememberDraft { mutableStateOf(false) }
    val offered = proposal.kind == ReadKind.PRESCRIPTION && modelState == DownloadState.Off && !ui.demo && !dismissed
    val offer: (@Composable () -> Unit)? = if (!offered) null else { { AdvancedOfferCard(onDismiss = vm.advancedSettings::dismissOffer, onMore = { advancedPage = true }) } }
    val source = remember(read, offer != null) {
        ReadSource(proposal, ReadingForm.sourceLine(read.sourceName, read.pages, read.photos), crop = { evidence -> pageCrop(read.pdf.bytes, evidence) }, onChange = vm::classRead,
            advanced = read.advanced, offer = offer)
    }
    if (advancedPage) AdvancedReadingPage(vm, onBack = { advancedPage = false }, inDialog = true)
    VaultEntryForm(null, ui, vm, onClose = { vm.closeRead() }, initialCategory = input.category, onAllowNotifications = onAllowNotifications,
        initialInput = input, profileId = read.pdf.profileId, read = source)
}

/**
 * [EntryForm] wired to the vault: the PDFs it picks wait in [UiState.formPdfs] and are saved with the record, or wiped when
 * the form is closed without saving. [onClose] runs once the record is saved; a save refused because another operation is
 * running keeps the form open, its PDFs too. A record also chooses its dossiers, written with it; a new one opened from a
 * dossier ([initialDossier]) starts in it. A new record created from another one's details is linked to it ([relatedTo]) as
 * it is saved, and goes in that record's profile ([profileId]), which may not be the selected one (a directory card opens the
 * records of every profile); a new record otherwise goes in the selected profile, an edited one stays in its own.
 */
@Composable fun VaultEntryForm(
    prior: Entry?, ui: UiState, vm: CarnetViewModel, onClose: () -> Unit, initialCategory: Category = Category.MEASURE,
    onAllowNotifications: () -> Unit = {}, initialInput: ClinicalInput? = null, initialDossier: String? = null, relatedTo: String? = null,
    profileId: String? = null, bookNow: Boolean = false, pregnancyStep: Pair<String, String>? = null,
    // A form filled from a document read (rule 61): its PDF, already first of the form's, stays when the form opens.
    read: ReadSource? = null,
) {
    // A pregnancy has its own form: one date and what is computed from it.
    if (prior != null && Pregnancy.data(prior) != null) { VaultPregnancyForm(prior, prior.profileId, vm, onClose); return }
    // A meal or a diaper has its own form (rule 40).
    val babyCategory = (prior?.category ?: initialInput?.category ?: initialCategory).takeIf { it in BabyLog.categories }
    if (babyCategory != null) { VaultBabyForm(prior, babyCategory, prior?.profileId ?: profileId ?: ui.selectedProfile, ui, vm, onClose); return }
    val pick = LocalPicker.current
    // The PDFs belong to this form only: none left by an earlier one (a pick that came back after it closed), and none kept
    // once it leaves, even without « Fermer » (parent closed). A save has already taken its PDFs out of the list. B1: a form
    // kept across a rebuilt screen or a lock keeps its PDFs, and finds them again when it comes back.
    var started by rememberDraft { mutableStateOf(false) }
    val drafts = LocalDrafts.current
    DisposableEffect(Unit) {
        if (!started) {
            val kept = vm.ui.value.read?.pdf?.takeIf { read != null }
            if (kept == null) vm.clearAttachments()
            else vm.ui.value.formPdfs.indices.reversed().filter { vm.ui.value.formPdfs[it] !== kept }.forEach(vm::dropAttachment)
            started = true
        }
        onDispose { if (drafts?.keeping != true) vm.clearAttachments() }
    }
    val owner = prior?.profileId ?: profileId ?: ui.selectedProfile
    // Only a record has dossiers; for anything else none is shown and the save keeps its links (null).
    val record = HealthData.isRecord(prior?.category ?: initialInput?.category ?: initialCategory)
    var dossierIds by rememberDraft { mutableStateOf(prior?.let { p -> ui.snapshot.links.filter { it.entryId == p.id }.map { it.dossierId }.toSet() } ?: setOfNotNull(initialDossier)) }
    val dossiers = ui.snapshot.dossiers.filter { it.profileId == owner }
    var formLinks by rememberDraft { mutableStateOf(emptySet<String>()) }
    EntryForm(prior, initialCategory, onDismiss = { vm.clearAttachments(); onClose() }, notificationsOff = !ui.reminderAccess.notifications,
        onAllowNotifications = onAllowNotifications, initialInput = initialInput, pdfs = ui.formPdfs, onPickPdf = { pick("attach") },
        onDropPdf = vm::dropAttachment, attachEnabled = !ui.busy, dossierIds = if (record) dossierIds else null, dossiers = dossiers,
        onDossiers = { dossierIds = it }, onNewDossier = { title -> vm.createDossier(title, owner)?.let { dossierIds = dossierIds + it } },
        medicationCard = { name -> MedicationPage.cardOf(ui.snapshot, owner, name) }, bookNow = bookNow, adultSince = adultSince(ui.snapshot, owner), animal = isAnimal(ui.snapshot, owner),
        practitionerSpecialty = { name -> Directory.find(ui.snapshot, DirectoryKind.PRACTITIONER, owner, name)?.item?.specialty.orEmpty() },
        carnet = remember(ui.snapshot, owner, prior) { HealthData.carnetRecords(ui.snapshot, owner, prior?.id) },
        linked = remember(ui.snapshot, prior) { prior?.let { ui.snapshot.relatedTo(it.id) }.orEmpty() }, onLinks = { formLinks = it },
        appointmentReminders = AppointmentReminders.planned(vm.reminderSettings.appointments.collectAsState().value), read = read) {
        // Read when saving, not from the last composition: a PDF picked just before is included. The records the form links
        // (its own, and those its list brings) are linked with it.
        val brought = if (it.category == Category.CONSULTATION) Appointments.refs(Appointments.decode(it.details[Appointments.KEY].orEmpty())) else emptySet()
        // The document read, unless taken off the form: then the save does not take it, and closing its reading wipes it.
        val takesRead = vm.ui.value.read?.pdf.let { pdf -> pdf != null && vm.ui.value.formPdfs.any { p -> p === pdf } }
        if (vm.saveEntry(it, prior, EntryExtras(vm.ui.value.formPdfs, if (record) dossierIds else null, relatedTo, owner, links = formLinks + brought, pregnancyStep = pregnancyStep))) {
            // The save owns the document read from here, and wipes it once written.
            if (read != null) vm.closeRead(saved = takesRead)
            onClose()
        }
    }
}

/** The Health Connect exchange runs in the background: one discreet line under the top bar, never a blocking screen. */
@Composable fun SyncBanner(step: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = if (LocalOnBand.current) Color.White else ProgressIndicatorDefaults.circularColor)
        MiddleText(if (step.isEmpty()) "Synchronisation Health Connect…" else "Synchronisation Health Connect · $step",
            style = MaterialTheme.typography.bodySmall, color = mutedInk(), maxLines = 1)
    }
}

/** A short confirmation: drawn with a check, gone after a few seconds. */
private class Confirmation(override val message: String) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

/** The snackbar of the shell: a [Confirmation] carries a check before its text; other messages are drawn as usual. */
@Composable private fun CarnetSnackbar(data: SnackbarData) {
    if (data.visuals !is Confirmation) { Snackbar(data); return }
    Snackbar(Modifier.padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.inversePrimary)
            Text(data.visuals.message)
        }
    }
}

/**
 * The running task under the bar: the progress line at once, then after a short wait its name (« Enregistrement… »), so
 * that a long task never looks frozen while a quick one does not flash text.
 */
@Composable fun TaskBanner(busy: Boolean, task: String) {
    val named by produceState(false, busy) { value = false; if (busy) { kotlinx.coroutines.delay(400); value = true } }
    Column {
        // On the band of a tab, the progress is white on a veil of white.
        if (!busy) Spacer(Modifier.height(4.dp))
        else if (LocalOnBand.current) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))
        else LinearProgressIndicator(Modifier.fillMaxWidth())
        AnimatedVisibility(busy && named, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = if (LocalOnBand.current) Color.White else ProgressIndicatorDefaults.circularColor)
                MiddleText(task.ifEmpty { "Un instant…" }, style = MaterialTheme.typography.bodySmall, color = mutedInk(), maxLines = 1)
            }
        }
    }
}
