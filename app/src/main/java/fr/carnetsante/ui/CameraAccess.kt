package fr.carnetsante.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.NoPhotography
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Whether the camera may be used, for the screens that take a picture or read a QR code (rule 57). [allowed] is checked
 * again each time the app comes back to the front, so that an access given in the phone's settings resumes the screen
 * by itself; [refused] says the phone answered no. [ask] asks again while Android still shows its question, and opens the
 * app's page in the phone's settings once it was refused for good.
 */
@Stable class CameraAccess internal constructor(allowedState: State<Boolean>, refusedState: State<Boolean>, val ask: () -> Unit) {
    val allowed by allowedState
    val refused by refusedState
}

/** Hands a trip to the phone's settings over to the activity, so that it is not counted as leaving the app (lock grace). */
val LocalSystemFlow = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

private fun granted(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
private tailrec fun Context.cameraActivity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.cameraActivity(); else -> null }

/** Asks for the camera once when the screen opens (as before), then follows the answer: see [CameraAccess]. */
@Composable fun rememberCameraAccess(): CameraAccess {
    val context = LocalContext.current
    val systemFlow = LocalSystemFlow.current
    val allowed = remember { mutableStateOf(granted(context)) }
    val refused = remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> allowed.value = ok; refused.value = !ok }
    LaunchedEffect(Unit) { if (!allowed.value) permission.launch(Manifest.permission.CAMERA) }
    // Back from the phone's settings (or from anywhere): the access may have been given, or taken back.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = granted(context)
                allowed.value = now
                if (now) refused.value = false
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return remember {
        CameraAccess(allowed, refused) {
            val activity = context.cameraActivity()
            // Android shows its question again only while it gives a rationale; refused for good, only its settings can allow it.
            if (activity != null && activity.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) permission.launch(Manifest.permission.CAMERA)
            else {
                systemFlow(true)
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { activity == null } ?: 0))
                }.onFailure { systemFlow(false) }
            }
        }
    }
}

/** Another way out of a refused camera (rule 57): « Choisir une image », « Continuer sans photo »… [icon] null draws a text button. */
data class CameraOtherWay(val label: String, val icon: ImageVector?, val onClick: () -> Unit)

/**
 * The screen of a refused camera (mockup boards QrScannerRefuse, PapierPhotoRefuse, rule 57): never a black screen, but
 * what the camera is for here ([purpose]), the path in the phone's settings, « Ouvrir les réglages du téléphone » and the
 * other ways, which stay. Drawn on the dark background of the camera screens, under their own top bar.
 */
/** [error]: why the image chosen instead could not be used (« Ce QR code n'est pas… »), shown above the buttons. */
@Composable fun CameraRefused(access: CameraAccess, purpose: String, others: List<CameraOtherWay>, modifier: Modifier = Modifier, error: String? = null) {
    val soft = Color(0xFFC9D4CF)
    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(96.dp).background(Color(0xFF23332E), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.NoPhotography, null, Modifier.size(44.dp), tint = Color(0xFFFFB38A))
            }
            Spacer(Modifier.height(24.dp))
            Text("L'appareil photo n'est pas autorisé", color = Color.White, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Text(purpose, color = soft, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
            Column(Modifier.padding(top = 24.dp).fillMaxWidth().border(1.dp, Color(0xFF3A4A45), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text("Dans les réglages du téléphone", color = Color.White, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
                Text("Autorisations, Appareil photo, puis « Pendant l'utilisation ». Revenez ensuite ici : l'écran reprend tout seul.", color = soft, fontSize = 14.sp, lineHeight = 20.sp)
            }
            error?.let { m ->
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.padding(top = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(m, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                }
            }
        } }
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = access.ask, modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8CE8CF), contentColor = Color(0xFF06332A))) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text("Ouvrir les réglages du téléphone", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            others.forEach { other ->
                if (other.icon != null) OutlinedButton(onClick = other.onClick, modifier = Modifier.fillMaxWidth().height(52.dp),
                    border = BorderStroke(1.dp, soft), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                    Icon(other.icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(other.label, fontSize = 16.sp)
                }
                else TextButton(onClick = other.onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = soft)) {
                    Text(other.label, fontSize = 15.sp)
                }
            }
        }
    }
}

/** « Choisir une image », the usual other way of a scanner or a photo. */
fun pickImageWay(label: String = "Choisir une image", onClick: () -> Unit) = CameraOtherWay(label, Icons.Outlined.Image, onClick)
