package fr.carnetsante.ui

import androidx.camera.core.ImageCapture
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.Scan
import fr.carnetsante.ScanFlow
import fr.carnetsante.wipeShot
import fr.carnetsante.UiState
import fr.carnetsante.core.Category
import fr.carnetsante.core.ScanPdf

/** Width over height of an A4 page: the frame a page is photographed in. */
private const val PAGE_RATIO = 0.707f
/** Long side of a page photographed, in pixels: the size pages are read at, so ten of them stay light in memory. */
private const val PAGE_LONG_SIDE = 2000

/**
 * « Scanner un document » (mockup board ScannerSource): for [profileName], where the document comes from. The reading is
 * done on the phone, which the sheet says at its foot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ScanSourceSheet(profileName: String, onCamera: () -> Unit, onPhotos: () -> Unit, onPdf: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Scanner un document", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Fermer") }
            }
            Text("Pour $profileName. L'app lit les ordonnances et les bilans imprimés, puis ouvre la fiche déjà remplie. Vous vérifiez avant d'enregistrer.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp))
            ScanSourceRow(Icons.Outlined.PhotoCamera, "Photographier le document", "Une page après l'autre, jusqu'à 10", onCamera)
            ScanSourceRow(Icons.Outlined.Image, "Choisir des photos", "Des photos déjà dans le téléphone", onPhotos)
            ScanSourceRow(Icons.Outlined.PictureAsPdf, "Choisir un PDF", "Un document numérisé ou téléchargé", onPdf)
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                Notice("La lecture se fait sur ce téléphone. Le document n'est envoyé nulle part.", icon = Icons.Outlined.Lock)
            }
        }
    }
}

@Composable private fun ScanSourceRow(icon: ImageVector, title: String, supporting: String, onClick: () -> Unit) {
    ListRow(title, supporting = supporting, onClick = onClick, chevron = true, modifier = Modifier.padding(horizontal = 8.dp),
        leading = { IconBadge(icon, Category.MEASURE.tone()) })
}

/**
 * « Photographier le document » (mockup board ScannerPhoto): the camera in the app, a frame the shape of an A4 page, one
 * page after the other (ten at most), then « Terminer ». Photos are taken in memory and cropped to the frame; they go to
 * [CarnetViewModel.addScanShot] and never reach the gallery. Refused (rule 57): photos of the phone instead ([onPickPhotos]).
 */
@Composable fun ScanCameraDialog(ui: UiState, vm: CarnetViewModel, onPickPhotos: () -> Unit) {
    val scan = ui.scan as? Scan.Camera ?: return
    val context = LocalContext.current
    val camera = rememberCameraAccess()
    val allowed = camera.allowed
    // Kept in the view model, so that a rotation does not lose the pages; « Annuler » or a lock lets them go.
    val shots = scan.shots
    val full = shots.size >= ScanPdf.MAX_PAGES
    var taking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build() }
    var area by remember { mutableStateOf(Rect.Zero) }
    var frame by remember { mutableStateOf(Rect.Zero) }
    // A photo that arrives once the screen is gone, or when ten pages are taken, is not kept: it is wiped at once.
    val open = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) { onDispose { open[0] = false } }
    val latest by rememberUpdatedState(shots.size)
    val page = (shots.size + 1).coerceAtMost(ScanPdf.MAX_PAGES)
    Dialog(onDismissRequest = vm::closeScan, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0E1613)).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::closeScan) { Icon(Icons.Outlined.Close, "Annuler", tint = Color.White) }
                Text("Document · page $page", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
            }
            // Refused (rule 57): the photos of the phone stay a way to scan the document.
            if (camera.refused && !allowed) {
                CameraRefused(camera, "Carnet santé s'en sert seulement pour photographier ce document. La photo reste chiffrée dans votre carnet.",
                    listOf(pickImageWay("Choisir des photos du téléphone") { onPickPhotos() }), Modifier.weight(1f))
                return@Column
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF1F2A26)).onGloballyPositioned { area = it.boundsInWindow() }) {
                if (allowed) CardPreview(capture, Modifier.fillMaxSize())
                // The page frame: A4, FRAME_WIDTH of the width, smaller only when the screen is too short (landscape).
                val frameWidth = min(maxWidth * FRAME_WIDTH, (maxHeight - 120.dp).coerceAtLeast(0.dp) * PAGE_RATIO)
                Column(Modifier.fillMaxSize().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                    Box(Modifier.size(frameWidth, frameWidth / PAGE_RATIO).onGloballyPositioned { frame = it.boundsInWindow() }
                        .border(2.dp, Color.White, RoundedCornerShape(10.dp)))
                    Text(
                        when {
                            full -> ScanFlow.TOO_MANY_PAGES
                            failed -> "La photo n’a pas pu être prise. Réessayez."
                            else -> "Placez la page entière dans le cadre, bien à plat et sans ombre."
                        },
                        style = MaterialTheme.typography.bodyLarge, color = Color(0xFFE6EEEA), textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 320.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().height(168.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.width(88.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // The last page taken, drawn only while its bitmap lives (the view model frees it once the screen is left).
                    shots.lastOrNull()?.takeUnless { it.isRecycled }?.let { last ->
                        Image(last.asImageBitmap(), null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(40.dp, 54.dp).clip(RoundedCornerShape(4.dp)).border(2.dp, Color.White, RoundedCornerShape(4.dp)))
                        Text("Page ${shots.size} faite", style = MaterialTheme.typography.bodySmall, color = Color(0xFFE6EEEA))
                    }
                }
                Surface(
                    onClick = {
                        taking = true; failed = false
                        val inArea = frame.translate(-area.left, -area.top)
                        takeFramed(capture, context, IntSize(area.width.toInt(), area.height.toInt()), inArea, PAGE_LONG_SIDE) { bitmap ->
                            taking = false
                            when {
                                bitmap == null -> failed = true
                                open[0] && latest < ScanPdf.MAX_PAGES -> vm.addScanShot(bitmap)
                                else -> wipeShot(bitmap)
                            }
                        }
                    },
                    enabled = allowed && !taking && !full && !ui.busy, shape = CircleShape, color = Color.Transparent, border = BorderStroke(4.dp, Color.White),
                    modifier = Modifier.size(76.dp).semantics { contentDescription = "Prendre la photo de la page $page" },
                ) {
                    Box(Modifier.padding(8.dp).clip(CircleShape).background(if (allowed && !taking && !full) Color.White else Color.White.copy(alpha = 0.4f)))
                }
                Box(Modifier.width(88.dp), contentAlignment = Alignment.Center) {
                    if (shots.isNotEmpty()) Button(onClick = vm::finishScanShots, enabled = !taking && !ui.busy, modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0E1613))) { Text("Terminer", maxLines = 1) }
                }
            }
        }
    }
}

/**
 * « Lecture du document » (mockup board LectureEnCours): page [Scan.Reading.page] of [Scan.Reading.pages] being read on the
 * phone. « Arrêter et classer à la main », the cross and the system back all call [onStop]: the document is then classified by hand.
 * The same screen says « Analyse de l'ordonnance » for [Scan.Analysing] (Lecture avancée, « Médicament 1 sur 2 »), where
 * [onStop] is « Passer l'analyse »: the form then opens with what the rules read.
 */
@Composable fun ReadingDialog(scan: Scan, onStop: () -> Unit) {
    val analysing = scan as? Scan.Analysing
    val reading = scan as? Scan.Reading
    val pages = (analysing?.lines ?: reading?.pages ?: 1).coerceAtLeast(1)
    val page = (analysing?.line ?: reading?.page ?: 1).coerceIn(1, pages)
    val title = if (analysing != null) "Analyse de l'ordonnance" else "Lecture du document"
    val step = if (analysing != null) "Médicament $page sur $pages" else "Page $page sur $pages"
    // The page being read is half done, as far as the screen can tell.
    val progress by animateFloatAsState((page - 0.5f) / pages, label = "lecture")
    Dialog(onDismissRequest = onStop, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onStop) { Icon(Icons.Outlined.Close, "Fermer") }
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.weight(1f).semantics { heading() })
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
                    ReadingPage()
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(step, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Text(if (analysing != null) "De 10 à 30 secondes" else "Encore quelques secondes", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()
                        .semantics { contentDescription = "$title, ${step.replaceFirstChar { it.lowercase() }}" })
                    Notice("Tout se passe sur ce téléphone. Rien n'est envoyé.", icon = Icons.Outlined.Lock)
                }
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 3.dp) {
                    OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp)) {
                        Text(if (analysing != null) "Passer l'analyse" else "Arrêter et classer à la main", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/** The page being read (mockup board LectureEnCours): its lines read in the primary colour, the others in outline, the reading line across. */
@Composable private fun ReadingPage() {
    val read = MaterialTheme.colorScheme.primary
    val unread = MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.size(150.dp, 204.dp)) {
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(0.6f, 1f, 0.88f, 1f, 0.72f, 0.94f, 1f, 0.64f, 0.9f, 0.8f).forEachIndexed { i, w ->
                Box(Modifier.fillMaxWidth(w).height(5.dp).clip(RoundedCornerShape(3.dp)).background(if (i < 5) read else unread))
            }
        }
        Box(Modifier.align(Alignment.TopCenter).offset(y = 96.dp).requiredWidth(166.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(read))
    }
}
