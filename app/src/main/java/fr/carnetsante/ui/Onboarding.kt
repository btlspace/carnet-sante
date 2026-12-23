package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.OnboardingStep.*
import fr.carnetsante.health.HealthChoices

/** Stateful: owns the current step, the profile form and the restore dialog. */
@Composable fun Onboarding(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit, onSystemFlow: (Boolean) -> Unit = {}) {
    val hasProfile = ui.snapshot.profiles.isNotEmpty()
    // The steps are fixed when the run starts; saved as names so that a rotation after creating the profile keeps the PROFILE step in the list.
    val stepNames = rememberSaveable { OnboardingFlow.steps(hasProfile, vm.health.available()).joinToString(",") { it.name } }
    val steps = remember(stepNames) { stepNames.split(",").map(OnboardingStep::valueOf) }
    // « Utiliser ma clé de secours » (board VerrouillageCleEffacee) opens straight on « Votre carnet », where the key is read.
    var stepName by rememberSaveable { mutableStateOf(if (ui.keyRecovery && PROFILE in steps) PROFILE.name else steps.first().name) }
    val step = OnboardingStep.valueOf(stepName)
    var healthAsked by rememberSaveable { mutableStateOf(false) }
    var profileForm by rememberSaveable { mutableStateOf(false) }
    // [clear] is false for the automatic advance after a restore, whose confirmation must stay visible.
    fun advance(clear: Boolean = true) {
        if (clear) vm.message(null)
        val next = OnboardingFlow.next(steps, step, ui.snapshot.profiles.isNotEmpty())
        if (next == null) vm.onboarding.finish() else stepName = next.name
    }
    val back = OnboardingFlow.previous(steps, step, hasProfile)
    BackHandler(enabled = back != null) { back?.let { vm.message(null); stepName = it.name } }
    // Rule 53: a profile joined from « Votre carnet » opens « … est sur ce téléphone » (board PremierRejoint) rather than the next
    // step; profiles brought back by a recovery key wait until « Retrouver mon carnet » is closed. [joined] is set when « Rejoindre »
    // is tapped, before the profile lands, so the automatic advance below never runs ahead of it; cancelling the sheet clears it.
    var joined by rememberSaveable { mutableStateOf("") }
    val joinedProfile = ui.snapshot.profiles.find { it.id == joined }
    LaunchedEffect(hasProfile, joined.isEmpty(), ui.recovery == null) {
        if (step == PROFILE && hasProfile && joined.isEmpty() && ui.recovery == null) advance(clear = false)
    }
    val access = ui.reminderAccess
    // Replaying the tour must not move an existing Health Connect link to the profile on screen.
    // An animal's carnet is never linked: the first person's is offered instead.
    val healthProfile = ui.snapshot.sync.profileId.ifEmpty { ui.snapshot.profiles.find { it.id == ui.selectedProfile && !it.animal }?.id ?: ui.snapshot.profiles.firstOrNull { !it.animal }?.id.orEmpty() }
    if (step == PROFILE && joinedProfile != null) {
        FirstJoinedScreen(joinedProfile, ui, vm,
            // Reminders and Health Connect follow only when one's own profile is here too (rule 53).
            onOpen = { vm.selectProfile(joinedProfile.id); vm.message(null); if (ui.snapshot.profiles.size > 1) joined = "" else vm.onboarding.finish() },
            onCreateOwn = { profileForm = true })
        if (profileForm) ProfileForm(null, { profileForm = false }) { if (vm.saveProfile(it)) profileForm = false }
        return
    }
    if (step == PROFILE) FirstLaunchScreen(ui, vm, index = steps.indexOf(step), count = steps.size, onSystemFlow = onSystemFlow,
        onCreateProfile = { profileForm = true }, onRestoreFile = { onPick("restore") }, onJoined = { joined = it },
        onSkip = { vm.message(null); vm.onboarding.finish() })
    else OnboardingScreen(
        step, steps.indexOf(step), steps.size, ui.snapshot.profiles.find { it.id == healthProfile }?.name.orEmpty(), access, healthAsked, ui.busy, ui.message, syncing = ui.syncing,
        onNext = { advance() }, onSkip = { vm.message(null); vm.onboarding.finish() }, onCreateProfile = { profileForm = true }, onRestore = { onPick("restore") },
        onAllowNotifications = onAllowNotifications, onAllowExactAlarms = onAllowExactAlarms,
        onTryDemo = vm::startDemo,
        onAllowAllHealth = { if (healthProfile.isEmpty()) vm.message("Health Connect s'associe au carnet d'une personne : créez d'abord le vôtre.") else { healthAsked = true; vm.configureHealth(HealthChoices.everything(ui.snapshot.sync, healthProfile, vm.health.historyAvailable()), askPermission = true) } },
    )
    if (profileForm) ProfileForm(null, { profileForm = false }) { if (vm.saveProfile(it)) profileForm = false }
    if (ui.restoreFile != null) RestoreFilePage(ui, vm)
    // Rule 60, board RestaurationFaiteAilleurs: on a first launch the file brings no share; the recovery key attaches them.
    RestoredPage(ui, vm, onHealth = null, invite = false)
    if (step != PROFILE && ui.recovery != null && ui.invite == null) RecoverCarnetDialog(ui, vm)
}

/** Stateless page of one step. */
@Composable fun OnboardingScreen(
    step: OnboardingStep, index: Int, count: Int, profileName: String, access: ReminderAccess, healthAsked: Boolean, busy: Boolean, message: String?,
    onNext: () -> Unit, onSkip: () -> Unit, onCreateProfile: () -> Unit, onRestore: () -> Unit,
    onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit, onAllowAllHealth: () -> Unit, syncing: Boolean = false,
    onTryDemo: () -> Unit = {},
) {
    val page = when (step) {
        WELCOME -> OnboardingPage(Icons.Outlined.HealthAndSafety, "Bienvenue dans votre carnet", "Quelques étapes pour le préparer. Tout reste modifiable ensuite.",
            "Commencer", onNext)
        PROFILE -> OnboardingPage(Icons.Outlined.FamilyRestroom, "Créez votre profil", "Chaque membre de la famille a son profil. Commencez par le vôtre : un nom suffit.",
            "Créer mon profil", onCreateProfile, "Restaurer une sauvegarde", onRestore)
        REMINDERS -> OnboardingPage(Icons.Outlined.Notifications, "Rappels de médicaments",
            "Le carnet peut vous rappeler vos prises à l'heure prévue. Les rappels sont discrets : le nom du médicament n'apparaît pas, sauf si vous le demandez.",
            if (access.notifications) "Continuer" else "Autoriser les notifications", if (access.notifications) onNext else onAllowNotifications,
            if (access.notifications) null else "Plus tard", onNext)
        HEALTH -> OnboardingPage(Icons.Outlined.MonitorHeart, "Health Connect",
            "Récupérez automatiquement les mesures de vos applications de santé et de vos objets connectés : poids, tension, pas, sommeil…",
            if (healthAsked) "Terminer" else "Tout autoriser", if (healthAsked) onNext else onAllowAllHealth, if (healthAsked) null else "Plus tard", onNext)
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(progress = { (index + 1f) / count }, modifier = Modifier.weight(1f).semantics { contentDescription = "Étape ${index + 1} sur $count" })
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onSkip, enabled = !busy) { Text("Passer") }
            }
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(page.icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text(page.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(page.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder()) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    when (step) {
                        WELCOME -> {
                            OnboardingFeature(Icons.Outlined.Home, "Accueil", "Ce qui presse, les prises du jour, l'humeur et les ajouts courants.")
                            OnboardingFeature(Icons.Outlined.Insights, "Suivi", "Tension, glycémie, activité, sommeil, humeur et prises au fil des jours.")
                            OnboardingFeature(Icons.Outlined.Description, "Carnet", "Le dossier : ordonnances, analyses, vaccins, comptes rendus.")
                            OnboardingFeature(Icons.Outlined.Groups, "Votre nom, en haut", "Il ouvre votre profil, les autres profils et les réglages.")
                        }
                        PROFILE -> {
                            OnboardingFeature(Icons.Outlined.EnhancedEncryption, "Chiffré sur ce téléphone", "Sans compte à créer.")
                            OnboardingFeature(Icons.Outlined.Groups, "Toute la famille", "Ajoutez les autres profils quand vous voulez.")
                        }
                        REMINDERS -> {
                            OnboardingFeature(Icons.Outlined.Notifications, "Notifications", if (access.notifications) "Autorisées" else "Pour afficher les rappels") {
                                Granted(access.notifications, busy, onAllowNotifications)
                            }
                            OnboardingFeature(Icons.Outlined.Alarm, "Heure exacte", if (access.exactAlarms) "Autorisée" else "Sinon, un rappel peut arriver en retard") {
                                Granted(access.exactAlarms, busy, onAllowExactAlarms)
                            }
                        }
                        HEALTH -> {
                            OnboardingFeature(Icons.Outlined.Download, "Lecture", "Les mesures des autres applications s'ajoutent au profil « $profileName ».")
                            OnboardingFeature(Icons.Outlined.Upload, "Écriture", "Vos saisies sont partagées avec Health Connect.")
                            OnboardingFeature(Icons.Outlined.Lock, "Sous votre contrôle", "Seulement quand le carnet est ouvert. Modifiable dans les réglages.")
                        }
                    }
                }
            }
            if (step == HEALTH) Text("Android affiche ensuite son écran de confirmation : « Tout autoriser » y accorde l'ensemble en une fois.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            message?.let { Notice(it) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            // The first exchange can take minutes: it goes on in the background and the tour carries on.
            else if (syncing) Text("Synchronisation Health Connect en cours en arrière-plan. Vous pouvez continuer.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = page.onPrimary, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(page.primary, style = MaterialTheme.typography.titleMedium)
                }
                page.secondary?.let { TextButton(onClick = page.onSecondary, enabled = !busy) { Text(it) } }
                // Mockup « Présentation : essayer la démo » (rule 29): the sample carnet, in its own vault.
                if (step == WELCOME) {
                    OutlinedButton(onClick = onTryDemo, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Icon(Icons.Outlined.Science, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                        Text("Essayer avec des données fictives", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Un carnet d'exemple, séparé du vôtre. Rien n'est synchronisé ni exporté, et tout s'efface quand vous quittez la démo.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
        }
    }
}

/** What changes from one step to the next, besides the lines of its card. */
private class OnboardingPage(val icon: ImageVector, val title: String, val text: String, val primary: String, val onPrimary: () -> Unit, val secondary: String? = null, val onSecondary: () -> Unit = {})

/** One line of a step's card, drawn like the features of the lock screen. */
@Composable private fun OnboardingFeature(icon: ImageVector, title: String, text: String, trailing: (@Composable () -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.titleSmall) },
        supportingContent = { Text(text) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** Trailing part of a permission line: a check once granted, otherwise the button that asks for it. */
@Composable private fun Granted(granted: Boolean, busy: Boolean, onAllow: () -> Unit) {
    if (granted) Icon(Icons.Outlined.CheckCircle, "Autorisé", tint = MaterialTheme.colorScheme.primary)
    else TextButton(onClick = onAllow, enabled = !busy) { Text("Autoriser") }
}
