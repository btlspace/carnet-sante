package fr.carnetsante.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import fr.carnetsante.DemoLimits
import fr.carnetsante.PendingPdf
import fr.carnetsante.core.CardPdf
import fr.carnetsante.core.Document
import fr.carnetsante.storage.Documents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Most photos on one diaper (mockup board SaisieCouche, rule 40). */
const val MAX_DIAPER_PHOTOS = 3

/** A photo of an open form, not saved yet: a small [thumb] to show, and the one-page PDF it will be stored as. */
class NewPhoto(val thumb: ImageBitmap, val pdf: PendingPdf)

/**
 * [photo] as a [NewPhoto] of [profileId]: a one-page PDF titled [title] (the only file kind of the vault, encrypted like any
 * document) and a thumbnail; the JPEG is wiped once both are made.
 */
internal suspend fun newPhoto(photo: CardPdf.Photo, title: String, fileName: String, profileId: String): NewPhoto = withContext(Dispatchers.Default) {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(photo.jpeg, 0, photo.jpeg.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 240) sample *= 2
        val thumb = checkNotNull(BitmapFactory.decodeByteArray(photo.jpeg, 0, photo.jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample })) { "Photo illisible." }
        NewPhoto(thumb.asImageBitmap(), PendingPdf(fileName, CardPdf.build(listOf(photo), title), profileId))
    } finally { photo.jpeg.fill(0) }
}

/**
 * « Photos (facultatif, 3 au plus) » (mockup board SaisieCouche, rule 40): the photos already joined ([existing], a touch opens
 * one, the cross removes it on save), those just taken ([added]), and a « Photo » tile that offers the camera of the app or a
 * picked image. Photos stay in the vault, never in the gallery, and are never analysed.
 */
@Composable internal fun PhotosField(
    existing: List<Document>, added: List<NewPhoto>, title: () -> String, fileName: () -> String, profileId: String,
    onAdd: (NewPhoto) -> Unit, onRemoveExisting: (Document) -> Unit, onRemoveAdded: (NewPhoto) -> Unit, onView: (Document) -> Unit, onError: (String) -> Unit,
    picked: android.net.Uri? = null, onPickedTaken: () -> Unit = {}, onWorking: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val pick = LocalPicker.current
    // The demo takes no personal photo (rule 29): nothing from outside goes into its carnet.
    val refuse = LocalDemoRefusal.current
    val scope = rememberCoroutineScope()
    val changed = LocalFormChanged.current
    var choosing by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val count = existing.size + added.size
    // « Enregistrer » waits while a photo is being made (the form would close and drop it).
    LaunchedEffect(working) { onWorking(working) }
    fun keep(make: suspend () -> CardPdf.Photo) {
        working = true
        scope.launch {
            try { onAdd(newPhoto(make(), title(), fileName(), profileId)); changed() }
            catch (e: Exception) { onError(e.message ?: "La photo n'a pas pu être gardée.") }
            finally { working = false }
        }
    }
    // The image comes back through the activity's picker, which keeps the carnet open meanwhile (system flow, LockPolicy).
    LaunchedEffect(picked) {
        val uri = picked ?: return@LaunchedEffect
        onPickedTaken()
        keep { withContext(Dispatchers.IO) { Documents.photo(context, uri) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FormLabel("Photos", optional = true)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            existing.forEachIndexed { i, doc ->
                PhotoTile("Photo ${i + 1}, ouvrir", null, onOpen = { onView(doc) }, onRemove = { changed(); onRemoveExisting(doc) }, removeLabel = "Retirer la photo ${i + 1}")
            }
            added.forEachIndexed { i, p ->
                val n = existing.size + i + 1
                PhotoTile("Photo $n", p.thumb, onOpen = null, onRemove = { changed(); onRemoveAdded(p) }, removeLabel = "Retirer la photo $n")
            }
            if (count < MAX_DIAPER_PHOTOS) Box {
                Surface(onClick = { if (refuse != null) refuse(DemoLimits.IMPORT) else choosing = true }, enabled = !working, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary), modifier = Modifier.size(88.dp).semantics { contentDescription = "Ajouter une photo" }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        if (working) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.PhotoCamera, null, tint = MaterialTheme.colorScheme.primary)
                        Text("Photo", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    }
                }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    DropdownMenuItem(text = { Text("Prendre une photo") }, leadingIcon = { Icon(Icons.Outlined.PhotoCamera, null) }, onClick = { choosing = false; camera = true })
                    DropdownMenuItem(text = { Text("Choisir une image") }, leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) }, onClick = { choosing = false; pick("diaperphoto") })
                }
            }
        }
        Text("Gardées chiffrées dans le carnet, jamais dans la galerie. Aucune analyse.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (camera) PhotoCameraDialog(onClose = { camera = false }) { bitmap ->
        camera = false
        keep { withContext(Dispatchers.Default) { try { Documents.jpeg(bitmap, card = false) } finally { bitmap.recycle() } } }
    }
}

/** A photo of the form: its thumbnail (or a picture glyph for one already in the vault, opened on a touch) and a cross to remove it. */
@Composable private fun PhotoTile(label: String, thumb: ImageBitmap?, onOpen: (() -> Unit)?, onRemove: () -> Unit, removeLabel: String) {
    Box(Modifier.size(88.dp)) {
        Box(Modifier.size(80.dp).align(Alignment.BottomStart).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier).semantics(mergeDescendants = true) { contentDescription = label },
            contentAlignment = Alignment.Center) {
            if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Outlined.Image, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-12).dp).semantics { contentDescription = removeLabel }) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.inverseSurface), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.inverseOnSurface)
            }
        }
    }
}

/**
 * The camera of the app for one photo (rule 40, like the cards of rule 39): taken in memory, never in the gallery; [onShot]
 * gets it upright. Closing drops nothing but the camera.
 */
@Composable internal fun PhotoCameraDialog(onClose: () -> Unit, onShot: (Bitmap) -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var refused by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> allowed = granted; refused = !granted }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.CAMERA) }
    var taking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0E1613)).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Annuler", tint = Color.White) }
                Text("Photo de la couche", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF1F2A26)), contentAlignment = Alignment.Center) {
                if (allowed) CardPreview(capture, Modifier.fillMaxSize())
                if (refused || failed) Text(
                    if (refused) "L’accès à l’appareil photo a été refusé. Autorisez-le dans les réglages Android, ou choisissez une image." else "La photo n’a pas pu être prise. Réessayez.",
                    style = MaterialTheme.typography.bodyLarge, color = Color(0xFFE6EEEA), textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp).widthIn(max = 320.dp),
                )
            }
            Box(Modifier.fillMaxWidth().height(152.dp), contentAlignment = Alignment.Center) {
                Surface(
                    onClick = {
                        taking = true; failed = false
                        val main = ContextCompat.getMainExecutor(context)
                        capture.takePicture(main, object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val bitmap = runCatching { upright(image) }.getOrNull()
                                image.close(); taking = false
                                if (bitmap == null) failed = true else onShot(bitmap)
                            }
                            override fun onError(exception: ImageCaptureException) { taking = false; failed = true }
                        })
                    },
                    enabled = allowed && !taking, shape = CircleShape, color = Color.Transparent, border = BorderStroke(4.dp, Color.White),
                    modifier = Modifier.size(76.dp).semantics { contentDescription = "Prendre la photo" },
                ) {
                    Box(Modifier.padding(8.dp).clip(CircleShape).background(if (allowed && !taking) Color.White else Color.White.copy(alpha = 0.4f)))
                }
            }
        }
    }
}

/** The whole photo, turned upright. */
private fun upright(image: ImageProxy): Bitmap {
    val raw = image.toBitmap()
    val rotation = image.imageInfo.rotationDegrees
    return if (rotation == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true).also { raw.recycle() }
}
