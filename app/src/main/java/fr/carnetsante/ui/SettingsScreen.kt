package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.carnetsante.*
import fr.carnetsante.core.*
import fr.carnetsante.health.HealthChoices
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * « Réglages », opened from the profile menu in one tap: everything about the app and none about a profile (maquette, rule 28).
 * The backup comes first, with its action; the detailed Health Connect choices have their own page.
 */
@Composable fun SettingsScreen(
    ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onPermission: () -> Unit, onHealthSettings: () -> Unit,
    onPrivacy: () -> Unit, onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit, onBack: () -> Unit, onSystemFlow: (Boolean) -> Unit = {},
    // Opened from the shared line of the profile menu (board MenuProfilPartage): « Partage du profil » first.
    openShare: Boolean = false,
) {
    var export by rememberDraft { mutableStateOf<String?>(null) }
    // « Sauvegarder sans ce document » (board ReglagesSauvegardeDocument): the backup page opens with that document left out.
    var exportSkip by rememberDraft { mutableStateOf(emptySet<String>()) }
    var blockedRecord by rememberDraft { mutableStateOf<String?>(null) }
    var blockedEdit by rememberDraft { mutableStateOf<fr.carnetsante.core.Entry?>(null) }
    var health by rememberSaveable { mutableStateOf(false) }
    // Rule 54: Réglages › Rappels › Rendez-vous (board ReglagesRappels).
    var appointmentReminders by rememberSaveable { mutableStateOf(false) }
    val followUp by vm.reminderSettings.followUp.collectAsStateWithLifecycle()
    val appointmentSettings by vm.reminderSettings.appointments.collectAsStateWithLifecycle()
    var checking by rememberSaveable { mutableStateOf(false) }
    // « Lecture avancée des ordonnances » (board Reglages, pages LectureAvancee*): only on a phone that can run its model.
    var advanced by rememberSaveable { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val eligible = remember { fr.carnetsante.advanced.AdvancedSettings.eligible(context) }
    var share by rememberSaveable { mutableStateOf(openShare) }
    // A scanned share invitation, from any scanner, is answered on « Partage du profil ».
    LaunchedEffect(ui.invite != null) { if (ui.invite != null) share = true }
    val lockDelay by vm.lockSettings.delaySeconds.collectAsStateWithLifecycle()
    val screenshots by vm.lockSettings.allowScreenshots.collectAsStateWithLifecycle()
    val theme by vm.themeSettings.mode.collectAsStateWithLifecycle()
    val backup by vm.backups.state.collectAsStateWithLifecycle()
    // Kept above the Health Connect page: coming back finds the settings where they were left.
    val scroll = rememberScrollState()
    // Rule 51: « Protéger » (board SauvegardeContinue), the recovery key (board CleSecours), and « Un autre stockage », which opens
    // the storage pages of sharing on that profile.
    var protecting by rememberSaveable { mutableStateOf<String?>(null) }
    var recoveryKey by rememberSaveable { mutableStateOf(false) }
    var shareStart by rememberSaveable { mutableStateOf<String?>(null) }
    var shareStorage by rememberSaveable { mutableStateOf(false) }
    // A recovery key read anywhere opens « Retrouver mon carnet » (board RetrouverCarnet), above the join sheet's page.
    if (ui.recovery != null && ui.invite == null) RecoverCarnetDialog(ui, vm)
    // Rule 60: what the restore of a file did (board RestaurationFaite); « Associer Health Connect » opens its page here.
    RestoredPage(ui, vm, onHealth = { share = false; health = true })
    if (share) { ShareSettings(ui, vm, onSystemFlow, onBack = { share = false; shareStart = null; shareStorage = false }, startProfile = shareStart, startStorage = shareStorage); return }
    if (health) { HealthConnectScreen(ui, vm, onPermission, onHealthSettings, onBack = { health = false }); return }
    if (appointmentReminders) { AppointmentRemindersScreen(appointmentSettings, vm::setAppointmentReminders, onBack = { appointmentReminders = false }); return }
    if (advanced && eligible) { AdvancedReadingPage(vm, onBack = { advanced = false }); return }
    BackHandler(onBack = onBack)
    // « Vérifier le coffre » (rule 58): its own page; an unreadable document opens its record as the backup alert does.
    if (checking) VaultCheckScreen(ui, vm, onBack = { checking = false }, onOpen = { blockedRecord = it.id })
    else Column(Modifier.fillMaxSize()) {
        SubHeader("Réglages", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {

            // Board ReglagesProtection (rule 51): each profile protected or not, « Protéger », the recovery key.
            ProtectionSection(ui, vm, onOpenShare = { id -> shareStart = id; shareStorage = false; share = true },
                onProtect = { protecting = it.id }, onRecoveryKey = { recoveryKey = true })

            // The file backup stays (rule 51): it alone holds the settings, the reminders and the lock.
            Section("Copie complète en fichier") {
                val today = java.time.LocalDate.now()
                val advice = BackupPolicy.advice(backup, today, ui.snapshot.profiles.any { p -> ui.shares[p.id].let { it == null || it.restored != null } })
                // Board ReglagesSauvegardeDocument (review B9): an unreadable document stopped the backup; it is named first.
                val block = ui.backupBlock.takeIf { blockStillThere(ui.snapshot, it) }
                if (block != null) BackupBlockPanel(block, ui.snapshot, ui.busy, modifier = Modifier.padding(8.dp),
                    onWithout = { exportSkip = setOf(block.documentId); export = "backup" },
                    onRetry = { exportSkip = emptySet(); export = "backup" },
                    onOpen = { blockedRecord = it.id })
                // Board ReglagesSauvegardeErreur (rule 48): a backup that could not be written is said first, with a way to save elsewhere.
                else if (backup.failed) ErrorPanel("La copie n'a pas pu se faire",
                    "L'emplacement choisi n'a pas reçu le fichier. Votre carnet est intact sur ce téléphone.",
                    Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), note = BackupPolicy.lastSuccessLabel(backup, today)) {
                    Button(onClick = { exportSkip = emptySet(); export = "backup" }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Choisir un autre dossier") }
                } else {
                    // The state of the copy, then its action under the text (rule 25); rust only when a copy is advised (rule 1).
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.SaveAlt, null, tint = if (advice != BackupAdvice.NONE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(BackupPolicy.lastLabel(backup, today).replace("sauvegarde", "copie"), style = MaterialTheme.typography.titleMedium)
                            Text("Tout le carnet, réglages et rappels compris", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Button(onClick = { exportSkip = emptySet(); export = "backup" }, enabled = !ui.busy, modifier = Modifier.padding(start = 56.dp, top = 12.dp, bottom = 14.dp).heightIn(min = 48.dp)) {
                        Text("Enregistrer un fichier")
                    }
                }
                RowDivider()
                ActionItem(Icons.Outlined.SettingsBackupRestore, "Restaurer un fichier", "Remplace le contenu du coffre", enabled = !ui.busy) { onPick("restore") }
                ActionItem(Icons.Outlined.FileOpen, "Importer d'un autre logiciel", "Fichier d'échange de santé (FHIR)", enabled = !ui.busy) { onPick("fhir") }
                ActionItem(Icons.Outlined.VerifiedUser, "Vérifier le coffre", "Relit chaque note et chaque document", enabled = !ui.busy) { checking = true }
                if (eligible) AdvancedReadingRow(vm) { if (ui.demo) vm.message(DemoLimits.IMPORT) else advanced = true }
            }

            // Mockup board ReglagesPartage (rule 42): off by default, one row to the sharing pages.
            Section("Partage") {
                val shared = ui.snapshot.profiles.filter { it.id in ui.shares }
                ListRow("Partage du profil", strong = false, leading = { SettingIcon(Icons.Outlined.Groups) },
                    supporting = if (shared.isEmpty()) "Désactivé · tenir un profil à deux, sur deux téléphones" else "Activé · ${shared.joinToString(", ") { firstName(it.name) }}",
                    onClick = { shareStart = null; share = true })
            }

            Section("Sécurité") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceField("Verrouillage automatique", lockDelay.toString(), LockPolicy.choices.map { it.first.toString() to it.second }) { vm.lockSettings.setDelay(it.toInt()) }
                    Text("Délai avant verrouillage quand vous quittez l'application. L'import d'un document, l'enregistrement d'un export, Health Connect, le choix d'un dossier de partage et la connexion à Nextcloud dans le navigateur laissent toujours au moins 5 minutes. Une saisie en cours est gardée : vous la retrouvez au déverrouillage, tant qu'Android ne ferme pas l'application.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // The bar of an opened page has no lock (rule 6): the settings keep their own.
                ActionItem(Icons.Outlined.Lock, "Verrouiller maintenant", "Le déverrouillage Android sera demandé", onClick = vm::lock)
                // The carnet opens with the phone's own lock, and its key goes if that lock is removed (board Reglages, B3):
                // the row says so, and opens the phone's settings.
                val context = androidx.compose.ui.platform.LocalContext.current
                ActionItem(Icons.AutoMirrored.Outlined.OpenInNew, "Verrouillage du téléphone", "À garder : sans code, schéma ou empreinte sur le téléphone, le carnet ne s'ouvre plus qu'avec une sauvegarde") {
                    val opened = runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                    if (!opened) vm.message("Ouvrez les réglages Android, puis Sécurité.")
                }
                RowDivider()
                ListRow("Captures d'écran", strong = false, leading = { SettingIcon(Icons.Outlined.Screenshot) },
                    supporting = if (screenshots) "Autorisées" else "Bloquées",
                    onClick = { vm.lockSettings.setAllowScreenshots(!screenshots) }, chevron = false,
                    trailing = { Switch(screenshots, onCheckedChange = vm.lockSettings::setAllowScreenshots) })
                Text("Autorisées, les captures, l'enregistrement de l'écran et l'aperçu dans les applications récentes peuvent montrer vos données de santé, et les captures sont rangées dans la galerie, hors du coffre.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp))
            }

            // Rule 54 (board Reglages): the reminders of medications and of appointments in one section.
            Section("Rappels") {
                val access = ui.reminderAccess
                ListRow("Notifications", strong = false, leading = { SettingIcon(Icons.Outlined.Notifications) }, supporting = if (access.notifications) "Autorisées" else "Refusées : les rappels ne s'affichent pas",
                    trailing = if (access.notifications) null else { { TextButton(onClick = onAllowNotifications) { Text("Autoriser") } } })
                RowDivider()
                ListRow("Heure exacte", strong = false, leading = { SettingIcon(Icons.Outlined.Alarm) }, supporting = if (access.exactAlarms) "Autorisée" else "Approximative",
                    trailing = if (access.exactAlarms) null else { { TextButton(onClick = onAllowExactAlarms) { Text("Autoriser") } } })
                // Under the row, aligned with its text: ListRow cuts its supporting text after two lines.
                if (!access.exactAlarms) Text("Le rappel peut arriver en retard, parfois de plusieurs dizaines de minutes.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 4.dp))
                RowDivider()
                ListRow("Relancer une prise sans réponse", strong = false, leading = { SettingIcon(Icons.Outlined.NotificationsActive) },
                    supporting = "Une seule fois, ${Reminders.FOLLOW_UP_MINUTES / 60} h après le rappel", onClick = { vm.setFollowUp(!followUp) }, chevron = false,
                    trailing = { Switch(followUp, onCheckedChange = vm::setFollowUp) })
                RowDivider()
                ListRow("Rendez-vous", strong = false, leading = { SettingIcon(Icons.Outlined.Event) },
                    supporting = AppointmentReminders.planned(appointmentSettings), onClick = { appointmentReminders = true })
                Text("Les rappels sont discrets par défaut. Choisissez « Rappel avec le nom du médicament » sur un traitement pour afficher son nom ; ce nom est alors conservé hors du coffre.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }

            Section("Health Connect") {
                val sync = ui.snapshot.sync
                val linked = ui.snapshot.profiles.find { it.id == sync.profileId }
                ListRow(linked?.let { "Associé à ${it.name}" } ?: "Connexion désactivée", strong = false, leading = { SettingIcon(Icons.Outlined.MonitorHeart) },
                    supporting = if (linked != null) healthSummary(sync) else "Choisir le profil et les types de données échangés", onClick = { health = true })
            }

            Section("Affichage") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Thème", style = MaterialTheme.typography.labelLarge)
                    ThemeChoice(theme, vm.themeSettings::set)
                    Text(if (theme == ThemeMode.SYSTEM) "Suit le réglage clair ou sombre du téléphone." else "Le même thème partout, quel que soit le réglage du téléphone.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Section("Unités") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Glycémie", style = MaterialTheme.typography.labelLarge)
                    UnitChoice(GlucoseUnit.entries.map { it.label }, GlucoseUnit.entries.indexOf(MeasureUnits.glucose)) { vm.unitSettings.set(GlucoseUnit.entries[it]) }
                    Text("Tension artérielle", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    UnitChoice(PressureUnit.entries.map { it.label }, PressureUnit.entries.indexOf(MeasureUnits.pressure)) { vm.unitSettings.set(PressureUnit.entries[it]) }
                    Text("Au départ, les unités du pays réglé sur le téléphone. Le carnet garde les mêmes valeurs : seules la saisie et la lecture changent (12,5 / 8 cmHg s'écrit 125 / 80 mmHg).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Section("À propos") {
                ActionItem(Icons.Outlined.PrivacyTip, "Confidentialité", "Ce que l'application fait de vos données", onClick = onPrivacy)
                ActionItem(Icons.Outlined.Explore, "Revoir la présentation", "Bienvenue, rappels et Health Connect") { vm.onboarding.restart() }
                RowDivider()
                // The version, as F-Droid and a bug report name it: version name, then build number.
                ListRow("Version", strong = false, leading = { SettingIcon(Icons.Outlined.Info) }, supporting = "Numéro de build ${BuildConfig.VERSION_CODE}",
                    trailing = { Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.titleMedium) })
                Text("Données chiffrées sur ce téléphone, sans compte à créer.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    export?.let { initial -> ExportMenu(ui, vm, { export = null }, initial = initial.ifEmpty { null }, onQr = vm::openQrSummary, skip = exportSkip) }
    blockedRecord?.let { id ->
        val entry = ui.snapshot.entries.find { it.id == id }
        if (entry == null) LaunchedEffect(Unit) { blockedRecord = null }
        // « Modifier » opens its form, where the file is replaced (« Remplacez le fichier sur sa page »).
        else EntryDetails(entry, ui, vm, { blockedRecord = null }, { blockedEdit = entry; blockedRecord = null }, onAllowNotifications = onAllowNotifications)
    }
    blockedEdit?.let { e -> VaultEntryForm(e, ui, vm, onClose = { blockedEdit = null }, onAllowNotifications = onAllowNotifications) }
    protecting?.let { id -> ui.snapshot.profiles.find { it.id == id } }?.let { profile ->
        ProtectDialog(profile, ui, vm, onOtherStore = { protecting = null; shareStart = profile.id; shareStorage = true; share = true }, onDismiss = { protecting = null })
    }
    if (recoveryKey) RecoveryKeyDialog(ui, vm, onSystemFlow, onDone = { recoveryKey = false })
}

/** The Health Connect page of Réglages: the linked profile, the types read and written, the sync. */
@Composable fun HealthConnectScreen(ui: UiState, vm: CarnetViewModel, onPermission: () -> Unit, onHealthSettings: () -> Unit, onBack: () -> Unit) {
    // B19: the boxes follow the saved choices only, so the end of a sync (tokens, last date, counts) does not undo what is being ticked.
    val saved = HealthChoices.choices(ui.snapshot.sync)
    var config by rememberDraft(saved) { mutableStateOf(ui.snapshot.sync) }
    val linked = ui.snapshot.sync.profileId.isNotEmpty()
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        SubHeader("Health Connect", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            CarnetCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Un seul profil échange avec les applications de santé du téléphone, même lorsque vous consultez un autre profil.", style = MaterialTheme.typography.bodyMedium)
                    ChoiceField("Profil associé", config.profileId, listOf("" to "Connexion désactivée") + ui.snapshot.profiles.filter { !it.animal || it.id == config.profileId }.map { it.id to it.name }) { config = config.copy(profileId = it) }
                    if (config.profileId.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Type de donnée", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                            Text("Lire", Modifier.width(56.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                            Text("Écrire", Modifier.width(56.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Tout sélectionner", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                            Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                                Checkbox(HealthChoices.allSelected(config, read = true), { config = HealthChoices.setAll(config, read = true, checked = it) }, Modifier.semantics { contentDescription = "Tout lire" })
                            }
                            Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                                Checkbox(HealthChoices.allSelected(config, read = false), { config = HealthChoices.setAll(config, read = false, checked = it) }, Modifier.semantics { contentDescription = "Tout écrire" })
                            }
                        }
                        measures.filter { it.healthConnect }.forEach { m ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(m.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                                    // B19: each box says what it is to TalkBack, not only « case cochée ».
                                    Checkbox(m.type in config.readTypes, { checked -> config = config.copy(readTypes = if (checked) config.readTypes + m.type else config.readTypes - m.type) },
                                        Modifier.semantics { contentDescription = "Lire : ${m.label}" })
                                }
                                Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                                    Checkbox(m.type in config.writeTypes, { checked -> config = config.copy(writeTypes = if (checked) config.writeTypes + m.type else config.writeTypes - m.type) },
                                        Modifier.semantics { contentDescription = "Écrire : ${m.label}" })
                                }
                            }
                        }
                        CheckRow("Demander l'historique étendu", config.readHistory, { config = config.copy(readHistory = it) }, enabled = vm.health.historyAvailable(),
                            supporting = "Sinon, la première lecture est limitée à la période autorisée par Android. Aucune lecture en arrière-plan.")
                    }
                    Button(onClick = { vm.configureHealth(if (config.profileId.isEmpty()) SyncConfig() else config, askPermission = config.profileId.isNotEmpty()) }, enabled = !ui.busy && HealthChoices.choices(config) != saved, modifier = Modifier.fillMaxWidth()) {
                        Text(if (config.profileId.isNotEmpty()) "Enregistrer et autoriser" else "Enregistrer ces réglages")
                    }
                }
                HorizontalDivider()
                ActionItem(Icons.Outlined.VerifiedUser, "Autoriser les types enregistrés", "Ouvre la demande d'autorisation Health Connect", enabled = !ui.busy && linked, onClick = onPermission)
                ActionItem(Icons.Outlined.Sync, "Synchroniser maintenant", if (ui.syncing) "Synchronisation en cours…" else "Dernier échange : ${ui.snapshot.sync.lastSync.ifBlank { "aucun" }.let { if (it == "aucun") it else Dates.display(it, short = true) }}", enabled = !ui.busy && !ui.syncing && linked, onClick = vm::sync)
                // What the last sync read per type: tells a type that was not allowed apart from one that had nothing to read.
                val counts = HealthChoices.countLines(ui.snapshot)
                if (counts.isNotEmpty() && !ui.syncing) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Dernière synchronisation", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    counts.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                ActionItem(Icons.AutoMirrored.Outlined.OpenInNew, if (vm.health.available()) "Ouvrir Health Connect" else "Installer Health Connect", onClick = onHealthSettings)
                        }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * « Rappels de rendez-vous » (rule 54, board ReglagesRappels): what a reminder looks like with the current choices, the eve
 * and the 2 hours before, and whether the practitioner and the object are shown. Every change applies at once.
 */
@Composable fun AppointmentRemindersScreen(settings: AppointmentReminderSettings, onChange: (AppointmentReminderSettings) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        SubHeader("Rappels de rendez-vous", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Section("Ce que vous recevrez") {
                // A sample: an appointment tomorrow at 10:30 with 2 of its 3 points still to prepare, seen at 18:00.
                val zone = java.time.ZoneId.systemDefault()
                val at = java.time.LocalDate.now().atTime(AppointmentReminders.EVE_TIME).atZone(zone)
                val sample = AppointmentSchedule("apercu", at.toLocalDate().plusDays(1).atTime(10, 30).atZone(zone).toOffsetDateTime().toString(), todo = 2, total = 3,
                    label = if (settings.details) "Endocrinologie · Dr Martin" else "")
                val words = AppointmentReminders.words(sample, if (settings.eve || !settings.before) AppointmentReminders.Kind.EVE else AppointmentReminders.Kind.BEFORE,
                    if (settings.eve || !settings.before) at else at.plusDays(1).withHour(8).withMinute(30))
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.Event, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Carnet santé · ${AppointmentReminders.EVE_TIME.takeIf { settings.eve || !settings.before } ?: java.time.LocalTime.of(8, 30)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(words.title, style = MaterialTheme.typography.bodyLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        words.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (!settings.eve && !settings.before) Text("Aucun rappel de rendez-vous ne sera affiché.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
            }
            Section("Quand") {
                ListRow("La veille à ${AppointmentReminders.EVE_TIME}", strong = false, leading = { SettingIcon(Icons.Outlined.Bedtime) }, supporting = "Avec le nombre de points à préparer", chevron = false,
                    onClick = { onChange(settings.copy(eve = !settings.eve)) }, trailing = { Switch(settings.eve, onCheckedChange = { onChange(settings.copy(eve = it)) }) })
                RowDivider()
                ListRow("${AppointmentReminders.BEFORE_HOURS} h avant", strong = false, leading = { SettingIcon(Icons.Outlined.Schedule) }, supporting = "Seulement si le rendez-vous a une heure", chevron = false,
                    onClick = { onChange(settings.copy(before = !settings.before)) }, trailing = { Switch(settings.before, onCheckedChange = { onChange(settings.copy(before = it)) }) })
            }
            Section("Ce que montre la notification") {
                ListRow("Afficher le soignant et l'objet", strong = false, leading = { SettingIcon(Icons.Outlined.Visibility) }, supporting = "« Endocrinologie · Dr Martin ». Ces mots sont alors gardés hors du coffre.", chevron = false,
                    onClick = { onChange(settings.copy(details = !settings.details)) }, trailing = { Switch(settings.details, onCheckedChange = { onChange(settings.copy(details = it)) }) })
            }
            Text("Chaque rendez-vous garde son interrupteur « Me le rappeler ». Sur l'écran verrouillé, la notification dit seulement « Rappel de rendez-vous ».",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Leading icon of a [ListRow] placed like the icon of an [ActionItem] beside it. */
@Composable private fun SettingIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) =
    Icon(icon, null, Modifier.padding(end = 4.dp), tint = MaterialTheme.colorScheme.primary)

/** Clair, Sombre or Système, as one segmented choice; the active option carries its check. */
@Composable fun ThemeChoice(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val options = listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, mode ->
            SegmentedButton(selected = mode == selected, onClick = { onSelect(mode) }, shape = SegmentedButtonDefaults.itemShape(index, options.size)) { Text(mode.label) }
        }
    }
}

/** One unit among [labels], as the theme choice. */
@Composable private fun UnitChoice(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { index, label ->
            SegmentedButton(selected = index == selected, onClick = { onSelect(index) }, shape = SegmentedButtonDefaults.itemShape(index, labels.size)) { Text(label) }
        }
    }
}

/** « Lecture avancée des ordonnances » in Réglages (board Reglages): its state in one line. */
@Composable private fun AdvancedReadingRow(vm: CarnetViewModel, onOpen: () -> Unit) {
    val downloader = vm.modelDownloader ?: return
    val state by downloader.state.collectAsStateWithLifecycle()
    val analyse by vm.advancedSettings.analyse.collectAsStateWithLifecycle()
    ListRow("Lecture avancée des ordonnances", strong = false, leading = { SettingIcon(Icons.Outlined.AutoAwesome) },
        supporting = fr.carnetsante.core.ModelDownload.settingsLine(state, analyse), onClick = onOpen)
}

/** The page of « Lecture avancée » opened from Réglages, wired to the view model. */
@Composable fun AdvancedReadingPage(vm: CarnetViewModel, onBack: () -> Unit, inDialog: Boolean = false) {
    val downloader = vm.modelDownloader ?: return
    val state by downloader.state.collectAsStateWithLifecycle()
    val wifiOnly by vm.advancedSettings.wifiOnly.collectAsStateWithLifecycle()
    val analyse by vm.advancedSettings.analyse.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    // The space free, read again when the state changes (a download ended, a model deleted). A kept partial file counts as
    // free: resuming needs only the rest, as ModelDownloader.start checks.
    val free = remember(state::class) { context.noBackupFilesDir.usableSpace + downloader.partBytes() }
    val actions = remember(vm) {
        AdvancedActions(start = vm::startAdvancedDownload, setWifiOnly = vm::setAdvancedWifiOnly, pause = vm::pauseAdvancedDownload,
            resume = vm::startAdvancedDownload, cancel = vm::cancelAdvancedDownload, setAnalyse = vm.advancedSettings::setAnalyse, delete = vm::deleteAdvancedModel)
    }
    if (inDialog) AdvancedReadingDialog(state, wifiOnly, analyse, free, actions, onBack)
    else {
        BackHandler(onBack = onBack)
        AdvancedReadingScreen(state, wifiOnly, analyse, free, actions, onBack)
    }
}
