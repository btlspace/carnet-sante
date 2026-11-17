package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*

@Composable fun SettingsScreen(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onPermission: () -> Unit, onHealthSettings: () -> Unit) {
    var export by remember { mutableStateOf(false) }; var removeProfile by remember { mutableStateOf(false) }
    var config by remember(ui.snapshot.sync) { mutableStateOf(ui.snapshot.sync) }
    val context = LocalContext.current
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Votre carnet, vos choix", style = MaterialTheme.typography.headlineMedium)
        Card { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary)
            Text("Un coffre sur votre téléphone", style = MaterialTheme.typography.titleMedium)
            Text("Données et PDF chiffrés. Le carnet se verrouille en arrière-plan. Aucun compte ni synchronisation cloud.")
        } }
        Text("Importer, exporter et sauvegarder", style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick = { onPick("fhir") }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text("Importer un fichier FHIR JSON") }
        OutlinedButton(onClick = { export = true }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text("Exporter ou créer une sauvegarde") }
        OutlinedButton(onClick = { onPick("restore") }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text("Restaurer une sauvegarde chiffrée") }
        Text("Une sauvegarde .csbk restaure tous les profils, documents et liens. Un export FHIR sert aux échanges.", style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Text("Health Connect", style = MaterialTheme.typography.titleLarge)
        Text("Un seul profil reçoit les mesures de ce téléphone, même lorsque vous consultez un autre profil. Les écritures concernent uniquement ses saisies personnelles.")
        ChoiceField("Profil associé au téléphone", config.profileId, listOf("" to "Connexion désactivée") + ui.snapshot.profiles.map { it.id to it.name }) { config = config.copy(profileId = it) }
        if (config.profileId.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Types de données", Modifier.weight(1f)); Text("Lire", Modifier.width(48.dp)); Text("Écrire", Modifier.width(48.dp)) }
            measures.forEach { m -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(m.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Checkbox(m.type in config.readTypes, { checked -> config = config.copy(readTypes = if (checked) config.readTypes + m.type else config.readTypes - m.type) }, modifier = Modifier.width(48.dp))
                Checkbox(m.type in config.writeTypes, { checked -> config = config.copy(writeTypes = if (checked) config.writeTypes + m.type else config.writeTypes - m.type) }, modifier = Modifier.width(48.dp))
            } }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(config.readHistory, { config = config.copy(readHistory = it) }, enabled = vm.health.historyAvailable()); Text("Demander l'historique étendu, si disponible") }
            Text("Sans cette autorisation, la lecture initiale est limitée à la fenêtre autorisée par Android. Aucune lecture en arrière-plan.", style = MaterialTheme.typography.bodySmall)
        }
        Button(onClick = { vm.configureHealth(if (config.profileId.isEmpty()) SyncConfig() else config) }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text("Enregistrer les réglages Health Connect") }
        OutlinedButton(onClick = onPermission, enabled = !ui.busy && ui.snapshot.sync.profileId.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Autoriser les types enregistrés") }
        OutlinedButton(onClick = vm::sync, enabled = !ui.busy && ui.snapshot.sync.profileId.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Sync, null); Spacer(Modifier.width(8.dp)); Text("Synchroniser maintenant") }
        Text("Dernier échange : ${ui.snapshot.sync.lastSync.ifBlank { "aucun" }}", style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onHealthSettings) { Text(if (vm.health.available()) "Ouvrir Health Connect" else "Installer ou mettre à jour Health Connect") }
        HorizontalDivider()
        if (profile != null) {
            Text("Profil ${profile.name}", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { removeProfile = true }, enabled = !ui.busy) { Text("Supprimer ce profil et son carnet", color = MaterialTheme.colorScheme.error) }
        }
        TextButton(onClick = { context.startActivity(android.content.Intent(context, PrivacyActivity::class.java)) }) { Text("Confidentialité et utilisation des données") }
        Text("Carnet Santé · ${BuildConfig.VERSION_NAME}\nOCR et extraction par IA locale : étape ultérieure.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }
    if (export) ExportDialog(Selection(ui.selectedProfile), ui.snapshot, ui.busy, { export = false }) { format, password -> vm.export(format, Selection(ui.selectedProfile), password); export = false }
    if (removeProfile && profile != null) Confirm("Supprimer ${profile.name} ?", "Ses données, PDF et dossiers seront supprimés du coffre. Les données déjà publiées dans Health Connect resteront dans Health Connect. Faites une sauvegarde si vous souhaitez les conserver.", { removeProfile = false }) { vm.deleteProfile(profile.id); removeProfile = false }
}
