package fr.carnetsante.ui

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.Profile

/**
 * Rule 53, first launch (boards PremierLancement, PremierRestaurer, PremierRejoint): after « Bienvenue », « Votre carnet » offers
 * three ways in, never fewer: « Créer mon profil » (the sapin tile), then under « J'ai déjà un carnet » « Restaurer une sauvegarde »
 * (a full copy file, or the recovery key of rule 51) and « Rejoindre un profil partagé » (the QR code of the other phone, rule 42).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun FirstLaunchScreen(
    ui: UiState, vm: CarnetViewModel, index: Int, count: Int, onSystemFlow: (Boolean) -> Unit,
    onCreateProfile: () -> Unit, onRestoreFile: () -> Unit, onJoined: (String) -> Unit, onSkip: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var restore by rememberSaveable { mutableStateOf(false) }
    // The scanner open, and for what: « join » (an invitation) or « key » (a recovery key).
    var scanFor by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(ui.invite != null, ui.recovery != null) { if (ui.invite != null || ui.recovery != null) scanFor = "" }
    // « Utiliser ma clé de secours » on the lost-key screen: the new carnet opens on the scanner of the recovery key.
    LaunchedEffect(ui.keyRecovery) { if (ui.keyRecovery) { vm.keyRecoveryShown(); vm.message(null); scanFor = "key" } }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(progress = { (index + 1f) / count }, modifier = Modifier.weight(1f).semantics { contentDescription = "Étape ${index + 1} sur $count" })
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onSkip, enabled = !ui.busy) { Text("Passer") }
            }
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.FamilyRestroom, null, Modifier.size(40.dp), tint = scheme.onPrimaryContainer)
            }
            Text("Votre carnet", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            Text("Partez de zéro, ou reprenez un carnet qui existe déjà.", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
            // « Créer mon profil »: the sapin tile, the way most people start.
            Surface(onClick = onCreateProfile, enabled = !ui.busy, shape = RoundedCornerShape(20.dp), color = scheme.primary, modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(scheme.onPrimary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.PersonAdd, null, tint = scheme.onPrimary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Créer mon profil", style = MaterialTheme.typography.titleLarge, color = scheme.onPrimary)
                        Text("Un nom suffit. Les autres membres de la famille viendront ensuite.", style = MaterialTheme.typography.bodyMedium, color = scheme.onPrimary)
                    }
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = scheme.onPrimary)
                }
            }
            SectionLabel("J'ai déjà un carnet", Modifier.padding(top = 8.dp))
            CarnetCard {
                FirstChoice(Icons.Outlined.SettingsBackupRestore, "Restaurer une sauvegarde", "Un fichier de copie, ou votre clé de secours", enabled = !ui.busy) { restore = true }
                RowDivider()
                FirstChoice(Icons.Outlined.QrCodeScanner, "Rejoindre un profil partagé", "Scanner le QR code affiché sur l'autre téléphone", enabled = !ui.busy) { vm.message(null); scanFor = "join" }
            }
            ui.message?.let { Notice(it) }
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Rien n'est définitif : restaurer, rejoindre un partage ou créer un profil se retrouvent ensuite dans les réglages.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
    if (restore) ModalBottomSheet(onDismissRequest = { restore = false }) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Restaurer une sauvegarde", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp))
            CarnetCard {
                FirstChoice(Icons.Outlined.FileOpen, "Un fichier de copie complète", "Tout le carnet, réglages et rappels compris", enabled = !ui.busy) { restore = false; onRestoreFile() }
                RowDivider()
                FirstChoice(Icons.Outlined.Key, "Ma clé de secours", "Scanner son QR code : les profils protégés reviennent du stockage", enabled = !ui.busy) { restore = false; vm.message(null); scanFor = "key" }
            }
            TextButton(onClick = {
                val text = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                restore = false
                if (text.isBlank()) vm.message("Le presse-papiers est vide : copiez d'abord le code de votre clé de secours.") else vm.readRecovery(text)
            }, enabled = !ui.busy) { Text("Coller le code de la clé de secours") }
            Text("Le fichier remet le carnet tel qu'il était le jour de la copie. La clé de secours rapporte les profils protégés, à jour.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            TextButton(onClick = { restore = false }) { Text("Annuler") }
        }
    }
    when (scanFor) {
        "join" -> QrScannerDialog(ui, vm, onPickImage = null, title = "Rejoindre un partage", hint = "Le QR code « Inviter un téléphone » montré sur l'autre téléphone",
            onScanned = vm::scannedShareQr, onClose = { scanFor = "" })
        "key" -> QrScannerDialog(ui, vm, onPickImage = null, title = "Ma clé de secours", hint = "Le QR code de votre clé de secours, sur papier ou en PDF",
            onScanned = vm::readRecovery, onClose = { scanFor = "" })
    }
    FirstJoinHost(ui, vm, onSystemFlow, onJoined)
    if (ui.recovery != null && ui.invite == null) RecoverCarnetDialog(ui, vm)
}

/** A choice of « J'ai déjà un carnet »: its icon, its name, a line, a chevron. */
@Composable private fun FirstChoice(icon: ImageVector, title: String, text: String, enabled: Boolean, onClick: () -> Unit) {
    ListRow(title, supporting = text, leading = { IconBadge(icon, Tint.TEAL.tone()) }, onClick = if (enabled) onClick else null)
}

/**
 * The join sheet of an invitation read on « Votre carnet » (board PartageRejoindre), with the folder picker of a key-only one.
 * [onJoined] gets the profile id as soon as « Rejoindre » is tapped, so the tour waits for it rather than moving on when it lands
 * (not for a profile of a recovery key: « Retrouver mon carnet » lists it), and an empty id when the sheet is cancelled.
 */
@Composable private fun FirstJoinHost(ui: UiState, vm: CarnetViewModel, onSystemFlow: (Boolean) -> Unit, onJoined: (String) -> Unit) {
    val invite = ui.invite
    var picked by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pickedLabel by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> onSystemFlow(false); if (uri != null) picked = uri }
    LaunchedEffect(picked) { pickedLabel = picked?.let { vm.folderLabel(it) } }
    LaunchedEffect(invite == null) { if (invite == null) picked = null }
    if (invite == null) return
    val defaultDevice = remember { android.os.Build.MODEL.orEmpty().trim().take(DEVICE_NAME_MAX) }
    ShareJoinDialog(
        invite = invite, initialDevice = defaultDevice, busy = ui.busy, error = ui.message, folder = picked, folderLabel = pickedLabel,
        onPickFolder = {
            onSystemFlow(true)
            runCatching { picker.launch(null) }.onFailure { onSystemFlow(false); vm.message("Aucune application de ce téléphone ne permet de choisir un dossier.") }
        },
        onJoin = { device, own -> vm.message(null); if (ui.recovery == null) onJoined(invite.profileId); vm.joinShare(invite, device, own) },
        onCancel = { picked = null; onJoined(""); vm.dismissInvite() },
    )
}

/**
 * « Léo est sur ce téléphone » (board PremierRejoint): the profile joined, who it is shared with, « Ouvrir le carnet de Léo », and
 * « Créer aussi mon profil » (one's own profile stays on this phone).
 */
@Composable fun FirstJoinedScreen(profile: Profile, ui: UiState, vm: CarnetViewModel, onOpen: () -> Unit, onCreateOwn: () -> Unit) {
    val first = firstName(profile.name)
    var others by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(profile.id, ui.shares[profile.id]) { others = vm.shareDetails(profile.id)?.others.orEmpty() }
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SharedMark(shared = true, size = 72.dp) { ProfileAvatar(profile, 72.dp) }
            Text("$first est sur ce téléphone", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            Text(if (others.isEmpty()) "Vous partagez son profil. Ce que vous notez ici arrive sur l'autre téléphone, et inversement."
                else "Vous partagez son profil avec ${others.joinToString(", ")}. Ce que vous notez ici arrive chez l'autre, et inversement.",
                style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
            Text("Le carnet est déjà utilisable. Wi-Fi conseillé.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Button(onClick = onOpen, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Ouvrir le carnet de $first", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onClick = onCreateOwn, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Icon(Icons.Outlined.PersonAdd, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text("Créer aussi mon profil", style = MaterialTheme.typography.titleMedium)
            }
            Text("Votre profil à vous reste sur ce téléphone : seul celui de $first est partagé.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}
