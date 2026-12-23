package fr.carnetsante.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.Undo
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.DemoLimits
import fr.carnetsante.NextcloudLogin
import fr.carnetsante.QrCodes
import fr.carnetsante.ShareAuthors
import fr.carnetsante.ShareDetails
import fr.carnetsante.SharePhone
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import kotlinx.coroutines.delay

/*
 * « Partage du profil » (mockup page `partage`, rules 41, 42, 44 and 45): boards Partage, PartageStockage (with its Attente,
 * Avance and Dossier states), PartageInvitation, PartageRejoindre (and Avance), PartageActif and PartageConflits, the banner of
 * board ConsultationConflit and the shared mark of board MenuProfilPartage. [ShareSettings] holds the
 * navigation and talks to the view model; every page below it is stateless apart from what is typed, so it is tested alone.
 */

/** The storage tiles (rule 41): Nextcloud first and preselected, WebDAV, then a phone folder kept in sync by another app. */
internal object ShareTiles {
    const val NEXTCLOUD = "nextcloud"
    const val WEBDAV = "webdav"
    const val FOLDER = ShareFolder.TRANSPORT
    val storages = listOf(
        TileOption(NEXTCLOUD, "Nextcloud", FormGlyphs.Cloud, Tint.BLUE, "clé en main"),
        TileOption(WEBDAV, "WebDAV", FormGlyphs.Server, Tint.VIOLET, "NAS ou serveur"),
        TileOption(FOLDER, "Dossier du téléphone", FormGlyphs.Folder, Tint.TEAL, "via une autre app"),
    )
    /** How a phone reaches the files with its own access (a key-only invitation, or « Configuration avancée »). */
    val access = storages.drop(1)
}

/** A WebDAV access the app accepts: `https://` only (the phone refuses clear text), a login and a password. */
internal fun webdavReady(url: String, user: String, password: String): Boolean =
    url.trim().startsWith("https://") && ShareDav.isSecureUrl(url.trim()) && user.isNotBlank() && password.isNotEmpty()

private tailrec fun Context.findActivity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.findActivity(); else -> null }

/** The first name a board shows in its titles (« Partager Léo »). */
internal fun firstName(name: String): String = name.trim().substringBefore(' ').ifEmpty { name.trim() }

/** The longest phone name the store keeps ([ShareLocal.sealName]). */
internal const val DEVICE_NAME_MAX = 60

private enum class ShareOverlay { NONE, STORAGE, INVITE, SCAN }

/**
 * « Partage du profil », opened from Réglages: the share of the profile shown when it has one (board PartageActif), otherwise the
 * board Partage, then the storage form, the invitation and the join sheet over it. A scanned invitation (from any scanner) opens
 * the join sheet. [onSystemFlow] tells the activity that a system screen (folder picker, browser) is about to cover the app, so
 * the vault is not locked under it. Leaving the Nextcloud pages ends their sign-in.
 */
@Composable fun ShareSettings(
    ui: UiState, vm: CarnetViewModel, onSystemFlow: (Boolean) -> Unit, onBack: () -> Unit,
    // Opened from Réglages › Sauvegarde (rule 51): on [startProfile], on its storage form when [startStorage] (« Un autre stockage »).
    startProfile: String? = null, startStorage: Boolean = false,
) {
    val context = LocalContext.current
    var profileId by rememberSaveable { mutableStateOf((startProfile ?: ui.selectedProfile).takeIf { id -> ui.snapshot.profiles.any { it.id == id } }.orEmpty()) }
    var active by rememberSaveable { mutableStateOf(profileId in ui.shares) }
    // Reached from Partage (back goes there), or opened straight on the active share from Réglages (back goes to Réglages).
    var fromHome by rememberSaveable { mutableStateOf(false) }
    var overlay by rememberSaveable { mutableStateOf(if (startStorage && profileId.isNotEmpty() && profileId !in ui.shares) ShareOverlay.STORAGE else ShareOverlay.NONE) }
    var joining by rememberSaveable { mutableStateOf("") }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var conflictsOpen by rememberSaveable { mutableStateOf(false) }
    // Rule 52: « Activité du profil », drawn over the share's page (back returns to it).
    var activityOpen by rememberSaveable { mutableStateOf(false) }
    // Rule 55: the phone being removed (its id), and the recovery key to make again once it is.
    var removing by rememberSaveable { mutableStateOf("") }
    var recoveryOpen by rememberSaveable { mutableStateOf(false) }
    // The folder last picked, and for what: the storage form, the join sheet or « Choisir le dossier » of an active share.
    var picked by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pickFor by rememberSaveable { mutableStateOf("") }
    var pickedLabel by remember { mutableStateOf<String?>(null) }
    // The last message while a page drawn over the snackbar is open: shown on that page, cleared by the next action.
    var pageError by remember { mutableStateOf<String?>(null) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (pickFor == "repick") vm.changeShareFolder(profileId, uri) else { picked = uri; pageError = null }
    }
    val pickFolder: (String) -> Unit = { target ->
        pickFor = target
        onSystemFlow(true)
        runCatching { folderPicker.launch(null) }.onFailure { onSystemFlow(false); vm.message("Aucune application de ce téléphone ne permet de choisir un dossier.") }
    }
    LaunchedEffect(picked) { pickedLabel = picked?.let { vm.folderLabel(it) } }
    LaunchedEffect(ui.message) { val m = ui.message; if (m != null && (overlay != ShareOverlay.NONE || ui.invite != null || removing.isNotEmpty())) pageError = m }
    LaunchedEffect(overlay, ui.invite == null) { pageError = null }
    // A recovery key read by the join scanner (rule 51): the scanner closes under « Retrouver mon carnet ».
    LaunchedEffect(ui.recovery != null) { if (ui.recovery != null && overlay == ShareOverlay.SCAN) overlay = ShareOverlay.NONE }
    // A new scanned invitation replaces the scanner by the join sheet (once: not again when the activity is recreated).
    var inviteSeen by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(ui.invite) {
        val seen = ui.invite?.let { "${it.space}/${it.profileId}" }.orEmpty()
        if (seen != inviteSeen) { inviteSeen = seen; if (seen.isNotEmpty()) { overlay = ShareOverlay.NONE; picked = null } }
    }
    // Joined: the share's page, as on the board.
    val joined = joining.isNotEmpty() && joining in ui.shares
    LaunchedEffect(joined) { if (joined) { profileId = joining; joining = ""; active = true; fromHome = true } }
    // Left: back to Réglages, as on the board.
    val shared = profileId in ui.shares
    LaunchedEffect(shared, leaving) { if (leaving && !shared) { leaving = false; active = false; onBack() } }
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }
    val profile = ui.snapshot.profiles.find { it.id == profileId }
    val defaultDevice = remember { android.os.Build.MODEL.orEmpty().trim().take(DEVICE_NAME_MAX) }

    val removed = ui.shareRemoved?.takeIf { it.profileId == profileId }
    LaunchedEffect(removed) { if (removed != null) removing = "" }
    val ended = ui.shares[profileId]?.ended
    // Joined again with the new QR code: the scanner gives way to the share's page.
    LaunchedEffect(ended == null) { if (ended == null && overlay == ShareOverlay.SCAN && active) overlay = ShareOverlay.NONE }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var phoneDetails by remember(profileId) { mutableStateOf<ShareDetails?>(null) }
    LaunchedEffect(profileId, ui.shares[profileId], ui.busy) { phoneDetails = if (shared) vm.shareDetails(profileId) else null }

    if (active && shared && activityOpen) {
        BackHandler { activityOpen = false }
        ProfileActivityScreen(ui, vm, profileId, onBack = { activityOpen = false })
    } else if (active && shared && ended != null) {
        val back: () -> Unit = { if (fromHome) active = false else onBack() }
        BackHandler(onBack = back)
        ShareEndedScreen(
            profileName = profile?.name ?: "Profil", ended = ended, pending = phoneDetails?.pending ?: 0, busy = ui.busy,
            onKeep = { leaving = true; vm.leaveShare(profileId) }, onScan = { overlay = ShareOverlay.SCAN },
            onDelete = { confirmDelete = true }, onBack = back,
        )
        if (confirmDelete && profile != null) Confirm("Supprimer ${profile.name} de ce téléphone ?",
            "Le profil et ses documents sont effacés de ce téléphone seulement. Les autres téléphones gardent leur copie.",
            onDismiss = { confirmDelete = false }, confirmLabel = "Supprimer", destructive = true) {
            confirmDelete = false; vm.deleteProfile(profile.id); onBack()
        }
    } else if (active && shared && removed != null) {
        val done: () -> Unit = { vm.dismissShareRemoved() }
        BackHandler(onBack = done)
        ShareRemovedScreen(removed.name, removed.closed, phoneDetails, onRecoveryKey = { recoveryOpen = true },
            onInvite = { overlay = ShareOverlay.INVITE }, onDone = done)
        if (recoveryOpen) RecoveryKeyDialog(ui, vm, onSystemFlow, onDone = { recoveryOpen = false })
        if (overlay == ShareOverlay.INVITE && profile != null) {
            var text by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(profileId) { text = vm.shareInviteText(profileId) }
            ShareInviteDialog(profile, phoneDetails?.storage.orEmpty(), phoneDetails?.linkInvite ?: false, text) { overlay = ShareOverlay.NONE }
        }
    } else if (active && shared && removing.isNotEmpty() && phoneDetails?.phones?.any { it.device == removing } == true) {
        val phone = phoneDetails!!.phones.first { it.device == removing }
        BackHandler { removing = "" }
        ShareRemoveScreen(profile?.name ?: "Profil", phone, others = phoneDetails!!.phones.size - 1, busy = ui.busy, error = pageError,
            onRemove = { pageError = null; vm.removeShareDevice(profileId, phone.device, phone.name) }, onCancel = { removing = ""; pageError = null })
    } else if (active && shared) {
        var details by remember(profileId) { mutableStateOf<ShareDetails?>(null) }
        LaunchedEffect(profileId, ui.shares[profileId], ui.busy) { details = vm.shareDetails(profileId) }
        val back: () -> Unit = { if (fromHome) active = false else onBack() }
        BackHandler(onBack = back)
        ShareActiveScreen(
            name = profile?.name ?: "Profil", status = ui.shares[profileId], details = details, now = now, busy = ui.busy,
            onSyncNow = { vm.syncShareNow(profileId) }, onChangeFolder = { pickFolder("repick") },
            onShowInvite = { overlay = ShareOverlay.INVITE }, onRename = { vm.renameShareDevice(profileId, it) },
            onLeave = { leaving = true; vm.leaveShare(profileId) }, onBack = back, onOpenConflicts = { conflictsOpen = true },
            syncing = ui.shareSyncing == profileId, onOpenActivity = { activityOpen = true },
            onOpenPhone = { removing = it.device; pageError = null }, onResume = { vm.openResume(profileId) },
        )
        if (conflictsOpen) ShareConflictsHost(ui, vm, profileId, onDismiss = { conflictsOpen = false })
        if (overlay == ShareOverlay.INVITE && profile != null) {
            var text by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(profileId) { text = vm.shareInviteText(profileId) }
            ShareInviteDialog(profile, details?.storage.orEmpty(), details?.linkInvite ?: false, text) { overlay = ShareOverlay.NONE }
        }
    } else {
        BackHandler(onBack = onBack)
        ShareHomeScreen(
            profiles = ui.snapshot.profiles, shares = ui.shares, selected = profileId, now = now, demo = ui.demo, busy = ui.busy,
            onSelect = { profileId = it }, onShare = { picked = null; overlay = ShareOverlay.STORAGE },
            onJoin = { overlay = ShareOverlay.SCAN }, onOpenShare = { profileId = it; active = true; fromHome = true }, onBack = onBack,
        )
        if (overlay == ShareOverlay.STORAGE && profile != null) {
            // Leaving the Nextcloud pages ends the sign-in; a rotation does not leave them.
            val activity = context.findActivity()
            DisposableEffect(Unit) { onDispose { if (activity?.isChangingConfigurations != true) vm.cancelNextcloudLogin() } }
            ShareStorageDialog(
                profileName = profile.name, initialDevice = defaultDevice, login = ui.nextcloudLogin, created = shared, busy = ui.busy, error = pageError,
                folder = picked, folderLabel = pickedLabel, onPickFolder = { pickFolder("storage") },
                onNextcloudLogin = { pageError = null; vm.nextcloudLogin(it) },
                onOpenBrowser = { url ->
                    onSystemFlow(true)
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { onSystemFlow(false); vm.message("Aucun navigateur n'est installé sur ce téléphone.") }
                },
                onCancelLogin = vm::cancelNextcloudLogin,
                onCreateNextcloud = { device -> pageError = null; vm.createShareNextcloud(profileId, device) },
                onCreateWebDav = { target, device -> pageError = null; vm.createShare(profileId, target, device) },
                onCreateFolder = { uri, device -> pageError = null; vm.createShareFolder(profileId, uri, device) },
                onContinue = { active = true; fromHome = true; overlay = ShareOverlay.INVITE },
                onDismiss = { overlay = ShareOverlay.NONE },
            )
        }
    }
    if (overlay == ShareOverlay.SCAN && ui.invite == null) {
        QrScannerDialog(ui, vm, onPickImage = null, title = "Rejoindre un partage", hint = "Le QR code « Inviter un téléphone » montré sur l'autre téléphone",
            onScanned = vm::scannedShareQr, onClose = { overlay = ShareOverlay.NONE })
    }
    ui.invite?.let { invite ->
        ShareJoinDialog(
            invite = invite, initialDevice = defaultDevice, busy = ui.busy, error = pageError, folder = picked, folderLabel = pickedLabel,
            onPickFolder = { pickFolder("join") },
            onJoin = { device, own -> pageError = null; joining = invite.profileId; vm.joinShare(invite, device, own) },
            onCancel = { picked = null; vm.dismissInvite() },
        )
    }
}

// ---- Board Partage ----

/**
 * Board Partage: what sharing is, the profile to share (tiles, rule 41), « Partager ce profil » and « Rejoindre un partage », how
 * it works (folded). The profiles already shared are listed under it, each opening its share. In the demo nothing can be shared
 * (rule 29): the page says so and its two actions are off.
 */
@Composable fun ShareHomeScreen(
    profiles: List<Profile>, shares: Map<String, ShareStatus>, selected: String, now: Long, demo: Boolean, busy: Boolean,
    onSelect: (String) -> Unit, onShare: () -> Unit, onJoin: () -> Unit, onOpenShare: (String) -> Unit, onBack: () -> Unit,
) {
    val free = profiles.filter { it.id !in shares }
    val chosen = selected.takeIf { id -> free.any { it.id == id } } ?: free.firstOrNull()?.id
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Partage du profil", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(20.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Groups, null, tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Tenir un profil à deux", style = MaterialTheme.typography.titleLarge)
                        Text("Deux personnes, par exemple deux parents, gardent le même profil à jour, chacune sur son téléphone.",
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (demo) Notice(DemoLimits.SHARE)
            if (free.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Profil à partager")
                val firsts = free.map { firstName(it.name) }
                ChoiceTiles(free.map { p -> profileTile(p, if (firsts.count { it == firstName(p.name) } > 1) p.name else firstName(p.name)) }, chosen,
                    { code -> if (code != null) onSelect(code) }, columns = 3, wide = false)
            }
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (free.isNotEmpty()) SharePrimaryButton("Partager ce profil", Icons.Outlined.Groups, enabled = !demo && !busy && chosen != null) {
                    if (chosen != null && chosen != selected) onSelect(chosen)
                    onShare()
                }
                ShareOutlinedButton("Rejoindre un partage", Icons.Outlined.QrCode2, enabled = !demo && !busy, onClick = onJoin)
            }
            val sharedProfiles = profiles.filter { it.id in shares }
            if (sharedProfiles.isNotEmpty()) Section("Profils partagés") {
                sharedProfiles.forEachIndexed { i, p ->
                    if (i > 0) RowDivider()
                    val status = shares[p.id]
                    ListRow(p.name, supporting = status?.let { if (it.error.isNotEmpty()) "La dernière synchronisation a échoué" else ShareLabels.synced(it.lastSync, now, java.time.ZoneId.systemDefault()) },
                        leading = { ProfileAvatar(p) }, onClick = { onOpenShare(p.id) })
                }
            }
            CarnetCard {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (open) "Replier" else "Déplier") { open = !open }
                    .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.HelpOutline, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text("Comment ça marche", style = MaterialTheme.typography.titleMedium)
                        Text("Chiffrement, stockage, invitation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (open) {
                    HowItWorks(Icons.Outlined.Lock, "Chiffré de bout en bout", "Seuls les téléphones du partage peuvent lire le profil.")
                    HowItWorks(Icons.Outlined.Folder, "Sur le stockage de votre choix", "Votre Nextcloud, un autre serveur à vous ou un dossier du téléphone tenu à jour par une autre app. Rien sur les serveurs du développeur.")
                    HowItWorks(Icons.Outlined.Download, "Une copie complète sur chaque téléphone", "Chaque synchro télécharge tout, PDF compris : le profil reste lisible sans connexion.")
                    HowItWorks(Icons.Outlined.QrCode2, "La clé passe en personne", "Par un QR code montré sur l'écran, jamais par message. Avec Nextcloud, l'autre personne n'a besoin d'aucun compte.")
                }
            }
            Text("Rien n'est partagé tant que vous ne le décidez pas. L'application ne contacte que le stockage que vous choisissez.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** A profile as a tile: its initials (or icon), an animal without an icon wearing the paw on amber, as on the board. */
private fun profileTile(p: Profile, label: String): TileOption =
    if (p.animal && p.icon.isBlank()) TileOption(p.id, label, FormGlyphs.Paw, Tint.AMBER)
    else TileOption(p.id, label, FormGlyphs.User, Tint.TEAL, avatar = { ProfileAvatar(p, 40.dp) })

@Composable private fun HowItWorks(icon: ImageVector, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

// ---- Board PartageStockage (and its Attente, Avance and Dossier states) ----

/**
 * « Partager Léo »: this phone's name, then where the shared profile goes (three tiles, Nextcloud preselected) and the chosen
 * tile's form. **Nextcloud**: its address, « Se connecter à Nextcloud » opens the login page in the browser ([onOpenBrowser]),
 * a waiting card with « Annuler » ([onCancelLogin]) and « Rouvrir le navigateur »; once connected the share is created
 * ([onCreateNextcloud]) and « Continuer » goes on to the invitation. **WebDAV**: address, login, password; « Tester et partager »
 * is off until the address is `https://`. **Dossier du téléphone**: « Choisir un dossier » ([onPickFolder]), the folder chosen,
 * then « Partager ». [created] turns true once the share exists; WebDAV and folder shares then go on at once ([onContinue]).
 */
@Composable fun ShareStorageDialog(
    profileName: String, initialDevice: String, login: NextcloudLogin, created: Boolean, busy: Boolean, error: String?,
    folder: Uri?, folderLabel: String?, onPickFolder: () -> Unit, onNextcloudLogin: (String) -> Unit, onOpenBrowser: (String) -> Unit,
    onCancelLogin: () -> Unit, onCreateNextcloud: (String) -> Unit, onCreateWebDav: (ShareTarget, String) -> Unit,
    onCreateFolder: (Uri, String) -> Unit, onContinue: () -> Unit, onDismiss: () -> Unit,
) {
    var device by rememberSaveable { mutableStateOf(initialDevice) }
    var tile by rememberSaveable { mutableStateOf(ShareTiles.NEXTCLOUD) }
    var server by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val name = device.trim()
    // Another tile while the sign-in waits: it ends (no poll goes on behind a form that no longer shows it).
    LaunchedEffect(tile) { if (tile != ShareTiles.NEXTCLOUD && login !is NextcloudLogin.Idle) onCancelLogin() }
    val waitingUrl = (login as? NextcloudLogin.Waiting)?.loginUrl
    // Once per sign-in: a rotation or any other recreation must not send the user back to the browser.
    var openedUrl by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(waitingUrl) { if (waitingUrl != null && waitingUrl != openedUrl) { openedUrl = waitingUrl; onOpenBrowser(waitingUrl) } }
    // Signed in: the folder and its protected link are created at once, as the board's « Dossier et lien de partage créés » says.
    val connected = login is NextcloudLogin.Connected
    // Requested once per sign-in (« Continuer » retries by hand): not again after a recreation, nor while the first call runs.
    var createRequested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(connected) {
        if (!connected) createRequested = false
        else if (!created && !createRequested && tile == ShareTiles.NEXTCLOUD) { createRequested = true; onCreateNextcloud(name) }
    }
    LaunchedEffect(created) { if (created && tile != ShareTiles.NEXTCLOUD) onContinue() }
    val webdavOk = !busy && name.isNotEmpty() && webdavReady(url, user, password)
    FullScreenDialog(
        "Partager ${firstName(profileName)}", onDismiss,
        confirmLabel = if (tile == ShareTiles.WEBDAV) "Tester et partager" else null, confirmEnabled = webdavOk,
        onConfirm = { if (webdavOk) onCreateWebDav(ShareTarget(ShareTiles.WEBDAV, url.trim(), user.trim(), password), name) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            DeviceNameField(device, { device = it }, enabled = !created)
            TileField("Où ranger le profil partagé", ShareTiles.storages, tile, { if (it != null && !created) tile = it }, columns = 3, wide = false)
            when (tile) {
                ShareTiles.NEXTCLOUD -> NextcloudForm(server, { server = it }, login, created, busy, error, name.isNotEmpty(), onNextcloudLogin, onOpenBrowser, onCancelLogin,
                    onRetry = { onCreateNextcloud(name) }, onContinue = onContinue)
                ShareTiles.WEBDAV -> {
                    // A page error belongs under the address only when it is about the address; any other one is a page message.
                    val aboutAddress = error?.contains("adresse", ignoreCase = true) == true
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ShareTextField("Adresse WebDAV", url, { url = it }, keyboard = KeyboardType.Uri, isError = aboutAddress,
                            supporting = if (url.isNotBlank() && !url.trim().startsWith("https://")) "L'adresse doit commencer par https://." else null)
                        if (aboutAddress) error?.let { FieldError(it) }
                    }
                    ShareTextField("Identifiant", user, { user = it })
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PasswordField("Mot de passe", password) { password = it }
                        Text("Un mot de passe d'application de préférence : il ne sert qu'au carnet et se retire à tout moment.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!aboutAddress) error?.let { Notice(it, error = true) }
                    ShareNotice(Icons.Outlined.Lock, "Avec WebDAV, le QR code ne contient que la clé : chaque personne indique son propre accès au dossier. Vos identifiants restent dans le coffre de ce téléphone.")
                }
                else -> {
                    if (folder != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Dossier choisi", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = onPickFolder, enabled = !busy && !created) { Text("Changer") }
                        }
                        FolderCard(folderLabel ?: "Dossier choisi", "Fichiers chiffrés du carnet de ${firstName(profileName)}")
                    } else ShareOutlinedButton("Choisir un dossier", FormGlyphs.Folder, enabled = !busy, height = 52, onClick = onPickFolder)
                    Text("Un dossier tenu à jour par une autre app (Syncthing, FolderSync, un drive…) : elle copie les fichiers chiffrés vers les autres téléphones.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    error?.let { Notice(it, error = true) }
                    ShareNotice(Icons.Outlined.WifiOff, buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Aucun accès réseau dans ce mode.") }
                        append(" L'application n'écrit que dans ce dossier ; la synchro dépend de l'autre app. Le QR code ne contient que la clé.")
                    })
                    ShareNotice(Icons.Outlined.Info, "Avec une app de drive, gardez ce dossier disponible hors connexion : les fichiers doivent rester sur le téléphone.", outlined = true)
                    if (folder != null) SharePrimaryButton("Partager", enabled = !busy && !created && name.isNotEmpty()) { onCreateFolder(folder, name) }
                }
            }
        }
    }
}

/** The Nextcloud tile's form: the address, then the sign-in (board PartageStockage), its waiting card (Attente) or the account. */
@Composable private fun NextcloudForm(
    server: String, onServer: (String) -> Unit, login: NextcloudLogin, created: Boolean, busy: Boolean, error: String?, named: Boolean,
    onLogin: (String) -> Unit, onOpenBrowser: (String) -> Unit, onCancel: () -> Unit, onRetry: () -> Unit, onContinue: () -> Unit,
) {
    // The host the user typed, kept for the cards once the sign-in has moved on (the login is dropped when the share exists).
    var host by rememberSaveable { mutableStateOf("") }
    val idle = login is NextcloudLogin.Idle || login is NextcloudLogin.Failed
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ShareTextField("Adresse de votre Nextcloud", server, onServer, keyboard = KeyboardType.Uri, enabled = idle && !created,
            supporting = "Celle que vous ouvrez dans le navigateur pour aller sur Nextcloud.", isError = login is NextcloudLogin.Failed)
        (login as? NextcloudLogin.Failed)?.let { FieldError(it.message) }
    }
    when {
        created || login is NextcloudLogin.Connected -> StatusCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
                Column(Modifier.weight(1f)) {
                    val shownHost = (login as? NextcloudLogin.Connected)?.let { ShareLabels.host(it.server) } ?: host
                    Text("Connecté à $shownHost", style = MaterialTheme.typography.titleMedium)
                    Text(if (created) "Dossier et lien de partage créés" else "Création du dossier et du lien de partage…",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (created) SharePrimaryButton("Continuer", onClick = onContinue)
            else if (!busy) SharePrimaryButton("Continuer", onClick = onRetry)
        }
        login is NextcloudLogin.Waiting -> StatusCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp) }
                Column(Modifier.weight(1f)) {
                    Text("En attente de votre connexion dans le navigateur…", style = MaterialTheme.typography.titleMedium)
                    Text("Connectez-vous à ${host.ifEmpty { ShareLabels.host(login.loginUrl) }}, puis revenez ici.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.padding(start = 44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCancel) { Text("Annuler") }
                TextButton(onClick = { onOpenBrowser(login.loginUrl) }) { Text("Rouvrir le navigateur") }
            }
        }
        else -> SharePrimaryButton("Se connecter à Nextcloud", FormGlyphs.Cloud, enabled = !busy && named && server.isNotBlank()) {
            host = ShareLabels.host(server)
            onLogin(server.trim())
        }
    }
    if (error != null && login !is NextcloudLogin.Failed) Notice(error, error = true)
    ShareNotice(Icons.Outlined.Lock, if (idle && !created) "Vous vous connectez dans le navigateur : l'application ne voit pas votre mot de passe. Elle crée un dossier et un lien de partage protégé, qui ne reçoivent que des fichiers chiffrés. L'autre personne n'aura qu'à scanner le QR code."
        else "Vous vous connectez dans le navigateur : l'application ne voit pas votre mot de passe. Elle crée un dossier et un lien de partage protégé, qui ne reçoivent que des fichiers chiffrés.")
}

// ---- Board PartageInvitation ----

/**
 * « Inviter un téléphone »: the profile and its storage, the QR code of [qrText] drawn on screen only (never saved nor sent, no
 * screenshot), the warning to show it in person and, for a key-only invitation ([linkInvite] false), that the other person brings
 * their own access.
 */
@Composable fun ShareInviteDialog(profile: Profile, storage: String, linkInvite: Boolean, qrText: String?, onDone: () -> Unit) {
    val bitmap = remember(qrText) { qrText?.let { runCatching { QrCodes.encode(it) }.getOrNull() } }
    FullScreenDialog("Inviter un téléphone", onDone, secure = true, confirmLeave = false) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProfileAvatar(profile)
                Column {
                    Text(profile.name, style = MaterialTheme.typography.titleMedium)
                    if (storage.isNotEmpty()) MiddleText(storage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            Surface(color = Color.White, shape = RoundedCornerShape(20.dp), border = cardBorder()) {
                Box(Modifier.padding(12.dp).size(264.dp), contentAlignment = Alignment.Center) {
                    if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize().semantics { contentDescription = "QR code d'invitation au partage de ${firstName(profile.name)}" },
                        filterQuality = FilterQuality.None)
                    else CircularProgressIndicator()
                }
            }
            Text("Sur l'autre téléphone : Réglages › Partage du profil › Rejoindre un partage, puis visez ce code.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        ShareWarn(Icons.Outlined.Key, if (linkInvite) "Ce QR code contient la clé du partage et l'accès au dossier : montrez-le en personne, ne l'envoyez pas."
            else "Ce QR code contient la clé du partage : montrez-le en personne, ne l'envoyez pas.")
        Text(if (linkInvite) "L'autre personne n'a besoin d'aucun compte : le QR code suffit. Captures d'écran bloquées sur cette page."
            else "L'autre personne choisit son propre accès : un serveur à elle ou un dossier du téléphone tenu à jour par une autre app. Captures d'écran bloquées sur cette page.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        SharePrimaryButton("Terminé", onClick = onDone)
    }
}

// ---- Boards PartageRejoindre and PartageRejoindreAvance ----

/**
 * The join sheet over the scanner (board PartageRejoindre): the invitation recognised, this phone's name and « Rejoindre ». An
 * invitation with a link needs nothing else (« Configuration avancée » lets one use one's own access instead); a key-only one
 * (board PartageRejoindreAvance) asks for WebDAV access or a phone folder, the tile matching the invitation preselected.
 * [onJoin] gets the name and the own access (null for the link).
 */
@Composable fun ShareJoinDialog(
    invite: ShareInvite, initialDevice: String, busy: Boolean, error: String?, folder: Uri?, folderLabel: String?,
    onPickFolder: () -> Unit, onJoin: (String, ShareTarget?) -> Unit, onCancel: () -> Unit,
) {
    var device by rememberSaveable { mutableStateOf(initialDevice) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var access by rememberSaveable { mutableStateOf(if (invite.transport == ShareFolder.TRANSPORT) ShareTiles.FOLDER else ShareTiles.WEBDAV) }
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val own = !invite.hasAccess() || advanced
    val name = device.trim()
    val first = firstName(invite.profileName)
    val host = invite.link?.let { ShareLabels.host(it.url) }
    val ready = !busy && name.isNotEmpty() && when {
        !own -> true
        access == ShareTiles.FOLDER -> folder != null
        else -> webdavReady(url, user, password)
    }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0F1A17)).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour", tint = Color.White) }
                Text("Rejoindre un partage", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f))
            }
            val frame = if (own) 64.dp else 180.dp
            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(frame).border(if (own) 3.dp else 4.dp, Color(0xFF8FD9C4), RoundedCornerShape(if (own) 8.dp else 16.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.size(if (own) 28.dp else 48.dp), tint = Color(0xFF8FD9C4))
                }
            }
            Surface(Modifier.weight(1f).fillMaxWidth(), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.padding(top = 12.dp).size(32.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outline).align(Alignment.CenterHorizontally))
                    Text("Invitation reconnue", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(20.dp)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            ProfileAvatar(invite.profileName, 48.dp)
                            Column(Modifier.weight(1f)) {
                                Text(if (host != null && !advanced) "Rejoindre $first · $host" else "Rejoindre $first", style = MaterialTheme.typography.titleLarge)
                                if (invite.hasAccess()) Text("Aucun compte à créer", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (!invite.hasAccess()) ShareNotice(Icons.Outlined.Lock, "Ce QR code ne contient que la clé du partage. Choisissez comment ce téléphone rejoint les fichiers partagés.")
                    DeviceNameField(device, { device = it }, hint = false)
                    if (!own) {
                        ShareNotice(Icons.Outlined.Download, "Tout le profil de $first sera téléchargé sur ce téléphone, PDF compris. Le Wi-Fi est conseillé. L'application ne contactera que $host.")
                        TextButton(onClick = { advanced = true }, enabled = !busy) { Text("Configuration avancée") }
                    } else {
                        TileField("Accès aux fichiers partagés", ShareTiles.access, access, { if (it != null) access = it }, columns = 2, wide = true)
                        if (access == ShareTiles.WEBDAV) {
                            ShareTextField("Adresse WebDAV", url, { url = it }, keyboard = KeyboardType.Uri, placeholder = "https://…",
                                supporting = if (url.isNotBlank() && !url.trim().startsWith("https://")) "L'adresse doit commencer par https://." else null)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ShareTextField("Identifiant", user, { user = it }, modifier = Modifier.weight(1f))
                                PasswordField("Mot de passe", password, Modifier.weight(1f)) { password = it }
                            }
                        } else if (folder == null) {
                            ShareOutlinedButton("Choisir un dossier", FormGlyphs.Folder, enabled = !busy, height = 52, onClick = onPickFolder)
                            Text("Le dossier où une autre app (Syncthing, FolderSync, un drive…) copie les fichiers du partage. Aucun accès réseau dans ce mode.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else FolderCard(folderLabel ?: "Dossier choisi", "Aucun accès réseau dans ce mode", onChange = onPickFolder, enabled = !busy)
                    }
                    error?.let { Notice(it, error = true) }
                    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SharePrimaryButton("Rejoindre", enabled = ready) {
                            val target = when {
                                !own -> null
                                access == ShareTiles.FOLDER -> folder?.let { ShareFolder.target(it.toString()) }
                                else -> ShareTarget(ShareTiles.WEBDAV, url.trim(), user.trim(), password)
                            }
                            onJoin(name, target)
                        }
                        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Annuler") }
                    }
                }
            }
        }
    }
}

// ---- Board PartageActif ----

/**
 * The page of a shared profile: its state (last sync, the storage, an error; for a revoked folder « Choisir le dossier »;
 * « Synchroniser maintenant »), what to check (changes that could not be read), the phones of the share (this one renamed by a
 * tap) and the invitation QR code, the storage, then « Quitter le partage » after a confirmation. [details] is null for a share
 * this phone cannot read: only its state and « Quitter le partage » remain.
 */
@Composable fun ShareActiveScreen(
    name: String, status: ShareStatus?, details: ShareDetails?, now: Long, busy: Boolean, onSyncNow: () -> Unit, onChangeFolder: () -> Unit,
    onShowInvite: () -> Unit, onRename: (String) -> Unit, onLeave: () -> Unit, onBack: () -> Unit, onOpenConflicts: () -> Unit = {},
    syncing: Boolean = false, onOpenActivity: () -> Unit = {}, onOpenPhone: (SharePhone) -> Unit = {}, onResume: () -> Unit = {},
) {
    var confirmLeave by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val first = firstName(name)
    val folder = details?.kind == ShareLabels.FOLDER
    val error = status?.error.orEmpty()
    val revoked = error == ShareFolder.REVOKED
    val others = details?.others.orEmpty()
    Column(Modifier.fillMaxSize()) {
        SubHeader("Partage du profil", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SharedMark(shared = true, size = 48.dp) { ProfileAvatar(name, 48.dp) }
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleLarge)
                            Text("Partagé · chiffré de bout en bout", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val synced = (status?.lastSync ?: 0L) > 0
                        // Three states, three marks (rules 42 and 44; rust stays for the double intake): synced (green disc, check),
                        // failed (amber badge, !), not yet (grey disc, clock).
                        // Rule 60: paused by a restore, the amber pause disc.
                        if (status?.restored != null) PauseDisc(28.dp)
                        else if (error.isNotEmpty()) IconBadge(Icons.Outlined.PriorityHigh, Tint.AMBER.tone(), 28.dp)
                        else {
                            val (disc, mark) = if (synced) MaterialTheme.colorScheme.primary to Icons.Outlined.Check else MaterialTheme.colorScheme.outline to Icons.Outlined.Schedule
                            Box(Modifier.size(28.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) {
                                Icon(mark, null, Modifier.size(16.dp), tint = Color.White)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            val label = ShareLabels.synced(status?.lastSync ?: 0L, now, java.time.ZoneId.systemDefault())
                            // Rule 50: « À jour · vérifié il y a 1 min », as the chip of the tabs.
                            val fresh = ShareLabels.freshness(status, syncing, now, java.time.ZoneId.systemDefault()).second
                            Text(if (error.isNotEmpty()) "Échec de la synchronisation" else fresh, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp))
                            if (error.isNotEmpty() && synced) Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            details?.let { MiddleText(it.storage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                        }
                    }
                    if (folder) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.offset(y = (-6).dp)) {
                        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text("La synchro dépend de l'app qui copie ce dossier.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    }
                    if (error.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(error, style = MaterialTheme.typography.bodyMedium)
                            if (revoked) TextButton(onClick = onChangeFolder, enabled = !busy, contentPadding = PaddingValues(horizontal = 0.dp)) {
                                Icon(FormGlyphs.Folder, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Choisir le dossier")
                            }
                        }
                    }
                    if (status?.clockAhead == true) Text("L'horloge d'un autre téléphone du partage est en avance de plus d'un jour : vérifiez sa date et son heure.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (status?.restored != null) {
                        Text("En pause depuis la restauration d'un fichier : rien n'est échangé.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = onResume, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Reprendre le partage")
                        }
                    } else OutlinedButton(onClick = onSyncNow, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
                        Icon(Icons.Outlined.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Synchroniser maintenant")
                    }
                    Text("Vérifié toute seule chaque minute tant que l'app est ouverte, et dès que vous y revenez. Rien en arrière-plan.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.offset(y = (-4).dp))
                }
            }
            val conflicts = details?.conflicts ?: 0
            if (conflicts > 0 || (status?.unreadable ?: 0) > 0) Section("À vérifier") {
                // Board PartageActif: the changes kept aside open « Modifications en conflit » (board PartageConflits).
                if (conflicts > 0) ListRow("Modifications en conflit ($conflicts)", supporting = "La version la plus récente est gardée, l'autre reste ici",
                    leading = { Icon(FormGlyphs.Merge, null, tint = MaterialTheme.colorScheme.primary) }, onClick = onOpenConflicts)
                if (conflicts > 0 && (status?.unreadable ?: 0) > 0) RowDivider()
                if ((status?.unreadable ?: 0) > 0) {
                    val who = others.singleOrNull()?.let { "de $it" } ?: "d'un autre téléphone"
                    ListRow("Des modifications $who n'ont pas pu être lues", strong = false, supporting = "Nouvel essai à la prochaine synchro. Rien n'est perdu.",
                        leading = { Icon(Icons.Outlined.Schedule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
                }
            }
            if (details != null) {
                Section("Téléphones du partage · ${1 + others.size}") {
                    ListRow(details.deviceName.ifEmpty { "Ce téléphone" }, supporting = "Ce téléphone", leading = { Icon(Icons.Outlined.Smartphone, null, tint = MaterialTheme.colorScheme.primary) },
                        onClick = if (busy) null else ({ renaming = true }), chevron = false)
                    // Rule 55: another phone opens « Retirer un téléphone »; a phone that joined a turnkey share says who can.
                    details.phones.forEach { phone ->
                        RowDivider()
                        ListRow(phone.name, supporting = if (details.canRemove) null else "Seul le téléphone qui a créé le partage peut le retirer",
                            leading = { Icon(Icons.Outlined.Smartphone, null, tint = MaterialTheme.colorScheme.primary) },
                            onClick = if (details.canRemove && !busy) ({ onOpenPhone(phone) }) else null)
                    }
                    RowDivider()
                    // Rule 52 (board PartageActif): who added or changed what, by day and by phone.
                    ListRow("Activité du profil", supporting = "Qui a ajouté ou modifié quoi", leading = { Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.primary) },
                        onClick = onOpenActivity)
                    RowDivider()
                    ListRow("Afficher le QR d'invitation", supporting = "Pour ajouter un téléphone, en personne", leading = { Icon(Icons.Outlined.QrCode2, null, tint = MaterialTheme.colorScheme.primary) },
                        onClick = onShowInvite)
                }
                Section("Stockage") {
                    val icon = when (details.kind) { ShareLabels.NEXTCLOUD -> FormGlyphs.Cloud; ShareLabels.WEBDAV -> FormGlyphs.Server; else -> FormGlyphs.Folder }
                    if (folder) Row(
                        Modifier.fillMaxWidth().clickable(enabled = !busy, role = Role.Button, onClickLabel = "Choisir le dossier", onClick = onChangeFolder)
                            .heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(ShareLabels.FOLDER, style = MaterialTheme.typography.titleMedium)
                            MiddleText(details.folder, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            Text(details.storageDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else ListRow(details.storage, supporting = details.storageDetail, leading = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) })
                }
            }
            Column(Modifier.padding(top = 8.dp)) {
                TextButton(onClick = { confirmLeave = true }, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
                    Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Quitter le partage")
                }
                Text(leaveText(first, others), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
                if (details?.canRemove == true && details.phones.isNotEmpty()) {
                    Text("Pour retirer un autre téléphone sans quitter vous-même, touchez-le dans « Téléphones du partage ».", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (confirmLeave) Confirm("Quitter le partage ?", leaveText(first, others), onDismiss = { confirmLeave = false }, confirmLabel = "Quitter le partage", destructive = true) {
        confirmLeave = false; onLeave()
    }
    if (renaming && details != null) RenameDeviceDialog(details.deviceName, onDismiss = { renaming = false }) { renaming = false; onRename(it) }
}

/** What leaving keeps (board PartageActif): the local copy stays; the other phones keep theirs. */
private fun leaveText(first: String, others: List<String>): String {
    val rest = others.singleOrNull()?.let { "$it garde sa copie et continue sans vous." } ?: "les autres téléphones gardent leur copie et continuent sans vous."
    return "$first reste sur ce téléphone tel qu'il est maintenant, PDF compris. Les modifications ne sont plus échangées ; $rest"
}

@Composable private fun RenameDeviceDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Nom de ce téléphone") },
        text = {
            OutlinedTextField(name, { name = it.take(DEVICE_NAME_MAX) }, singleLine = true, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Les autres téléphones du partage le voient sous ce nom.") })
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank() && name.trim() != current) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

// ---- Pieces shared by the pages ----

/** « Nom de ce téléphone », at most 60 characters, with the board's hint under it. */
@Composable internal fun DeviceNameField(value: String, onChange: (String) -> Unit, enabled: Boolean = true, hint: Boolean = true) {
    ShareTextField("Nom de ce téléphone", value, { onChange(it.take(DEVICE_NAME_MAX)) }, enabled = enabled,
        supporting = if (hint) "Les autres téléphones du partage le voient sous ce nom." else null)
}

@Composable private fun ShareTextField(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text, supporting: String? = null, placeholder: String? = null, isError: Boolean = false,
) {
    val changed = LocalFormChanged.current
    OutlinedTextField(
        value = value, onValueChange = { changed(); onChange(it) }, label = { Text(label) }, singleLine = true, enabled = enabled, isError = isError,
        placeholder = placeholder?.let { { Text(it) } }, supportingText = supporting?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), shape = MaterialTheme.shapes.small, modifier = modifier.fillMaxWidth(),
    )
}

@Composable private fun PasswordField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    OutlinedTextField(
        value = value, onValueChange = { changed(); onChange(it) }, label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.small,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = modifier.fillMaxWidth(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (visible) "Masquer le mot de passe" else "Afficher le mot de passe")
            }
        },
    )
}


/** The tinted panel of the boards (`.notice`): an icon and a sentence; [outlined] for the white one with a hairline. */
@Composable internal fun ShareNotice(icon: ImageVector, text: String, outlined: Boolean = false) = ShareNotice(icon, AnnotatedString(text), outlined)

@Composable internal fun ShareNotice(icon: ImageVector, text: AnnotatedString, outlined: Boolean = false) {
    Surface(color = if (outlined) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (outlined) cardBorder() else null, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The warning panel of board PartageInvitation (`.warn`): a rust icon, the sentence in ink. */
@Composable internal fun ShareWarn(icon: ImageVector, text: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** A white card holding a state (board PartageStockageAttente): waiting for the browser, or connected. */
@Composable private fun StatusCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, border = cardBorder(), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** The folder picked (board PartageStockageDossier `.fold`): its disc, its path cut in the middle, a line under it, « Changer » when given. */
@Composable private fun FolderCard(path: String, line: String, onChange: (() -> Unit)? = null, enabled: Boolean = true) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, border = cardBorder(), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = if (onChange != null) 4.dp else 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(FormGlyphs.Folder, Tint.TEAL.tone())
            Column(Modifier.weight(1f)) {
                MiddleText(path, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp), maxLines = 1)
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onChange != null) TextButton(onClick = onChange, enabled = enabled) { Text("Changer") }
        }
    }
}

@Composable internal fun SharePrimaryButton(text: String, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable internal fun ShareOutlinedButton(text: String, icon: ImageVector, enabled: Boolean = true, height: Int = 56, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
        modifier = Modifier.fillMaxWidth().heightIn(min = height.dp)) {
        Icon(icon, null, Modifier.size(if (height < 56) 22.dp else 20.dp)); Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

// ---- Board PartageConflits, banner of board ConsultationConflit, mark of board MenuProfilPartage ----

/**
 * [avatar] with the mark of a shared profile (board MenuProfilPartage, rule 42) when [shared]: a pine disc with the people icon
 * on its lower right, ringed with the card colour.
 */
@Composable fun SharedMark(
    shared: Boolean, size: Dp, ring: Color = MaterialTheme.colorScheme.surfaceContainerLowest, disc: Color = MaterialTheme.colorScheme.primary,
    glyph: Color = MaterialTheme.colorScheme.onPrimary, avatar: @Composable () -> Unit,
) {
    if (!shared) { avatar(); return }
    val badge = if (size >= 48.dp) 22.dp else 18.dp
    val shift = if (size >= 48.dp) 4.dp else 3.dp
    Box {
        avatar()
        Box(Modifier.align(Alignment.BottomEnd).offset(shift, shift).size(badge).clip(CircleShape).background(ring).padding(2.dp)
            .clip(CircleShape).background(disc), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Groups, "Profil partagé", Modifier.size(badge * 0.55f), tint = glyph)
        }
    }
}

/** The line of a shared profile in the profile menu (board MenuProfilPartage): « Partagé avec Téléphone de Lou · synchronisé il y a 2 min ». */
fun sharedLine(status: ShareStatus?, others: List<String>, now: Long): String =
    sharedRow(status, others, now).let { (head, state) -> listOf(head, state.replaceFirstChar { it.lowercase() }).filter { it.isNotEmpty() }.joinToString(" · ") }

/**
 * The share line of the profile menu's block (board MenuProfilPartage, rule 28) in two parts: « Partagé avec Téléphone de Lou »
 * and, under it, « Synchronisé il y a 2 min » (empty while the state is unknown).
 */
fun sharedRow(status: ShareStatus?, others: List<String>, now: Long): Pair<String, String> {
    val head = if (others.isEmpty()) "Partagé" else "Partagé avec ${others.joinToString(", ")}"
    val ended = status?.ended
    val state = if (status == null) "" else if (ended != null) (if (ended.removed) "Retiré du partage" else "Partage en attente")
        else if (status.error.isNotEmpty()) "La dernière synchronisation a échoué"
        else ShareLabels.synced(status.lastSync, now, java.time.ZoneId.systemDefault())
    return head to state
}

/**
 * « Modifications en conflit » of [profileId] (board PartageConflits) over the page that opened it, with the record a line opens
 * (and its form). Closes itself once every line is resolved.
 */
@Composable fun ShareConflictsHost(ui: UiState, vm: CarnetViewModel, profileId: String, onDismiss: () -> Unit, onAllowNotifications: () -> Unit = {}) {
    var items by remember(profileId) { mutableStateOf<List<ShareConflictView>?>(null) }
    LaunchedEffect(profileId, ui.shares[profileId], ui.busy, ui.snapshot) { if (!ui.busy) items = vm.shareConflicts(profileId) }
    LaunchedEffect(items?.isEmpty()) { if (items?.isEmpty() == true) onDismiss() }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    // « Comparer les versions » (board PartageConflitsModifie): the versions of the element edited since, as on its page (board
    // ElementModifs), with the version the conflict replaced, which never was in the carnet when this phone's won.
    var comparing by rememberDraft { mutableStateOf<ShareConflictView?>(null) }
    ShareConflictsDialog(
        items.orEmpty(), ui.busy, onRestore = { vm.restoreConflict(profileId, it) }, onKeep = { vm.dismissConflict(profileId, it) },
        onDeleteAgain = { vm.deleteConflictAgain(profileId, it) }, onOpen = { opened = it }, onDismiss = onDismiss,
        onCompare = { c -> comparing = items?.find { it.conflict == c } },
    )
    comparing?.let { compared ->
        val row = compared.conflict.row
        var versions by remember(row) { mutableStateOf<List<ShareVersion>?>(null) }
        var authors by remember(row) { mutableStateOf<ShareAuthors?>(null) }
        LaunchedEffect(row, ui.snapshot) { authors = vm.shareAuthors(profileId); versions = vm.rowHistory(profileId, row) }
        val shown = versions; val who = authors
        if (shown != null && who != null) {
            if (shown.isEmpty()) LaunchedEffect(Unit) { comparing = null }
            else ElementChanges(shown, who, ui.busy, onRevert = { vm.revertVersion(it); comparing = null }, onDismiss = { comparing = null },
                replaced = compared.changes.takeIf { it.isNotEmpty() }?.let { ReplacedVersion(compared.lostFrom, it) })
        }
    }
    opened?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { e -> EntryDetails(e, ui, vm, { opened = null }, { editing = e; opened = null }, onAllowNotifications = onAllowNotifications) } }
    editing?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editing = null }, onAllowNotifications = onAllowNotifications) }
}

/**
 * Board PartageConflits: what a conflict is, one card per change kept aside (the element, what happened, the field kept and the
 * one replaced, then the named actions), and the footer. A field conflict offers « Remettre l'autre version » ([onRestore]) and
 * « Garder la version actuelle » ([onKeep]); an element a conflict restored « Supprimer à nouveau » ([onDeleteAgain]) and
 * « Garder l'élément » ([onKeep]). [onOpen] opens the record of a line.
 */
@Composable fun ShareConflictsDialog(
    items: List<ShareConflictView>, busy: Boolean, onRestore: (ShareConflict) -> Unit, onKeep: (ShareConflict) -> Unit,
    onDeleteAgain: (ShareConflict) -> Unit, onOpen: ((String) -> Unit)?, onDismiss: () -> Unit, onCompare: (ShareConflict) -> Unit = {},
) {
    FullScreenDialog("Modifications en conflit", onDismiss, back = true, confirmLeave = false) {
        Text("Les deux téléphones ont modifié la même chose. La version la plus récente est gardée ; l'autre reste ici pour la reprendre si besoin.",
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items.forEach { v -> ConflictCard(v, busy, onRestore, onKeep, onDeleteAgain, onOpen, onCompare) }
        }
        Text("Chaque choix retire la ligne. Rien n'est effacé tant que vous n'avez pas choisi.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
    }
}

/** « Consultation · 12 déc. 2026 », « Traitement · depuis le 10 déc. 2026 », or what the row is when it is not a record. */
private fun conflictSubtitle(v: ShareConflictView): String {
    val category = v.category ?: return v.kind
    if (v.date.isBlank()) return category.addLabel
    val day = Dates.display(v.date, short = true)
    return "${category.addLabel} · ${if (category == Category.TREATMENT) "depuis le $day" else day}"
}

private fun kindIcon(kind: String): ImageVector = when (kind) {
    "Dossier" -> FormGlyphs.Folder
    "Document" -> Icons.Outlined.Description
    "Lien" -> Icons.Outlined.Link
    else -> Icons.Outlined.Person
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ConflictCard(
    v: ShareConflictView, busy: Boolean, onRestore: (ShareConflict) -> Unit, onKeep: (ShareConflict) -> Unit,
    onDeleteAgain: (ShareConflict) -> Unit, onOpen: ((String) -> Unit)?, onCompare: (ShareConflict) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, border = cardBorder(), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val open = v.entryId?.takeIf { onOpen != null }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .then(if (open != null && onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "Ouvrir") { onOpen(open) } else Modifier)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val category = v.category
                if (category != null) CategoryBadge(category) else IconBadge(kindIcon(v.kind), Tint.GREY.tone())
                Column(Modifier.weight(1f)) {
                    MiddleText(v.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    Text(conflictSubtitle(v), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (open != null) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RowDivider()
            Text(v.text, style = MaterialTheme.typography.bodyMedium)
            val since = v.changedSince
            if (since != null) ChangedSinceBox(since)
            else if (v.changes.isNotEmpty()) {
                // Board PartageConflitsModifie: every field that differs, a pair Gardée / Remplacée each, counted in the tag.
                ConflictCountTag(v.changes.size)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { v.changes.forEach { ConflictPair(it) } }
                if (v.canRestore && v.changes.size > 1) Text("« Remettre l'autre version » reprend ${conflictFieldCount(v.changes.size)} d'un coup.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RowDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (v.conflict.restored) {
                    if (v.canDeleteAgain) ConflictPill("Supprimer à nouveau", Icons.Outlined.DeleteOutline, enabled = !busy) { onDeleteAgain(v.conflict) }
                    ConflictTextAction("Garder l'élément", enabled = !busy) { onKeep(v.conflict) }
                } else {
                    if (since != null) ConflictPill("Comparer les versions", null, enabled = true) { onCompare(v.conflict) }
                    else if (v.canRestore) ConflictPill("Remettre l'autre version", Icons.AutoMirrored.Outlined.Undo, enabled = !busy) { onRestore(v.conflict) }
                    ConflictTextAction("Garder la version actuelle", enabled = !busy) { onKeep(v.conflict) }
                }
            }
        }
    }
}

/** « les deux champs », « les trois champs »… up to ten in words, then in digits (board PartageConflitsModifie). */
internal fun conflictFieldCount(n: Int): String {
    val words = listOf("deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix")
    return "les ${words.getOrNull(n - 2) ?: n.toString()} champs"
}

/** The tag of a conflict: « 1 champ diffère », « 3 champs diffèrent » (board PartageConflitsModifie). */
internal fun conflictCountLabel(n: Int): String = if (n > 1) "$n champs diffèrent" else "1 champ diffère"

@Composable private fun ConflictCountTag(n: Int) {
    Text(conflictCountLabel(n), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 10.dp))
}

/** One field that differs: its name, then the kept value framed and the replaced one on the tinted ground. */
@Composable private fun ConflictPair(change: ShareConflictView.Change) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(change.label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold))
        ConflictValue("Gardée", change.kept, kept = true)
        ConflictValue("Remplacée", change.lost, kept = false)
    }
}

/**
 * « Modifié depuis » (board PartageConflitsModifie): the element was edited after the conflict, so the other version can no
 * longer be put back at once; rust-tinted, the history mark, then when and where.
 */
@Composable private fun ChangedSinceBox(since: String) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.errorContainer.copy(alpha = 0.55f)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.History, null, Modifier.padding(top = 1.dp).size(20.dp), tint = scheme.error)
        Text(buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Modifié depuis") }
            append(", $since. Remettre l'autre version effacerait ce changement : elle ne peut plus être remise d'un coup.")
        }, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface, modifier = Modifier.weight(1f))
    }
}

/** A value of the field in conflict: the kept one framed, the replaced one on the tinted ground, greyed. */
@Composable private fun ConflictValue(label: String, value: String, kept: Boolean) {
    Surface(shape = RoundedCornerShape(12.dp), border = if (kept) cardBorder() else null,
        color = if (kept) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value.ifBlank { "Vide" }, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                color = if (kept) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun ConflictPill(text: String, icon: ImageVector?, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
        contentPadding = PaddingValues(horizontal = 16.dp), modifier = Modifier.heightIn(min = 48.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }
}

@Composable private fun ConflictTextAction(text: String, enabled: Boolean, color: Color = Color.Unspecified, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 16.dp), modifier = Modifier.heightIn(min = 48.dp),
        colors = if (color == Color.Unspecified) ButtonDefaults.textButtonColors() else ButtonDefaults.textButtonColors(contentColor = color)) { Text(text) }
}

/**
 * The banner of a record changed on two phones (board ConsultationConflit, rule 42): neutral, the sentence then its actions under
 * it. A field conflict: « Voir l'autre version » (the list of conflicts) and « Garder la version actuelle »; a restored record:
 * « Supprimer à nouveau » and « Garder l'élément ».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun ConflictBanner(v: ShareConflictView, busy: Boolean, onSeeOther: () -> Unit, onKeep: () -> Unit, onDeleteAgain: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(FormGlyphs.Merge, null, Modifier.padding(top = 1.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text(v.banner, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
            FlowRow(Modifier.padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val ink = MaterialTheme.colorScheme.onSurface
                if (v.conflict.restored) {
                    if (v.canDeleteAgain) ConflictTextAction("Supprimer à nouveau", enabled = !busy, onClick = onDeleteAgain)
                    ConflictTextAction("Garder l'élément", enabled = !busy, color = ink, onClick = onKeep)
                } else {
                    ConflictTextAction("Voir l'autre version", enabled = true, onClick = onSeeOther)
                    ConflictTextAction("Garder la version actuelle", enabled = !busy, color = ink, onClick = onKeep)
                }
            }
        }
    }
}

/** The banner of [entry] when a conflict of its shared profile is about it, with the list of conflicts it opens. */
@Composable fun EntryConflictBanner(entry: Entry, ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit = {}) {
    if (entry.profileId !in ui.shares) return
    var view by remember(entry.id) { mutableStateOf<ShareConflictView?>(null) }
    LaunchedEffect(entry.id, ui.shares[entry.profileId], ui.busy, ui.snapshot) {
        if (!ui.busy) view = vm.shareConflicts(entry.profileId).firstOrNull { it.entryId == entry.id }
    }
    var list by rememberSaveable { mutableStateOf(false) }
    view?.let { v ->
        ConflictBanner(v, ui.busy, onSeeOther = { list = true }, onKeep = { vm.dismissConflict(entry.profileId, v.conflict) },
            onDeleteAgain = { vm.deleteConflictAgain(entry.profileId, v.conflict) })
    }
    if (list) ShareConflictsHost(ui, vm, entry.profileId, onDismiss = { list = false }, onAllowNotifications = onAllowNotifications)
}
