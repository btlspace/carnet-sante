package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.AgendaPalette
import fr.carnetsante.PdfAlign
import fr.carnetsante.PdfFigure
import fr.carnetsante.SleepDiaryDoc
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val agendaDay = DateTimeFormatter.ofPattern("EEE d", Locale.FRENCH)

/**
 * The sleep agenda of a few nights, drawn as in the PDF ([SleepDiaryDoc.drawAgenda]): one line per night from 20:00 the
 * evening before, what was noted above what the phone measured. One unit of the figure is one dp; text follows the font scale.
 */
@Composable fun SleepAgenda(nights: List<DiaryNight>, modifier: Modifier = Modifier) {
    val zone = ZoneId.systemDefault()
    val palette = agendaPalette()
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodySmall
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val rowHeight = 26f * scale
    val description = remember(nights) { "Agenda du sommeil, de 20 h la veille à 20 h. " + SleepDiaryDoc.describe(nights, zone) }
    Canvas(modifier.fillMaxWidth().height((SleepDiaryDoc.agendaHeight(nights.size, rowHeight) + 14f * (scale - 1f)).dp).clearAndSetSemantics { contentDescription = description }) {
        val unit = 1.dp.toPx()
        val canvasWidth = size.width
        val figure = object : PdfFigure {
            override val width = canvasWidth / unit
            override fun rect(x: Float, y: Float, w: Float, h: Float, color: Int, radius: Float) {
                drawRoundRect(Color(color), Offset(x * unit, y * unit), Size(w * unit, h * unit), CornerRadius(radius * unit))
            }
            override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, stroke: Float) {
                drawLine(Color(color), Offset(x1 * unit, y1 * unit), Offset(x2 * unit, y2 * unit), strokeWidth = stroke * unit)
            }
            override fun text(text: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, align: PdfAlign) {
                val layout = measurer.measure(text, style.copy(fontSize = size.sp, color = Color(color), fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, softWrap = false)
                val shift = when (align) { PdfAlign.START -> 0f; PdfAlign.CENTER -> layout.size.width / 2f; PdfAlign.END -> layout.size.width.toFloat() }
                drawText(layout, topLeft = Offset((x * unit - shift).coerceAtLeast(0f), y * unit - layout.firstBaseline))
            }
        }
        SleepDiaryDoc.drawAgenda(figure, nights, zone, palette, top = 14f * (scale - 1f), labelWidth = 46f * scale, rowHeight = rowHeight, size = 11f, lanes = 9f to 3f, columns = false) { it.format(agendaDay) }
    }
}

/** The key of [SleepAgenda]: each mark with its name, never colour alone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun SleepAgendaLegend(modifier: Modifier = Modifier) {
    val p = agendaPalette()
    @Composable fun item(text: String, swatch: @Composable () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        swatch(); Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val bar = Modifier.size(16.dp, 9.dp)
    FlowRow(modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item("Au lit") { Box(bar.background(Color(p.bed), RoundedCornerShape(2.dp))) }
        item("Sommeil ou sieste notés") { Box(bar.background(Color(p.sleep), RoundedCornerShape(2.dp))) }
        item("Extinction des lumières") { Box(Modifier.size(1.5.dp, 13.dp).background(Color(p.ink))) }
        item("Somnolence") { Box(bar.background(Color(p.warnSoft), RoundedCornerShape(2.dp)).border(1.dp, Color(p.warn), RoundedCornerShape(2.dp))) }
        item("Sommeil mesuré par le téléphone") { Box(Modifier.size(16.dp, 3.dp).background(Color(p.measured))) }
    }
}

/** The agenda of the last nights with its key, as the card of the Sommeil screen (mockup « Suivi › Sommeil »). */
@Composable fun SleepAgendaCard(nights: List<DiaryNight>) {
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text("Carnet du sommeil", style = MaterialTheme.typography.titleMedium)
                Text("${nights.size} dernières nuits, de 20 h la veille à 20 h", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SleepAgenda(nights)
            SleepAgendaLegend()
            if (nights.none { it.diary != null }) Text("Notez vos heures dans « Ma nuit » pour remplir le carnet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "23:10 → 07:20 · 2 réveils": the noted night in one line for the list of nights; empty without any hour that bounds it. */
fun sleepDiaryLine(diary: SleepDiary?, zone: ZoneId): String {
    if (diary == null) return ""
    val from = diary.bed ?: diary.lightsOff ?: diary.onset; val to = diary.rise ?: diary.wake
    val count = diary.awakenings.size
    return listOfNotNull(
        if (from != null && to != null) "${Sleep.clock(from, zone)} → ${Sleep.clock(to, zone)}" else from?.let { "Coucher ${Sleep.clock(it, zone)}" } ?: to?.let { "Réveil ${Sleep.clock(it, zone)}" },
        if (count > 0) "$count ${if (count > 1) "réveils" else "réveil"}" else null,
    ).joinToString(" · ")
}

/** The hours of a noted night on its page: one fact per line (rule 19 of the mockup). */
@Composable fun SleepDiaryFacts(diary: SleepDiary) {
    val zone = ZoneId.systemDefault()
    SleepDiaryDoc.facts(diary, zone).forEachIndexed { index, (label, value) -> if (index > 0) RowDivider(); FactRow(label, value) }
}

/** Minutes from [start] to [end] by the clock, across midnight if needed. */
private fun clockMinutes(start: LocalTime, end: LocalTime): Long = Math.floorMod(end.toSecondOfDay() - start.toSecondOfDay(), 86400) / 60L

/**
 * The awakenings of the night in the form: one row per awakening with a button to remove it, then « Ajouter un réveil »,
 * which asks for its hour and then for the hour of falling asleep again (« Je ne sais pas » leaves it open).
 */
@Composable fun AwakeningsEditor(items: List<Pair<LocalTime, LocalTime?>>, onChange: (List<Pair<LocalTime, LocalTime?>>) -> Unit) {
    val changed = LocalFormChanged.current
    var adding by rememberDraft { mutableStateOf(false) }
    var start by rememberDraft { mutableStateOf<LocalTime?>(null) }
    fun add(item: Pair<LocalTime, LocalTime?>) { changed(); onChange((items + item).sortedBy { (it.first.toSecondOfDay() + 43200) % 86400 }); start = null }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("Réveils dans la nuit")
        CarnetCard {
            items.forEachIndexed { index, (from, to) ->
                if (index > 0) RowDivider()
                PeriodRow(Dates.time(from) + (to?.let { " → ${Dates.time(it)}" }.orEmpty()), if (to != null) "Éveil de ${Sleep.duration(clockMinutes(from, to))}" else "Fin non notée",
                    "Retirer le réveil de ${Dates.time(from)}") { changed(); onChange(items.filterIndexed { i, _ -> i != index }) }
            }
            if (items.isNotEmpty()) RowDivider()
            AddRow("Ajouter un réveil") { adding = true }
        }
    }
    if (adding) TimePickerDialog("Réveil dans la nuit", LocalTime.of(3, 0), { adding = false }) { start = it; adding = false }
    start?.let { from -> TimePickerDialog("Rendormissement", from.plusMinutes(15), { add(from to null) }, dismissLabel = "Je ne sais pas") { add(from to it) } }
}

/**
 * The sleepiness and naps of the day that follows the night: one row per period with a « Sieste » chip (on for a nap,
 * off for sleepiness without sleep) and a button to remove it, then the action that asks for its start and its end.
 */
@Composable fun DaytimeEditor(items: List<Triple<LocalTime, LocalTime, Boolean>>, onChange: (List<Triple<LocalTime, LocalTime, Boolean>>) -> Unit) {
    val changed = LocalFormChanged.current
    var adding by rememberDraft { mutableStateOf(false) }
    var start by rememberDraft { mutableStateOf<LocalTime?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("Dans la journée")
        CarnetCard {
            items.forEachIndexed { index, (from, to, nap) ->
                if (index > 0) RowDivider()
                PeriodRow("${Dates.time(from)} → ${Dates.time(to)}", if (nap) "Sieste" else "Somnolence", "Retirer la période de ${Dates.time(from)}",
                    action = {
                        FilterChip(selected = nap, onClick = { changed(); onChange(items.mapIndexed { i, period -> if (i == index) period.copy(third = !nap) else period }) }, label = { Text("Sieste") })
                    }) { changed(); onChange(items.filterIndexed { i, _ -> i != index }) }
            }
            if (items.isNotEmpty()) RowDivider()
            AddRow("Ajouter une somnolence ou une sieste") { adding = true }
        }
        Text("À compléter le soir : la journée qui suit cette nuit.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
    }
    if (adding) TimePickerDialog("Début de la somnolence", LocalTime.of(14, 0), { adding = false }) { start = it; adding = false }
    start?.let { from ->
        TimePickerDialog("Fin de la somnolence", from.plusMinutes(30), { start = null }) { to -> changed(); onChange((items + Triple(from, to, false)).sortedBy { it.first }); start = null }
    }
}

@Composable private fun PeriodRow(title: String, supporting: String, removeLabel: String, action: (@Composable () -> Unit)? = null, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action?.invoke()
        IconButton(onClick = onRemove) { Icon(Icons.Outlined.Close, removeLabel) }
    }
}

@Composable private fun AddRow(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), contentPadding = PaddingValues(horizontal = 14.dp)) {
        Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(text, Modifier.weight(1f))
    }
}

/** An hour of the night in the form: empty until it is chosen, then removable; a change marks the form as edited. */
@Composable fun NightHourField(label: String, value: LocalTime?, initial: LocalTime, supporting: String? = null, onChange: (LocalTime?) -> Unit) {
    val changed = LocalFormChanged.current
    var open by rememberDraft { mutableStateOf(false) }
    PickerField(label, value?.let(Dates::time).orEmpty(), "--:--", Icons.Outlined.Schedule, { open = true }, Modifier.fillMaxWidth(),
        onClear = if (value != null) { { changed(); onChange(null) } } else null, supporting = supporting)
    if (open) TimePickerDialog(label, value ?: initial, { open = false }) { changed(); onChange(it); open = false }
}

private enum class DiaryPeriod(val label: String, val days: Long?) { WEEKS_2("2 dernières semaines", 14), WEEKS_4("4 dernières semaines", 28), MONTHS_3("3 derniers mois", 91), CUSTOM("Dates personnalisées", null) }

/**
 * Export of the sleep diary of [profileId] as a PDF for a sleep consultation (mockup « Exporter le carnet du sommeil »):
 * only the period is chosen. [noted] counts the nights with hours in a period, to say what the file will hold.
 */
@Composable fun SleepDiaryExportDialog(profileName: String, busy: Boolean, noted: (LocalDate, LocalDate) -> Int, onDismiss: () -> Unit, failed: Boolean = false, onExport: (LocalDate, LocalDate) -> Unit) {
    if (refusedInDemo(onDismiss)) return
    val today = remember { LocalDate.now() }
    var period by rememberDraft { mutableStateOf(DiaryPeriod.WEEKS_2) }
    var from by rememberDraft { mutableStateOf(today.minusDays(13)) }; var to by rememberDraft { mutableStateOf(today) }
    val start = period.days?.let { today.minusDays(it - 1) } ?: from
    val end = if (period.days != null) today else to
    val ordered = !start.isAfter(end)
    val short = start.plusDays(SleepDiaryDoc.MAX_NIGHTS) > end
    val count = remember(start, end, ordered, short) { if (ordered && short) noted(start, end) else 0 }
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Outlined.IosShare, null) }, title = { Text("Exporter le carnet du sommeil") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (failed) Notice(ExportProgress.FAILED, error = true)
            Text("$profileName. Un PDF pour une consultation du sommeil : l'agenda nuit par nuit, les moyennes, et le sommeil mesuré par le téléphone à côté de vos notes.", style = MaterialTheme.typography.bodyMedium)
            Text("Période", style = MaterialTheme.typography.labelLarge)
            Column(Modifier.fillMaxWidth()) {
                DiaryPeriod.entries.forEach { p ->
                    RadioRow(p.label, period == p, { period = p }, supporting = if (period == p && ordered && short) "Du ${Dates.display(start.toString(), short = true)} au ${Dates.display(end.toString(), short = true)} · " +
                        (if (count == 0) "aucune nuit notée" else if (count == 1) "1 nuit notée" else "$count nuits notées") else null)
                }
            }
            if (period == DiaryPeriod.CUSTOM) {
                DateField("Du", from, { it?.let { day -> from = day } }, short = true)
                DateField("Au", to, { it?.let { day -> to = day } }, short = true)
                if (!ordered) Notice("La date de fin précède la date de début.", error = true)
                else if (!short) Notice("Choisissez une période d'un an au plus.", error = true)
            }
            Notice("Ce fichier sera lisible hors du coffre. Choisissez une destination et des destinataires de confiance.", icon = Icons.Outlined.LockOpen)
        }
    }, confirmButton = { TextButton(enabled = !busy && ordered && short, onClick = { onExport(start, end) }) { Text(if (failed) ExportProgress.RETRY else "Choisir la destination") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
