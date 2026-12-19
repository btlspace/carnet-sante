package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The measure types that have a growth curve (rule 40), and the WHO table each follows. */
val growthTypes = mapOf("Weight" to GrowthMeasure.WEIGHT, "Height" to GrowthMeasure.LENGTH, "HeadCircumference" to GrowthMeasure.HEAD)

/** « Naissance », « 2 semaines », « 4 mois », « 1 an et 2 mois »: the age of a baby on [day]. */
internal fun babyAge(birth: LocalDate, day: LocalDate): String {
    val days = ChronoUnit.DAYS.between(birth, day)
    return when {
        days < 0 -> ""
        days < 7 -> "Naissance"
        days < 30 -> "${days / 7} semaine${if (days / 7 > 1) "s" else ""}"
        else -> Dates.age(birth.toString(), day)
    }
}

/** One reading of a growth curve: its day, the baby's age in months that day, its value (kg or cm) and the entry. */
private data class GrowthPoint(val day: LocalDate, val months: Double, val value: Double, val entry: Entry)

/**
 * The growth page of a baby (mockup boards Croissance and CroissanceTaille, rule 40): weight or length on the WHO standards,
 * the usual zone (7 babies out of 10) and the wide one (94 out of 100) tinted, the median dashed, the baby's line on top, a
 * sentence that says where the baby stands without any centile, the readings, then the source. Without a known sex or birth
 * date, or after two years, the zones are left out and the page says why.
 */
@Composable fun GrowthScreen(type: String, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit, onAllowNotifications: () -> Unit = {}) {
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    var shown by rememberSaveable(type) { mutableStateOf(type) }
    var adding by rememberDraft { mutableStateOf(false) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }
    val birth = profile?.birthDate?.let(Dates::parseDay)
    val female = when (profile?.gender) { "female" -> true; "male" -> false; else -> null }
    val measure = growthTypes[shown] ?: GrowthMeasure.WEIGHT
    val entries = remember(ui.snapshot, ui.selectedProfile, shown) { HealthData.series(ui.snapshot, ui.selectedProfile, shown) }
    val points = remember(entries, birth) {
        entries.mapNotNull { e ->
            val day = HealthData.day(e, zone) ?: return@mapNotNull null
            val v = HealthData.values(e).firstOrNull() ?: return@mapNotNull null
            GrowthPoint(day, birth?.let { WhoGrowth.months(ChronoUnit.DAYS.between(it, day)) } ?: 0.0, v, e)
        }.sortedBy { HealthData.instant(it.entry) ?: java.time.Instant.EPOCH }
    }
    val last = points.lastOrNull()
    val unit = if (shown == "Weight") "kg" else "cm"
    val tone = measureTone(shown)
    val name = profile?.name?.substringBefore(' ').orEmpty()
    val references = birth != null && female != null && last != null && last.months <= WhoGrowth.MAX_MONTHS
    val lastZone = if (references && last != null) WhoGrowth.z(measure, female!!, last.months, last.value)?.let(WhoGrowth::zone) else null
    val listState = rememberLazyListState()
    // « Voir les N autres mesures » (B20): open until the measure or the readings change.
    var allRows by remember(shown, points.size) { mutableStateOf(false) }
    fun shownValue(v: Double) = HealthData.display(shown, v, bare = true, decimals = if (shown == "Weight") 2 else 1)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SubHeader("Croissance", onBack, subtitle = listOfNotNull(profile?.name?.ifBlank { null }, birth?.let { babyAge(it, today) }?.ifBlank { null }).joinToString(" · ").ifBlank { null })
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("tabs") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        growthTypes.keys.forEachIndexed { index, t ->
                            SegmentedButton(selected = shown == t, onClick = { shown = t }, shape = SegmentedButtonDefaults.itemShape(index, growthTypes.size)) { Text(HealthData.label(t)) }
                        }
                    }
                }
                item("hero") {
                    // « en un mois » only for a reading three to six weeks before the last one.
                    val gain = last?.let { l -> points.lastOrNull { !it.day.isAfter(l.day.minusDays(21)) && !it.day.isBefore(l.day.minusDays(45)) }?.let { p -> l.value - p.value } }
                    DetailHero(measureIcon(shown), tone, last?.let { l -> listOfNotNull(relativeDay(l.day, today), birth?.let { babyAge(it, l.day) }?.ifBlank { null }).joinToString(" · ") },
                        last?.let { shownValue(it.value) } ?: "Aucune mesure", if (last != null) unit else "") {
                        gain?.takeIf { it > 0 }?.let { g ->
                            val words = if (shown == "Weight") "+ ${(g * 1000).roundToInt()} g en un mois" else "+ ${HealthData.display(shown, g, bare = true, decimals = 1)} cm en un mois"
                            StatusTag(words, TagTone.DONE)
                        }
                        if (points.isNotEmpty()) GrowthChart(points, measure, female.takeIf { references }, birth, unit, tone, name.ifBlank { "Bébé" })
                        lastZone?.let { DetailSentence(WhoGrowth.sentence(name.ifBlank { "Bébé" }, it), alert = it == GrowthZone.BELOW || it == GrowthZone.ABOVE) }
                        if (!references && points.isNotEmpty()) DetailFootnote(when {
                            birth == null -> "Indiquez la date de naissance dans le profil pour voir les repères de l'OMS."
                            female == null -> "Indiquez le sexe dans le profil pour voir les repères de l'OMS, qui diffèrent entre filles et garçons."
                            else -> "Les repères de l'OMS posés ici vont de la naissance à 2 ans."
                        })
                    }
                }
                item("list-label") { SectionLabel(if (shown == "Weight") "Pesées" else "Mesures") }
                if (points.isEmpty()) item("list") { CarnetCard { Text("Aucune mesure pour l'instant.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) } }
                else datedListCard("list", points.reversed(), 6, allRows, { allRows = true }, { n -> "Voir les $n autres mesures" }) { p ->
                    DatedRow(Dates.display(p.day.toString()).substringBefore(" ·"), birth?.let { babyAge(it, p.day) }.orEmpty(), "${shownValue(p.value)} $unit", onClick = { detailId = p.entry.id })
                }
                item("note") {
                    DetailFootnote("Repères : normes de croissance de l'OMS ${when (female) { true -> "pour les filles "; false -> "pour les garçons "; null -> "" }}de 0 à 2 ans. Tout est calculé sur le téléphone. La courbe ne remplace pas l'avis du médecin.")
                }
            }
        }
        HidingAddFab({ adding = true }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null } }
    if (adding) EntryForm(null, Category.MEASURE, onDismiss = { adding = false }, fixedMeasure = shown,
        notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { if (vm.saveEntry(it)) adding = false }
}

/**
 * The curve (boards Croissance and CroissanceZoom): months on the x axis (at least six), the value on the y axis; the wide zone
 * lightly tinted, the usual one more, the median dashed (when [female] is known), then the baby's line and its dots, the last
 * one larger; dots too close to a neighbour turn small and full so the line between them shows. A pinch widens the time,
 * one finger moves it, a double tap or « Tout voir » shows everything again; the axes follow what is on screen.
 */
@Composable private fun GrowthChart(points: List<GrowthPoint>, measure: GrowthMeasure, female: Boolean?, birth: LocalDate?, unit: String, tone: Tone, name: String) {
    // The axis follows the readings, even past two years; the WHO bands stop where their tables do.
    val maxMonths = if (birth == null) 0.0 else maxOf(6.0, ceil(points.maxOf { it.months } + 1))
    val bandMonths = minOf(maxMonths, WhoGrowth.MAX_MONTHS)
    val byAge = birth != null
    val xs = if (byAge) points.map { it.months } else points.indices.map { it.toDouble() }
    val xMax = if (byAge) maxMonths else (points.size - 1).coerceAtLeast(1).toDouble()
    val full = ChartView(0.0, xMax)
    // About two weeks on screen at most (two readings without a birth date).
    val minSpan = if (byAge) WhoGrowth.months(14) else 2.0
    var view by remember(measure, xMax) { mutableStateOf(full) }
    val zoomed = ChartZoom.zoomed(view, full)
    val steps = 48
    val bandFrom = view.start.coerceAtMost(bandMonths); val bandTo = view.end.coerceAtMost(bandMonths)
    val band = if (female != null && bandTo > bandFrom) (0..steps).map { i ->
        val m = bandFrom + (bandTo - bandFrom) * i / steps
        m to listOf(-WhoGrowth.WIDE_Z, -WhoGrowth.USUAL_Z, 0.0, WhoGrowth.USUAL_Z, WhoGrowth.WIDE_Z).map { z -> WhoGrowth.value(measure, female, m, z) ?: 0.0 }
    } else emptyList()
    // The whole curve keeps the zones in view; a zoomed one fits the baby's line on screen, its value at both edges included.
    val values = if (!zoomed) points.map { it.value } + band.flatMap { it.second } else {
        fun at(x: Double): Double? {
            val after = xs.indexOfFirst { it >= x }
            if (after <= 0) return null
            val gap = (xs[after] - xs[after - 1]).takeIf { it > 0 } ?: 1.0
            val f = (x - xs[after - 1]) / gap
            return points[after - 1].value + (points[after].value - points[after - 1].value) * f
        }
        points.filterIndexed { i, _ -> xs[i] in view.start..view.end }.map { it.value } + listOfNotNull(at(view.start), at(view.end))
    }.ifEmpty { points.map { it.value } }
    val ticks = ChartZoom.valueTicks(values.min(), values.max())
    val yMin = ticks.first(); val yMax = ticks.last()
    val wide = tone.container.copy(alpha = 0.45f)
    val usual = tone.container
    val grid = MaterialTheme.colorScheme.outlineVariant
    val median = MaterialTheme.colorScheme.onSurfaceVariant
    val line = tone.vivid
    val card = MaterialTheme.colorScheme.surfaceContainerLowest
    val lastValue = points.last()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (byAge) ChartZoom.agePeriod(view) else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (zoomed) OutlinedButton(onClick = { view = full }, contentPadding = PaddingValues(start = 10.dp, end = 14.dp), modifier = Modifier.height(40.dp).semantics { contentDescription = "Tout voir : revenir à la courbe entière" }) {
                Icon(Icons.Outlined.ZoomOut, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Tout voir", style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().height(200.dp)) {
            Column(Modifier.fillMaxHeight().width(28.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.SpaceBetween) {
                ticks.reversed().forEach { Text(HealthData.number(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Canvas(Modifier.weight(1f).fillMaxHeight()
                .semantics { contentDescription = "Courbe de $name, ${points.size} mesure${if (points.size > 1) "s" else ""}, la dernière ${HealthData.number(lastValue.value)} $unit" }
                .chartZoomGestures(measure, xMax, minSpan, zoomed = { ChartZoom.zoomed(view, full) },
                    onTransform = { anchor, factor, pan -> view = ChartZoom.transform(view, full, minSpan, anchor, factor, pan) },
                    onReset = { view = full })) {
                fun x(m: Double) = ((m - view.start) / view.span * size.width).toFloat()
                fun y(v: Double) = (size.height - (v - yMin) / (yMax - yMin) * size.height).toFloat()
                ticks.forEach { t -> drawLine(grid, Offset(0f, y(t)), Offset(size.width, y(t)), 1f) }
                fun area(lo: Int, hi: Int) = Path().apply {
                    band.forEachIndexed { i, (m, v) -> if (i == 0) moveTo(x(m), y(v[hi])) else lineTo(x(m), y(v[hi])) }
                    band.reversed().forEach { (m, v) -> lineTo(x(m), y(v[lo])) }
                    close()
                }
                clipRect {
                    if (band.isNotEmpty()) {
                        drawPath(area(0, 4), wide)
                        drawPath(area(1, 3), usual)
                        val mid = Path().apply { band.forEachIndexed { i, (m, v) -> if (i == 0) moveTo(x(m), y(v[2])) else lineTo(x(m), y(v[2])) } }
                        drawPath(mid, median, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
                    }
                    val at = points.indices.map { i -> Offset(x(xs[i]), y(points[i].value)) }
                    val baby = Path().apply { at.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
                    drawPath(baby, line, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    val small = ChartZoom.crowded(at, 12.dp.toPx())
                    at.forEachIndexed { i, o ->
                        if (o.x < -12.dp.toPx() || o.x > size.width + 12.dp.toPx()) return@forEachIndexed
                        when {
                            i == at.lastIndex -> { drawCircle(card, 7.dp.toPx(), o); drawCircle(line, 5.dp.toPx(), o) }
                            small[i] -> drawCircle(line, 2.5.dp.toPx(), o)
                            else -> { drawCircle(card, 5.5.dp.toPx(), o); drawCircle(line, 3.5.dp.toPx(), o) }
                        }
                    }
                }
            }
        }
        if (byAge) AxisMarks(ChartZoom.ageMarks(view).map { (m, words) -> ((m - view.start) / view.span).toFloat() to words }, Modifier.fillMaxWidth().padding(start = 28.dp).clearAndSetSemantics { })
        if (byAge && view.span >= ChartZoom.WEEKS_BELOW_MONTHS) Text("mois", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
        Text("Pincez pour agrandir, glissez pour vous déplacer, touchez deux fois pour tout voir.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
        LegendKey(name, line)
        if (female != null) {
            LegendKey("Zone habituelle, 7 bébés sur 10", usual)
            LegendKey("Zone large, 94 bébés sur 100", wide)
            LegendKey("Milieu de la zone", median, dashed = true)
        }
    }
}

/** Words under a chart at their place ([Float] from 0, left edge, to 1, right edge): one on an edge is aligned to it, a centred one that would spill out is left out. */
@Composable private fun AxisMarks(marks: List<Pair<Float, String>>, modifier: Modifier = Modifier) {
    Layout({ marks.forEach { (_, words) -> Text(words, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false) } }, modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity)) }
        val width = constraints.maxWidth
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            placeables.forEachIndexed { i, p ->
                val at = marks[i].first * width
                val left = when {
                    marks[i].first <= 0.001f -> 0
                    marks[i].first >= 0.999f -> width - p.width
                    else -> (at - p.width / 2f).roundToInt()
                }
                if (left >= 0 && left + p.width <= width) p.place(left, 0)
            }
        }
    }
}
