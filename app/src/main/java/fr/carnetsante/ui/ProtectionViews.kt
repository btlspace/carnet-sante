package fr.carnetsante.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.ProtectStore
import fr.carnetsante.QrCodes
import fr.carnetsante.RecoveryPaper
import fr.carnetsante.UiState
import fr.carnetsante.core.Profile
import fr.carnetsante.core.ShareLabels
import fr.carnetsante.core.ShareRecovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Rule 51, the sync as a backup (boards ReglagesProtection, SauvegardeContinue, CleSecours, RetrouverCarnet): Réglages › Sauvegarde
 * says profile by profile whether a copy protects it, « Protéger » makes a share without guest, the recovery key opens every
 * protected profile on a new phone.
 */

/** The green check of a protected profile (rule 44: a state has its own mark). */
@Composable private fun ProtectedMark() {
    Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF2E9226)), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = Color.White)
    }
}

/**
 * The « Sauvegarde » section of Réglages (board ReglagesProtection): how many profiles a copy protects, each profile with its
 * state (a shared one, one in continuous backup, one « Sur ce téléphone seulement » with « Protéger »), and the recovery key.
 */
@Composable fun ProtectionSection(ui: UiState, vm: CarnetViewModel, onOpenShare: (String) -> Unit, onProtect: (Profile) -> Unit, onRecoveryKey: () -> Unit) {
    val profiles = ui.snapshot.profiles
    if (profiles.isEmpty() || ui.demo) return
    // The shares read from the vault (space and guests), and the statuses of this session: a profile is protected by either.
    var protection by remember { mutableStateOf<Map<String, fr.carnetsante.Protection>>(emptyMap()) }
    // Rule 60: the shares a restore paused, those of a profile the file did not hold included.
    var paused by remember { mutableStateOf<List<fr.carnetsante.PausedShare>>(emptyList()) }
    LaunchedEffect(ui.shares, ui.busy, profiles) { protection = vm.protection(); paused = vm.pausedShares() }
    val pausedIds = paused.mapTo(HashSet()) { it.profileId } + ui.shares.filterValues { it.restored != null }.keys
    // A paused profile is not counted as protected: nothing reaches its copy until « Reprendre ».
    val protectedIds = profiles.map { it.id }.filter { (it in ui.shares || it in protection) && it !in pausedIds }.toSet()
    val recovery by vm.recoveryKeys.state.collectAsStateWithLifecycle()
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }
    val zone = remember { ZoneId.systemDefault() }
    val scheme = MaterialTheme.colorScheme
    Section("Sauvegarde") {
        // Board ReglagesProtectionPause: the amber band of the pause and « Tout reprendre », in place of the count.
        if (paused.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Tint.AMBER.tone().container).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val amber = Tint.AMBER.tone()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PauseDisc(48.dp)
                Column(Modifier.weight(1f)) {
                    Text("${paused.size} profil${if (paused.size > 1) "s" else ""} en pause", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = amber.content)
                    Text("Depuis la restauration du fichier, ${pausedSince(paused.minOf { it.since }, now, zone)}", style = MaterialTheme.typography.bodySmall, color = amber.content)
                }
            }
            Button(onClick = { vm.resumeShares(paused.map { it.profileId }) }, enabled = !ui.busy, modifier = Modifier.padding(start = 62.dp).heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (ui.busy) "Reprise…" else "Tout reprendre")
            }
        } else Row(Modifier.fillMaxWidth().background(activeCardColor()).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(scheme.primary), contentAlignment = Alignment.Center) {
                Icon(if (protectedIds.isEmpty()) Icons.Outlined.Shield else Icons.Outlined.VerifiedUser, null, Modifier.size(26.dp), tint = scheme.onPrimary)
            }
            Column(Modifier.weight(1f)) {
                val n = protectedIds.size
                Text(when {
                    n == profiles.size && n == 1 -> "Profil protégé"
                    n == profiles.size -> "Tous les profils protégés"
                    else -> "$n profil${if (n > 1) "s" else ""} sur ${profiles.size} protégé${if (n > 1) "s" else ""}"
                }, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = scheme.onPrimaryContainer)
                Text(if (n == 0) "Vos profils n'existent que sur ce téléphone" else "Une copie chiffrée, tenue à jour toute seule",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onPrimaryContainer)
            }
        }
        profiles.forEach { profile ->
            RowDivider()
            val shared = profile.id in protectedIds
            val pause = paused.find { it.profileId == profile.id }
            if (profile.id in pausedIds) {
                val guest = pause?.phones?.isNotEmpty() ?: ((protection[profile.id]?.guests ?: 0) > 0)
                ListRow(profile.name, supporting = if (guest) "Partage en pause · rien n'est échangé" else "Sauvegarde continue en pause",
                    leading = { SharedMark(shared = guest, size = 40.dp) { ProfileAvatar(profile) } }, trailing = { PauseDisc() },
                    onClick = { vm.openResume(profile.id) })
            } else if (shared) {
                val status = ui.shares[profile.id]
                val (fresh, _) = ShareLabels.freshness(status, ui.shareSyncing == profile.id, now, zone)
                val last = status?.lastSync ?: 0L
                val state = when (fresh) {
                    ShareLabels.Fresh.SYNCING -> "copie en cours"
                    ShareLabels.Fresh.NEVER -> "pas encore copié"
                    ShareLabels.Fresh.OFFLINE, ShareLabels.Fresh.FAILED -> "à vérifier${if (last > 0) " · copie ${ShareLabels.ago(last, now, zone)}" else ""}"
                    ShareLabels.Fresh.OK -> "copie à jour ${ShareLabels.ago(last, now, zone)}"
                    ShareLabels.Fresh.WAITING -> if (status?.ended?.removed == true) "retiré du partage" else "partage en attente"
                    ShareLabels.Fresh.PAUSED -> "en pause"
                }
                val guest = (protection[profile.id]?.guests ?: 0) > 0
                ListRow(profile.name, supporting = "${if (guest) "Partagé" else "Sauvegarde continue"} · $state",
                    leading = { SharedMark(shared = guest, size = 40.dp) { ProfileAvatar(profile) } },
                    trailing = { if (fresh == ShareLabels.Fresh.OK || fresh == ShareLabels.Fresh.SYNCING) ProtectedMark()
                        else IconBadge(Icons.Outlined.PriorityHigh, Tint.AMBER.tone(), 28.dp) },
                    chevron = false, onClick = { onOpenShare(profile.id) })
            } else Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                ListRow(profile.name, supporting = "Sur ce téléphone seulement", strong = true, leading = { ProfileAvatar(profile) })
                OutlinedButton(onClick = { onProtect(profile) }, enabled = !ui.busy, modifier = Modifier.padding(start = 72.dp).heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Shield, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Protéger ${firstName(profile.name)}")
                }
            }
        }
        // A profile the file did not hold, kept paused: « Reprendre » brings it back.
        paused.filter { p -> profiles.none { it.id == p.profileId } }.forEach { p ->
            RowDivider()
            ListRow(p.name, supporting = "Pas dans le fichier · ${if (p.phones.isEmpty()) "sauvegarde continue" else "partage"} en pause",
                leading = { SharedMark(shared = p.phones.isNotEmpty(), size = 40.dp) { ProfileAvatar(p.name) } }, trailing = { PauseDisc() },
                onClick = { vm.openResume(p.profileId) })
        }
        if (protectedIds.isNotEmpty() || paused.isNotEmpty()) {
            RowDivider()
            val covered = recovery.covers(protection.mapValues { it.value.space })
            val made = recovery.madeAt?.let { Instant.ofEpochMilli(it).atZone(zone).format(DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)) }
            ListRow("Clé de secours", strong = true,
                supporting = when {
                    made == null -> "À ranger hors du téléphone : sans elle, les copies sont illisibles"
                    covered -> "Rangée le $made, hors du téléphone"
                    else -> "À refaire : un profil protégé depuis n'y est pas"
                },
                leading = { Icon(Icons.Outlined.Key, null, tint = if (covered) scheme.primary else scheme.error) }, onClick = onRecoveryKey)
        }
    }
}

/**
 * « Protéger » a profile (board SauvegardeContinue): a share without guest. On a store already used by another profile, at once;
 * on another store, through the storage pages of sharing ([onOtherStore]).
 */
@Composable fun ProtectDialog(profile: Profile, ui: UiState, vm: CarnetViewModel, onOtherStore: () -> Unit, onDismiss: () -> Unit) {
    val first = firstName(profile.name)
    var stores by remember { mutableStateOf<List<ProtectStore>?>(null) }
    LaunchedEffect(Unit) { stores = vm.protectStores() }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(stores) { val list = stores; if (chosen == null && list != null) chosen = list.firstOrNull()?.profileId ?: "" }
    // Protected: the dialog has done its job.
    val done = profile.id in ui.shares
    LaunchedEffect(done) { if (done) onDismiss() }
    FullScreenDialog("Protéger un profil", onDismiss, confirmLeave = false) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
            ProfileAvatar(profile, 48.dp)
            Text("Protéger $first", style = MaterialTheme.typography.titleLarge)
        }
        ShareNotice(Icons.Outlined.CloudSync, "Sauvegarde continue : une copie chiffrée du profil part vers votre stockage à chaque modification.")
        SectionLabel("Où ranger la copie")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stores.orEmpty().forEach { store ->
                ChoiceCard(selected = chosen == store.profileId, title = "Avec ${names(store.names)}", detail = store.label, onClick = { chosen = store.profileId })
            }
            ChoiceCard(selected = chosen == "", title = "Un autre stockage", detail = "Nextcloud, WebDAV ou dossier du téléphone", onClick = { chosen = "" })
        }
        ShareNotice(Icons.Outlined.Lock, "Personne d'autre n'y a accès. C'est un partage sans invité : vous pourrez inviter un téléphone plus tard, sans rien refaire.", outlined = true)
        ShareNotice(Icons.Outlined.Key, "Votre clé de secours changera : l'app vous proposera de la ranger à nouveau.", outlined = true)
        ShareNotice(Icons.Outlined.Download, "Tout le profil part, documents compris. Wi-Fi conseillé pour le premier envoi.", outlined = true)
        ui.message?.let { Notice(it, error = true) }
        SharePrimaryButton(if (ui.busy) "Protection…" else "Protéger $first", Icons.Outlined.Shield, enabled = !ui.busy && chosen != null) {
            val from = chosen
            if (from.isNullOrEmpty()) onOtherStore() else vm.protectWith(profile.id, from)
        }
    }
}

private fun names(list: List<String>): String = when (list.size) {
    0 -> "un autre profil"; 1 -> list[0]; else -> list.dropLast(1).joinToString(", ") + " et " + list.last()
}

@Composable private fun ChoiceCard(selected: Boolean, title: String, detail: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = if (selected) activeCardColor() else scheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else scheme.outline), modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RadioButton(selected = selected, onClick = null)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * The recovery key of the carnet (board CleSecours): its QR code, « Enregistrer en PDF », « Imprimer », « Copier le code », and
 * « J'ai rangé ma clé de secours » before « Terminé ». Made when the page opens, kept only while it is open; screenshots blocked.
 */
@Composable fun RecoveryKeyDialog(ui: UiState, vm: CarnetViewModel, onSystemFlow: (Boolean) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    var key by remember { mutableStateOf<ShareRecovery?>(null) }
    var none by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { key = vm.recoveryKey(); none = key == null }
    val k = key
    val names = remember(k, ui.snapshot.profiles) {
        k?.invites?.map { i -> firstName(ui.snapshot.profiles.find { it.id == i.profileId }?.name ?: i.profileName) }.orEmpty()
    }
    val bitmap = remember(k) { k?.let { runCatching { QrCodes.encode(it.encode()) }.getOrNull() } }
    var stored by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        onSystemFlow(false)
        val current = key
        if (uri != null && current != null) scope.launchCatching(vm) {
            val bytes = withContext(Dispatchers.Default) { RecoveryPaper.pdf(current, names) }
            withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("") }
            vm.message("Clé de secours enregistrée en PDF.")
        }
    }
    // Leaving the page empties the clipboard if it still holds the code (review B30), as « Terminé » does.
    val close = { RecoveryPaper.clear(context); onDone() }
    FullScreenDialog("Clé de secours", close, secure = true, confirmLeave = false) {
        if (k == null) {
            if (none) Notice("Aucun profil protégé ne peut être lu pour l'instant : rouvrez le carnet, puis réessayez.", error = true)
            else Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@FullScreenDialog
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Ouvre ${names(names)} · faite le ${RecoveryPaper.day(k)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(color = Color.White, shape = RoundedCornerShape(20.dp), border = cardBorder()) {
                Box(Modifier.padding(12.dp).size(248.dp), contentAlignment = Alignment.Center) {
                    if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize().semantics { contentDescription = "QR code de la clé de secours" }, filterQuality = FilterQuality.None)
                    else Text("Trop de profils pour un QR code : enregistrez le PDF ou copiez le code.", style = MaterialTheme.typography.bodyMedium, color = Color.Black)
                }
            }
        }
        ShareOutlinedButton("Enregistrer en PDF", Icons.Outlined.PictureAsPdf, enabled = !ui.busy) {
            // The file picker leaves the app: the lock waits (as for every system page).
            onSystemFlow(true)
            runCatching { save.launch("cle-de-secours-carnet-sante.pdf") }.onFailure { onSystemFlow(false); vm.message("Aucune application de ce téléphone ne permet d'enregistrer un fichier.") }
        }
        ShareOutlinedButton("Imprimer", Icons.Outlined.Print, enabled = !ui.busy) {
            scope.launchCatching(vm) { val bytes = withContext(Dispatchers.Default) { RecoveryPaper.pdf(k, names) }; onSystemFlow(true); RecoveryPaper.print(context, bytes) { onSystemFlow(false) } }
        }
        ShareOutlinedButton("Copier le code", Icons.Outlined.ContentCopy, enabled = !ui.busy) { RecoveryPaper.copy(context, k) }
        ShareWarn(Icons.Outlined.Key, "Rangez-la hors de ce téléphone : sur papier ou dans un coffre de mots de passe. Sans elle, les copies sont illisibles, même pour vous. Avec elle, on peut lire ces profils.")
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = stored, onCheckedChange = { stored = it })
            Text("J'ai rangé ma clé de secours", style = MaterialTheme.typography.bodyLarge)
        }
        SharePrimaryButton("Terminé", enabled = stored) { vm.recoverySaved(k); close() }
    }
}

/** Runs [block] in this scope, its failure said in the snackbar rather than crashing. */
private fun kotlinx.coroutines.CoroutineScope.launchCatching(vm: CarnetViewModel, block: suspend () -> Unit) = launch {
    try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { vm.message("L'opération n'a pas pu aboutir.") }
}

/**
 * « Retrouver mon carnet » (board RetrouverCarnet), once a recovery key is read: the profiles it opens, this phone's name, and
 * « Récupérer » for the ones whose key carries the access. A profile kept with one's own access is joined from its row, through
 * the join sheet. Rows already on this phone say so.
 */
@Composable fun RecoverCarnetDialog(ui: UiState, vm: CarnetViewModel) {
    val key = ui.recovery ?: return
    val defaultDevice = remember { android.os.Build.MODEL.orEmpty().trim().take(DEVICE_NAME_MAX) }
    var device by rememberSaveable { mutableStateOf(defaultDevice) }
    val here = ui.snapshot.profiles.mapTo(HashSet()) { it.id }
    // Rule 60 (board RetrouverCarnetDejaIci): a profile here without share (restored from a file) is attached, not skipped.
    val linked = ui.shares.keys
    val missing = key.invites.filter { it.profileId !in linked }
    val ready = missing.filter { it.hasAccess() }
    val attach = missing.count { it.profileId in here }
    val host = key.invites.firstNotNullOfOrNull { it.link?.url }?.let { "Nextcloud · ${ShareLabels.host(it)} · " }.orEmpty()
    FullScreenDialog("Retrouver mon carnet", vm::dismissRecovery, back = true, confirmLeave = false) {
        Surface(color = activeCardColor(), shape = RoundedCornerShape(20.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text("Clé de secours reconnue", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("${host}clé du ${RecoveryPaper.day(key)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
        Section("${if (attach > 0 && attach == missing.size) "Profils à rattacher" else "Profils retrouvés"} · ${key.invites.size}") {
            key.invites.forEachIndexed { i, invite ->
                if (i > 0) RowDivider()
                val on = invite.profileId in linked
                val present = invite.profileId in here && !on
                ListRow(invite.profileName, leading = { ProfileAvatar(invite.profileName) }, chevron = false,
                    supporting = when {
                        on -> "Sur ce téléphone"
                        present && invite.hasAccess() -> "Déjà sur ce téléphone · sera rattaché"
                        present -> "Déjà sur ce téléphone · ${if (invite.transport == "dossier") "choisissez le dossier" else "identifiants WebDAV à saisir"}"
                        invite.hasAccess() -> "Tout le profil sera téléchargé"
                        invite.transport == "dossier" -> "Dans un dossier du téléphone : choisissez-le"
                        else -> "Sur votre WebDAV : identifiants à saisir"
                    },
                    trailing = when {
                        on -> { { Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) } }
                        present && invite.hasAccess() -> { { Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Link, "À rattacher", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary) } } }
                        !invite.hasAccess() -> { { TextButton(onClick = { vm.recoverOne(invite) }, enabled = !ui.busy) { Text("Rejoindre") } } }
                        else -> null
                    })
            }
        }
        if (missing.isNotEmpty()) DeviceNameField(device, { device = it }, enabled = !ui.busy)
        if (attach > 0) ShareNotice(Icons.Outlined.Link, "Rien n'est supprimé. Chaque profil est rattaché à sa copie, puis remis à jour : pour chaque élément, la version la plus récente l'emporte.")
        ShareNotice(Icons.Outlined.Info, "Les réglages, les rappels et le verrouillage ne sont pas dans cette copie : ils se refont ici, ou reviennent avec un fichier de copie complète.")
        ui.message?.let { Notice(it, error = true) }
        if (ready.isNotEmpty()) {
            val verb = if (ready.all { it.profileId in here }) "Rattacher" else "Récupérer"
            SharePrimaryButton(if (ui.busy) "Récupération…" else "$verb ${ready.size} profil${if (ready.size > 1) "s" else ""}", if (verb == "Rattacher") Icons.Outlined.Link else Icons.Outlined.Download,
                enabled = !ui.busy && device.isNotBlank()) { vm.recoverCarnet(device.trim()) }
            Text("Tout est téléchargé sur ce téléphone. Wi-Fi conseillé.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        } else if (missing.isEmpty()) SharePrimaryButton("Terminé", onClick = vm::dismissRecovery)
    }
}
