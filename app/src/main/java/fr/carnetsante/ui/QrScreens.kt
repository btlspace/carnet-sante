package fr.carnetsante.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.zxing.PlanarYUVLuminanceSource
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.QrCodes
import fr.carnetsante.QrSummary
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors

private fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

/**
 * « Résumé en QR code » (mockup board QrResume): a SMART Health Card of the selected profile's summary, signed by this
 * phone, drawn full width. The rubrics are checked by default; past what one QR code holds, the screen says to uncheck one.
 * The screen's brightness goes to the maximum while it is shown.
 */
@Composable fun QrSummaryDialog(ui: UiState, vm: CarnetViewModel) {
    val profileId = ui.selectedProfile
    val profile = ui.snapshot.profiles.find { it.id == profileId } ?: return
    var chosen by remember { mutableStateOf(QrSummary.categories.toSet()) }
    var text by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf("") }
    val counts = QrSummary.categories.associateWith { QrSummary.entries(ui.snapshot, profileId, setOf(it)).size }
    // The profile is a key too: a reminder of another profile can change it under this screen, and the code must follow.
    LaunchedEffect(profileId, chosen, ui.snapshot) {
        error = ""; text = null
        try { text = vm.healthCardText(profileId, chosen) }
        catch (e: HealthCards.TooLarge) { error = e.message.orEmpty() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = "Le QR code n'a pas pu être préparé." }
    }
    val bitmap = remember(text) { text?.let { QrCodes.encode(it) } }
    val context = LocalContext.current
    // Brightest screen while the code is shown, as the phone had it before once it closes.
    DisposableEffect(Unit) {
        val window = context.activity()?.window
        val before = window?.attributes?.screenBrightness
        window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        onDispose { if (window != null && before != null) window.attributes = window.attributes.apply { screenBrightness = before } }
    }
    val total = QrSummary.entries(ui.snapshot, profileId, chosen).size
    FullScreenDialog("Résumé en QR code", vm::closeQrSummary, back = true) {
        Column {
            Text(profile.name, style = MaterialTheme.typography.titleMedium)
            val birth = Dates.parseDay(profile.birthDate)?.let { "Né(e) le ${Dates.display(profile.birthDate)} · " }.orEmpty()
            Text("${birth}résumé du ${Dates.display(java.time.LocalDate.now().toString())}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        CarnetCard(color = Color.White) {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White), contentAlignment = Alignment.Center) {
                    when {
                        bitmap != null -> Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize().semantics { contentDescription = "QR code du résumé de santé" }, filterQuality = FilterQuality.None)
                        error.isNotEmpty() -> Text(error, color = Color(0xFF55635E), textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
                        else -> CircularProgressIndicator()
                    }
                }
                Text("SMART Health Card · ${elementCount(total)}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF55635E))
            }
        }
        if (bitmap != null) OutlinedButton(onClick = { shareQr(context, bitmap) }, modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Share, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Partager l'image")
        }
        Section("Dans le QR code") {
            QrSummary.categories.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { CheckRow(QrSummary.label(c), c in chosen, { on -> chosen = if (on) chosen + c else chosen - c }) }
                    Text("${counts[c] ?: 0}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 16.dp))
                }
            }
        }
        Text("Le nom et la date de naissance sont toujours inclus. Le numéro de sécurité sociale n'y est jamais.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Notice("Lisible par les applications compatibles SMART Health Card. Il est signé par ce téléphone : une autre application l'affichera comme « émetteur non vérifié ». Ce n'est pas un document officiel.")
        Notice("Le QR code contient vos données en clair. Montrez-le seulement à la personne qui doit les lire.", icon = Icons.Outlined.Visibility)
    }
}

private fun elementCount(n: Int) = if (n == 0) "aucun élément" else "$n élément${if (n > 1) "s" else ""}"

/** Shares the QR code as a PNG through the share sheet, from the exports cache (emptied after [fr.carnetsante.ExportFiles.KEEP_MILLIS]). */
private fun shareQr(context: Context, bitmap: Bitmap) {
    val scaled = Bitmap.createScaledBitmap(bitmap, bitmap.width * 8, bitmap.height * 8, false)
    val file = File(context.cacheDir, "exports/${newId()}/resume-qr-code.png")
    file.parentFile!!.mkdirs(); file.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
    fr.carnetsante.ExportFiles.scheduleSweep(context)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).also { it.clipData = ClipData.newRawUri("QR code", uri) }
    runCatching { context.startActivity(Intent.createChooser(send, "Partager le QR code")) }
}

/**
 * « Scanner un QR code » (mockup board QrScanner): the camera, once allowed, reads QR codes with ZXing; « Choisir une
 * image » reads one in a picture ([onPickImage], hidden when null). A code read as anything but health data leaves the scanner
 * open with the reason; the same code is not read again until another one is seen. « Rejoindre un partage » (mockup board
 * PartageRejoindre) reuses it with its own [title], [hint], [onScanned] (invitations only) and [onClose].
 */
@Composable fun QrScannerDialog(
    ui: UiState, vm: CarnetViewModel, onPickImage: (() -> Unit)?, title: String = "Scanner un QR code",
    hint: String = "Certificat SMART Health Card ou QR code exporté par Carnet santé",
    onScanned: (String) -> Boolean = vm::scannedQr, onClose: () -> Unit = vm::closeScanner,
) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var refused by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> allowed = granted; refused = !granted }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.CAMERA) }
    var torch by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf("") }
    // A code is remembered only once the view model has taken it: one seen while busy is tried again on the next frame.
    val onText: (String) -> Unit = { text -> if (text != last && onScanned(text)) last = text }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xFF0F1A17))) {
            if (allowed) CameraPreview(torch, onText, Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour", tint = Color.White) }
                    Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f))
                    if (allowed) IconButton(onClick = { torch = !torch }) { Icon(if (torch) Icons.Outlined.FlashlightOff else Icons.Outlined.FlashlightOn, if (torch) "Éteindre la lampe" else "Allumer la lampe", tint = Color.White) }
                }
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(264.dp).border(4.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(16.dp)))
                    Spacer(Modifier.height(24.dp))
                    val help = when {
                        refused -> "L'accès à l'appareil photo a été refusé. Autorisez-le dans les réglages Android, ou choisissez une image."
                        ui.busy -> "Lecture du QR code…"
                        else -> "Placez le QR code dans le cadre"
                    }
                    Text(help, style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = Color(0xFFC9D4CF), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                    ui.message?.let { m ->
                        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.padding(top = 16.dp)) {
                            Text(m, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (onPickImage != null) OutlinedButton(onClick = onPickImage, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                        Icon(Icons.Outlined.Image, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Choisir une image")
                    }
                    Text("Lu sur le téléphone, sans connexion. Rien n'est enregistré avant votre accord.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFC9D4CF), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** CameraX preview with a ZXing analysis of each frame's luminance (Y plane); stops with the composable. */
@Composable private fun CameraPreview(torch: Boolean, onText: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onText)
    val executor = remember { Executors.newSingleThreadExecutor() }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    LaunchedEffect(camera, torch) { camera?.cameraControl?.enableTorch(torch) }
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        // Closed before the camera was ready: nothing is bound, since no dispose would come to unbind it.
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            val p = runCatching { future.get() }.getOrNull() ?: return@addListener
            provider = p
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { image ->
                try {
                    val plane = image.planes[0]; val buffer = plane.buffer
                    val data = ByteArray(buffer.remaining()).also { buffer.get(it) }
                    val source = PlanarYUVLuminanceSource(data, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
                    QrCodes.decode(source)?.let { text -> ContextCompat.getMainExecutor(context).execute { latest(text) } }
                } finally { image.close() }
            }
            runCatching {
                p.unbindAll()
                camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { disposed = true; provider?.unbindAll(); executor.shutdown() }
    }
    AndroidView({ view }, modifier)
}

/** The card a scanned QR code was, above the import preview (mockup board QrApercu): issuer and date, and the unchecked signature. */
@Composable fun ScannedCardHeader(qr: ScannedQr) {
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Outlined.QrCode2, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    val card = qr.card
                    Text(if (card != null) "SMART Health Card" else "QR code FHIR", style = MaterialTheme.typography.titleSmall)
                    if (card != null) {
                        val issuer = card.issuer.removePrefix("https://").removePrefix("http://").ifBlank { "émetteur inconnu" }
                        val day = if (card.issuedAt > 0) " · le ${Dates.display(Instant.ofEpochSecond(card.issuedAt).atZone(ZoneId.systemDefault()).toLocalDate().toString())}" else ""
                        Text(if (card.issuer == HealthCards.ISSUER) "Créée par une application Carnet santé$day" else "Émise par $issuer$day", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Notice("Signature non vérifiée : l'application ne se connecte pas à Internet pour contrôler l'émetteur. Importez seulement un QR code dont vous connaissez l'origine.", error = true, icon = Icons.Outlined.WarningAmber)
        }
    }
}
