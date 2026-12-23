package fr.carnetsante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.*

/**
 * A saved diaper reads all that its form noted (mockup boards Couche, CoucheDecoloree and CoucheSimple, rule 59): one card per part
 * of the form, each value as a tinted tile with the form's disc, the value in bold and the field's name under it. An empty field has
 * no tile; nothing noted at all says so, with « Ajouter des détails ».
 */
internal object DiaperRead {
    /** The disc of what the diaper held, the form's content tile: blue drop, orange stool, half and half, grey diaper. */
    fun contentOption(content: String): TileOption = BabyUi.diaperContents.find { it.code == content } ?: BabyUi.diaperContents.last()

    /** One value of a part: the form's tile option (its disc), or a stool colour (its swatch), with the field's name. */
    data class Value(val option: TileOption?, val swatch: String?, val label: String, val field: String)

    fun peeValues(d: BabyLog.Diaper): List<Value> = if (!d.hasPee) emptyList()
        else listOfNotNull(BabyUi.peeAmounts.find { it.code == d.pee }?.let { Value(it, null, it.label, "Quantité") })

    fun stoolValues(d: BabyLog.Diaper): List<Value> = if (!d.hasStool) emptyList() else listOfNotNull(
        d.color?.let { Value(null, it, BabyUi.colorLabel(it), "Couleur") },
        BabyUi.consistencies.find { it.code == d.consistency }?.let { Value(it, null, it.label, "Consistance") },
        BabyUi.stoolAmounts.find { it.code == d.stoolAmount }?.let { Value(it, null, it.label, "Quantité") },
    )

    /** Nothing beyond what it held: no amount, no stool detail, no note, no photo (board CoucheSimple). */
    fun nothingMore(entry: Entry, d: BabyLog.Diaper): Boolean =
        peeValues(d).isEmpty() && stoolValues(d).isEmpty() && entry.notes.isBlank() && entry.attachmentIds.isEmpty()
}

/** The content disc of a diaper (rule 59): the form's content tile at [size]. */
@Composable fun DiaperDisc(content: String, size: Dp = 40.dp) = TileDisc(DiaperRead.contentOption(content), size)

/**
 * The cards of a diaper's page, under its band (board Couche): Pipi, Selles, Note, Photos · n, each only when something was noted
 * in it. Pale stool keeps the booklet's sentence in the Selles card, with « Rendez-vous à prendre » and « C'est vu » until it is
 * marked seen; the sentence stays afterwards, without its buttons. [onEdit] opens the form, from « Ajouter des détails ».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun DiaperDetailCards(entry: Entry, diaper: BabyLog.Diaper, ui: UiState, vm: CarnetViewModel, onEdit: (() -> Unit)?, onAllowNotifications: () -> Unit) {
    var booking by rememberDraft { mutableStateOf(false) }
    if (DiaperRead.nothingMore(entry, diaper)) {
        CarnetCard {
            Text("Rien d'autre n'a été noté pour cette couche.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
            if (onEdit != null) { RowDivider(); ActionItem(Icons.Outlined.Edit, "Ajouter des détails", enabled = !ui.busy, onClick = onEdit) }
        }
        return
    }
    val pee = DiaperRead.peeValues(diaper)
    if (pee.isNotEmpty()) PartCard("Pipi") { ReadTiles(pee, Tint.BLUE) }
    val stool = DiaperRead.stoolValues(diaper)
    if (stool.isNotEmpty()) PartCard("Selles") {
        ReadTiles(stool, Tint.AMBER)
        if (diaper.pale) PaleNotice(seen = diaper.seen != null || !entry.active, enabled = !ui.busy, onBook = { booking = true }, onSeen = { vm.markPaleSeen(entry.id) })
    }
    if (entry.notes.isNotBlank()) PartCard("Note") {
        Text(entry.notes.trim(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp))
    }
    val photos = entry.attachmentIds
    if (photos.isNotEmpty()) PartCard("Photos · ${photos.size}", "Chiffrées dans le carnet, jamais dans la galerie") {
        FlowRow(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            photos.forEachIndexed { i, id ->
                Surface(onClick = { vm.viewDocument(id, entry.profileId) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(104.dp).semantics { contentDescription = "Photo ${i + 1}. Ouvrir dans la visionneuse protégée" }) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Image, null, Modifier.size(28.dp)) }
                }
            }
        }
    }
    if (booking) VaultEntryForm(null, ui, vm, onClose = { booking = false }, initialCategory = Category.CONSULTATION,
        initialInput = ClinicalInput(Category.CONSULTATION, "", java.time.LocalDate.now().plusDays(1).toString(),
            details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, "reason" to "Selles décolorées")),
        profileId = entry.profileId, onAllowNotifications = onAllowNotifications)
}

/** A white card for one part of the form, with its plain title (and an optional line under it). */
@Composable private fun PartCard(title: String, supporting: String? = null, content: @Composable ColumnScope.() -> Unit) {
    CarnetCard {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp), fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        content()
    }
}

/**
 * The values of a part as tiles tinted with its [tint] (pale blue for pee, pale orange for stool), sharing the card's width; a
 * single value is one wide tile, its disc beside the text.
 */
@Composable private fun ReadTiles(values: List<DiaperRead.Value>, tint: Tint) {
    val tone = tint.tone()
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val wide = values.size == 1
        values.forEach { v ->
            val disc: @Composable () -> Unit = {
                if (v.swatch != null) Box(Modifier.size(44.dp).clip(CircleShape).background(BabyUi.swatch(v.swatch)).border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape))
                else v.option?.let { TileDisc(it, 44.dp) }
            }
            val words: @Composable (TextAlign) -> Unit = { align ->
                Column(horizontalAlignment = if (align == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start) {
                    Text(v.label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 20.sp), fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface, textAlign = align)
                    Text(v.field, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = tone.content, textAlign = align)
                }
            }
            Surface(color = tone.container, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {}) {
                if (wide) Row(Modifier.padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) { disc(); words(TextAlign.Start) }
                else Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    disc(); Spacer(Modifier.height(8.dp)); words(TextAlign.Center)
                }
            }
        }
    }
}

/**
 * The booklet's sentence on pale stool (rule 40), in the Selles card: « Rendez-vous à prendre » and « C'est vu » until it is
 * marked [seen]; then the sentence alone stays, as a fact of that diaper.
 */
@Composable private fun PaleNotice(seen: Boolean, enabled: Boolean, onBook: () -> Unit, onSeen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        Surface(color = scheme.errorContainer, contentColor = scheme.onErrorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(20.dp))
                Text(BabyLog.PALE_NOTICE, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!seen) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBook, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp), border = BorderStroke(1.dp, scheme.error),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = scheme.surfaceContainerLowest, contentColor = scheme.onErrorContainer)) { Text("Rendez-vous à prendre") }
            TextButton(onClick = onSeen, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = scheme.onErrorContainer)) { Text("C'est vu") }
        }
    }
}
