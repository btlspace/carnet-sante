package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Whether a treatment is finished or stopped (« Terminés ou arrêtés »). */
internal fun finished(treatment: Entry): Boolean = Clinical.details(treatment)["status"] in setOf("completed", "stopped")

/** The glyph of a medication's form (rule 41): a pill for tablets and capsules, a drop for drops and liquids, else the category's. */
@Composable internal fun formGlyph(form: String): ImageVector = when (form) {
    "comprimé", "gélule" -> FormGlyphs.Pill
    "goutte", "ml", "ampoule" -> FormGlyphs.Drop
    else -> Category.TREATMENT.icon
}

/** « nov. 2024 », the month a treatment started. */
internal fun monthYear(date: String): String? = Dates.parseDay(date.take(10))?.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.FRENCH))

/**
 * The Traitements list (mockup board Traitements, after the maintainer's comment: « peu imagé, on ne sait pas ce qui est mis
 * en avant »). Each treatment in progress is a card: the violet pastille of its form, its name and dose, « En cours » with its
 * triangle (rule 44), since when; then today's intakes with « Pris » / « Pas pris » when they are to confirm; then its stock
 * as a gauge, in rust with « Nouvelle boîte » when low. Finished treatments follow as grey rows.
 */
@Composable fun TreatmentsScreen(ui: UiState, vm: CarnetViewModel, onBack: () -> Unit, onAdd: () -> Unit, onOpen: (Entry) -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    // Ticks each minute, as on Accueil: a dose entering its window shows its buttons, and midnight brings the new day's doses.
    val now by produceState(ZonedDateTime.now(zone)) { while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L); value = ZonedDateTime.now(zone) } }
    val today = now.toLocalDate()
    val all = remember(ui.snapshot, ui.selectedProfile) { HealthData.records(ui.snapshot, ui.selectedProfile, Category.TREATMENT) }
    val (done, current) = all.partition(::finished)
    val doses = remember(ui.snapshot, ui.selectedProfile, today) { Reminders.dueOn(ui.snapshot, ui.selectedProfile, today, zone) }
    var refill by rememberDraft { mutableStateOf<DirectoryCard?>(null) }
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SubHeader("Traitements", onBack, subtitle = listOfNotNull(
                current.size.takeIf { it > 0 }?.let { "$it en cours" }, done.size.takeIf { it > 0 }?.let { "$it terminé${if (it > 1) "s" else ""}" }).joinToString(" · ").ifBlank { null })
            if (all.isEmpty()) EmptyState("Aucun traitement", "Ajoutez un traitement pour suivre ses prises, ses rappels et son stock.", Category.TREATMENT.icon) {
                Button(onClick = onAdd, enabled = !ui.busy) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Ajouter un traitement") }
            } else LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (current.isNotEmpty()) {
                    item("current") { SectionLabel("En cours · ${current.size}") }
                    items(current, key = { it.id }) { t ->
                        val card = Directory.medicationOf(ui.snapshot, t)
                        TreatmentCard(t, card, doses.filter { it.treatment.id == t.id }, card?.let { Directory.stock(it, today) }, now, ui.busy,
                            onOpen = { onOpen(t) }, onAnswer = { dose, status -> vm.saveEntry(JournalData.doseInput(dose, status, nowDateTime())) },
                            onOpenIntake = { onOpen(it) }, onRefill = { refill = card })
                    }
                }
                if (done.isNotEmpty()) {
                    item("done") { SectionLabel("Terminés ou arrêtés · ${done.size}") }
                    item("done-list") {
                        CarnetCard {
                            done.forEachIndexed { index, t ->
                                if (index > 0) RowDivider()
                                val form = Directory.medicationOf(ui.snapshot, t)?.item?.form.orEmpty()
                                val grey = Tint.GREY.tone()
                                ListRow(t.title, supporting = listOfNotNull(monthYear(t.date)?.replaceFirstChar { it.uppercase() }, Clinical.details(t)["frequency"]?.ifBlank { null }).joinToString(" · ").ifBlank { null },
                                    onClick = { onOpen(t) }, chevron = false, leading = { IconBadge(formGlyph(form), grey) },
                                    trailing = { StatusTag(if (Clinical.details(t)["status"] == "stopped") "Arrêté" else "Terminé", TagTone.DONE) })
                            }
                        }
                    }
                }
                item("note") { DetailFootnote("Ces informations sont celles que vous avez saisies. Elles ne remplacent pas votre ordonnance.") }
            }
        }
        if (all.isNotEmpty()) HidingAddFab(onAdd, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
    }
    refill?.let { card ->
        StockDialog(true, card.item?.form.orEmpty(), onDismiss = { refill = null }) { quantity ->
            val base = card.item ?: DirectoryItem(kind = card.kind, name = card.name, profileId = card.profileId, animal = card.animal)
            val event = StockEvent(date = fhirDateTime(OffsetDateTime.now(ZoneId.systemDefault())), quantity = quantity, refill = true)
            if (vm.saveDirectoryItem(base.copy(stock = base.stock + event))) refill = null
        }
    }
}

/** One treatment in progress: head, today's intakes, stock. */
@Composable private fun TreatmentCard(
    treatment: Entry, card: DirectoryCard?, doses: List<Dose>, stock: StockStatus?, now: ZonedDateTime, busy: Boolean,
    onOpen: () -> Unit, onAnswer: (Dose, String) -> Unit, onOpenIntake: (Entry) -> Unit, onRefill: () -> Unit,
) {
    val d = Clinical.details(treatment)
    val form = card?.item?.form.orEmpty()
    val tone = Category.TREATMENT.tone()
    CarnetCard(onClick = onOpen) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconBadge(formGlyph(form), tone, 52.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MiddleText(treatment.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                    listOf(d["dose"], d["frequency"]).filter { !it.isNullOrBlank() }.joinToString(", ").ifBlank { null }?.let {
                        Text(it, style = MaterialTheme.typography.bodyLarge)
                    }
                    monthYear(treatment.date)?.let { Text("Depuis $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                // Rule 44: in progress is a play mark, suspended a pause.
                val status = d["status"]
                StatusTag(Vocabulary.medicationStatuses.find { it.code == status }?.label ?: "En cours", TagTone.ACTIVE,
                    if (status == "on-hold") Icons.Outlined.Pause else Icons.Outlined.PlayArrow)
            }
            doses.forEach { dose ->
                RowDivider()
                DoseRow(dose, now, busy, onAnswer = { onAnswer(dose, it) }, onOpen = onOpenIntake)
            }
            stock?.let { s -> Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = if (doses.isEmpty()) 0.dp else 8.dp)) { StockPanel(s, form, busy, onRefill) } }
        }
    }
}

/**
 * The stock of a medication as a gauge (board Traitements): neutral while it lasts, rust with « Stock bas » and « Nouvelle boîte »
 * once it covers its alert days or less. The gauge reads the days left over a month.
 */
@Composable private fun StockPanel(stock: StockStatus, form: String, busy: Boolean, onRefill: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val alert = alertTone()
    val ground = if (stock.low) alert.container else scheme.surfaceContainerHigh
    val ink = if (stock.low) alert.content else scheme.onSurface
    val unit = Directory.forms.find { it.code == form }?.label?.lowercase() ?: "unités"
    val left = HealthData.number(stock.remaining, 1)
    val days = stock.daysLeft?.let { "environ $it jour${if (it > 1) "s" else ""}" }
    val fraction = (stock.daysLeft?.let { it / 30.0 } ?: if (stock.remaining > 0) 0.5 else 0.0).coerceIn(0.0, 1.0)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ground).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Icons.Outlined.Inventory2, if (stock.low) alert else Tint.GREY.tone().let { it.copy(vivid = it.container, onVivid = it.content) }, 32.dp)
            Column(Modifier.weight(1f)) {
                Text(if (stock.low) "Stock bas" else "Stock", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ink)
                Text(listOfNotNull("$left $unit", days).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = ink)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val track = if (stock.low) scheme.surfaceContainerLowest else scheme.surfaceContainerHighest
            val fill = if (stock.low) alert.vivid else scheme.primary
            Canvas(Modifier.weight(1f).height(8.dp).semantics { contentDescription = listOfNotNull("$left $unit", days).joinToString(", ") }) {
                drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
                val w = (size.width * fraction).toFloat()
                if (w > 0) drawRoundRect(fill, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = CornerRadius(size.height / 2))
            }
            if (stock.low) FilledTonalButton(onClick = onRefill, enabled = !busy, colors = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.surfaceContainerLowest, contentColor = scheme.onSurface)) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Nouvelle boîte")
            }
        }
    }
}

/**
 * The head of a card's page (mockup boards FicheSoignant and Medicament): a band in the tinted tone with the solid pastille and
 * the kind, « En cours » with its triangle when [current], the name in large, then its facts as white pills.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun DetailBand(icon: ImageVector, tone: Tone, kind: String, name: String, chips: List<Pair<ImageVector, String>>, current: Boolean = false) {
    Surface(color = tone.container, contentColor = tone.content, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconBadge(icon, tone, 36.dp)
                Text(kind, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (current) StatusTag("En cours", TagTone.ACTIVE, Icons.Outlined.PlayArrow)
            }
            Text(name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            if (chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { (look, text) ->
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurface, shape = RoundedCornerShape(20.dp)) {
                        Row(Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(look, null, Modifier.size(18.dp))
                            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/** The stock of a medication's page as a gauge: the days left over a month, rust when low. */
@Composable fun StockGauge(stock: StockStatus) {
    val scheme = MaterialTheme.colorScheme
    val fill = if (stock.low) alertTone().vivid else scheme.primary
    val fraction = (stock.daysLeft?.let { it / 30.0 } ?: if (stock.remaining > 0) 0.5 else 0.0).coerceIn(0.0, 1.0)
    val track = scheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(8.dp)) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        val w = (size.width * fraction).toFloat()
        if (w > 0) drawRoundRect(fill, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = CornerRadius(size.height / 2))
    }
}
