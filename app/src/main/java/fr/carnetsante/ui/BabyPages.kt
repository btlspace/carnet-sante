package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One day of a baby list: its date, its header (« 8 repas · 330 mL ») and its rows, most recent first. */
internal data class BabyDay(val date: LocalDate, val header: String, val entries: List<Entry>)

internal object BabyPagesData {
    private val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
    fun dayTitle(date: LocalDate): String = date.format(dayFormat).replaceFirstChar { it.titlecase(Locale.FRENCH) }

    /** The meals of a profile by day, most recent first: « 8 repas · 330 mL » (the volume of the bottles, when there were some). */
    fun mealDays(snapshot: Snapshot, profileId: String, zone: ZoneId): List<BabyDay> =
        BabyLog.feedings(snapshot, profileId).groupBy { it.second.start.atZoneSameInstant(zone).toLocalDate() }.toSortedMap(compareByDescending { it }).map { (day, list) ->
            val volume = list.sumOf { it.second.volumeMl ?: 0 }
            BabyDay(day, listOfNotNull("${list.size} repas", volume.takeIf { it > 0 }?.let { "$it mL" }).joinToString(" · "), list.map { it.first }.asReversed())
        }

    /** The diapers by day: « 7 couches · 3 avec selles ». */
    fun diaperDays(snapshot: Snapshot, profileId: String, zone: ZoneId): List<BabyDay> =
        BabyLog.diapers(snapshot, profileId).groupBy { it.second.at.atZoneSameInstant(zone).toLocalDate() }.toSortedMap(compareByDescending { it }).map { (day, list) ->
            val stools = list.count { it.second.hasStool }
            val n = list.size
            BabyDay(day, listOfNotNull("$n couche${if (n > 1) "s" else ""}", stools.takeIf { it > 0 }?.let { "$it avec selles" }).joinToString(" · "), list.map { it.first }.asReversed())
        }

    /** What the statistics of a page show for a period (see [BabyListPage]); [facts] is empty when the period holds nothing. */
    data class Stats(
        val facts: List<BabyStatsText.Fact>, val rows: List<GridRow>, val bands: List<GridBand>, val volumes: List<FeedingDay>,
        val stools: Int, val colors: List<Pair<String, Int>>, val pale: List<Pair<Entry, BabyLog.Diaper>>,
    )

    /** The statistics of [period] around [anchor]; the grid stops at [today]. */
    fun stats(snapshot: Snapshot, profileId: String, meals: Boolean, period: StatsPeriod, anchor: LocalDate, today: LocalDate, zone: ZoneId): Stats {
        val from = period.first(anchor); val to = period.last(anchor)
        val shown = minOf(to, maxOf(today, from))
        if (meals) {
            val feedings = BabyLog.feedings(snapshot, profileId).map { it.second }
            val sum = BabyStats.feedingSummary(feedings, from, to, zone) ?: return Stats(emptyList(), emptyList(), emptyList(), emptyList(), 0, emptyList(), emptyList())
            val gap = BabyStats.longestGap(feedings, from, to, zone)
            val perDay = BabyStats.feedingDays(feedings, from, shown, zone)
            val rows = perDay.map { d ->
                GridRow(d.date, BabyStats.mealMarks(feedings, d.date, zone), listOf(d.count.toString(), if (d.volumeMl > 0) d.volumeMl.toString() else "–"),
                    "${dayTitle(d.date)} : ${d.count} repas" + (if (d.volumeMl > 0) ", ${d.volumeMl} mL au biberon" else ""))
            }
            return Stats(BabyStatsText.mealFacts(sum, BabyStats.volumes(feedings, from, to, zone), gap, period, zone), rows, gapBands(gap, zone), perDay, 0, emptyList(), emptyList())
        }
        val all = BabyLog.diapers(snapshot, profileId)
        val diapers = all.map { it.second }
        val sum = BabyStats.diaperSummary(diapers, from, to, zone) ?: return Stats(emptyList(), emptyList(), emptyList(), emptyList(), 0, emptyList(), emptyList())
        val rows = BabyStats.diaperDays(diapers, from, shown, zone).map { d ->
            GridRow(d.date, BabyStats.diaperMarks(diapers, d.date, zone), listOf(d.count.toString(), d.withStool.toString()),
                "${dayTitle(d.date)} : ${d.count} couche${if (d.count > 1) "s" else ""}, ${d.withStool} avec selles")
        }
        val pale = all.filter { (_, d) -> d.pale && d.at.atZoneSameInstant(zone).toLocalDate().let { !it.isBefore(from) && !it.isAfter(to) } }
        return Stats(BabyStatsText.diaperFacts(sum, period), rows, emptyList(), emptyList(), sum.stools, sum.colors, pale)
    }

    /** « Tétée · 13 min », « Biberon · 120 mL ». */
    fun mealTitle(f: BabyLog.Feeding): String =
        if (f.breast) listOfNotNull("Tétée", f.breastMinutes.takeIf { it > 0 }?.let { "$it min" }).joinToString(" · ") else "Biberon · ${f.volumeMl ?: 0} mL"

    /**
     * « Gauche 7 min, droit 6 min », « Sein gauche », « Lait infantile · lait 1er âge », « Lait maternel · reste 30 mL »; a bottle
     * noted with its end ends with its length, « Lait infantile · lait 1er âge · 9 min » (board Repas, rule 40).
     */
    fun mealLine(f: BabyLog.Feeding): String = if (f.breast) {
        when {
            (f.leftMinutes ?: 0) > 0 && (f.rightMinutes ?: 0) > 0 -> "Gauche ${f.leftMinutes} min, droit ${f.rightMinutes} min"
            else -> "Sein ${BabyLog.label(BabyLog.sides, f.side).lowercase().ifEmpty { f.usedSides.firstOrNull()?.let(BabyUi::sideLabel).orEmpty() }}"
        }
    } else {
        val what = if (f.kind == "bottle-breast-milk") "Lait maternel" else BabyLog.label(BabyLog.milks, f.milk ?: "formula")
        listOfNotNull(what, f.milkName.takeIf { it.isNotBlank() }?.lowercase(), f.leftoverMl?.takeIf { it > 0 }?.let { "reste $it mL" }, f.bottleMinutes?.takeIf { it > 0 }?.let { "$it min" }).joinToString(" · ")
    }

    /** « Pipi et selles », « Pipi », « Selles », « Sèche ». */
    fun diaperTitle(d: BabyLog.Diaper): String = when (d.content) { "pee" -> "Pipi"; "stool" -> "Selles"; "both" -> "Pipi et selles"; else -> "Sèche" }

    /**
     * The detail lines of a diaper's row, all that its form noted (board Couches, rule 59): the stool's colour, consistency and amount
     * (« Jaune moutarde, molles, beaucoup »), then the pee: « Pipi : un peu » beside stool, « Quantité : normale » alone. Empty lines are left out.
     */
    fun diaperLines(d: BabyLog.Diaper): List<String> {
        val stool = if (d.hasStool) listOf(d.color?.let(BabyUi::colorLabel).orEmpty(), BabyLog.consistencyAdjective(d.consistency), BabyLog.stoolAmountWords(d.stoolAmount))
            .filter { it.isNotEmpty() }.joinToString(", ").replaceFirstChar { it.uppercase() } else ""
        val amount = if (d.hasPee) BabyLog.label(BabyLog.amounts, d.pee).lowercase() else ""
        val pee = if (amount.isEmpty()) "" else if (d.hasStool) "Pipi : $amount" else "Quantité : $amount"
        return listOf(stool, pee).filter { it.isNotEmpty() }
    }

    /** The first line of a note, for a row: one line, cut by the row itself. */
    fun noteLine(notes: String): String = notes.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
}

/**
 * « Repas » or « Couches » (mockup boards Repas and Couches, rule 40): Jour, Semaine or Mois and the period's arrows; the facts of
 * the period (totals for a day, averages per day otherwise); « heure par heure », one row per day with its totals; for meals the
 * volume drunk per day, for diapers the stool colours; then every meal or diaper of the period, one card per day, the time first
 * on each row. A row opens the entry; « + » adds one.
 */
@Composable fun BabyListPage(category: Category, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit, onAllowNotifications: () -> Unit = {}) {
    val zone = ZoneId.systemDefault()
    val profileId = ui.selectedProfile
    val meals = category == Category.FEEDING
    val today = LocalDate.now()
    var period by rememberSaveable { mutableStateOf(StatsPeriod.WEEK) }
    var anchor by rememberSaveable { mutableStateOf(today) }
    val first = period.first(anchor); val last = period.last(anchor)
    val allDays = remember(ui.snapshot, profileId, category) { if (meals) BabyPagesData.mealDays(ui.snapshot, profileId, zone) else BabyPagesData.diaperDays(ui.snapshot, profileId, zone) }
    val days = remember(allDays, first, last) { allDays.filter { !it.date.isBefore(first) && !it.date.isAfter(last) } }
    val stats = remember(ui.snapshot, profileId, category, period, anchor) { BabyPagesData.stats(ui.snapshot, profileId, meals, period, anchor, today, zone) }
    var adding by rememberDraft { mutableStateOf(false) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    // Rule 14: no « + » in the bar; the list's « Ajouter » button opens the form directly.
    val listState = rememberLazyListState()
    FullScreenDialog(if (meals) "Repas" else "Couches", onBack, back = true, scroll = false) { Box(Modifier.fillMaxWidth().weight(1f)) {
        if (allDays.isEmpty()) {
            EmptyState(if (meals) "Aucun repas noté" else "Aucune couche notée",
                if (meals) "Les tétées et les biberons s'afficheront ici, jour par jour." else "Les couches s'afficheront ici, jour par jour.")
        } else {
        val ink = category.tone().content
        LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
            item("period") { PeriodBar(period, anchor, today, onPeriod = { period = it }, onAnchor = { anchor = it }) }
            if (stats.facts.isEmpty()) item("none") {
                Text(if (meals) "Aucun repas noté sur cette période." else "Aucune couche notée sur cette période.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
            } else {
                item("facts") { FactsCard(BabyStatsText.factsTitle(period), stats.facts) }
                item("grid") {
                    if (meals) HourGrid(BabyStatsText.gridTitle(period), listOf("breast" to "Tétée", "bottle" to "Biberon"), listOf("repas", "mL"), stats.rows, stats.bands, ink,
                        bandLegend = if (stats.bands.isNotEmpty()) "Plus long intervalle" else null)
                    else HourGrid(BabyStatsText.gridTitle(period), listOf("pee" to "Pipi seul", "stool" to "Avec selles"), listOf("couches", "selles"), stats.rows, emptyList(), ink)
                }
                if (meals && period != StatsPeriod.DAY && stats.volumes.any { it.volumeMl > 0 }) item("volumes") { VolumeBars(stats.volumes, ink) }
                if (!meals && stats.stools > 0) item("colors") { StoolColorsCard(stats.stools, stats.colors, stats.pale, zone) { detailId = it.id } }
            }
            if (days.isNotEmpty()) item("all") { SectionLabel(if (meals) "Tous les repas" else "Toutes les couches") }
            items(days, key = { it.date.toString() }) { day ->
                CarnetCard {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(BabyPagesData.dayTitle(day.date), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(day.header, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    day.entries.forEach { e ->
                        RowDivider()
                        BabyEntryRow(e, zone, onPhoto = e.attachmentIds.firstOrNull()?.let { id -> { vm.viewDocument(id, e.profileId) } }) { detailId = e.id }
                    }
                }
            }
        }
        }
        HidingAddFab({ adding = true }, fabVisible(listState), Modifier.align(Alignment.BottomEnd), enabled = !ui.busy)
    } }
    if (adding) VaultBabyForm(null, category, profileId, ui, vm, onClose = { adding = false })
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry ->
        EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications)
    } }
    editing?.let { e -> VaultBabyForm(e, e.category, e.profileId, ui, vm, onClose = { editing = null }) }
}

/**
 * A row of a baby list: the time, the badge, what it was and its details. A diaper's badge is its content disc and its lines say
 * all that was noted (board Couches, rule 59): the stool with a dot of its colour, the pee, then the start of the note. A diaper
 * with photos has a picture button at the end that opens the first one ([onPhoto]).
 */
@Composable private fun BabyEntryRow(entry: Entry, zone: ZoneId, onPhoto: (() -> Unit)? = null, onClick: () -> Unit) {
    val feeding = BabyLog.feeding(entry)
    val diaper = BabyLog.diaper(entry)
    val at = (feeding?.start ?: diaper?.at)?.atZoneSameInstant(zone)?.toLocalTime()
    val title = feeding?.let(BabyPagesData::mealTitle) ?: diaper?.let(BabyPagesData::diaperTitle) ?: entry.title
    val lines = feeding?.let { listOf(BabyPagesData.mealLine(it)).filter(String::isNotEmpty) } ?: diaper?.let(BabyPagesData::diaperLines).orEmpty()
    val note = if (diaper != null) BabyPagesData.noteLine(entry.notes) else ""
    val subtle = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(at?.let(Dates::time).orEmpty(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(48.dp))
        if (diaper != null) DiaperDisc(diaper.content, 36.dp)
        else IconBadge(when { feeding == null -> BabyGlyphs.Diaper; feeding.breast -> BabyGlyphs.Drop; else -> BabyGlyphs.Bottle }, entry.category.tone(), 36.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            lines.forEachIndexed { i, line ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The colour's dot goes before the stool's line, the first one.
                    if (i == 0) diaper?.color?.takeIf { diaper.hasStool }?.let { c ->
                        Box(Modifier.size(10.dp).clip(CircleShape).background(BabyUi.swatch(c)))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(line, style = MaterialTheme.typography.bodySmall, color = subtle, maxLines = 2)
                }
            }
            if (note.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Edit, "Note", Modifier.size(14.dp), tint = subtle)
                Spacer(Modifier.width(6.dp))
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        onPhoto?.let { open ->
            val n = entry.attachmentIds.size
            FilledTonalIconButton(onClick = open, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Image, if (n > 1) "Voir la première des $n photos" else "Voir la photo")
            }
        }
    }
}
