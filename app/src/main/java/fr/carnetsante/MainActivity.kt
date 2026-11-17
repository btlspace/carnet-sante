package fr.carnetsante

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import fr.carnetsante.ui.*
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val vm: CarnetViewModel by viewModels()
    private var requestedType = "pdf"
    private var requestedProfile = ""
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.receiveInput(uri, requestedType, requestedProfile) }
    private val saver = registerForActivityResult(object : ActivityResultContract<Pair<String, String>, Uri?>() {
        override fun createIntent(context: Context, input: Pair<String, String>): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(input.second).putExtra(Intent.EXTRA_TITLE, input.first)
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = if (resultCode == Activity.RESULT_OK) intent?.data else null
    }) { vm.saveOutput(it) }
    private val healthPermissions = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { vm.message("Autorisations mises à jour. Déverrouillez le carnet pour synchroniser.") }
    private var authenticating = false
    private lateinit var prompt: BiometricPrompt
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        requestedType = savedInstanceState?.getString("requestedType") ?: "pdf"
        requestedProfile = savedInstanceState?.getString("requestedProfile").orEmpty()
        prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { authenticating = false; vm.unlock() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { authenticating = false; vm.message(errString.toString()) }
        })
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            CarnetTheme {
                CarnetApp(vm, onUnlock = ::authenticate, onPick = { type ->
                    requestedType = type; requestedProfile = vm.ui.value.selectedProfile
                    picker.launch(when (type) { "pdf" -> arrayOf("application/pdf"); "fhir" -> arrayOf("application/json", "application/fhir+json", "text/plain", "application/octet-stream"); else -> arrayOf("*/*") })
                }, onHealthPermission = {
                    runCatching { healthPermissions.launch(vm.health.permissions(vm.ui.value.snapshot.sync)) }.onFailure { vm.message("Health Connect n'est pas disponible sur cet appareil.") }
                }, onHealthSettings = {
                    val intent = if (vm.health.available()) androidx.health.connect.client.HealthConnectClient.getHealthConnectManageDataIntent(this)
                    else Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"))
                    runCatching { startActivity(intent) }.onFailure { vm.message("Ouvrez Health Connect depuis les réglages Android.") }
                })
            }
        }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.output.collect { output ->
            if (output != null) { vm.outputLaunched(); saver.launch(output.file.name to output.mime) }
        } } }
    }
    private fun authenticate() {
        if (authenticating) return
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            vm.message("Configurez un code de verrouillage Android ou une biométrie forte dans les réglages du téléphone."); return
        }
        try { vm.keys.prepare() } catch (e: Exception) { vm.message("La clé du coffre est indisponible. Une sauvegarde chiffrée sera nécessaire pour une restauration sur une installation neuve."); return }
        authenticating = true
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Ouvrir Carnet Santé").setSubtitle("Déverrouiller votre coffre familial").setAllowedAuthenticators(authenticators).build())
    }
    @Suppress("DEPRECATION") private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "application/pdf") {
            val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (uri != null) vm.receiveInput(uri, "pdf")
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleShare(intent) }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("requestedType", requestedType); outState.putString("requestedProfile", requestedProfile); super.onSaveInstanceState(outState) }
    override fun onStop() { vm.lock(); super.onStop() }
}
