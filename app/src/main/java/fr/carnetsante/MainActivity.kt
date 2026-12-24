package fr.carnetsante

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import fr.carnetsante.quick.EXTRA_ENTRY
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.reminders.Alarms
import fr.carnetsante.reminders.ACTION_OPEN_REMINDER
import fr.carnetsante.reminders.ReminderNotifications
import fr.carnetsante.reminders.ReminderReceiver
import fr.carnetsante.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    private val vm: CarnetViewModel by viewModels()
    private var requestedType = "pdf"
    private var requestedProfile = ""
    // Each result ends the system flow it was launched for: a dialog that leaves the activity started (the notification
    // permission) never goes through onStart, so its exemption from the lock delay would otherwise last until the next one.
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> systemFlow = false; if (uri != null) receivePicked(uri) else if (requestedType == "paperpdf") vm.cancelPaper() }
    /** Photos of a paper (rule 39): one to four, made into one PDF. */
    private val photosPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        systemFlow = false
        if (uris.isEmpty()) vm.cancelPaper()
        else if (!vm.ui.value.unlocked || vm.ui.value.paperDraft == null) vm.message("Déverrouillez le carnet, puis ajoutez le papier à nouveau.")
        else vm.addPaperPhotos(uris)
    }
    /** Photos of a document to read (« Scanner un document » › Choisir des photos): one to ten, made into one PDF. */
    private val scanPhotosPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(fr.carnetsante.core.ScanPdf.MAX_PAGES)) { uris ->
        systemFlow = false
        // Locked meanwhile, nothing is read: the scan closed with the vault.
        if (vm.ui.value.unlocked) vm.scanPhotos(uris)
    }
    private val saver = registerForActivityResult(object : ActivityResultContract<Pair<String, String>, Uri?>() {
        override fun createIntent(context: Context, input: Pair<String, String>): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input.second).putExtra(Intent.EXTRA_TITLE, input.first)
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = if (resultCode == Activity.RESULT_OK) intent?.data else null
    }) { systemFlow = false; vm.saveOutput(it) }
    private val healthPermissions = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { systemFlow = false; vm.healthPermissionsAnswered() }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { systemFlow = false; vm.resumed() }
    private var authenticating = false
    private lateinit var prompt: BiometricPrompt
    /** A fingerprint was refused during the current prompt. */
    private var rejected = false
    // Background lock: a grace period instead of locking on every onStop (file picker, app switch, rotation).
    private val lockHandler = Handler(Looper.getMainLooper())
    private val lockRunnable = Runnable { lockNow() }
    /**
     * The same delay counted while the phone sleeps: a [Handler] delay stops with the CPU, so the key would stay in memory
     * long past the delay chosen. An alarm on the elapsed time since boot wakes the app to lock (at the latest at the next
     * window Android allows when the phone is idle).
     */
    private val lockAlarm = android.app.AlarmManager.OnAlarmListener { lockNow() }
    private fun cancelLockTimers() {
        lockHandler.removeCallbacks(lockRunnable)
        getSystemService(android.app.AlarmManager::class.java)?.cancel(lockAlarm)
    }
    private var backgroundAt = 0L
    private var graceMillis = 0L
    private var systemFlow = false
    private var promptOnReturn = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // Lifted only while the user allows screenshots in the settings; set again as soon as they take it back.
        lifecycleScope.launch { vm.lockSettings.allowScreenshots.collect { allowed ->
            if (allowed) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } }
        requestedType = savedInstanceState?.getString("requestedType") ?: "pdf"
        requestedProfile = savedInstanceState?.getString("requestedProfile").orEmpty()
        prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                authenticating = false
                // Arrived after onStop: opening the vault now would leave it open in the background with no lock set. Asked again on return.
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) vm.unlock() else promptOnReturn = true
            }
            // A refused fingerprint keeps the prompt open: remembered, so closing it afterwards still says what happened.
            override fun onAuthenticationFailed() { rejected = true }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { authenticating = false; vm.lockFailed(LockFailures.sentence(errorCode, rejected)) }
        })
        // Reopened from the recent apps, the activity gets its first intent again: the share or reminder was already handled then.
        val replayed = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (savedInstanceState == null && !replayed) { handleShare(intent); handleReminder(intent); handleQuick(intent) }
        ReminderNotifications.ensureChannel(this)
        fr.carnetsante.reminders.AppointmentAlarms.ensureChannel(this)
        // Also after a force stop, which cancels every alarm: the reminders, and the stock and vaccine alerts (B7).
        lifecycleScope.launch(Dispatchers.IO) { Alarms.restore(applicationContext) }
        setContent {
            val theme by vm.themeSettings.mode.collectAsStateWithLifecycle()
            CarnetTheme(theme) {
                CarnetApp(vm, onUnlock = { authenticate() }, onUnlockWithCode = { authenticate(codeOnly = true) },
                    // Board VerrouillageCleEffacee: a new carnet, then the usual unlock creates its key and opens the key scanner.
                    onRecoverLost = { vm.recoverLost { authenticate() } }, onPick = { type ->
                    requestedType = type; requestedProfile = vm.ui.value.selectedProfile
                    systemFlow = true
                    if (type == "paperphotos") { photosPicker.launch(arrayOf("image/*")); return@CarnetApp }
                    if (type == "scanphotos") { scanPhotosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)); return@CarnetApp }
                    picker.launch(when (type.substringBefore(':')) { "pdf", "attach", "paperpdf" -> arrayOf("application/pdf"); "qrimage", "diaperphoto" -> arrayOf("image/*"); "fhir" -> arrayOf("application/json", "application/fhir+json", "text/plain", "application/octet-stream"); else -> arrayOf("*/*") })
                }, onHealthPermission = {
                    systemFlow = true
                    runCatching { healthPermissions.launch(vm.health.permissions(vm.ui.value.snapshot.sync)) }.onFailure { systemFlow = false; vm.message("Health Connect n'est pas disponible sur cet appareil.") }
                }, onHealthSettings = {
                    val intent = if (vm.health.available()) androidx.health.connect.client.HealthConnectClient.getHealthConnectManageDataIntent(this)
                    else Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"))
                    systemFlow = true
                    runCatching { startActivity(intent) }.onFailure { systemFlow = false; vm.message("Ouvrez Health Connect depuis les réglages Android.") }
                }, onPrivacy = {
                    systemFlow = true
                    startActivity(Intent(this, PrivacyActivity::class.java))
                }, onAllowNotifications = {
                    // Android shows the dialog unless it was refused for good: asked before and no rationale. Then only its settings can allow it.
                    val prefs = getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                        (!prefs.getBoolean(NOTIFICATIONS_ASKED, false) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
                        prefs.edit().putBoolean(NOTIFICATIONS_ASKED, true).apply()
                        systemFlow = true
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else openNotificationSettings()
                }, onAllowExactAlarms = {
                    systemFlow = true
                    runCatching { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }
                        .onFailure { systemFlow = false; vm.message("Autorisez « Alarmes et rappels » pour Carnet Santé dans les réglages Android.") }
                }, onSystemFlow = { covering ->
                    // The folder picker of a share, or the browser of the Nextcloud sign-in, is about to cover the app (false: it did not open).
                    systemFlow = covering
                })
            }
        }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.output.collect { output ->
            if (output != null) { vm.outputLaunched(); systemFlow = true; saver.launch(output.file.name to output.mime) }
        } } }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.healthRequest.collect { request ->
            if (request != null) {
                vm.healthRequestLaunched(); systemFlow = true
                runCatching { healthPermissions.launch(request) }.onFailure { systemFlow = false; vm.message("Health Connect n'est pas disponible sur cet appareil.") }
            }
        } } }
    }
    /** [codeOnly]: the phone's code, pattern or password without the fingerprint (« Utiliser le code du téléphone »). */
    private fun authenticate(codeOnly: Boolean = false) {
        if (authenticating) return
        vm.lockFailed(null)
        val authenticators = if (codeOnly) BiometricManager.Authenticators.DEVICE_CREDENTIAL
            else BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            vm.message("Configurez un code de verrouillage Android ou une biométrie forte dans les réglages du téléphone."); return
        }
        authenticating = true
        // C7: the Keystore key may be created here (slow with a secure chip): off the main thread, then the prompt on it.
        lifecycleScope.launch {
            val failure = withContext(Dispatchers.IO) { try { vm.keys.prepare(); null } catch (e: Exception) { e } }
            if (failure != null) {
                authenticating = false
                // Android erased the key with the lock screen (B3): the lock screen turns into « clé du carnet effacée ».
                if (fr.carnetsante.storage.VaultKeyLost.among(failure)) vm.keyLostFound()
                else vm.message("La clé du coffre est indisponible. Une sauvegarde chiffrée sera nécessaire pour une restauration sur une installation neuve.")
                return@launch
            }
            // Left meanwhile: asked again on return.
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { authenticating = false; promptOnReturn = true; return@launch }
            rejected = false
            prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Ouvrir Carnet Santé").setSubtitle("Déverrouiller votre coffre familial").setAllowedAuthenticators(authenticators).build())
        }
    }
    /**
     * A PDF picked for a record goes to the open form ("attach") or straight to the stored record ("attach:<entryId>");
     * the other files are imports. A record's PDF is not kept for a later unlock: its form or detail closed with the vault.
     */
    private fun receivePicked(uri: Uri) {
        val type = requestedType
        if (type == "diaperphoto") { vm.receivePhoto(uri); return }
        // The backup chosen on the lost-key screen (B3): a new carnet is prepared, then the usual unlock creates its key and restores.
        if (type == "lostrestore") { vm.restoreLost(uri) { authenticate() }; return }
        if (type == "paperpdf") {
            if (!vm.ui.value.unlocked || vm.ui.value.paperDraft == null) { vm.message("Déverrouillez le carnet, puis ajoutez le papier à nouveau."); return }
            vm.addPaperPdf(uri); return
        }
        if (type == "attach" || type.startsWith("attach:")) {
            if (!vm.ui.value.unlocked) { vm.message("Déverrouillez le carnet, puis joignez le PDF à nouveau."); return }
            if (type == "attach") vm.pickAttachment(uri) else vm.attachTo(type.removePrefix("attach:"), uri)
        } else vm.receiveInput(uri, type, requestedProfile)
    }
    @Suppress("DEPRECATION") private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "application/pdf") {
            val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (uri != null) vm.receiveInput(uri, "pdf")
        }
    }
    /** A touched reminder notification: the dose is shown once the vault is open. */
    private fun handleReminder(intent: Intent?) {
        if (intent?.action != ACTION_OPEN_REMINDER) return
        val id = intent.getStringExtra(ReminderReceiver.EXTRA_ID) ?: return
        val occurrence = intent.getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE) ?: return
        vm.openReminder(id, occurrence)
    }
    /** A widget button or an app shortcut: its form opens once the vault is open. */
    private fun handleQuick(intent: Intent?) {
        val timers = fr.carnetsante.nursing.NursingTimers
        // « Terminer » comes only from the notification, which carries the timer's token; sent by another app, it opens the timer's profile.
        val action = QuickAction.of(intent)?.let { if (it == QuickAction.NURSING_DONE && !timers.trusted(this, intent?.getStringExtra(timers.EXTRA_TOKEN))) QuickAction.NURSING else it } ?: return
        // « Terminer » from the notification stops the timer at once, before the unlock: the time spent unlocking is not counted,
        // and an unlock given up leaves it stopped, its end time kept.
        if (action == QuickAction.NURSING_DONE) timers.finish(this)
        vm.openQuick(action, intent?.getStringExtra(EXTRA_ENTRY).orEmpty())
    }
    private fun openNotificationSettings() {
        systemFlow = true
        runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
            .onFailure { systemFlow = false; vm.message("Autorisez les notifications de Carnet Santé dans les réglages Android.") }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Delivered before onStart: lock first if the grace period has run out, so that the reminder waits for the next unlock.
        if (LockPolicy.expired(backgroundAt, SystemClock.elapsedRealtime(), graceMillis)) lockNow()
        handleShare(intent); handleReminder(intent); handleQuick(intent)
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("requestedType", requestedType); outState.putString("requestedProfile", requestedProfile); super.onSaveInstanceState(outState) }
    override fun onStart() {
        // Checked before super.onStart(), which delivers pending picker results to the view model.
        cancelLockTimers()
        if (LockPolicy.expired(backgroundAt, SystemClock.elapsedRealtime(), graceMillis)) lockNow()
        backgroundAt = 0L; systemFlow = false
        super.onStart()
    }
    override fun onResume() {
        super.onResume()
        vm.resumed()
        if (promptOnReturn && !vm.ui.value.unlocked) { promptOnReturn = false; window.decorView.post { if (!vm.ui.value.unlocked) authenticate() } }
        else promptOnReturn = false
    }
    override fun onStop() {
        // A rotation keeps the same view model and session: no reason to lock. An unlock in flight follows the same policy.
        val grace = if (isChangingConfigurations) null else LockPolicy.onBackground(vm.ui.value.unlocked, vm.opening, vm.lockSettings.delaySeconds.value, systemFlow)
        if (grace != null) {
            backgroundAt = SystemClock.elapsedRealtime(); graceMillis = grace
            if (graceMillis == 0L) lockNow() else {
                lockHandler.postDelayed(lockRunnable, graceMillis)
                getSystemService(android.app.AlarmManager::class.java)?.set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    backgroundAt + graceMillis, "carnet-verrouillage", lockAlarm, lockHandler)
            }
        }
        // Rule 50: no scheduled profile sync while the app is not in front.
        if (!isChangingConfigurations) vm.stopped()
        super.onStop()
    }
    override fun onDestroy() {
        cancelLockTimers()
        if (isFinishing) vm.lock()
        super.onDestroy()
    }
    private companion object { const val NOTIFICATIONS_ASKED = "notifications_asked" }
    private fun lockNow() {
        cancelLockTimers()
        // Also cancels an unlock still opening the vault.
        if (vm.ui.value.unlocked || vm.opening) { vm.lock(); promptOnReturn = true }
    }
}
