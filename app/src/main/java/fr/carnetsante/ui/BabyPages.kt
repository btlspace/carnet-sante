package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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

    /** « Tétée · 13 min », « Biberon · 120 mL ». */
    fun mealTitle(f: BabyLog.Feeding): String =
        if (f.breast) listOfNotNull("Tétée", f.breastMinutes.takeIf { it > 0 }?.let { "$it min" }).joinToString(" · ") else "Biberon · ${f.volumeMl ?: 0} mL"

    /** « Gauche 7 min, droit 6 min », « Sein gauche », « Lait infantile · lait 1er âge », « Lait maternel · reste 30 mL ». */
    fun mealLine(f: BabyLog.Feeding): String = if (f.breast) {
        when {
            (f.leftMinutes ?: 0) > 0 && (f.rightMinutes ?: 0) > 0 -> "Gauche ${f.leftMinutes} min, droit ${f.rightMinutes} min"
            else -> "Sein ${BabyLog.label(BabyLog.sides, f.side).lowercase().ifEmpty { f.usedSides.firstOrNull()?.let(BabyUi::sideLabel).orEmpty() }}"
        }
    } else {
        val what = if (f.kind == "bottle-breast-milk") "Lait maternel" else BabyLog.label(BabyLog.milks, f.milk ?: "formula")
        listOfNotNull(what, f.milkName.takeIf { it.isNotBlank() }?.lowercase(), f.leftoverMl?.takeIf { it > 0 }?.let { "reste $it mL" }).joinToString(" · ")
    }

    /** « Pipi et selles », « Pipi », « Selles », « Sèche ». */
    fun diaperTitle(d: BabyLog.Diaper): String = when (d.content) { "pee" -> "Pipi"; "stool" -> "Selles"; "both" -> "Pipi et selles"; else -> "Sèche" }

    /** « Jaune moutarde, molles », or for pee alone « Quantité : normale ». */
    fun diaperLine(d: BabyLog.Diaper): String = if (d.hasStool) {
        listOf(d.color?.let(BabyUi::colorLabel).orEmpty(), consistency(d.consistency)).filter { it.isNotEmpty() }.joinToString(", ")
    } else d.pee?.let { "Quantité : ${BabyLog.label(BabyLog.amounts, it).lowercase()}" }.orEmpty()

    private fun consistency(code: String?): String = when (code) {
        "liquid" -> "liquides"; "soft" -> "molles"; "seedy" -> "grumeleuses"; "pasty" -> "pâteuses"; "formed" -> "moulées"; "hard" -> "dures"; else -> ""
    }
}

/**
 * « Repas » or « Couches » (mockup boards Repas and Couches, rule 40): every meal or diaper of the profile, one card per day
 * with its counts, the time first on each row. The statistics of the boards come with the next part of the work. A row opens
 * the entry; « + » adds one.
 */
@Composable fun BabyListPage(category: Category, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit, onAllowNotifications: () -> Unit = {}) {
    val zone = ZoneId.systemDefault()
    val profileId = ui.selectedProfile
    val meals = category == Category.FEEDING
    val days = remember(ui.snapshot, profileId, category) { if (meals) BabyPagesData.mealDays(ui.snapshot, profileId, zone) else BabyPagesData.diaperDays(ui.snapshot, profileId, zone) }
    var adding by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    FullScreenDialog(if (meals) "Repas" else "Couches", onBack, back = true, scroll = false,
        actions = { IconButton(onClick = { adding = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Add, if (meals) "Noter un repas" else "Noter une couche") } }) {
        if (days.isEmpty()) {
            EmptyState(if (meals) "Aucun repas noté" else "Aucune couche notée",
                if (meals) "Les tétées et les biberons s'afficheront ici, jour par jour." else "Les couches s'afficheront ici, jour par jour.")
            return@FullScreenDialog
        }
        SectionLabel(if (meals) "Tous les repas" else "Toutes les couches")
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(days, key = { it.date.toString() }) { day ->
                CarnetCard {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(BabyPagesData.dayTitle(day.date), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(day.header, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    day.entries.forEach { e ->
                        RowDivider()
                        BabyEntryRow(e, zone) { detailId = e.id }
                    }
                }
            }
        }
    }
    if (adding) VaultBabyForm(null, category, profileId, ui, vm, onClose = { adding = false })
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry ->
        EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications)
    } }
    editing?.let { e -> VaultBabyForm(e, e.category, e.profileId, ui, vm, onClose = { editing = null }) }
}

/** A row of a baby list: the time, the badge, what it was and its details (a colour dot before a stool's colour). */
@Composable private fun BabyEntryRow(entry: Entry, zone: ZoneId, onClick: () -> Unit) {
    val feeding = BabyLog.feeding(entry)
    val diaper = BabyLog.diaper(entry)
    val at = (feeding?.start ?: diaper?.at)?.atZoneSameInstant(zone)?.toLocalTime()
    val title = feeding?.let(BabyPagesData::mealTitle) ?: diaper?.let(BabyPagesData::diaperTitle) ?: entry.title
    val line = feeding?.let(BabyPagesData::mealLine) ?: diaper?.let(BabyPagesData::diaperLine).orEmpty()
    val icon = when {
        feeding == null -> BabyGlyphs.Diaper
        feeding.breast -> BabyGlyphs.Drop
        else -> BabyGlyphs.Bottle
    }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(at?.let(Dates::time).orEmpty(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(48.dp))
        IconBadge(icon, entry.category.tone(), 36.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (line.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                diaper?.color?.takeIf { diaper.hasStool }?.let { c ->
                    Box(Modifier.size(10.dp).clip(CircleShape).background(BabyUi.swatch(c)))
                    Spacer(Modifier.width(6.dp))
                }
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}
