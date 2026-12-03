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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.carnetsante.*
import fr.carnetsante.core.*
import fr.carnetsante.health.HealthChoices

@Composable fun SettingsScreen(
    ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onPermission: () -> Unit, onHealthSettings: () -> Unit,
    onPrivacy: () -> Unit, onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit, onBack: () -> Unit,
) {
    var export by remember { mutableStateOf(false) }
    var config by remember(ui.snapshot.sync) { mutableStateOf(ui.snapshot.sync) }
    val lockDelay by vm.lockSettings.delaySeconds.collectAsStateWithLifecycle()
    val screenshots by vm.lockSettings.allowScreenshots.collectAsStateWithLifecycle()
    val theme by vm.themeSettings.mode.collectAsStateWithLifecycle()
    val linked = ui.snapshot.sync.profileId.isNotEmpty()
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        SubHeader("Réglages", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
    
            Section("Affichage") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Thème", style = MaterialTheme.typography.labelLarge)
                    ThemeChoice(theme, vm.themeSettings::set)
                    Text(if (theme == ThemeMode.SYSTEM) "Suit le réglage clair ou sombre du téléphone." else "Le même thème partout, quel que soit le réglage du téléphone.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
    
            Section("Sécurité") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceField("Verrouillage automatique", lockDelay.toString(), LockPolicy.choices.map { it.first.toString() to it.second }) { vm.lockSettings.setDelay(it.toInt()) }
                    Text("Délai avant verrouillage quand vous quittez l'application. L'import d'un document, l'enregistrement d'un export et Health Connect laissent toujours au moins 5 minutes.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ActionItem(Icons.Outlined.Lock, "Verrouiller maintenant", "Le déverrouillage Android sera demandé", onClick = vm::lock)
                RowDivider()
                ListRow("Autoriser les captures d'écran", strong = false, leading = { SettingIcon(Icons.Outlined.Screenshot) },
                    supporting = if (screenshots) "Autorisées" else "Bloquées",
                    onClick = { vm.lockSettings.setAllowScreenshots(!screenshots) }, chevron = false,
                    trailing = { Switch(screenshots, onCheckedChange = vm.lockSettings::setAllowScreenshots) })
                Text("Autorisées, les captures, l'enregistrement de l'écran et l'aperçu dans les applications récentes peuvent montrer vos données de santé, et les captures sont rangées dans la galerie, hors du coffre.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp))
            }
    
            Section("Rappels de médicaments") {
                val access = ui.reminderAccess
                ListRow("Notifications", strong = false, leading = { SettingIcon(Icons.Outlined.Notifications) }, supporting = if (access.notifications) "Autorisées" else "Refusées : les rappels ne s'affichent pas",
                    trailing = if (access.notifications) null else { { TextButton(onClick = onAllowNotifications) { Text("Autoriser") } } })
                RowDivider()
                ListRow("Heure exacte", strong = false, leading = { SettingIcon(Icons.Outlined.Alarm) }, supporting = if (access.exactAlarms) "Autorisée" else "Approximative",
                    trailing = if (access.exactAlarms) null else { { TextButton(onClick = onAllowExactAlarms) { Text("Autoriser") } } })
                // Under the row, aligned with its text: ListRow cuts its supporting text after two lines.
                if (!access.exactAlarms) Text("Le rappel peut arriver en retard, parfois de plusieurs dizaines de minutes.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 4.dp))
                Text("Les rappels sont discrets par défaut. Choisissez « Rappel avec le nom du médicament » sur un traitement pour afficher son nom ; ce nom est alors conservé hors du coffre.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
    
            Section("Données") {
                val backup by vm.backups.state.collectAsStateWithLifecycle()
                ListRow("Sauvegarde chiffrée", strong = false, leading = { SettingIcon(Icons.Outlined.Shield) }, supporting = BackupPolicy.lastLabel(backup, java.time.LocalDate.now()))
                RowDivider()
                ActionItem(Icons.Outlined.IosShare, "Exporter ou sauvegarder", "PDF, FHIR, CSV, ZIP ou sauvegarde chiffrée", enabled = !ui.busy) { export = true }
                ActionItem(Icons.Outlined.SettingsBackupRestore, "Restaurer une sauvegarde", "Remplace le contenu du coffre par un fichier .csbk", enabled = !ui.busy) { onPick("restore") }
                ActionItem(Icons.Outlined.FileOpen, "Importer un fichier FHIR", "Données JSON d'un autre logiciel de santé", enabled = !ui.busy) { onPick("fhir") }
            }
    
            Section("Health Connect") {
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
                                Checkbox(HealthChoices.allSelected(config, read = true), { config = HealthChoices.setAll(config, read = true, checked = it) })
                            }
                            Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                                Checkbox(HealthChoices.allSelected(config, read = false), { config = HealthChoices.setAll(config, read = false, checked = it) })
                            }
                        }
                        measures.forEach { m ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(m.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                                    Checkbox(m.type in config.readTypes, { checked -> config = config.copy(readTypes = if (checked) config.readTypes + m.type else config.readTypes - m.type) })
                                }
                                Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
                                    Checkbox(m.type in config.writeTypes, { checked -> config = config.copy(writeTypes = if (checked) config.writeTypes + m.type else config.writeTypes - m.type) })
                                }
                            }
                        }
                        CheckRow("Demander l'historique étendu", config.readHistory, { config = config.copy(readHistory = it) }, enabled = vm.health.historyAvailable(),
                            supporting = "Sinon, la première lecture est limitée à la période autorisée par Android. Aucune lecture en arrière-plan.")
                    }
                    Button(onClick = { vm.configureHealth(if (config.profileId.isEmpty()) SyncConfig() else config, askPermission = config.profileId.isNotEmpty()) }, enabled = !ui.busy && config != ui.snapshot.sync, modifier = Modifier.fillMaxWidth()) {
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
    
            Section("À propos") {
                ActionItem(Icons.Outlined.PrivacyTip, "Confidentialité et utilisation des données", onClick = onPrivacy)
                ActionItem(Icons.Outlined.Explore, "Revoir la présentation", "Bienvenue, rappels et Health Connect") { vm.onboarding.restart() }
                Text("Carnet Santé ${BuildConfig.VERSION_NAME} · Données chiffrées sur ce téléphone, sans compte ni serveur.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (export) ExportDialog(ui.selectedProfile, ui.snapshot, ui.busy, { export = false }) { format, selection, password -> vm.export(format, selection, password); export = false }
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
