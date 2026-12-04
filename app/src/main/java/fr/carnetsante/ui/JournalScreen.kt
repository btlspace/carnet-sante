package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import java.time.YearMonth
import java.time.ZoneId

/** One mood note: its face, its level, then the time and the factors that were set. */
@Composable internal fun MoodRow(entry: Entry, onClick: () -> Unit) {
    val level = Journal.level(entry)
    val time = Dates.localDateTime(entry.date)?.toLocalTime()?.let(Dates::time).orEmpty()
    ListRow(JournalData.levelLabel(level), supporting = listOf(time, JournalData.factorsLine(entry)).filter { it.isNotBlank() }.joinToString(" · "), onClick = onClick,
        leading = { IconBadge(moodIcon(level ?: 3), Category.MOOD.tone()) })
}

/** Every mood note, grouped by day, most recent first. */
@Composable internal fun MoodHistory(moods: List<Entry>, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    val days = remember(moods) { moods.groupBy { Periods.localDay(it.date, zone) } }
    // Two lazy items per day, its label and its card: the date scrubber (rule 26) marks each month's first label.
    val marks = remember(days) { DateRail.marks(days.keys.mapIndexed { i, day -> 2 * i to day?.let(YearMonth::from) }) }
    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        SubHeader("Humeur", onBack, subtitle = if (moods.isEmpty()) null else "${moods.size} note${if (moods.size > 1) "s" else ""}")
        if (moods.isEmpty()) EmptyState("Aucune note pour l'instant", "Choisissez un visage sur l'Accueil pour noter votre humeur du jour.", Icons.Outlined.Mood)
        else Box(Modifier.fillMaxSize()) { LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            days.forEach { (day, notes) ->
                val key = day?.toString() ?: notes.first().date
                item("label-$key") { SectionLabel(Dates.display(day?.toString() ?: notes.first().date, short = true)) }
                item("day-$key") {
                    CarnetCard { notes.forEachIndexed { index, e -> if (index > 0) RowDivider(); MoodRow(e) { onOpen(e.id) } } }
                }
            }
        }
            DateScrubber(listState, marks)
        }
    }
}
