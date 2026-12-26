package fr.carnetsante.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.foundation.text.KeyboardOptions
import fr.carnetsante.core.DocumentProposal
import fr.carnetsante.core.Evidence
import fr.carnetsante.core.ReadMark
import fr.carnetsante.core.ReadRow
import fr.carnetsante.ocr.PdfPages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import fr.carnetsante.core.Box as PageBox

/**
 * A form filled from a document read on the phone (rule 61): what was read ([proposal]), the first line of the card at its
 * top ([sourceLine]), the extract of a field cut from its page ([crop], off the main thread, null when it cannot be cut) and
 * « Changer » ([onChange]: the document is classified by hand instead).
 */
class ReadSource(
    val proposal: DocumentProposal, val sourceLine: String, val crop: suspend (Evidence) -> ImageBitmap?, val onChange: () -> Unit,
    /** Keys ([ReadingForm.key]) of the lines completed by « Lecture avancée ». */
    val advanced: Set<String> = emptySet(),
    /** The violet card of « Lecture avancée » (board SaisieOrdonnanceLue), shown under the lines while one is left to complete; null: none. */
    val offer: (@Composable () -> Unit)? = null,
)

/** The kind of field a mark belongs to, so that « Corriger » and « Vérifier » lead to it. */
enum class ReadField { DATE, PRACTITIONER, RESULT, LINE }

/**
 * The field whose extract is open in [EvidenceSheet]: its [name], its mark when it was touched, the [value] read, the unit
 * of a result and the extract. [index] is the row of a result or a line.
 */
class ReadOpened(val field: ReadField, val index: Int, val name: String, val mark: ReadMark, val value: String, val unit: String, val evidence: Evidence)

/** One line of text above and below the box of an extract: the strip of the page cut around a field. */
private const val EXTRACT_MARGIN = 1.0
/** The whole page: asked of [ReadSource.crop] for « Voir la page entière ». */
private val WHOLE_PAGE = PageBox(0.0, 0.0, 1.0, 1.0)

/**
 * The strip of the page of [evidence] around its box (the full width, one line more above and below), rendered off the main
 * thread from the PDF held in memory, or null when it has no box or cannot be cut. The page drawn for it is wiped and freed
 * by [PdfPages.crop]; the strip returned can be drawn on, so that [EvidenceSheet] wipes it once it is gone.
 */
suspend fun pageCrop(bytes: ByteArray, evidence: Evidence): ImageBitmap? {
    val box = evidence.box ?: return null
    // The strip cut, so that it is wiped and freed when the sheet closed while it was being rendered: the caller never gets it.
    var made: Bitmap? = null
    return try {
        withContext(Dispatchers.Default) {
            try {
                PdfPages(bytes).use { pages ->
                    val strip = pages.crop(evidence.page - 1, box, EXTRACT_MARGIN)
                    val owned = if (strip.isMutable) strip else try { strip.copy(Bitmap.Config.ARGB_8888, true) } finally { strip.recycle() }
                    made = owned
                    ensureActive()
                    owned?.asImageBitmap()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { null }
            catch (e: OutOfMemoryError) { null }
        }
    } catch (e: CancellationException) {
        made?.takeIf { !it.isRecycled }?.let { if (it.isMutable) it.eraseColor(android.graphics.Color.WHITE); it.recycle() }
        throw e
    }
}

/** Where the box of an extract sits in the strip [pageCrop] cuts around it, as fractions of the strip. */
private fun stripFrame(box: PageBox): PageBox {
    val extra = box.height * EXTRACT_MARGIN
    val top = (box.top - extra).coerceAtLeast(0.0)
    val bottom = (box.bottom + extra).coerceAtMost(1.0)
    val height = bottom - top
    if (height <= 0.0) return box
    return PageBox(box.left, (box.top - top) / height, box.right, (box.bottom - top) / height)
}

/** The reading glyph of rule 61 (mockup `lecture.py`, SCAN): the corners of a page and three lines of text. */
private val ScanGlyph: ImageVector by lazy {
    ImageVector.Builder("Scan", 24.dp, 24.dp, 24f, 24f).apply {
        listOf(
            "M3 7V5a2 2 0 0 1 2-2h2", "M17 3h2a2 2 0 0 1 2 2v2", "M21 17v2a2 2 0 0 1-2 2h-2", "M7 21H5a2 2 0 0 1-2-2v-2",
            "M7 8h8", "M7 12h10", "M7 16h6",
        ).forEach { d ->
            addPath(addPathNodes(d), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
    }.build()
}

/** The teal of « Lu » and the amber of « À vérifier »: ground and ink of the pill. */
@Composable private fun markColors(mark: ReadMark): Pair<Color, Color> =
    if (mark == ReadMark.READ) MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    else Tint.AMBER.tone().let { it.container to it.content }

/** The amber outline of a value read in doubt, on a pale amber ground (board SaisieBilanLu). */
@Composable fun doubtFieldColors(): TextFieldColors {
    val amber = Tint.AMBER.tone()
    val ground = amber.container.copy(alpha = 0.35f)
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = amber.vivid, unfocusedBorderColor = amber.vivid,
        focusedContainerColor = ground, unfocusedContainerColor = ground,
    )
}

@Composable private fun PillBody(mark: ReadMark) {
    val (ground, ink) = markColors(mark)
    Row(Modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(ground).padding(start = 6.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(if (mark == ReadMark.READ) ScanGlyph else FormGlyphs.Alert, null, Modifier.size(14.dp), tint = ink)
        Text(if (mark == ReadMark.READ) "Lu" else "À vérifier", style = MaterialTheme.typography.labelMedium, color = ink,
            fontWeight = if (mark == ReadMark.READ) FontWeight.SemiBold else FontWeight.Bold, maxLines = 1)
    }
}

/** « Lu » (teal, reading glyph) or « À vérifier » (amber, warning): the mark of a field filled by the reading. Opens its extract. */
@Composable fun ReadPill(mark: ReadMark, onClick: () -> Unit) {
    Box(Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClickLabel = "Voir l'extrait", onClick = onClick)
        .then(if (mark == ReadMark.READ) Modifier.semantics { contentDescription = "Lu sur le document" } else Modifier),
        contentAlignment = Alignment.Center) { PillBody(mark) }
}

/** The glyph of « Lu » alone, on a result read for sure or a folded prescription line. Opens its extract. */
@Composable fun ReadGlyphButton(onClick: () -> Unit) {
    val (ground, ink) = markColors(ReadMark.READ)
    Box(Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClickLabel = "Voir l'extrait", onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 28.dp, height = 24.dp).clip(RoundedCornerShape(12.dp)).background(ground), contentAlignment = Alignment.Center) {
            Icon(ScanGlyph, "Lu sur le document", Modifier.size(14.dp), tint = ink)
        }
    }
}

/** The mark of a field whose label sits inside its box (date, laboratory, prescriber): on the right, just above it. */
@Composable fun ReadFieldMark(mark: ReadMark?, onClick: () -> Unit) {
    if (mark != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { ReadPill(mark, onClick) }
}

/**
 * The card at the top of a form filled from a document (boards SaisieBilanLu and SaisieOrdonnanceLue): the document and its
 * pages, what it was read as with « Changer », then what was read.
 */
@Composable fun ReadHeaderCard(sourceLine: String, kindLine: String, summary: String, onChange: () -> Unit) {
    CarnetCard {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PageThumb()
            Column(Modifier.weight(1f)) {
                MiddleText(sourceLine, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(kindLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(" · ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Changer", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(role = Role.Button, onClick = onChange)
                            .heightIn(min = 40.dp).wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 2.dp))
                }
                Text(summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** A page drawn as lines of text: the document of the header card. */
@Composable private fun PageThumb() {
    val shape = RoundedCornerShape(6.dp)
    Column(Modifier.size(width = 56.dp, height = 76.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).padding(horizontal = 7.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(0.7f, 1f, 0.9f, 1f, 0.6f, 0.85f).forEach { width ->
            Box(Modifier.fillMaxWidth(width).height(3.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outline))
        }
    }
}

/** « N lignes non rangées » under the results: the text read that no rule placed, the first row quoted. Opens [UnreadSheet]. */
@Composable fun UnreadCard(rows: List<ReadRow>, onClick: () -> Unit) {
    val first = rows.firstOrNull() ?: return
    CarnetCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(if (rows.size == 1) "1 ligne non rangée" else "${rows.size} lignes non rangées", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                Text("Texte lu que l'app n'a pas su classer : « ${first.text} »…", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
    }
}

/** « Lignes non rangées »: each row read, and « Ajouter comme analyse » ([onAdd] with its position in [rows]). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun UnreadSheet(rows: List<ReadRow>, onAdd: (Int) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Lignes non rangées", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Fermer") }
            }
            rows.forEachIndexed { index, row ->
                if (index > 0) RowDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.text, style = MaterialTheme.typography.bodyLarge)
                    OutlinedButton(onClick = { onAdd(index) }) { Text("Ajouter comme analyse") }
                }
            }
        }
    }
}

/** The value of a result read in doubt, in [EvidenceSheet] (« Valeur · µg/L »): amber while it is still the value read. */
@Composable fun ReadValueField(label: String, value: String, onChange: (String) -> Unit, doubt: Boolean, modifier: Modifier = Modifier) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        colors = if (doubt) doubtFieldColors() else OutlinedTextFieldDefaults.colors(), modifier = modifier.fillMaxWidth())
}

/**
 * The extract of a field (board ExtraitLu): its name and mark, what the app read, the strip of the page around it (the box
 * framed in amber or teal; the text quoted when there is no box), the page, « Voir la page entière », then for a doubt the
 * [field] to correct, « Corriger » ([onCorrect]) and « C'est juste » ([onConfirm], while [confirmEnabled]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun EvidenceSheet(
    opened: ReadOpened, crop: suspend (Evidence) -> ImageBitmap?, onDismiss: () -> Unit, onCorrect: () -> Unit, onConfirm: () -> Unit,
    // false once the value was changed in [field]: « C'est juste » only vouches for the value read.
    confirmEnabled: Boolean = true,
    field: (@Composable () -> Unit)? = null,
    // A line completed by « Lecture avancée »: said so, whatever it holds.
    advanced: Boolean = false,
) {
    val evidence = opened.evidence
    val doubt = opened.mark == ReadMark.DOUBT
    val frameColor = if (doubt) Tint.AMBER.tone().vivid else MaterialTheme.colorScheme.primary
    var whole by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(opened.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
                PillBody(opened.mark)
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Fermer") }
            }
            Text(
                if (advanced) buildAnnotatedString { append("Complété par la lecture avancée. Comparez avec le document.") }
                else if (doubt) buildAnnotatedString {
                    append("L'app a lu ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(opened.value) }
                    append(", sans en être sûre. Comparez avec le document.")
                } else buildAnnotatedString { append("Lu sur le document.") },
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp),
            )
            Box(Modifier.padding(horizontal = 16.dp)) { Extract(evidence, crop, frameColor) }
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Page ${evidence.page}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { whole = true }) { Text("Voir la page entière", fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline) }
            }
            if (doubt) {
                if (field != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) { field() }
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCorrect, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Corriger") }
                    Button(onClick = onConfirm, enabled = confirmEnabled, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("C'est juste")
                    }
                }
            }
        }
    }
    if (whole) ReadPageViewer(evidence, crop, frameColor) { whole = false }
}

/**
 * The strip of the page around the box of [evidence], cut by [crop] off the main thread; the text quoted when the extract
 * has no box or cannot be cut. The strip is wiped once it is no longer shown.
 */
@Composable private fun Extract(evidence: Evidence, crop: suspend (Evidence) -> ImageBitmap?, frameColor: Color) {
    val box = evidence.box
    val cut by produceState<Pair<Boolean, ImageBitmap?>>(false to null, evidence) {
        value = true to (if (box == null) null else cropOrNull(crop, evidence))
    }
    WipeOnLeave(cut.second)
    val image = cut.second
    val shape = RoundedCornerShape(10.dp)
    val paper = Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    when {
        image != null && box != null -> FramedImage(image, stripFrame(box), frameColor, "Extrait de la page ${evidence.page}", paper)
        !cut.first -> Box(paper.height(72.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
        else -> Text("« ${evidence.quote} »", style = MaterialTheme.typography.bodyLarge, modifier = paper.padding(horizontal = 12.dp, vertical = 14.dp))
    }
}

/** [crop] of [evidence], or null when it fails: the extract then quotes the text read. */
private suspend fun cropOrNull(crop: suspend (Evidence) -> ImageBitmap?, evidence: Evidence): ImageBitmap? =
    try { crop(evidence) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

/** Wipes the pixels of an extract once it leaves the screen: nothing read stays in memory longer than it is shown. */
@Composable private fun WipeOnLeave(image: ImageBitmap?) {
    DisposableEffect(image) {
        onDispose { image?.asAndroidBitmap()?.takeIf { it.isMutable && !it.isRecycled }?.eraseColor(android.graphics.Color.WHITE) }
    }
}

/** [image] at the full width, with [frame] (fractions of the image) outlined in [color]. */
@Composable private fun FramedImage(image: ImageBitmap, frame: PageBox, color: Color, description: String, modifier: Modifier = Modifier) {
    Image(image, description, contentScale = ContentScale.FillBounds,
        modifier = modifier.aspectRatio(image.width.toFloat() / image.height.coerceAtLeast(1)).drawWithContent {
            drawContent()
            val stroke = 2.dp.toPx(); val gap = 3.dp.toPx()
            drawRect(color, topLeft = Offset(frame.left.toFloat() * size.width - gap, frame.top.toFloat() * size.height - gap),
                size = Size((frame.right - frame.left).toFloat() * size.width + 2 * gap, (frame.bottom - frame.top).toFloat() * size.height + 2 * gap),
                style = Stroke(stroke))
        })
}

/** « Voir la page entière »: the page of [evidence] rendered in full screen, its field outlined, to zoom with two fingers. */
@Composable private fun ReadPageViewer(evidence: Evidence, crop: suspend (Evidence) -> ImageBitmap?, frameColor: Color, onClose: () -> Unit) {
    val cut by produceState<Pair<Boolean, ImageBitmap?>>(false to null, evidence) {
        value = true to cropOrNull(crop, evidence.copy(box = WHOLE_PAGE))
    }
    WipeOnLeave(cut.second)
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }; var offsetY by remember { mutableFloatStateOf(0f) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Fermer") }
                Text("Page ${evidence.page}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (scale != 1f) TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) { Text("Taille réelle") }
            }
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                val image = cut.second
                if (image != null) FramedImage(image, evidence.box ?: PageBox(0.0, 0.0, 0.0, 0.0), if (evidence.box != null) frameColor else Color.Transparent,
                    "Page ${evidence.page} du document",
                    Modifier.pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 4f); offsetX += pan.x; offsetY += pan.y } }
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX; translationY = offsetY })
                else if (!cut.first) CircularProgressIndicator()
                else Text("« ${evidence.quote} »", Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
            }
        } }
    }
}

/** The sentence of the foot of the form, above « Enregistrer », while fields remain to check (« Il reste 1 champ à vérifier : Ferritine »). */
@Composable fun ReadPending(text: String) {
    val amber = Tint.AMBER.tone()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(FormGlyphs.Alert, null, Modifier.size(18.dp), tint = amber.vivid)
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = amber.content)
    }
}
