package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.PausedShare
import fr.carnetsante.UiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Rule 60, « Rien ne s'arrête en silence » (mockup page « Partage d'un profil », row « Après une restauration : reprendre le
 * partage »): restoring a file says beforehand that the shares and the continuous backups pause (board RestaurerFichier), says after
 * which ones did (board RestaurationFaite, or RestaurationFaiteAilleurs on a phone without them), and each resumes in one gesture
 * (board ReprendrePartage, ReglagesProtectionPause in Réglages, the « Partage en pause » chip of Accueil).
 */

/** The amber disc of a paused share (rule 44: a state has its own mark). */
@Composable fun PauseDisc(size: Dp = 28.dp) {
    val amber = Tint.AMBER.tone()
    Box(Modifier.size(size).clip(CircleShape).background(amber.vivid), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Pause, "En pause", Modifier.size(size * 0.55f), tint = amber.onVivid)
    }
}

/** A step of « Ce qui va se passer » / « En reprenant »: a full disc, a title, a line. */
@Composable private fun StepRow(icon: ImageVector, disc: Color, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = Color.White) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** « Léo », « Léo et Camille », « Léo, Camille et Filou ». */
internal fun joinNames(list: List<String>): String = when (list.size) {
    0 -> ""; 1 -> list[0]; else -> list.dropLast(1).joinToString(", ") + " et " + list.last()
}

/** « aujourd'hui à 15:20 », « hier à 9:05 », « le 21 nov. à 9:12 ». */
internal fun pausedSince(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val hour = time.format(DateTimeFormatter.ofPattern("H:mm", Locale.FRENCH))
    return when (time.toLocalDate()) {
        today -> "aujourd'hui à $hour"
        today.minusDays(1) -> "hier à $hour"
        else -> "le ${time.format(DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH))} à $hour"
    }
}

/** What a paused share is: « Partage avec Téléphone de Lou », or « Sauvegarde continue » without another phone. */
internal fun pausedKind(p: PausedShare): String = if (p.phones.isEmpty()) "Sauvegarde continue" else "Partage avec ${joinNames(p.phones)}"

/**
 * « Restaurer un fichier » (board RestaurerFichier), a page instead of the old dialog: the file, « Ce qui va se passer » (the carnet
 * back to the file's state, the shares and continuous backups paused once what waits is sent, Health Connect to associate again),
 * the file's passphrase, and the rust « Vérifier et restaurer », with no box to tick: the page has said it all.
 */
@Composable fun RestoreFilePage(ui: UiState, vm: CarnetViewModel) {
    val file = ui.restoreFile ?: return
    var secret by remember { mutableStateOf("") }
    val shared = ui.snapshot.profiles.filter { it.id in ui.shares }.map { firstName(it.name) }
    val scheme = MaterialTheme.colorScheme
    FullScreenDialog("Restaurer un fichier", { if (!ui.busy) vm.discardImport() }, back = true, confirmLeave = false) {
        Surface(color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(20.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(SkippedGrey), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Description, null, Modifier.size(26.dp), tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    MiddleText(ui.restoreName.ifEmpty { "Fichier de sauvegarde" }, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 2)
                    Text("Copie complète en fichier · ${fr.carnetsante.core.FileSizes.label(file.length())}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        SectionLabel("Ce qui va se passer")
        CarnetCard {
            StepRow(Icons.Outlined.History, scheme.primary, "Le carnet revient à l'état du fichier",
                "Il remplace tout ce qui est sur ce téléphone. Le fichier est vérifié d'abord : s'il est abîmé, rien ne change.")
            if (shared.isNotEmpty()) {
                RowDivider()
                StepRow(Icons.Outlined.Pause, Tint.AMBER.tone().vivid, "Le partage et la sauvegarde continue se mettent en pause",
                    "${joinNames(shared)}. Ce qui attendait d'être envoyé part avant. Vous les reprendrez d'un geste, juste après.")
            }
            RowDivider()
            StepRow(Icons.Outlined.MonitorHeart, SkippedGrey, "Health Connect sera à associer de nouveau", "Les mesures déjà dans le carnet restent.")
        }
        SecretField(secret, { secret = it }, label = "Phrase secrète du fichier")
        ui.message?.let { Notice(it, error = true) }
        Button(onClick = { vm.restore(secret.toCharArray()); secret = "" }, enabled = !ui.busy && secret.isNotEmpty(), shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Icon(Icons.Outlined.History, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
            Text(if (ui.busy) ui.task.ifEmpty { "Restauration…" } else "Vérifier et restaurer", style = MaterialTheme.typography.titleMedium)
        }
        TextButton(onClick = vm::discardImport, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Annuler") }
    }
}

/**
 * « Carnet restauré » (boards RestaurationFaite and RestaurationFaiteAilleurs), in place of the old message: the profiles « En pause
 * depuis la restauration », each opening « Reprendre le partage », and « Reprendre le partage et la sauvegarde » / « Plus tard »; on
 * a phone that had none, « Scanner ma clé de secours » / « Scanner un QR code d'invitation ». The documents the file was made
 * without (review B9) are named. [onHealth] opens Health Connect (none: the row is not shown); [invite] shows the invitation row.
 */
@Composable fun RestoredPage(ui: UiState, vm: CarnetViewModel, onHealth: (() -> Unit)?, invite: Boolean = true) {
    val outcome = ui.restored ?: return
    var scanFor by rememberSaveable { mutableStateOf("") }
    // A key or an invitation read: its own page follows, this one has done its job.
    LaunchedEffect(ui.recovery != null, ui.invite != null) { if (ui.recovery != null || ui.invite != null) { scanFor = ""; vm.dismissRestored() } }
    val scheme = MaterialTheme.colorScheme
    val paused = outcome.paused
    FullScreenDialog("Restaurer un fichier", vm::dismissRestored, confirmLeave = false) {
        Surface(color = Tint.GREEN.tone().container, shape = RoundedCornerShape(20.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF2E9226)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(28.dp), tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text("Carnet restauré", style = MaterialTheme.typography.titleLarge, color = Tint.GREEN.tone().content)
                    Text("${outcome.profiles} profil${if (outcome.profiles > 1) "s" else ""}, ${outcome.documents} document${if (outcome.documents > 1) "s" else ""}",
                        style = MaterialTheme.typography.bodyMedium, color = Tint.GREEN.tone().content)
                }
            }
        }
        if (outcome.missing.isNotEmpty()) Notice(outcome.missing, icon = Icons.Outlined.Description)
        if (paused.isNotEmpty()) {
            Section("En pause depuis la restauration · ${paused.size}") {
                paused.forEachIndexed { i, p ->
                    if (i > 0) RowDivider()
                    ListRow(p.name, supporting = pausedKind(p), leading = { SharedMark(shared = p.phones.isNotEmpty(), size = 40.dp) { ProfileAvatar(p.name) } },
                        trailing = { PauseDisc() }, onClick = { vm.openResume(p.profileId) })
                }
            }
            Text("Le fichier ne contient ni partage ni sauvegarde continue. En les reprenant, ces profils reviennent à jour : tout ce qui a été envoyé depuis la copie revient.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            if (outcome.unsent) Notice("Ce qui n'a pas pu partir avant la restauration est gardé : il partira à la reprise.", icon = Icons.Outlined.CloudOff)
        } else {
            Section("Un profil était partagé ou protégé ?") {
                ListRow("Scanner ma clé de secours", supporting = "Rattache les profils protégés et les remet à jour",
                    leading = { Icon(Icons.Outlined.Key, null, tint = scheme.primary) }, onClick = { vm.message(null); scanFor = "key" })
                if (invite) {
                    RowDivider()
                    ListRow("Scanner un QR code d'invitation", supporting = "Affiché par un téléphone du partage, en personne",
                        leading = { Icon(Icons.Outlined.QrCodeScanner, null, tint = scheme.primary) }, onClick = { vm.message(null); scanFor = "join" })
                }
            }
            Text("Le fichier ne contient ni partage ni sauvegarde continue. Les profils restaurés ne sont pas supprimés : ils sont rattachés, puis remis à jour.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        }
        if (onHealth != null) {
            Section("À refaire") {
                ListRow("Associer Health Connect", supporting = "Les mesures du téléphone ne sont plus lues", leading = { Icon(Icons.Outlined.MonitorHeart, null, tint = scheme.primary) },
                    onClick = { vm.dismissRestored(); onHealth() })
            }
        }
        ui.message?.let { Notice(it, error = true) }
        if (paused.isNotEmpty()) {
            val label = when {
                paused.all { it.phones.isNotEmpty() } -> "Reprendre le partage"
                paused.none { it.phones.isNotEmpty() } -> "Reprendre la sauvegarde"
                else -> "Reprendre le partage et la sauvegarde"
            }
            SharePrimaryButton(if (ui.busy) "Reprise…" else label, Icons.Outlined.Sync, enabled = !ui.busy) { vm.resumeShares(paused.map { it.profileId }) }
            TextButton(onClick = vm::dismissRestored, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Plus tard") }
        } else SharePrimaryButton("Terminé", onClick = vm::dismissRestored)
    }
    when (scanFor) {
        "join" -> QrScannerDialog(ui, vm, onPickImage = null, title = "Rejoindre un partage", hint = "Le QR code « Inviter un téléphone » montré sur l'autre téléphone",
            onScanned = vm::scannedShareQr, onClose = { scanFor = "" })
        "key" -> QrScannerDialog(ui, vm, onPickImage = null, title = "Ma clé de secours", hint = "Le QR code de votre clé de secours, sur papier ou en PDF",
            onScanned = vm::readRecovery, onClose = { scanFor = "" })
    }
}

/**
 * « Reprendre le partage » of one profile (board ReprendrePartage): the amber band of the pause, what resuming does (the profile back
 * up to date from the store, the newest version wins, nothing to scan), « Quitter le partage » as the other way, then « Reprendre le
 * partage » / « Plus tard ».
 */
@Composable fun ResumeSharePage(ui: UiState, vm: CarnetViewModel) {
    val profileId = ui.resuming ?: return
    var paused by remember(profileId) { mutableStateOf<PausedShare?>(null) }
    var loaded by remember(profileId) { mutableStateOf(false) }
    LaunchedEffect(profileId, ui.shares[profileId]) { paused = vm.pausedShares().find { it.profileId == profileId }; loaded = true }
    var leaving by remember { mutableStateOf(false) }
    val p = paused
    // Resumed or left (here or elsewhere): nothing more to do on this page.
    LaunchedEffect(loaded, p == null) { if (loaded && p == null) vm.closeResume() }
    if (p == null) return
    val first = firstName(p.name)
    val amber = Tint.AMBER.tone()
    val scheme = MaterialTheme.colorScheme
    val guest = p.phones.isNotEmpty()
    val phones = joinNames(p.phones)
    FullScreenDialog("Reprendre le partage", vm::closeResume, back = true, confirmLeave = false) {
        Surface(color = amber.container, shape = RoundedCornerShape(20.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PauseDisc(56.dp)
                Column(Modifier.weight(1f)) {
                    Text(if (guest) "Le partage de $first est en pause" else "La sauvegarde continue de $first est en pause",
                        style = MaterialTheme.typography.titleLarge, color = amber.content)
                    Text("Depuis la restauration, ${pausedSince(p.since)}." + if (guest) " $phones continue${if (p.phones.size > 1) "nt" else ""} de son côté." else "",
                        style = MaterialTheme.typography.bodyMedium, color = amber.content)
                }
            }
        }
        SectionLabel("En reprenant")
        CarnetCard {
            StepRow(Icons.Outlined.Sync, scheme.primary, "$first revient à jour",
                if (guest) "Ce que $phones et vous avez noté depuis la copie revient du stockage, documents compris."
                else "Ce que vous avez noté depuis la copie revient de votre stockage, documents compris.")
            RowDivider()
            StepRow(Icons.Outlined.Schedule, scheme.primary, "La version la plus récente l'emporte", "Un élément corrigé ou supprimé depuis la copie le reste.")
            RowDivider()
            StepRow(Icons.Outlined.Key, scheme.primary, "Rien à scanner",
                "Ce téléphone a gardé la clé du partage." + if (guest) " Pour $phones, rien ne change." else "")
        }
        SectionLabel("Ou bien")
        CarnetCard {
            ListRow(if (guest) "Quitter le partage" else "Arrêter la sauvegarde continue",
                supporting = if (p.absent) "$first n'est pas dans le fichier : il ne restera pas sur ce téléphone" else "$first reste tel que dans le fichier, sur ce téléphone seulement",
                leading = { Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = scheme.error) }, onClick = if (ui.busy) null else ({ leaving = true }))
        }
        ui.message?.let { Notice(it, error = true) }
        SharePrimaryButton(if (ui.busy) "Reprise…" else if (guest) "Reprendre le partage" else "Reprendre la sauvegarde", Icons.Outlined.Sync, enabled = !ui.busy) {
            vm.resumeShares(listOf(profileId))
        }
        TextButton(onClick = vm::closeResume, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Plus tard") }
    }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false },
        title = { Text(if (guest) "Quitter le partage de $first ?" else "Arrêter la sauvegarde de $first ?") },
        text = { Text(if (p.absent) "$first n'est pas dans le fichier restauré : il ne reviendra pas sur ce téléphone. Les autres téléphones et la copie gardent tout."
            else "$first reste tel que dans le fichier, sur ce téléphone seulement. Les autres téléphones et la copie gardent leur version.") },
        confirmButton = { TextButton(onClick = { leaving = false; vm.leaveShare(profileId); vm.closeResume() }) { Text(if (guest) "Quitter" else "Arrêter", color = scheme.error) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Annuler") } })
}

/** True when the profile on screen has a share paused by a restore (rule 60): its chip says « Partage en pause ». */
fun UiState.shownPaused(): Boolean = !demo && shares[selectedProfile]?.restored != null
