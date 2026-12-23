package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** One mood note: its face, its level, then the time and the factors that were set. */
@Composable internal fun MoodRow(entry: Entry, onClick: () -> Unit) {
    val level = Journal.level(entry)
    val time = Dates.localDateTime(entry.date)?.toLocalTime()?.let(Dates::time).orEmpty()
    ListRow(JournalData.levelLabel(level), supporting = listOf(time, JournalData.factorsLine(entry)).filter { it.isNotBlank() }.joinToString(" · "), onClick = onClick,
        leading = { IconBadge(moodIcon(level ?: 3), Category.MOOD.tone()) })
}

/** « Aujourd'hui », « Hier », else « Lundi 30 novembre », the head of a day in a journal. */
internal fun dayHead(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Aujourd'hui"
    today.minusDays(1) -> "Hier"
    else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)).replaceFirstChar { it.uppercase() }
}

/** The profile's first name and a count, the subtitle of a detail page. */
private fun subtitleOf(ui: UiState, line: String?): String? =
    listOfNotNull(ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.name?.ifBlank { null }, line).joinToString(" · ").ifBlank { null }

/**
 * The mood page (mockup board SuiviHumeur, rule 47): the five faces to note today in one tap, the period, one dot a day
 * in the colour of its level, how the days split between the levels, the factors on average, then the notes.
 * [onMood] saves a level noted now; [onDetails] opens a note in its form; [onOpen] shows a note.
 */
@Composable fun MoodDetailScreen(ui: UiState, moods: List<Entry>, onBack: () -> Unit, onMood: (Int) -> Unit, onDetails: (Entry) -> Unit, onOpen: (String) -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    var span by rememberSaveable { mutableStateOf(Span.MONTH) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val window = SuiviPeriods.window(span, offset, today)
    val byDay = remember(moods) { moods.groupBy { Periods.localDay(it.date, zone) } }
    val inWindow = remember(moods, window) { moods.filter { Periods.localDay(it.date, zone) in window } }
    val levels = remember(inWindow) { JournalData.moodPoints(inWindow, zone).associate { it.first to it.second.first() } }
    val last30 = remember(byDay, today) { byDay.keys.count { it != null && !it.isBefore(today.minusDays(29)) && !it.isAfter(today) } }
    val noted = byDay[today]?.firstOrNull()
    val listState = rememberLazyListState()
    // « Voir toutes les notes » (B20): open until the period or the notes change.
    var allNotes by remember(window, inWindow.size) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Humeur", onBack, subtitle = subtitleOf(ui, if (moods.isEmpty()) null else "notée $last30 jour${if (last30 > 1) "s" else ""} sur 30"))
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("today") {
                CarnetCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Comment allez-vous aujourd'hui ?", style = MaterialTheme.typography.titleMedium)
                        MoodPicker(noted?.let(Journal::level), { if (!ui.busy) onMood(it) }, showPrompt = false)
                        noted?.let { e -> NotedStrip(e, ui.busy) { onDetails(e) } }
                    }
                }
            }
            item("period") { PeriodPicker(span, offset, window, onSpan = { span = it; offset = 0 }, onOffset = { offset = it.coerceAtLeast(0) }) }
            item("chart") {
                CarnetCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Au fil des jours", style = MaterialTheme.typography.titleMedium)
                        if (levels.isEmpty()) Text("Aucune note sur cette période.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else MoodDots(window, levels)
                        DetailFootnote("Un point par jour noté. Les jours sans note restent vides.")
                    }
                }
            }
            if (levels.isNotEmpty()) {
                item("split-label") { SectionLabel("Répartition") }
                item("split") { MoodSplit(levels.values.map { it.roundToInt().coerceIn(1, 5) }) }
            }
            val factors = Vocabulary.moodFactors.mapNotNull { f -> inWindow.mapNotNull { Journal.factors(it)[f.code] }.takeIf { it.isNotEmpty() }?.let { f.label to it.average() } }
            if (factors.isNotEmpty()) {
                val days = inWindow.filter { Journal.factors(it).isNotEmpty() }.mapNotNull { Periods.localDay(it.date, zone) }.distinct().size
                item("factors-label") { SectionLabel("Ressentis, en moyenne") }
                item("factors") {
                    CarnetCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val amber = Tint.AMBER.tone()
                            factors.forEach { (label, value) -> GaugeRow(label, value / 10.0, amber.vivid, "${value.roundToInt()} sur 10", labelWidth = 96) }
                            DetailFootnote("Sur ${if (days > 1) "les $days jours" else "le jour"} où vous avez ajouté des détails.")
                        }
                    }
                }
            }
            if (inWindow.isNotEmpty()) {
                item("notes-label") { SectionLabel("Notes") }
                datedListCard("notes", inWindow, 4, allNotes, { allNotes = true }, { "Voir toutes les notes" }) { e ->
                    val level = Journal.level(e) ?: 3
                    val day = Periods.localDay(e.date, zone)
                    ListRow(listOfNotNull(day?.let { relativeDay(it, today) }, JournalData.levelLabel(level).ifBlank { null }).joinToString(" · "),
                        supporting = e.notes.ifBlank { null }, onClick = { onOpen(e.id) }, chevron = false,
                        leading = { IconBadge(moodIcon(level), moodTone(level)) })
                }
            }
            if (moods.isEmpty()) item("empty") { DetailFootnote("Choisissez un visage pour noter votre humeur du jour. Les ressentis et une note s'ajoutent ensuite, si vous le souhaitez.") }
        }
    }
}

/** « Bien, noté à 14:32 » and « Ajouter des détails », under the faces once today is noted. */
@Composable private fun NotedStrip(entry: Entry, busy: Boolean, onDetails: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val time = Dates.localDateTime(entry.date)?.toLocalTime()?.let(Dates::time).orEmpty()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.surfaceContainerHigh).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = scheme.primary)
        Text(buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(JournalData.levelLabel(Journal.level(entry))) }
            append(if (time.isEmpty()) ", noté" else ", noté à $time")
        }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onDetails, enabled = !busy) { Text(if (Journal.factors(entry).isEmpty() && entry.notes.isBlank()) "Ajouter des détails" else "Modifier") }
    }
}

/**
 * One dot per noted day at the height of its level, in the vivid tone of that level (R31 scale), joined by a grey line
 * between consecutive noted days; the faces stand on the left, three dates below.
 */
@Composable private fun MoodDots(window: Window, levels: Map<LocalDate, Double>) {
    val days = window.days
    val grid = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.outline
    val colours = (1..5).associateWith { moodTone(it).vivid }
    val described = "${levels.size} jour${if (levels.size > 1) "s" else ""} notés, humeur moyenne ${JournalData.levelLabel(levels.values.average().roundToInt())}"
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().height(140.dp)) {
            Column(Modifier.fillMaxHeight().clearAndSetSemantics { }, verticalArrangement = Arrangement.SpaceBetween) {
                (5 downTo 1).forEach { Icon(moodIcon(it), null, Modifier.size(18.dp), tint = moodTone(it).vivid) }
            }
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = described }) {
                val inset = 9.dp.toPx()
                fun y(level: Double) = (inset + (5 - level) / 4 * (size.height - 2 * inset)).toFloat()
                fun x(i: Int) = if (days.size <= 1) size.width / 2 else i * size.width / (days.size - 1)
                (1..5).forEach { l -> drawLine(grid, Offset(0f, y(l.toDouble())), Offset(size.width, y(l.toDouble())), 1f) }
                val radius = when { days.size <= 7 -> 5.dp; days.size <= 31 -> 3.5.dp; else -> 2.dp }.toPx()
                days.forEachIndexed { i, d ->
                    val v = levels[d] ?: return@forEachIndexed
                    val next = days.getOrNull(i + 1)?.let { levels[it] }
                    if (next != null) drawLine(line, Offset(x(i), y(v)), Offset(x(i + 1), y(next)), 1.5.dp.toPx())
                }
                days.forEachIndexed { i, d ->
                    val v = levels[d] ?: return@forEachIndexed
                    drawCircle(colours.getValue(v.roundToInt().coerceIn(1, 5)), radius, Offset(x(i), y(v)))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 26.dp)) {
            val short = { d: LocalDate -> Dates.display(d.toString(), short = true).substringBefore(" ·") }
            Text(short(window.from), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(short(window.from.plusDays(days.size / 2L)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Text(short(window.to), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
}

/** How the noted days split between the five levels, from « Très bien » down, each with its face and a bar in its tone. */
@Composable private fun MoodSplit(dayLevels: List<Int>) {
    val max = (1..5).maxOf { l -> dayLevels.count { it == l } }.coerceAtLeast(1)
    CarnetCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            (5 downTo 1).forEach { level ->
                val n = dayLevels.count { it == level }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBadge(moodIcon(level), moodTone(level), 28.dp)
                    GaugeRow(JournalData.levelLabel(level), n.toDouble() / max, moodTone(level).vivid, "$n j", labelWidth = 76, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** A label, a rounded gauge filled to [fraction] in [colour], and the value in bold at the end. */
@Composable private fun GaugeRow(label: String, fraction: Double, colour: Color, value: String, labelWidth: Int, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(labelWidth.dp))
        Canvas(Modifier.weight(1f).height(8.dp)) {
            drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
            val w = (size.width * fraction.coerceIn(0.0, 1.0)).toFloat()
            if (w > 0) drawRoundRect(colour, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = CornerRadius(size.height / 2))
        }
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 40.dp))
    }
}

/**
 * The state of one medication on one day of the grid (rule 44: each with its own disc). [UNANSWERED]: a dose left « Sans
 * réponse » (rule 54); [PENDING]: a dose of the last [Reminders.LATE_HOURS] still to confirm.
 */
private enum class DayMark { TAKEN, SKIPPED, UNANSWERED, PENDING, NONE }

/** One line of the intake grid: a medication, its dose, its mark per day, and « 7 sur 7 » or « 2 prises ». */
private data class GridLine(val name: String, val dose: String, val marks: List<DayMark>, val count: String)

/**
 * The planned doses of [window] up to [now], what answered them, and the intakes taken outside the plan. [days] holds, newest
 * day first, the day's intakes and its doses still « Sans réponse » (rule 54), answered from the journal.
 */
private data class IntakePeriod(val taken: Int, val planned: Int, val extra: Int, val lines: List<GridLine>, val days: Map<LocalDate, Pair<List<Entry>, List<Dose>>>, val plannedByDay: Map<LocalDate, Pair<Int, Int>>)

private fun intakePeriod(snapshot: Snapshot, profileId: String, window: Window, now: ZonedDateTime): IntakePeriod {
    val zone = now.zone
    val today = now.toLocalDate()
    val days = window.days.filter { !it.isAfter(today) }
    fun done(e: Entry?) = e?.let { Journal.details(it)["intakeStatus"] } == "completed"
    fun skipped(e: Entry?) = e?.let { Journal.details(it)["intakeStatus"] } == "not-done"
    val doses = days.associateWith { d -> Reminders.dueOn(snapshot, profileId, d, zone).filter { it.intake != null || !it.scheduled.isAfter(now) } }
    val all = doses.values.flatten()
    val answers = all.mapNotNull { it.intake?.id }.toSet()
    val intakes = JournalData.intakes(snapshot, profileId).filter { Periods.localDay(it.date, zone) in window }
    val extras = intakes.filter { it.id !in answers && done(it) }
    val treatments = all.map { it.treatment }.distinctBy { it.id }.sortedBy { it.title.lowercase() }
    val planned = treatments.map { t ->
        val marks = window.days.map { d ->
            val mine = doses[d].orEmpty().filter { it.treatment.id == t.id }
            when {
                mine.isEmpty() -> DayMark.NONE
                mine.all { done(it.intake) } -> DayMark.TAKEN
                mine.any { skipped(it.intake) } -> DayMark.SKIPPED
                mine.any { Reminders.unanswered(it, now) } -> DayMark.UNANSWERED
                else -> DayMark.PENDING
            }
        }
        val mine = all.filter { it.treatment.id == t.id }
        GridLine(t.title, Clinical.details(t)["dose"].orEmpty(), marks, "${mine.count { done(it.intake) }} sur ${mine.size}")
    }
    val onDemand = extras.groupBy { it.title }.toSortedMap(compareBy<String> { it.lowercase() }).map { (name, list) ->
        val on = list.mapNotNull { Periods.localDay(it.date, zone) }.toSet()
        GridLine(name, "À la demande", window.days.map { if (it in on) DayMark.TAKEN else DayMark.NONE }, "${list.size} prise${if (list.size > 1) "s" else ""}")
    }
    val byDay = intakes.groupBy { Periods.localDay(it.date, zone) ?: today }
    val waiting = all.filter { Reminders.unanswered(it, now) }.groupBy { it.scheduled.toLocalDate() }
    val journal = (byDay.keys + waiting.keys).associateWith { d -> byDay[d].orEmpty() to waiting[d].orEmpty() }.toSortedMap(Comparator.reverseOrder<LocalDate>())
    return IntakePeriod(all.count { done(it.intake) }, all.size, extras.size, planned + onDemand, journal,
        doses.mapValues { (_, list) -> list.count { done(it.intake) } to list.size })
}

/**
 * The intake page (mockup board SuiviPrises, rule 47): the planned doses taken over those planned for the period, one line
 * per medication with a disc per day (taken, not taken, nothing planned), the intakes outside the plan apart, then the
 * journal by day. « Noter une prise » floats bottom right.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable fun IntakeDetailScreen(ui: UiState, now: ZonedDateTime, onBack: () -> Unit, onAdd: () -> Unit, onAnswer: (Dose, String) -> Unit = { _, _ -> }, onOpen: (String) -> Unit) {
    val today = now.toLocalDate()
    var span by rememberSaveable { mutableStateOf(Span.WEEK) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val window = SuiviPeriods.window(span, offset, today)
    val period = remember(ui.snapshot, ui.selectedProfile, window, now) { intakePeriod(ui.snapshot, ui.selectedProfile, window, now) }
    val current = remember(ui.snapshot, ui.selectedProfile) { HealthData.current(ui.snapshot, ui.selectedProfile, Category.TREATMENT).size }
    val tone = Category.INTAKE.tone()
    val listState = rememberLazyListState()
    var allDays by rememberDraft(window) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            SubHeader("Prises", onBack, subtitle = subtitleOf(ui, if (current == 0) null else "$current traitement${if (current > 1) "s" else ""} en cours"))
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item("period") { PeriodPicker(span, offset, window, onSpan = { span = it; offset = 0 }, onOffset = { offset = it.coerceAtLeast(0) }) }
                item("hero") {
                    val days = window.days.count { !it.isAfter(today) }
                    val noted = period.days.values.sumOf { it.first.size }
                    DetailHero(Category.INTAKE.icon, tone, "$days jour${if (days > 1) "s" else ""}",
                        value = if (period.planned > 0) "${period.taken}" else if (noted > 0) "$noted" else "Aucune prise",
                        unit = if (period.planned > 0) "sur ${period.planned} prévue${if (period.planned > 1) "s" else ""}" else if (noted > 0) "prise${if (noted > 1) "s" else ""} notée${if (noted > 1) "s" else ""}" else "") {
                        if (period.planned > 0 && period.extra > 0)
                            Text("et ${period.extra} prise${if (period.extra > 1) "s" else ""} en plus, à la demande", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (period.lines.isNotEmpty()) IntakeGrid(period.lines, window, today, span == Span.WEEK)
                    }
                }
                if (span == Span.WEEK && period.lines.isNotEmpty()) item("legend") {
                    // Four states: they wrap on a narrow screen (board SuiviPrises).
                    androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(DayMark.TAKEN to "Prise", DayMark.SKIPPED to "Non prise", DayMark.UNANSWERED to "Sans réponse", DayMark.NONE to "Rien de prévu").forEach { (mark, label) ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MarkDisc(mark, 22)
                                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item("journal-label") { SectionLabel("Journal") }
                item("journal") {
                    if (period.days.isEmpty()) CarnetCard {
                        Text("Aucune prise sur cette période.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    } else CarnetCard {
                        val shown = if (allDays) period.days.entries.toList() else period.days.entries.take(3)
                        shown.forEachIndexed { index, (day, content) ->
                            val (intakes, waiting) = content
                            if (index > 0) RowDivider()
                            val (taken, planned) = period.plannedByDay[day] ?: (0 to 0)
                            val count = if (waiting.isNotEmpty()) "${waiting.size} sans réponse"
                                else if (planned > 0 && taken < planned) "$taken prise${if (taken > 1) "s" else ""} sur $planned" else "${intakes.count { Journal.details(it)["intakeStatus"] != "not-done" }} prise${if (intakes.size > 1) "s" else ""}"
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(dayHead(day, today), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            intakes.forEach { e -> RowDivider(); IntakeRow(e) { onOpen(e.id) } }
                            // Rule 54: a dose « Sans réponse » is answered here, without time limit.
                            waiting.forEach { dose ->
                                RowDivider()
                                val time = Dates.time(dose.scheduled.toLocalTime())
                                ListRow(dose.treatment.title, supporting = "Sans réponse · rappel de $time", leading = { UnansweredDisc() })
                                DoseAnswers("${dose.treatment.title}, ${dayHead(day, today)} $time", ui.busy) { onAnswer(dose, it) }
                            }
                        }
                        if (period.days.size > shown.size) {
                            RowDivider()
                            TextButton(onClick = { allDays = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)) {
                                Text("Voir les jours précédents", modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
        // Rule 47: the page's own action floats bottom right, with its words.
        val visible = fabVisible(listState)
        ExtendedFloatingActionButton(onClick = { if (!ui.busy) onAdd() }, expanded = visible, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Noter une prise") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
}

/**
 * The grid of the intake page: the short days on top (today in bold), then per medication its name, its count on the right,
 * its dose, and one disc per day. Over a month or a year the discs would not fit: the counts stay alone.
 */
@Composable private fun IntakeGrid(lines: List<GridLine>, window: Window, today: LocalDate, discs: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (discs) Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            window.days.forEach { d ->
                Text(SuiviPeriods.shortDay(d, today), style = MaterialTheme.typography.labelSmall, fontWeight = if (d == today) FontWeight.Bold else null,
                    color = if (d == today) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        lines.forEachIndexed { index, line ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(line.name, style = MaterialTheme.typography.titleSmall)
                        if (line.dose.isNotBlank()) Text(line.dose, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(line.count, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                if (discs) Row(Modifier.fillMaxWidth()) {
                    line.marks.forEachIndexed { i, mark ->
                        val day = window.days[i]
                        Box(Modifier.weight(1f).semantics { contentDescription = "${line.name}, ${dayHead(day, today)} : ${markWord(mark)}" }, contentAlignment = Alignment.Center) {
                            MarkDisc(if (day.isAfter(today)) DayMark.NONE else mark, 26)
                        }
                    }
                }
            }
        }
    }
}

private fun markWord(mark: DayMark) = when (mark) { DayMark.TAKEN -> "prise"; DayMark.SKIPPED -> "non prise"; DayMark.UNANSWERED -> "sans réponse"; DayMark.PENDING -> "à confirmer"; DayMark.NONE -> "rien de prévu" }

/**
 * A disc of the grid: green with a check (taken), grey with a cross (not taken), white ringed in grey with a question mark
 * (« Sans réponse »), a green ring (to confirm), a small dot (nothing planned).
 */
@Composable private fun MarkDisc(mark: DayMark, sizeDp: Int) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
        when (mark) {
            DayMark.TAKEN -> Box(Modifier.fillMaxSize().clip(CircleShape).background(DoneGreen), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Check, null, Modifier.size((sizeDp * 0.62).dp), tint = Color.White) }
            DayMark.SKIPPED -> Box(Modifier.fillMaxSize().clip(CircleShape).background(SkippedGrey), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, null, Modifier.size((sizeDp * 0.62).dp), tint = Color.White) }
            DayMark.UNANSWERED -> UnansweredDisc(sizeDp.dp)
            DayMark.PENDING -> Canvas(Modifier.fillMaxSize()) { drawCircle(DoneGreen, size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) }
            DayMark.NONE -> Box(Modifier.size(6.dp).clip(CircleShape).background(scheme.outline))
        }
    }
}
