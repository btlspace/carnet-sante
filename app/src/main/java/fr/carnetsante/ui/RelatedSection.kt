package fr.carnetsante.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*

/**
 * « Éléments liés · N » in a record's details (mockup « Consultation »): one row per linked record, with its category, its
 * title, then « Même jour » or its date and what sets it apart; a tap opens it ([onOpen]) and a long press offers « Retirer
 * le lien » ([onUnlink]). Then « Ajouter une ordonnance, un examen… », a sheet of the record categories ([onAddNew]), and
 * « Lier à un élément existant » ([onLinkExisting]). [enabled] is false while another operation runs: nothing changes then.
 * [addable] false (an entry that is not a Carnet record, such as an imported measure linked to a consultation) shows only
 * the rows: its links can be opened and removed, none added from it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RelatedSection(
    entry: Entry, related: List<Entry>, onOpen: (Entry) -> Unit, onUnlink: (Entry) -> Unit, onAddNew: (Category) -> Unit,
    onLinkExisting: () -> Unit, enabled: Boolean = true, addable: Boolean = true,
) {
    var choosing by remember { mutableStateOf(false) }
    Section(if (related.isEmpty()) "Éléments liés" else "Éléments liés · ${related.size}") {
        LimitedRows(related, "éléments liés", shown = 4) { other ->
            RelatedRow(other, HealthData.sameDay(entry, other), enabled, onOpen = { onOpen(other) }, onUnlink = { onUnlink(other) })
        }
        if (addable) {
            if (related.isNotEmpty()) RowDivider()
            RelatedAction(Icons.Outlined.Add, "Ajouter une ordonnance, un examen…", enabled) { choosing = true }
            RowDivider()
            RelatedAction(Icons.Outlined.Link, "Lier à un élément existant", enabled, onLinkExisting)
        }
    }
    if (choosing && addable) ModalBottomSheet(onDismissRequest = { choosing = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Ajouter un élément lié", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            @Composable fun option(c: Category) = ListItem(
                headlineContent = { Text(c.addLabel) }, leadingContent = { CategoryBadge(c, 36.dp) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = enabled, role = Role.Button) { choosing = false; onAddNew(c) },
            )
            linkedFirst.forEach { option(it) }
            if (linkedOthers.isNotEmpty()) {
                RowDivider()
                SectionLabel("Autres", Modifier.padding(start = 8.dp))
                linkedOthers.forEach { option(it) }
            }
        }
    }
}

/**
 * What « Ajouter une ordonnance, un examen… » offers (mockup « Ajouter un élément lié »): what a consultation most often
 * brings first, then, under « Autres », the other kinds the mockup lists, in its order. Only Carnet records are offered.
 */
private val linkedFirst = listOf(Category.PRESCRIPTION, Category.EXAM, Category.LAB).filter { HealthData.isRecord(it) }
private val linkedOthers = listOf(Category.CONSULTATION, Category.DOCUMENT, Category.VACCINE, Category.ALLERGY, Category.CONDITION, Category.MEASURE)
    .filter { HealthData.isRecord(it) }

/** A linked record: it opens on a tap; its menu, on a long press, takes the link away (not while another operation runs). */
@Composable private fun RelatedRow(other: Entry, sameDay: Boolean, enabled: Boolean, onOpen: () -> Unit, onUnlink: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ListRow(
            other.title.ifBlank { other.category.addLabel }, supporting = relatedLine(other, sameDay), chevron = false,
            leading = { CategoryBadge(other.category, 36.dp) },
            // The menu is also behind a visible button: a long press alone is never found.
            trailing = { IconButton(onClick = { menu = true }, enabled = enabled) { Icon(Icons.Outlined.MoreVert, "Options du lien avec ${other.title.ifBlank { other.category.addLabel }}") } },
            modifier = Modifier.combinedClickable(role = Role.Button, onLongClickLabel = "Retirer le lien",
                onLongClick = if (enabled) ({ menu = true }) else null, onClick = onOpen),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Retirer le lien") }, leadingIcon = { Icon(Icons.Outlined.LinkOff, null) }, enabled = enabled,
                onClick = { menu = false; onUnlink() })
        }
    }
}

/** « Même jour » or the date, then what sets the record apart: results out of range, a PDF. */
private fun relatedLine(other: Entry, sameDay: Boolean): String {
    val abnormal = if (other.category == Category.LAB) Clinical.results(other).count { it.abnormal() } else 0
    return listOfNotNull(
        if (sameDay) "Même jour" else Dates.display(other.date, short = true),
        if (abnormal > 0) "$abnormal hors normes" else null,
        if (other.attachmentIds.isNotEmpty()) "PDF" else null,
    ).joinToString(" · ")
}

/** An action at the foot of the card, in the primary colour as in the mockup. */
@Composable private fun RelatedAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = color)
        Text(label, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

/**
 * « Lier à un élément existant »: first « Suggestions », the [suggestions] (see [HealthData.linkSuggestions]) each with why it
 * is offered, then « Tout le carnet », the other [candidates] (see [HealthData.relatedCandidates], same day first). A search on
 * title, category and practitioner, ignoring case and accents, narrows them into one list. Picking one calls [onPick];
 * [enabled] false while another operation runs. [title] names what the pick is for (« Apporter un élément du carnet »).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RelatedPicker(candidates: List<Entry>, onPick: (Entry) -> Unit, onDismiss: () -> Unit, enabled: Boolean = true,
    suggestions: List<HealthData.Suggestion> = emptyList(), title: String = "Lier à un élément existant") {
    var query by remember { mutableStateOf("") }
    val key = Vocabulary.key(query)
    val shown = if (key.isEmpty()) candidates else candidates.filter { e ->
        listOf(e.title, e.category.addLabel, e.practitioner).any { Vocabulary.key(it).contains(key) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp))
            OutlinedTextField(
                query, { query = it }, placeholder = { Text("Chercher dans le carnet") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                singleLine = true, shape = CircleShape, modifier = Modifier.fillMaxWidth(),
            )
            // Only the list scrolls, under the search field; a whole carnet can be long.
            val suggested = if (key.isEmpty()) suggestions else emptyList()
            val ids = suggested.map { it.entry.id }.toSet()
            val rest = shown.filterNot { it.id in ids }
            @Composable fun row(e: Entry, why: String?) = ListItem(
                headlineContent = { MiddleText(e.title.ifBlank { e.category.addLabel }, maxLines = 2) },
                supportingContent = {
                    Column {
                        Text("${Dates.display(e.date, short = true)} · ${e.category.addLabel}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (why != null) Text(why, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                leadingContent = { CategoryBadge(e.category, 36.dp) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = enabled, role = Role.Button) { onPick(e) },
            )
            LazyColumn(Modifier.weight(1f, fill = false)) {
                if (suggested.isNotEmpty()) {
                    item("s-label") { SectionLabel("Suggestions", Modifier.padding(start = 8.dp, top = 4.dp)) }
                    items(suggested, key = { "s-" + it.entry.id }) { s -> row(s.entry, s.reasons.joinToString(" · ") { it.label }) }
                    if (rest.isNotEmpty()) item("r-label") { SectionLabel("Tout le carnet", Modifier.padding(start = 8.dp, top = 12.dp)) }
                }
                items(rest, key = { it.id }) { e -> row(e, null) }
            }
            if (shown.isEmpty()) Text(
                if (key.isNotEmpty()) "Aucun élément ne correspond." else "Aucun autre élément à lier dans ce carnet.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}
