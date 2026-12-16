package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId

/** The reference of home blood pressure measurement (Haute Autorité de santé): an average under 135 / 85 mmHg. */
object PressureReference {
    const val SYSTOLIC = 135.0
    const val DIASTOLIC = 85.0
    /** Whether a reading (systolic, diastolic in mmHg) reaches the reference. */
    fun above(values: List<Double>): Boolean = values.size >= 2 && (values[0] >= SYSTOLIC || values[1] >= DIASTOLIC)
}

/** The measure types whose detail page follows rule 47; the others (sleep, imported series) keep [SeriesScreen]. */
val detailTypes = HealthData.vitalTypes + HealthData.bodyTypes + listOf("Steps", "ExerciseSession")

/** « Aujourd'hui », « Hier », else « 27 nov. », for the day of a reading. */
internal fun relativeDay(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Aujourd'hui"
    today.minusDays(1) -> "Hier"
    else -> Dates.display(day.toString(), short = true).substringBefore(" ·")
}

/** « Hier · 8:10 », « 29 nov. · 20:30 » for a reading, its day and its time. */
private fun when_(entry: Entry, today: LocalDate, zone: ZoneId): String {
    val at = HealthData.instant(entry)?.atZone(zone) ?: return Dates.display(entry.date, short = true)
    val time = if (entry.date.length > 10) " · ${Dates.time(at.toLocalTime())}" else ""
    return relativeDay(at.toLocalDate(), today) + time
}

/**
 * The detail page of a measure (mockup boards SuiviTension, SuiviPas and SuiviSeances, rule 47): the period and its arrows,
 * the last value in large beside the badge, the chart, the sentence that says where the value stands, then the dated list.
 * A reference (blood pressure) is a grey dashed line, what reaches it is rust, and its source is said under the list.
 * « Ajouter » floats bottom right when the measure is typed; steps, read from Health Connect, have none and name their source.
 */
@Composable fun MeasureDetailScreen(type: String, entries: List<Entry>, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit, onAllowNotifications: () -> Unit = {}) {
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    var span by rememberSaveable(type) { mutableStateOf(if (type == "Steps") Span.WEEK else Span.MONTH) }
    var offset by rememberSaveable(type) { mutableIntStateOf(0) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    var adding by rememberDraft { mutableStateOf(false) }
    var openedHeart by rememberSaveable(type) { mutableStateOf<String?>(null) }
    val heartDay = openedHeart?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    BackHandler(enabled = heartDay != null) { openedHeart = null }
    val window = SuiviPeriods.window(span, offset, today)
    val inWindow = remember(entries, window) { entries.filter { HealthData.day(it, zone) in window } }
    val unit = measures.firstOrNull { it.type == type }?.unit.orEmpty()
    val tone = measureTone(type)
    val icon = measureIcon(type)
    val title = HealthData.label(type)
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.name.orEmpty()
    val listState = rememberLazyListState()
    // « Voir les N autres » (B20): open until the measure, the period or the readings change.
    var allRows by remember(type, span, offset, entries.size) { mutableStateOf(false) }
    if (heartDay != null) { HeartDayScreen(heartDay, entries.find { it.sourceKey == "daily:HeartRate:$heartDay" }, ui, vm) { openedHeart = null }; return }
    val steps = type == "Steps"
    val exercise = type == "ExerciseSession"
    val editableDays = HealthData.editableDays(entries, zone)
    val sources = entries.map { it.sourceLabel.ifBlank { it.source.label } }.filter { it.isNotBlank() }.distinct()
    val subtitle = when {
        steps -> listOfNotNull(profile.ifBlank { null }, sources.firstOrNull()?.let { "comptés par $it" }).joinToString(" · ")
        else -> listOfNotNull(profile.ifBlank { null }, countLine(type, entries.count { HealthData.day(it, zone)?.isBefore(today.minusDays(29)) == false }, "en 30 jours")).joinToString(" · ")
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SubHeader(title, onBack, subtitle = subtitle.ifBlank { null })
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("period") { PeriodPicker(span, offset, window, onSpan = { span = it; offset = 0 }, onOffset = { offset = it.coerceAtLeast(0) }) }
                item("hero") {
                    when {
                        type == "BloodPressure" -> PressureHero(entries, inWindow, today, zone, tone, icon)
                        steps -> StepsHero(entries, window, today, zone, tone, icon, linkedTotals(ui, type))
                        exercise -> ExerciseHero(entries, window, today, zone, tone, icon)
                        else -> GenericHero(type, unit, entries, inWindow, today, zone, tone, icon)
                    }
                }
                if (type == "BloodPressure" && inWindow.isNotEmpty()) item("stats") { PressureStats(inWindow, zone) }
                item("list-label") { SectionLabel(when { steps -> "Par jour"; exercise -> "Séances"; else -> "Mesures" }) }
                if (steps) {
                    val days = HealthData.chartPoints(entries.filter { HealthData.day(it, zone)?.isAfter(window.to) == false }, zone, sum = true).reversed()
                    if (days.isEmpty()) item("list") { EmptyLine("Aucun pas sur cette période.") }
                    // A day entered by hand or imported from a file opens its reading, to correct or delete it (Health Connect's are read only).
                    else datedListCard("list", days, 5, allRows, { allRows = true }, { "Voir les jours précédents" }) { (day, v) ->
                        val editable = day in editableDays
                        DatedRow(if (day == today) "Aujourd'hui" else if (day == today.minusDays(1)) "Hier · ${Dates.display(day.toString(), short = true).substringBefore(" ·")}" else Dates.display(day.toString(), short = true).substringBefore(" ·").replaceFirstChar { it.uppercase() },
                            "", HealthData.display(type, v.first(), bare = true), onClick = if (editable) { { detailId = HealthData.dayEntries(entries.filter { it.source != Source.HEALTH_CONNECT }, day, zone).firstOrNull()?.id } } else null)
                    }
                } else {
                    val rows = entries.filter { HealthData.day(it, zone)?.isAfter(window.to) == false }
                    if (rows.isEmpty()) item("list") { EmptyLine(if (exercise) "Aucune séance pour l'instant." else "Aucune mesure pour l'instant.") }
                    else datedListCard("list", rows, 4, allRows, { allRows = true }, { n -> if (exercise) "Voir les $n autres séances" else "Voir les $n autres mesures" }) { e ->
                        val summaryDay = if (type == "HeartRate" && e.sourceKey.startsWith("daily:HeartRate:")) runCatching { LocalDate.parse(e.sourceKey.removePrefix("daily:HeartRate:")) }.getOrNull() else null
                        if (exercise) ListRow(HealthData.exerciseName(e), supporting = listOf(Dates.display(e.date, short = true).substringBefore(" ·"), HealthData.summary(e)).filter { it.isNotBlank() }.joinToString(" · "),
                            onClick = { detailId = e.id }, leading = { val d = Exercise.details(e); IconBadge(exerciseIcon(d.type), tone.copy(vivid = tone.container, onVivid = tone.content), 36.dp) })
                        else {
                            val origin = e.sourceLabel.ifBlank { e.source.label }
                            val high = type == "BloodPressure" && PressureReference.above(HealthData.values(e))
                            DatedRow(summaryDay?.let { relativeDay(it, today) } ?: when_(e, today, zone),
                                listOf(if (e.source == Source.MANUAL) "saisie" else "par $origin", e.notes).filter { it.isNotBlank() }.joinToString(" · "),
                                if (type == "BloodPressure") HealthData.values(e).joinToString(" / ") { HealthData.display(type, it, bare = true, decimals = 0) } else HealthData.summary(e).removeSuffix(" $unit"),
                                onClick = { if (summaryDay != null) openedHeart = summaryDay.toString() else detailId = e.id },
                                tag = if (high) { { StatusTag("Élevée", TagTone.ALERT, Icons.Outlined.ArrowUpward) } } else null)
                        }
                    }
                }
                if (steps) {
                    item("source-label") { SectionLabel("Source") }
                    item("source") {
                        CarnetCard {
                            ListRow("Health Connect", supporting = sources.firstOrNull()?.let { "Lu depuis $it" } ?: "Aucune application ne fournit encore les pas", strong = false,
                                leading = { IconBadge(Icons.Outlined.MonitorHeart, Tint.GREEN.tone().let { it.copy(vivid = it.container, onVivid = it.content) }) })
                        }
                    }
                    item("note") { DetailFootnote("Les pas sont lus depuis Health Connect. Ils ne se saisissent pas à la main.") }
                }
                if (exercise) item("note") { DetailFootnote("Les séances viennent de Health Connect ou de votre saisie.") }
                if (type == "BloodPressure") item("note") {
                    DetailFootnote("Repère : automesure à domicile, moins de 135 / 85 mmHg en moyenne (Haute Autorité de santé). Il ne remplace pas l'avis du médecin.")
                }
            }
        }
        // Rule 47: « Ajouter » when the measure is typed; none for steps, read from Health Connect.
        if (!steps) HidingAddFab({ adding = true }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications) } }
    editing?.let { e -> EntryForm(e, onDismiss = { editing = null }) { if (vm.saveEntry(it, e)) editing = null } }
    if (adding) EntryForm(null, if (type in HealthData.activityTypes) Category.ACTIVITY else Category.MEASURE, onDismiss = { adding = false }, fixedMeasure = type,
        notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { if (vm.saveEntry(it)) adding = false }
}

/** « 10 mesures en 30 jours », « 9 séances en 30 jours ». */
private fun countLine(type: String, n: Int, period: String): String? {
    if (n == 0) return null
    val noun = if (type == "ExerciseSession") "séance" else "mesure"
    return "$n $noun${if (n > 1) "s" else ""} $period"
}

@Composable private fun EmptyLine(text: String) = CarnetCard {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
}

/** Blood pressure (board SuiviTension): one bar per reading from the low to the high number, the 135 / 85 reference dashed, the readings above it in rust. */
@Composable private fun PressureHero(all: List<Entry>, inWindow: List<Entry>, today: LocalDate, zone: ZoneId, tone: Tone, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val last = all.firstOrNull { HealthData.values(it).size >= 2 }
    val unit = MeasureUnits.unit("BloodPressure")
    fun shown(v: Double) = HealthData.display("BloodPressure", v, bare = true, decimals = 0)
    DetailHero(icon, tone, last?.let { when_(it, today, zone) }, last?.let { HealthData.values(it).joinToString(" / ") { v -> shown(v) } } ?: "Aucune mesure", if (last != null) unit else "") {
        val readings = inWindow.mapNotNull { e -> HealthData.values(e).takeIf { it.size >= 2 }?.let { e to it } }.sortedBy { HealthData.instant(it.first) }
        if (readings.isNotEmpty()) {
            val alert = alertTone().vivid
            val grey = MaterialTheme.colorScheme.onSurfaceVariant
            val grid = MaterialTheme.colorScheme.outlineVariant
            val low = minOf(readings.minOf { it.second[1] }, PressureReference.DIASTOLIC) - 10
            val high = maxOf(readings.maxOf { it.second[0] }, PressureReference.SYSTOLIC) + 10
            val above = readings.count { PressureReference.above(it.second) }
            Text(unit, style = MaterialTheme.typography.labelSmall, color = grey)
            Row {
                Canvas(Modifier.weight(1f).height(160.dp).semantics { contentDescription = "${readings.size} mesures, dont $above au-dessus du repère 135 / 85" }) {
                    fun y(v: Double) = (size.height - (v - low) / (high - low) * size.height).toFloat()
                    listOf(0.25f, 0.5f, 0.75f).forEach { f -> drawLine(grid, Offset(0f, size.height * f), Offset(size.width, size.height * f), 1f) }
                    listOf(PressureReference.SYSTOLIC, PressureReference.DIASTOLIC).forEach { r ->
                        drawLine(grey, Offset(0f, y(r)), Offset(size.width, y(r)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                    }
                    val slot = size.width / readings.size
                    val w = minOf(slot * 0.5f, 10.dp.toPx())
                    readings.forEachIndexed { i, (_, v) ->
                        val top = y(v[0]); val bottom = y(v[1])
                        drawRoundRect(if (PressureReference.above(v)) alert else tone.vivid, Offset(i * slot + (slot - w) / 2, top), Size(w, (bottom - top).coerceAtLeast(w)), CornerRadius(w / 2))
                    }
                }
            }
            LegendKey("Un trait par mesure, du chiffre bas au chiffre haut", tone.vivid)
            LegendKey("Mesure au-dessus du repère", alert)
            LegendKey("Repère d'automesure : ${shown(PressureReference.SYSTOLIC)} / ${shown(PressureReference.DIASTOLIC)}", grey, dashed = true)
        } else Text("Aucune mesure sur cette période.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        last?.let { e ->
            val day = HealthData.day(e, zone)?.let { relativeDay(it, today) } ?: ""
            val over = PressureReference.above(HealthData.values(e))
            DetailSentence("$day, votre tension était ${if (over) "au-dessus du" else "sous le"} repère d'automesure.", alert = over)
        }
    }
}

/** « Sur 30 jours » of blood pressure: the average, and how many readings reached the reference, the last one dated. */
@Composable private fun PressureStats(inWindow: List<Entry>, zone: ZoneId) {
    val readings = inWindow.mapNotNull { e -> HealthData.values(e).takeIf { it.size >= 2 }?.let { e to it } }
    if (readings.isEmpty()) return
    fun shown(v: Double) = HealthData.display("BloodPressure", v, bare = true, decimals = 0)
    val unit = MeasureUnits.unit("BloodPressure")
    val above = readings.filter { PressureReference.above(it.second) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("Sur la période")
        CarnetCard {
            DatedRow("Moyenne", "", "${shown(readings.map { it.second[0] }.average())} / ${shown(readings.map { it.second[1] }.average())} $unit", onClick = null)
            RowDivider()
            DatedRow("Au-dessus du repère", above.firstOrNull()?.let { (e, _) -> "le ${Dates.display(e.date, short = true).substringBefore(" ·")}" } ?: "Aucune mesure", "${above.size} sur ${readings.size}", onClick = null)
        }
    }
}

/** Any other measure: the last value, its line over the period (rule 43, the tone's line), the minimum, average and maximum. */
@Composable private fun GenericHero(type: String, unit: String, all: List<Entry>, inWindow: List<Entry>, today: LocalDate, zone: ZoneId, tone: Tone, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val last = all.firstOrNull()
    val shownUnit = MeasureUnits.unit(type, unit)
    // The value in the app's unit, as on the chart; a reading in a unit that does not convert keeps its own summary, without a second unit.
    val converted = last?.let { HealthData.values(it).singleOrNull() }
    val heroValue = when {
        last == null -> "Aucune mesure"
        converted != null -> HealthData.display(type, converted, unit, bare = true, decimals = 1)
        else -> HealthData.summary(last)
    }
    DetailHero(icon, tone, last?.let { when_(it, today, zone) }, heroValue, if (converted != null) shownUnit else "") {
        val points = HealthData.chartPoints(inWindow, zone)
        if (points.isEmpty()) Text("Aucune mesure sur cette période.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            LineChart(points, shownUnit, format = { HealthData.display(type, it, unit, bare = true, decimals = 1) }, lineColor = tone.line)
            val values = points.map { it.second.first() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Min.", HealthData.display(type, values.min(), unit, bare = true, decimals = 1), Modifier.weight(1f))
                StatTile("Moyenne", HealthData.display(type, values.average(), unit, bare = true, decimals = 1), Modifier.weight(1f))
                StatTile("Max.", HealthData.display(type, values.max(), unit, bare = true, decimals = 1), Modifier.weight(1f))
            }
        }
    }
}

/** Steps (board SuiviPas): today's total in large, one bar per day of the week (today in the vivid tone), the period's average dashed. */
@Composable private fun StepsHero(all: List<Entry>, window: Window, today: LocalDate, zone: ZoneId, tone: Tone, icon: androidx.compose.ui.graphics.vector.ImageVector, totals: Map<String, Double>) {
    val points = HealthData.chartPoints(all, zone, sum = true).toMap()
    val todayTotal = totals["day"]?.takeIf { it > 0 } ?: points[today]?.first()
    val lastDay = points.keys.maxOrNull()
    val headDay = if (todayTotal != null) today else lastDay
    val head = if (todayTotal != null) todayTotal else lastDay?.let { points[it]?.first() }
    DetailHero(icon, tone, headDay?.let { relativeDay(it, today) }, head?.let { HealthData.display("Steps", it, bare = true) } ?: "Aucun pas", if (head != null) "pas" else "") {
        // A week: one bar a day; a month: one a day too, without the words above; a year: one a week.
        val bars = if (window.days.size <= 31) window.days.map { d ->
            val v = if (d == today && todayTotal != null) todayTotal else points[d]?.first() ?: 0.0
            Bar(v, if (window.days.size <= 7) SuiviPeriods.shortDay(d, today) else if (d.dayOfMonth % 7 == 1) d.dayOfMonth.toString() else "",
                if (window.days.size <= 7 && v > 0) HealthData.grouped(v) else "", strong = d == today)
        } else SuiviPeriods.weeks(window).map { monday ->
            val v = (0L..6L).sumOf { points[monday.plusDays(it)]?.first() ?: 0.0 } / 7
            Bar(v, if (monday.dayOfMonth <= 7) Dates.display(monday.toString(), short = true).substringBefore(" ·").substringAfter(" ") else "")
        }
        val values = window.days.mapNotNull { points[it]?.first() }
        val average = values.takeIf { it.isNotEmpty() }?.average()
        BarChart(bars, tone, "Pas par jour du ${SuiviPeriods.label(Span.WEEK, window).removePrefix("Du ")}", reference = average)
        average?.let { LegendKey("Moyenne sur la période : ${HealthData.grouped(it)} pas", MaterialTheme.colorScheme.onSurfaceVariant, dashed = true) }
    }
}

/** Sessions (board SuiviSeances): the sessions of the last seven days and their time, then the time per week of the period. */
@Composable private fun ExerciseHero(all: List<Entry>, window: Window, today: LocalDate, zone: ZoneId, tone: Tone, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val lastWeek = all.filter { HealthData.day(it, zone)?.let { d -> !d.isBefore(today.minusDays(6)) && !d.isAfter(today) } == true }
    val minutes = lastWeek.sumOf { HealthData.exerciseMinutes(it) ?: 0.0 }
    DetailHero(icon, tone, "7 derniers jours", if (lastWeek.isEmpty()) "Aucune séance" else "${lastWeek.size} séance${if (lastWeek.size > 1) "s" else ""}",
        after = if (minutes > 0) HealthData.display("ExerciseSession", minutes) else null) {
        val weeks = SuiviPeriods.weeks(window)
        val bars = weeks.map { monday ->
            val m = all.filter { HealthData.day(it, zone)?.let { d -> !d.isBefore(monday) && d.isBefore(monday.plusDays(7)) } == true }.sumOf { HealthData.exerciseMinutes(it) ?: 0.0 }
            Bar(m, if (weeks.size <= 6) Dates.display(monday.toString(), short = true).substringBefore(" ·") else "", if (m > 0 && weeks.size <= 6) HealthData.display("ExerciseSession", m) else "")
        }
        BarChart(bars, tone, "Durée des séances par semaine", allVivid = true)
        DetailFootnote("Durée par semaine, du lundi au dimanche.")
    }
}
