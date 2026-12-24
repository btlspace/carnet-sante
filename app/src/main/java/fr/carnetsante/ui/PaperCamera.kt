package fr.carnetsante.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.CardPdf

/** Width of the card frame (and of a page's, when the screen is tall enough), as a share of the preview's width. */
internal const val FRAME_WIDTH = 0.88f
/** Width over height of a bank card (ISO/IEC 7810 ID-1). */
private const val CARD_RATIO = CardPdf.CARD_W / CardPdf.CARD_H

/**
 * « Photographier une carte » (mockup board PapierPhoto, rule 39): the camera in the app, a frame the shape of a bank
 * card, the recto then the verso (« Passer » keeps the recto alone). Photos are taken in memory and cropped to the
 * frame: they never reach the gallery. Each one goes to [CarnetViewModel.addPaperShot], which saves the card after the verso.
 */
@Composable fun PaperCameraDialog(ui: UiState, vm: CarnetViewModel, onPickPhotos: () -> Unit) {
    val draft = ui.paperDraft ?: return
    val context = LocalContext.current
    val camera = rememberCameraAccess()
    val allowed = camera.allowed
    // Kept in the view model, so that a rotation does not lose the recto; a lock or « Annuler » drops them.
    val shots = draft.shots
    var taking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    var area by remember { mutableStateOf(IntSize.Zero) }
    // Closed without finishing: the photos taken are dropped.
    val cancel = { vm.cancelPaper() }
    val finish = { vm.addPaperCapture(shots) }
    val side = if (shots.isEmpty()) "recto" else "verso"
    Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0E1613)).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = cancel) { Icon(Icons.Outlined.Close, "Annuler", tint = Color.White) }
                Text("${draft.label} · $side", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
            }
            // Refused (rule 57, mockup board PapierPhotoRefuse): photos of the phone, or the recto alone (without one, back to the form).
            if (camera.refused && !allowed) {
                // « Continuer sans photo » keeps the recto alone: before the recto there is nothing to continue with.
                CameraRefused(camera, "Carnet santé s'en sert seulement pour photographier ce papier. La photo reste chiffrée dans votre carnet.", listOfNotNull(
                    pickImageWay("Choisir une photo du téléphone") { vm.paperFromPhotos(); onPickPhotos() },
                    if (shots.isEmpty()) null else CameraOtherWay("Continuer sans photo", null) { finish() },
                ), Modifier.weight(1f))
                return@Column
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF1F2A26)).onSizeChanged { area = it }, contentAlignment = Alignment.Center) {
                if (allowed) CardPreview(capture, Modifier.fillMaxSize())
                // The frame the card is placed in.
                Box(Modifier.fillMaxWidth(FRAME_WIDTH).aspectRatio(CARD_RATIO).border(2.dp, Color.White, RoundedCornerShape(14.dp)))
                Text(
                    when {
                        failed -> "La photo n’a pas pu être prise. Réessayez."
                        else -> "Placez le $side dans le cadre, bien à plat et sans reflet."
                    },
                    style = MaterialTheme.typography.bodyLarge, color = Color(0xFFE6EEEA), textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp).widthIn(max = 320.dp),
                )
            }
            Row(Modifier.fillMaxWidth().height(152.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.width(88.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shots.firstOrNull()?.let { recto ->
                        Image(recto.asImageBitmap(), "Recto photographié", contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp, 40.dp).clip(RoundedCornerShape(6.dp)).border(2.dp, Color.White, RoundedCornerShape(6.dp)))
                        Text("Recto fait", style = MaterialTheme.typography.bodySmall, color = Color(0xFFE6EEEA))
                    }
                }
                Surface(
                    onClick = {
                        taking = true; failed = false
                        takeCard(capture, context, area) { bitmap ->
                            taking = false
                            if (bitmap == null) failed = true
                            else vm.addPaperShot(bitmap)
                        }
                    },
                    enabled = allowed && !taking && !ui.busy, shape = CircleShape, color = Color.Transparent, border = BorderStroke(4.dp, Color.White),
                    modifier = Modifier.size(76.dp).semantics { contentDescription = "Prendre la photo du $side" },
                ) {
                    Box(Modifier.padding(8.dp).clip(CircleShape).background(if (allowed && !taking) Color.White else Color.White.copy(alpha = 0.4f)))
                }
                Box(Modifier.width(88.dp), contentAlignment = Alignment.Center) {
                    if (shots.isNotEmpty()) TextButton(onClick = finish, enabled = !taking, modifier = Modifier.heightIn(min = 48.dp)) { Text("Passer", color = Color.White) }
                }
            }
        }
    }
}

/** The back camera's preview with [capture] bound to it, both at CameraX's default 4:3; stops with the composable. */
@Composable internal fun CardPreview(capture: ImageCapture, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            val p = runCatching { future.get() }.getOrNull() ?: return@addListener
            provider = p
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            runCatching { p.unbindAll(); p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture) }
        }, ContextCompat.getMainExecutor(context))
        onDispose { disposed = true; provider?.unbindAll() }
    }
    AndroidView({ view }, modifier)
}

/**
 * Takes a photo and keeps the part inside the card frame: the preview fills [area] (FILL_CENTER), so the frame, centred
 * and [FRAME_WIDTH] of its width, maps to the same share of the visible part of the upright photo. [done] gets null on failure.
 */
private fun takeCard(capture: ImageCapture, context: android.content.Context, area: IntSize, done: (Bitmap?) -> Unit) =
    takeFramed(capture, context, area, cardFrame(area), done = done)

/**
 * Takes a photo and keeps the part inside [frame], given in pixels of [area], the box the preview fills (FILL_CENTER).
 * [longSide] above 0 brings the kept part down to that many pixels on its long side. [done] gets null on failure.
 */
internal fun takeFramed(capture: ImageCapture, context: android.content.Context, area: IntSize, frame: Rect, longSide: Int = 0, done: (Bitmap?) -> Unit) {
    val main = ContextCompat.getMainExecutor(context)
    capture.takePicture(main, object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            val result = runCatching { cropTo(image, area, frame, longSide) }.getOrNull()
            image.close()
            done(result)
        }
        override fun onError(exception: ImageCaptureException) { done(null) }
    })
}

/** The card frame in [area]: centred, [FRAME_WIDTH] of its width, the shape of a bank card. */
private fun cardFrame(area: IntSize): Rect {
    val w = area.width * FRAME_WIDTH; val h = w / CARD_RATIO
    return Rect(Offset((area.width - w) / 2, (area.height - h) / 2), Size(w, h))
}

/** The upright photo of [image], cut to [frame] (pixels of [area], which the preview covers centred), at most [longSide] pixels long when above 0. */
internal fun cropTo(image: ImageProxy, area: IntSize, frame: Rect, longSide: Int = 0): Bitmap {
    val raw = image.toBitmap()
    val rotation = image.imageInfo.rotationDegrees
    val upright = if (rotation == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true).also { raw.recycle() }
    if (area.width <= 0 || area.height <= 0 || frame.width <= 0f || frame.height <= 0f) return shrink(upright, longSide)
    val w = upright.width.toFloat(); val h = upright.height.toFloat()
    // FILL_CENTER: the photo is scaled to cover the area; the visible part is centred.
    val scale = maxOf(area.width / w, area.height / h)
    val visibleLeft = (w - area.width / scale) / 2; val visibleTop = (h - area.height / scale) / 2
    val left = (visibleLeft + frame.left / scale).toInt().coerceIn(0, upright.width - 1)
    val top = (visibleTop + frame.top / scale).toInt().coerceIn(0, upright.height - 1)
    val cropped = Bitmap.createBitmap(upright, left, top, (frame.width / scale).toInt().coerceIn(1, upright.width - left), (frame.height / scale).toInt().coerceIn(1, upright.height - top))
    if (cropped !== upright) upright.recycle()
    return shrink(cropped, longSide)
}

/** [bitmap] brought down to [longSide] pixels on its long side (the original freed), or as it is when already smaller or [longSide] is 0. */
private fun shrink(bitmap: Bitmap, longSide: Int): Bitmap {
    val long = maxOf(bitmap.width, bitmap.height)
    if (longSide <= 0 || long <= longSide) return bitmap
    val ratio = longSide.toFloat() / long
    val small = Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt().coerceAtLeast(1), (bitmap.height * ratio).toInt().coerceAtLeast(1), true)
    if (small !== bitmap) bitmap.recycle()
    return small
}
