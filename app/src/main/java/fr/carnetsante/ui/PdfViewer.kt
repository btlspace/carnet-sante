package fr.carnetsante.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable fun PdfViewer(file: File, onClose: () -> Unit) {
    var page by remember(file) { mutableIntStateOf(0) }; var count by remember(file) { mutableIntStateOf(0) }
    var error by remember(file) { mutableStateOf("") }; var scale by remember(page) { mutableFloatStateOf(1f) }
    var offsetX by remember(page) { mutableFloatStateOf(0f) }; var offsetY by remember(page) { mutableFloatStateOf(0f) }
    val bitmap by produceState<Bitmap?>(null, file, page) {
        value = null
        try {
            value = withContext(Dispatchers.IO) {
                PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                    count = renderer.pageCount
                    require(count > 0)
                    renderer.openPage(page.coerceIn(0, count - 1)).use { p ->
                        val width = 1080; val height = (width.toDouble() * p.height / p.width).toInt().coerceIn(1, 4096)
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                    }
                }
            }
        } catch (e: Exception) { error = "Ce PDF est illisible ou protégé par un mot de passe. L'original est conservé dans le coffre." }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fermer le document") }
                Text(if (count > 0) "Page ${page + 1} sur $count" else "Document", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (scale != 1f) TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) { Text("Taille réelle") }
            }
            if (error.isNotEmpty()) Text(error, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                val image = bitmap
                if (image != null) Image(image.asImageBitmap(), "Page ${page + 1} du document PDF", Modifier.fillMaxSize().pointerInput(page) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 4f); offsetX += pan.x; offsetY += pan.y } }.graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX; translationY = offsetY })
                else if (error.isEmpty()) CircularProgressIndicator()
            }
            if (count > 1) Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = { page-- }, enabled = page > 0) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, null); Text("Précédente") }
                FilledTonalButton(onClick = { page++ }, enabled = page < count - 1) { Text("Suivante"); Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) }
            }
        } }
    }
}
