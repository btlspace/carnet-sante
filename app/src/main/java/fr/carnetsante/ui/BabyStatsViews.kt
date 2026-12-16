package fr.carnetsante.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The figures of the statistics of « Repas » and « Couches » (mockup boards Repas and Couches, rule 40): plain facts of the
 * period chosen, never a norm nor a comparison. Words and numbers are built here, apart from the drawing, to be tested.
 */
internal object BabyStatsText {
    private val shortDay = DateTimeFormatter.ofPattern("EEE d", Locale.FRENCH)
    private val shortDayMonth = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
    private val month = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)

    /** « 7,6 », « 7 »: one decimal, none for a whole number. */
    fun number(x: Double): String = if (Math.abs(x - Math.rint(x)) < 0.05) Math.round(x).toString() else String.format(Locale.FRENCH, "%.1f", x)

    /** « 1 h 37 », « 45 min », « 3 h ». */
    fun duration(minutes: Long): String = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${(minutes % 60).toString().padStart(2, '0')}"
    }

    /** « lun. 7 »: a row of the grid, a day of the chart. */
    fun shortDay(date: LocalDate): String = date.format(shortDay)

    /** « Mardi 15 décembre », « Du lun. 7 au dim. 13 déc. », « Décembre 2026 ». */
    fun periodTitle(period: StatsPeriod, anchor: LocalDate): String {
        val first = period.first(anchor); val last = period.last(anchor)
        return when (period) {
            StatsPeriod.DAY -> BabyPagesData.dayTitle(anchor)
            StatsPeriod.WEEK -> "Du ${first.format(if (first.month == last.month) shortDay else shortDayMonth)} au ${last.format(shortDayMonth)}"
            StatsPeriod.MONTH -> anchor.format(month).replaceFirstChar { it.titlecase(Locale.FRENCH) }
        }
    }

    /** The heading of the facts: totals of the day, or averages per day of the days that have a meal (or a diaper). */
    fun factsTitle(period: StatsPeriod): String = if (period == StatsPeriod.DAY) "Dans la journée" else "En moyenne par jour"
    /** « dans la journée », « dans la semaine », « dans le mois ». */
    fun inPeriod(period: StatsPeriod): String = when (period) { StatsPeriod.DAY -> "dans la journée"; StatsPeriod.WEEK -> "dans la semaine"; StatsPeriod.MONTH -> "dans le mois" }
    fun gridTitle(period: StatsPeriod): String = when (period) { StatsPeriod.DAY -> "La journée, heure par heure"; StatsPeriod.WEEK -> "La semaine, heure par heure"; StatsPeriod.MONTH -> "Le mois, heure par heure" }

    private fun plural(n: Double, one: String, many: String) = "${number(n)} ${if (n >= 1.95 || n == 0.0) many else one}"

    /** A fact row: label, supporting line, value and its unit. */
    data class Fact(val label: String, val supporting: String, val value: String, val unit: String = "")

    fun mealFacts(sum: FeedingSummary, volumes: List<Pair<String, Int>>, gap: FeedingGap?, period: StatsPeriod, zone: ZoneId): List<Fact> = buildList {
        add(Fact("Repas", listOfNotNull(sum.breastPerDay.takeIf { it > 0 }?.let { plural(it, "tétée", "tétées") },
            sum.bottlesPerDay.takeIf { it > 0 }?.let { plural(it, "biberon", "biberons") }).joinToString(", "), number(sum.perDay)))
        if (sum.volumePerDay > 0) add(Fact("Bu au biberon", volumes.joinToString(", ") { (milk, ml) -> "${milkWord(milk)} ${Math.round(ml.toDouble() / sum.days)} mL" },
            Math.round(sum.volumePerDay).toString(), "mL"))
        if (sum.breastMinutesPerDay > 0) add(Fact("Temps au sein", sum.leftShare?.let { l ->
            val left = Math.round(l * 100); "$left % à gauche, ${100 - left} % à droite" }.orEmpty(), duration(Math.round(sum.breastMinutesPerDay))))
        sum.meanIntervalMinutes?.let { mean ->
            val longest = gap?.let { g ->
                val from = g.from.atZoneSameInstant(zone)
                if (period == StatsPeriod.DAY) "au plus ${duration(g.minutes)}, de ${Dates.time(from.toLocalTime())} à ${Dates.time(g.to.atZoneSameInstant(zone).toLocalTime())}"
                else "au plus ${duration(g.minutes)}, ${from.toLocalDate().format(shortDay)}"
            }.orEmpty()
            add(Fact("Entre deux repas", longest, duration(mean)))
        }
    }

    fun diaperFacts(sum: DiaperSummary, period: StatsPeriod): List<Fact> = listOf(
        Fact("Couches", "toutes confondues", number(sum.perDay)),
        Fact("Avec pipi", "seul ou avec des selles", number(sum.peePerDay)),
        Fact("Avec selles", "${sum.stools} ${inPeriod(period)}", number(sum.stoolPerDay)),
    )

    /** « maternel », « infantile », « eau », « autre »: the milk in a line of volumes. */
    fun milkWord(code: String): String = when (code) { "breast-milk" -> "maternel"; "formula" -> "infantile"; "water" -> "eau"; else -> "autre" }

    /** « 15 selles, 15 couleurs notées ». */
    fun colorsLine(stools: Int, noted: Int): String = "$stools selle${if (stools > 1) "s" else ""}, $noted couleur${if (noted > 1) "s" else ""} notée${if (noted > 1) "s" else ""}"

    /** « Beige · sam. 12 déc. à 09:10 »: the last pale stool of the period. */
    fun paleLine(d: BabyLog.Diaper, zone: ZoneId): String {
        val at = d.at.atZoneSameInstant(zone)
        return "${BabyUi.colorLabel(d.color.orEmpty())} · ${at.toLocalDate().format(shortDayMonth)} à ${Dates.time(at.toLocalTime())}"
    }
}

/** Jour, Semaine, Mois, then the period with its arrows: the next one is offered only up to the one holding [today]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PeriodBar(period: StatsPeriod, anchor: LocalDate, today: LocalDate, onPeriod: (StatsPeriod) -> Unit, onAnchor: (LocalDate) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            StatsPeriod.entries.forEachIndexed { index, p ->
                SegmentedButton(selected = p == period, onClick = { onPeriod(p) }, shape = SegmentedButtonDefaults.itemShape(index, StatsPeriod.entries.size)) { Text(p.label) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onAnchor(period.shift(anchor, -1)) }) { Icon(Icons.Outlined.ChevronLeft, "Période précédente") }
            Text(BabyStatsText.periodTitle(period, anchor), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            val next = period.shift(anchor, 1)
            IconButton(onClick = { onAnchor(if (next.isAfter(today)) today else next) }, enabled = !period.first(next).isAfter(today)) {
                Icon(Icons.Outlined.ChevronRight, "Période suivante")
            }
        }
    }
}

/** « En moyenne par jour » (or « Dans la journée »): one row per fact, its value on the right. */
@Composable internal fun FactsCard(title: String, facts: List<BabyStatsText.Fact>) {
    CarnetCard {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp))
        facts.forEachIndexed { i, f ->
            if (i > 0) RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(f.label, style = MaterialTheme.typography.titleMedium)
                    if (f.supporting.isNotEmpty()) Text(f.supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(f.value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (f.unit.isNotEmpty()) Text(" ${f.unit}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 2.dp))
                }
            }
        }
    }
}

/** One row of the « heure par heure » grid: the day, its marks over 24 hours, its totals on the right. */
internal data class GridRow(val date: LocalDate, val marks: List<DayMark>, val totals: List<String>, val description: String)
/** A part of the longest gap on one row: from and to, in minutes of that day. */
internal data class GridBand(val date: LocalDate, val from: Int, val to: Int, val label: String?)

/** The longest gap cut at midnight into one band per day; its length is written on its longest part. */
internal fun gapBands(gap: FeedingGap?, zone: ZoneId): List<GridBand> {
    gap ?: return emptyList()
    val from = gap.from.atZoneSameInstant(zone); val to = gap.to.atZoneSameInstant(zone)
    val parts = generateSequence(from.toLocalDate()) { it.plusDays(1) }.takeWhile { !it.isAfter(to.toLocalDate()) }.map { d ->
        val start = if (d == from.toLocalDate()) from.hour * 60 + from.minute else 0
        val end = if (d == to.toLocalDate()) to.hour * 60 + to.minute else 24 * 60
        GridBand(d, start, end, null)
    }.filter { it.to > it.from }.toList()
    val longest = parts.maxByOrNull { it.to - it.from } ?: return emptyList()
    return parts.map { if (it === longest) it.copy(label = BabyStatsText.duration(gap.minutes)) else it }
}

/**
 * « La semaine, heure par heure » (rule 40): a row per day from 0 h to 24 h, a mark per meal (a bar for a breastfeeding, a ring
 * for a bottle) or per diaper (a ring for pee alone, a disc with stools), the longest gap as a light band, the totals at the
 * right under [headers]. Each row reads as a sentence for TalkBack.
 */
@Composable internal fun HourGrid(title: String, legend: List<Pair<String, String>>, headers: List<String>, rows: List<GridRow>, bands: List<GridBand>, ink: Color, bandLegend: String? = null) {
    val scheme = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.labelSmall
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clearAndSetSemantics {}) {
                legend.forEach { (kind, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) { Mark(kind, ink, Modifier.size(12.dp)); Spacer(Modifier.width(5.dp)); Text(label, style = small) }
                }
                bandLegend?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(width = 18.dp, height = 10.dp).clip(RoundedCornerShape(3.dp)).background(scheme.surfaceContainerHigh)); Spacer(Modifier.width(5.dp)); Text(it, style = small)
                    }
                }
            }
            Row(Modifier.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(56.dp))
                BoxWithConstraints(Modifier.weight(1f)) {
                    listOf(0, 6, 12, 18).forEach { h -> Text("$h h", style = small, color = scheme.onSurfaceVariant, modifier = Modifier.offset(x = maxWidth * (h / 24f))) }
                }
                headers.forEach { Text(it, style = small, color = scheme.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.width(44.dp)) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gridWidth = maxWidth - 56.dp - 44.dp * headers.size
                val labelStyle = small.copy(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                val measurer = rememberTextMeasurer()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { row ->
                        val lanes = markLanes(row.marks, gridWidth.value)
                        val laneCount = (lanes.maxOrNull() ?: 0) + 1
                        val rowHeight = (DAY_LINE_DP + (laneCount - 1) * LANE_PITCH_DP).dp
                        Row(Modifier.fillMaxWidth().height(rowHeight).semantics(mergeDescendants = true) { contentDescription = row.description }, verticalAlignment = Alignment.Top) {
                            // The day and its totals stay on the day line, the first one; extra lanes of marks go below it.
                            Box(Modifier.width(56.dp).height(DAY_LINE_DP.dp).clearAndSetSemantics {}, contentAlignment = Alignment.CenterStart) {
                                Text(BabyStatsText.shortDay(row.date), style = small)
                            }
                            val rowBands = bands.filter { it.date == row.date }
                            Canvas(Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics {}) {
                                val h = size.height
                                val line = DAY_LINE_DP.dp.toPx()
                                val base = line / 2
                                rowBands.forEach { b ->
                                    drawRoundRect(scheme.surfaceContainerHigh, Offset(size.width * b.from / 1440f, 2.dp.toPx()), Size(size.width * (b.to - b.from) / 1440f, line - 4.dp.toPx()), CornerRadius(4.dp.toPx()))
                                }
                                listOf(6, 12, 18).forEach { hr -> drawLine(scheme.outlineVariant, Offset(size.width * hr / 24f, 0f), Offset(size.width * hr / 24f, h), 1f) }
                                // The gap's length, centred in its band like the mockup, only when it fits between the two marks that bound it.
                                rowBands.firstOrNull { it.label != null }?.let { b ->
                                    val text = measurer.measure(b.label!!, labelStyle)
                                    val left = size.width * b.from / 1440f; val right = size.width * b.to / 1440f
                                    val clearance = (MARK_HALF_WIDTH_DP + 3f).dp.toPx()
                                    if (text.size.width + 2 * clearance <= right - left) {
                                        drawText(text, topLeft = Offset((left + right - text.size.width) / 2, base - text.size.height / 2))
                                    }
                                }
                                // Marks too close to sit side by side go on lanes below the day line (rule 40), a thin line tying
                                // each stack from its first mark down to its last, so that they do not read as the next day.
                                val pitch = LANE_PITCH_DP.dp.toPx()
                                val x = { m: DayMark -> size.width * m.minute / 1440f }
                                row.marks.indices.sortedBy { row.marks[it].minute }.fold(mutableListOf<MutableList<Int>>()) { stacks, i ->
                                    if (lanes[i] == 0 || stacks.isEmpty()) stacks += mutableListOf(i) else stacks.last() += i
                                    stacks
                                }.filter { it.size > 1 }.forEach { stack ->
                                    val top = x(row.marks[stack.first()])
                                    drawLine(scheme.outlineVariant, Offset(top, base), Offset(top, base + stack.maxOf { lanes[it] } * pitch), 1.5.dp.toPx())
                                }
                                row.marks.forEachIndexed { i, m -> drawMark(m.kind, Offset(x(m), base + lanes[i] * pitch), ink, scheme.outline) }
                            }
                            row.totals.forEach {
                                Box(Modifier.width(44.dp).height(DAY_LINE_DP.dp).clearAndSetSemantics {}, contentAlignment = Alignment.CenterEnd) {
                                    Text(it, style = small, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Height of the day line, where the day, its totals, the gap band and the first lane of marks sit, in dp. */
private const val DAY_LINE_DP = 26f
/** Distance between two stacked lanes of marks: the 14 dp breastfeeding bar plus 2 dp of air, as between marks side by side. */
private const val LANE_PITCH_DP = 16f
/** Half the width of the widest mark (a ring: radius 4.5 dp plus its 2 dp stroke), in dp. */
private const val MARK_HALF_WIDTH_DP = 5.5f

/**
 * The lane of each of [marks] on a grid row [widthDp] wide: 0 for all of them when they stand apart, and a higher lane for a
 * mark that would touch one already placed (with 2 dp of air), so that two meals a few minutes apart stay two visible marks.
 */
internal fun markLanes(marks: List<DayMark>, widthDp: Float): List<Int> {
    fun half(kind: String) = if (kind == "breast") 1.5f else MARK_HALF_WIDTH_DP
    val laneEnds = mutableListOf<Float>()
    val lanes = IntArray(marks.size)
    marks.indices.sortedBy { marks[it].minute }.forEach { i ->
        val x = widthDp * marks[i].minute / 1440f
        val left = x - half(marks[i].kind); val right = x + half(marks[i].kind)
        val lane = laneEnds.indexOfFirst { it + 2f <= left }.takeIf { it >= 0 } ?: laneEnds.size.also { laneEnds += 0f }
        laneEnds[lane] = right
        lanes[i] = lane
    }
    return lanes.toList()
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMark(kind: String, at: Offset, ink: Color, muted: Color) {
    val r = 4.5.dp.toPx()
    when (kind) {
        "breast" -> drawRoundRect(ink, Offset(at.x - 1.5.dp.toPx(), at.y - 7.dp.toPx()), Size(3.dp.toPx(), 14.dp.toPx()), CornerRadius(1.5.dp.toPx()))
        "stool" -> drawCircle(ink, r, at)
        "dry" -> drawCircle(muted, r, at, style = Stroke(1.dp.toPx()))
        else -> drawCircle(ink, r, at, style = Stroke(2.dp.toPx()))
    }
}

@Composable private fun Mark(kind: String, ink: Color, modifier: Modifier) {
    val muted = MaterialTheme.colorScheme.outline
    Canvas(modifier) { drawMark(kind, center, ink, muted) }
}

/** « Volume bu au biberon »: one bar per day of the period, its millilitres on top when there is room. */
@Composable internal fun VolumeBars(days: List<FeedingDay>, ink: Color) {
    val scheme = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.labelSmall
    val max = days.maxOfOrNull { it.volumeMl }?.takeIf { it > 0 } ?: return
    val roomy = days.size <= 7
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Volume bu au biberon", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("mL par jour, tous laits confondus", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(if (roomy) 10.dp else 2.dp), verticalAlignment = Alignment.Bottom) {
                days.forEach { d ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "${BabyPagesData.dayTitle(d.date)} : ${d.volumeMl} mL" },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        if (roomy && d.volumeMl > 0) Text(d.volumeMl.toString(), style = small, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height((100f * d.volumeMl / max).dp).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(ink))
                    }
                }
            }
            HorizontalDivider(color = scheme.outlineVariant)
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(if (roomy) 10.dp else 2.dp)) {
                days.forEach { d ->
                    val label = if (roomy) d.date.format(DateTimeFormatter.ofPattern("EEE", Locale.FRENCH)) else d.date.dayOfMonth.takeIf { it == 1 || it % 5 == 0 }?.toString().orEmpty()
                    Text(label, style = small, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * « Couleur des selles »: a bar shared by the colours noted (their count written in each part), the names under it, then the
 * pale stools of the period with the last one ([onPale] opens it).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun StoolColorsCard(stools: Int, colors: List<Pair<String, Int>>, pale: List<Pair<Entry, BabyLog.Diaper>>, zone: ZoneId, onPale: (Entry) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val noted = colors.sumOf { it.second }
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Couleur des selles", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(BabyStatsText.colorsLine(stools, noted), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            if (noted > 0) {
                Row(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(6.dp)).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    colors.forEach { (c, n) ->
                        Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(BabyUi.swatch(c)), contentAlignment = Alignment.Center) {
                            Text(n.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = BabyUi.swatchInk(c), maxLines = 1, softWrap = false)
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { (c, n) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "${BabyUi.colorLabel(c)} : $n" }) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(BabyUi.swatch(c)))
                            Spacer(Modifier.width(6.dp))
                            Text(BabyUi.colorLabel(c), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        pale.lastOrNull()?.let { (entry, d) ->
            RowDivider()
            val n = pale.size
            ListRow("$n couche${if (n > 1) "s" else ""} aux selles décolorées", supporting = BabyStatsText.paleLine(d, zone), onClick = { onPale(entry) })
        }
    }
}
