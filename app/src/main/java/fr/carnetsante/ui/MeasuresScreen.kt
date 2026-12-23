package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Totals computed by Health Connect for the linked profile (today, 7 and 30 days), when available. */
internal fun linkedTotals(ui: UiState, type: String): Map<String, Double> {
    if (ui.snapshot.sync.profileId != ui.selectedProfile) return emptyMap()
    val prefix = when (type) { "Steps" -> "steps_"; "SleepSession" -> "sleep_"; else -> return emptyMap() }
    val totals = ui.snapshot.sync.aggregates.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
    // The day total is only "today's" when the last synchronisation happened today; otherwise the dated readings are used.
    return if (HealthData.syncedToday(ui.snapshot.sync.lastSync)) totals else totals - "day"
}

/** Latest value of a type: today's or the last day's total for steps and activity, otherwise the last reading. */
private data class Latest(val value: String, val date: String)

private fun latest(type: String?, list: List<Entry>, points: List<Pair<LocalDate, List<Double>>>, aggregates: Map<String, Double>): Latest? {
    // The last session itself, « Course à pied · 45 min », rather than the day's total.
    if (type == "ExerciseSession") {
        val last = list.firstOrNull() ?: return null
        val value = listOfNotNull(HealthData.exerciseName(last), HealthData.exerciseMinutes(last)?.let { HealthData.display(type, it) }).joinToString(" · ")
        return Latest(value, Dates.display(last.date, short = true))
    }
    if (HealthData.summed(type) && type != "SleepSession") {
        aggregates["day"]?.takeIf { it > 0 }?.let { return Latest(HealthData.display(type, it), "Aujourd'hui") }
        val (day, values) = points.lastOrNull() ?: return null
        return Latest(HealthData.display(type, values.first()), if (day == LocalDate.now()) "Aujourd'hui" else Dates.display(day.toString(), short = true))
    }
    val last = list.firstOrNull() ?: return null
    val date = if (type == "SleepSession") HealthData.period(last)?.second?.atZone(ZoneId.systemDefault())?.toLocalDate()?.let { "Nuit du ${Dates.display(it.minusDays(1).toString(), short = true)}" } else null
    return Latest(HealthData.summary(last), date ?: Dates.display(last.date, short = true))
}

/** One measure as a row of a card (the body of the profile page): its name and date, then its last value. */
@Composable fun MeasureRow(type: String, list: List<Entry>, onClick: () -> Unit) {
    val now = latest(type, list, emptyList(), emptyMap())
    ListRow(HealthData.label(type), supporting = now?.date ?: "Aucune mesure", onClick = onClick,
        leading = { Icon(measureIcon(type), null, tint = MaterialTheme.colorScheme.primary) },
        trailing = { now?.let { ValueText(it.value) } })
}

/** One type of measure on an overview: last value, its date and the trend of the last 30 days. */
@Composable fun MeasureCard(type: String?, list: List<Entry>, title: String = HealthData.label(type.orEmpty()), icon: ImageVector = measureIcon(type.orEmpty()),
                                    aggregates: Map<String, Double> = emptyMap(), onClick: () -> Unit) {
    val tone = if (type != null) measureTone(type) else Category.MEASURE.tone()
    val points = remember(list) { HealthData.chartPoints(list.take(2000), sum = HealthData.summed(type)).takeLast(30) }
    val now = latest(type, list, points, aggregates)
    TrendCard(title, now?.value ?: "Aucune mesure", now?.date, icon, tone, points, empty = now == null, onClick = onClick)
}

/**
 * The layout of an overview card: badge, small title, value (muted when [empty]) with its supporting line, and the sparkline
 * of [points] when there are two of them.
 */
@Composable internal fun TrendCard(title: String, value: String, supporting: String?, icon: ImageVector, tone: Tone, points: List<Pair<LocalDate, List<Double>>>,
                                   empty: Boolean = false, under: String? = null, chart: (@Composable () -> Unit)? = null, onNote: (() -> Unit)? = null, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder(), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Rule 46: a tinted badge for a card still empty, a full one for a card that has data.
            IconBadge(icon, if (empty) tone.copy(vivid = tone.container, onVivid = tone.content) else tone)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // Mockup « Suivi »: the label and its period on one line (« Tension · hier »), the value under it.
                MiddleText(listOfNotNull(title, supporting?.takeIf { it.isNotBlank() }).joinToString(" · "), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2)
                if (empty) Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                under?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (chart != null) chart() else if (points.size > 1) Sparkline(points, Modifier.width(76.dp).height(28.dp), color = tone.line)
            // An empty daily card says what to do (mockup board SuiviVide): « Noter » instead of the chevron.
            if (empty && onNote != null) OutlinedButton(onClick = onNote, modifier = Modifier.heightIn(min = 40.dp), contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Noter") }
            else Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Prefix of the source key of a daily heart-rate summary, followed by its day. */
private const val HEART_DAILY = "daily:HeartRate:"

private val periods = listOf(30L to "30 j", 182L to "6 mois", 365L to "1 an", 0L to "Tout")

/** Full history of one type of reading: last value, chart over a period, statistics and every reading. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun SeriesScreen(
    title: String, unit: String, entries: List<Entry>, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit,
    icon: ImageVector, tone: Tone, measureType: String? = null,
) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val sum = HealthData.summed(measureType)
    val allPoints = remember(entries) { HealthData.chartPoints(entries, zone, sum) }
    // Readings in a unit that cannot be converted to this type's unit stay in the history but out of the chart.
    var period by rememberSaveable(title) {
        // Start on the shortest period that still shows a line.
        mutableLongStateOf(periods.firstOrNull { (days, _) -> days > 0 && allPoints.count { !it.first.isBefore(today.minusDays(days)) } >= 2 }?.first ?: 0L)
    }
    var shown by rememberSaveable(title) { mutableIntStateOf(50) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    var adding by rememberDraft { mutableStateOf(false) }
    // A day of steps opened on its readings, when one of them was entered by hand.
    var openedDay by rememberSaveable(title) { mutableStateOf<String?>(null) }
    BackHandler(enabled = openedDay != null) { openedDay = null }
    val from = if (period == 0L) null else today.minusDays(period)
    // Sleep is listed by night (sessions of one wake-up day put together), most recent first; a night opens on its hypnogram.
    val sleep = measureType == "SleepSession"
    val allNights = remember(ui.snapshot, ui.selectedProfile, sleep) {
        if (sleep) Sleep.nights(ui.snapshot, ui.selectedProfile, LocalDate.MIN, LocalDate.MAX, zone).filter { it.sessions.isNotEmpty() }.reversed() else emptyList()
    }
    val nightsInPeriod = allNights.filter { from == null || !it.wakeDate.isBefore(from) }
    var openedNight by rememberSaveable(title) { mutableStateOf<String?>(null) }
    val night = openedNight?.let { d -> allNights.find { it.wakeDate.toString() == d } }
    BackHandler(enabled = night != null) { openedNight = null }
    // A day of heart rate opened on its curve, read from Health Connect; a reading entered by hand still opens its details.
    var openedHeart by rememberSaveable(title) { mutableStateOf<String?>(null) }
    val heartDay = if (measureType == "HeartRate") openedHeart?.let { runCatching { LocalDate.parse(it) }.getOrNull() } else null
    BackHandler(enabled = heartDay != null) { openedHeart = null }
    // A night whose sessions were all deleted closes.
    LaunchedEffect(openedNight, night == null) { if (openedNight != null && night == null) openedNight = null }
    val points = allPoints.filter { from == null || !it.first.isBefore(from) }
    val inPeriod = entries.filter { e -> from == null || (HealthData.instant(e)?.atZone(zone)?.toLocalDate()?.isBefore(from) == false) }
    // Counted over the period shown, as the chart and statistics it refers to.
    val unplotted = HealthData.unplottedNote(HealthData.unplotted(inPeriod))
    // Steps come as many small intervals: they are listed as daily totals rather than one row per record.
    val daily = measureType == "Steps"
    fun bare(v: Double, decimals: Int = 2) = HealthData.display(measureType, v, unit, bare = true, decimals = decimals)
    val count = if (daily) allPoints.size else if (sleep) allNights.size else entries.size
    val noun = when (measureType) { "Steps" -> "jour"; "SleepSession" -> "nuit"; "ExerciseSession" -> "séance"; else -> "mesure" }
    val editableDays = remember(entries) { if (daily) HealthData.editableDays(entries, zone) else emptySet() }
    val day = openedDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    if (night != null) NightScreen(night, ui, vm) { openedNight = null }
    else if (heartDay != null) HeartDayScreen(heartDay, entries.find { it.sourceKey == HEART_DAILY + heartDay }, ui, vm) { openedHeart = null }
    else if (day != null) Column(Modifier.fillMaxSize()) {
        val readings = HealthData.dayEntries(entries, day, zone)
        SubHeader(Dates.display(day.toString()), { openedDay = null }, subtitle = allPoints.find { it.first == day }?.let { "Total : ${HealthData.display(measureType, it.second.first())}" })
        if (readings.isEmpty()) EmptyState("Aucune mesure ce jour", "Les mesures de ce jour ont été supprimées.", icon)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("label") { SectionLabel("Mesures du jour") }
            items(readings, key = { it.id }) { e -> ReadingRow(e) { detailId = e.id } }
        }
    } else Box(Modifier.fillMaxSize()) {
        val listState = rememberLazyListState()
        Column(Modifier.fillMaxSize()) {
            // Rule 14: « Ajouter » floats at the bottom right, as on the pages of Suivi; no « + » in the bar.
            SubHeader(title, onBack, subtitle = if (entries.isEmpty()) null else "$count $noun${if (count > 1) "s" else ""}")
            // Scrolls: in landscape or with a large font, the text and its button are taller than what is left of the screen.
            if (entries.isEmpty()) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                EmptyState("Aucune mesure", "Saisissez une valeur ou autorisez la lecture de ce type dans Health Connect : touchez votre nom en haut de l'écran, puis Réglages, puis Health Connect.", icon) {
                    if (measureType != null) Button(onClick = { adding = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("Ajouter une mesure") }
                }
            } else LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("last") { LastValueCard(entries, measureType, unit, icon, tone, latest(measureType, entries, allPoints, linkedTotals(ui, measureType.orEmpty()))) }
                if (measureType == "Steps" || measureType == "SleepSession") {
                    val totals = linkedTotals(ui, measureType)
                    if (totals.isNotEmpty()) item("totals") {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("day" to "Cette nuit", "week" to "7 jours", "month" to "30 jours").filter { measureType == "SleepSession" || it.first != "day" }.forEach { (key, label) ->
                                totals[key]?.let { v -> StatTile(if (measureType == "SleepSession" && key != "day") "Moy. $label" else label, bare(if (measureType == "SleepSession" && key != "day") v / if (key == "week") 7 else 30 else v), Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                item("periods") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        periods.forEachIndexed { index, (days, label) ->
                            SegmentedButton(selected = period == days, onClick = { period = days }, shape = SegmentedButtonDefaults.itemShape(index, periods.size)) { Text(label) }
                        }
                    }
                }
                if (measureType == "ExerciseSession" && inPeriod.isNotEmpty()) item("exercise-stats") {
                    // A fixed period counts its first day too (`from` is inclusive); « Tout » runs from the oldest session of the list to today.
                    val days = if (period > 0) period + 1 else inPeriod.mapNotNull { HealthData.instant(it)?.atZone(zone)?.toLocalDate() }.minOrNull()
                        ?.let { ChronoUnit.DAYS.between(it, today) + 1 }?.coerceAtLeast(1L) ?: 1L
                    ExerciseStatsCard(Exercise.stats(inPeriod, days))
                }
                item("chart") {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder(), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (points.isEmpty()) Text("Aucune mesure sur cette période.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else {
                                Text(if (measureType == "SleepSession") "Durée par nuit" else if (measureType == "ExerciseSession") "Durée par jour" else if (sum) "Total par jour" else if (points.size < inPeriod.count { HealthData.values(it).isNotEmpty() }) "Moyenne par jour" else "Valeurs", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                LineChart(points, if (measureType == "Steps") "pas" else MeasureUnits.unit(measureType, unit), format = { bare(it, 1) })
                                if (points.first().second.size == 2) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Legend("Systolique", MaterialTheme.colorScheme.primary); Legend("Diastolique", MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            unplotted?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                if (sleep && nightsInPeriod.isNotEmpty()) item("sleep-stats") { SleepStatsRow(Sleep.stats(nightsInPeriod, zone)) }
                if (points.isNotEmpty() && measureType != "ExerciseSession" && !sleep) item("stats") {
                    val width = points.first().second.size
                    fun stat(f: (List<Double>) -> Double) = (0 until width).joinToString(" / ") { i -> bare(f(points.map { it.second[i] }), 1) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Min.", stat { it.min() }, Modifier.weight(1f))
                        StatTile(if (sum) "Moy. / jour" else "Moyenne", stat { it.average() }, Modifier.weight(1f))
                        StatTile("Max.", stat { it.max() }, Modifier.weight(1f))
                    }
                }
                item("history") { SectionLabel("Historique") }
                if (daily) items(points.reversed(), key = { "d-" + it.first }) { (day, values) ->
                    DayRow(day, HealthData.display(measureType, values.first()), onClick = if (day in editableDays) { { openedDay = day.toString() } } else null)
                }
                else if (sleep) {
                    val rows = nightsInPeriod.take(shown)
                    items(rows, key = { "n-" + it.wakeDate }) { n -> NightRow(n) { openedNight = n.wakeDate.toString() } }
                    if (nightsInPeriod.size > rows.size) item("more") {
                        TextButton(onClick = { shown += 100 }, modifier = Modifier.fillMaxWidth()) { Text("Afficher plus (${nightsInPeriod.size - rows.size} restantes)") }
                    }
                }
                else {
                    val rows = inPeriod.take(shown)
                    items(rows, key = { it.id }) { e ->
                        val summaryDay = if (measureType == "HeartRate" && e.sourceKey.startsWith(HEART_DAILY)) runCatching { LocalDate.parse(e.sourceKey.removePrefix(HEART_DAILY)) }.getOrNull() else null
                        when {
                            measureType == "ExerciseSession" -> ExerciseRow(e) { detailId = e.id }
                            summaryDay != null -> ReadingRow(e, Dates.display(summaryDay.toString(), short = true), HealthData.heartDayText(e)) { openedHeart = summaryDay.toString() }
                            else -> ReadingRow(e) { detailId = e.id }
                        }
                    }
                    if (inPeriod.size > rows.size) item("more") {
                        TextButton(onClick = { shown += 100 }, modifier = Modifier.fillMaxWidth()) { Text("Afficher plus (${inPeriod.size - rows.size} restantes)") }
                    }
                }
            }
        }
        if (measureType != null && entries.isNotEmpty()) HidingAddFab({ adding = true }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null } }
    if (adding && measureType != null) EntryForm(null, if (measureType in HealthData.activityTypes) Category.ACTIVITY else Category.MEASURE, onDismiss = { adding = false }, fixedMeasure = measureType) {
        if (vm.saveEntry(it)) adding = false
    }
}

@Composable private fun LastValueCard(entries: List<Entry>, type: String?, unit: String, icon: ImageVector, tone: Tone, now: Latest?) {
    val last = entries.first()
    // A change only between two readings in the app's unit: the card shows the reading in its own unit.
    val previous = last.takeIf { HealthData.inAppUnitAsIs(it) }?.let { l -> entries.drop(1).firstOrNull { HealthData.values(it).size == HealthData.values(l).size } }?.takeIf { HealthData.inAppUnitAsIs(it) }
    val label = when {
        type == "Steps" -> now?.date ?: "Dernier jour"
        type == "SleepSession" -> "Dernière nuit"
        type == "ExerciseSession" -> "Dernière séance"
        else -> "Dernière mesure"
    }
    Surface(color = tone.container, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = tone.content)
                Text(now?.value ?: HealthData.summary(last), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = tone.content)
                Text(if (type == "Steps") "Total du jour, toutes applications" else Dates.display(last.date), style = MaterialTheme.typography.bodyMedium, color = tone.content)
                if (previous != null && type !in HealthData.activityTypes) {
                    val delta = HealthData.values(last).zip(HealthData.values(previous)) { a, b -> a - b }
                    val text = delta.joinToString(" / ") { d -> (if (d > 0) "+" else if (d < 0) "−" else "±") + HealthData.number(MeasureUnits.shown(type, kotlin.math.abs(d)), MeasureUnits.decimals(type) ?: 2) } + MeasureUnits.unit(type, unit).let { if (it.isNotBlank()) " $it" else "" }
                    Text("$text depuis le ${Dates.display(previous.date, short = true).substringBefore(" ·")}", style = MaterialTheme.typography.bodySmall, color = tone.content)
                }
            }
            Icon(icon, null, Modifier.size(40.dp), tint = tone.content)
        }
    }
}

/** A daily total. With [onClick] (a day with a reading entered by hand or imported from a file), it opens the day's readings. */
@Composable private fun DayRow(day: LocalDate, value: String, onClick: (() -> Unit)? = null) {
    val content: @Composable () -> Unit = {
        Row(Modifier.padding(start = 16.dp, end = if (onClick != null) 8.dp else 16.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(Dates.display(day.toString()), style = MaterialTheme.typography.bodyLarge)
                if (onClick != null) Text("Avec un relevé saisi ou importé", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            if (onClick != null) Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (onClick != null) Surface(onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(), content = content)
    else Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(), content = content)
}

/** Averages of the nights of the period: time asleep, bedtime and wake time, and the shares of deep and REM sleep when known. */
@Composable private fun SleepStatsRow(stats: SleepStats) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (stats.nights > 0) StatTile("Moy. endormi", Sleep.duration(stats.asleepMinutes), Modifier.weight(1f))
            stats.bedtimeMinute?.let { StatTile("Coucher moyen", Sleep.clock(it), Modifier.weight(1f)) }
            stats.wakeMinute?.let { StatTile("Lever moyen", Sleep.clock(it), Modifier.weight(1f)) }
        }
        val shares = listOfNotNull(stats.deepPercent?.let { "Profond $it %" }, stats.remPercent?.let { "Paradoxal $it %" })
        if (shares.isNotEmpty()) Text(shares.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable internal fun StatTile(label: String, value: String, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium, modifier = modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable private fun Legend(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(color = color, shape = MaterialTheme.shapes.extraSmall, modifier = Modifier.size(10.dp)) {}
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun ReadingRow(entry: Entry, date: String = Dates.display(entry.date, short = true), value: String = HealthData.summary(entry), onClick: () -> Unit) {
    val origin = entry.sourceLabel.ifBlank { entry.source.label }
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder(), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(date, style = MaterialTheme.typography.bodyLarge)
                Text(origin, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AddMeasureSheet(onDismiss: () -> Unit, onType: (String) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Ajouter une mesure", style = MaterialTheme.typography.titleLarge)
            MeasureTypeGrid(onType)
        }
    }
}

/** The measure types that can be entered by hand, two per row (a tap gives the type), then where weight and height are entered. */
@Composable internal fun MeasureTypeGrid(onType: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        (HealthData.vitalTypes + HealthData.activityTypes).chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { type ->
                    Surface(onClick = { onType(type) }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.weight(1f).heightIn(min = 64.dp)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconBadge(measureIcon(type), measureTone(type), 36.dp); Text(HealthData.label(type), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("Le poids et la taille se saisissent dans votre profil : touchez votre nom en haut de l'écran, puis Voir le profil.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
