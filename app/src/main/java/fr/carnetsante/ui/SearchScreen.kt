package fr.carnetsante.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*

/** Searches the medical records of the shown profile. The field is the shell's top bar; category chips and results below it. */
@Composable internal fun RecordSearch(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberDraft { mutableStateOf<Category?>(null) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    // B20: each record's text is normalised once per change of the carnet, then each letter typed only compares words.
    val index = remember(ui.snapshot.entries, ui.selectedProfile) { SearchIndex(ui.snapshot, ui.selectedProfile) { HealthData.isRecord(it) } }
    val results = remember(index, category, query) { index.find(category, query) }
    val linkCounts = remember(ui.snapshot.links) { ui.snapshot.links.groupingBy { it.entryId }.eachCount() }
    val now = rememberNow()
    val today = now.toLocalDate()
    val available = remember(ui.snapshot.entries, ui.selectedProfile) { HealthData.recordCategories.filter { c -> ui.snapshot.entries.any { it.profileId == ui.selectedProfile && it.active && it.category == c } } }
    Column(Modifier.fillMaxSize()) {
        SearchHeader(query, { query = it }, onBack)
        if (available.size > 1) SlidingRow(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            available.forEach { c -> FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c.label) }, leadingIcon = { Icon(c.icon, null, Modifier.size(18.dp)) }) }
        }
        if (results.isEmpty()) EmptyState("Aucun résultat", if (query.isBlank()) "Le carnet de ce profil est vide." else "Essayez un autre mot.", Icons.Outlined.SearchOff)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Rule 49: the appointments still to come are found too, but in their own group on top, soonest first.
            val (upcoming, past) = Appointments.splitUpcoming(results, today, now.zone, now.toLocalTime())
            if (upcoming.isNotEmpty()) item("upcoming") { UpcomingGroup(upcoming, today) { detailId = it.id } }
            items(past, key = { it.id }) { e -> EntryCard(e, linkCounts[e.id] ?: 0) { detailId = e.id } }
        }
    }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editing = entry; detailId = null }, onAllowNotifications = onAllowNotifications) } }
    editing?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editing = null }, onAllowNotifications = onAllowNotifications) }
}
