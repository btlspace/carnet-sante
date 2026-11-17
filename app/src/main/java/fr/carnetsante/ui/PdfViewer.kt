package fr.carnetsante.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
        Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Document · page ${page + 1} / $count", modifier = Modifier.padding(12.dp)); TextButton(onClick = onClose) { Text("Fermer") } }
            if (error.isNotEmpty()) Text(error, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
            bitmap?.let { image -> Image(image.asImageBitmap(), "Page ${page + 1} du document PDF", Modifier.weight(1f).fillMaxWidth().pointerInput(page) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 4f); offsetX += pan.x; offsetY += pan.y } }.graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX; translationY = offsetY }) } ?: Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton(onClick = { page-- }, enabled = page > 0) { Text("Précédente") }
                TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) { Text("Réinitialiser") }
                OutlinedButton(onClick = { page++ }, enabled = page < count - 1) { Text("Suivante") }
            }
        } }
    }
}
