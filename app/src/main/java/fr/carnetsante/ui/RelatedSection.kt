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
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*

/**
 * « Liens et documents · N » in a record's details (rule 19, boards Consultation and LienAjouter): one block, one row per linked
 * record (its category, its title, then « Même jour » or its date and what sets it apart; a tap opens it ([onOpen]), its menu
 * offers « Retirer le lien » ([onUnlink])), then one row per PDF joined to the record ([files], name and « PDF joint »; a tap opens
 * it ([onOpenFile]), its menu removes it ([onRemoveFile], null when it cannot be removed)). A single action at the foot,
 * « Ajouter un lien ou un document », opens a sheet: « Joindre un PDF » ([onAttach], null when the record takes no PDF),
 * « Lier à un élément du carnet » ([onLinkExisting]) and, under « Créer un élément lié », the record categories ([onAddNew]).
 * [enabled] is false while another operation runs: nothing changes then. [addable] false (an entry that is not a Carnet record,
 * such as an imported measure linked to a consultation) offers no new link: its links can be opened and removed, none added from it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RelatedSection(
    entry: Entry, related: List<Entry>, onOpen: (Entry) -> Unit, onUnlink: (Entry) -> Unit, onAddNew: (Category) -> Unit,
    onLinkExisting: () -> Unit, enabled: Boolean = true, addable: Boolean = true,
    files: List<Pair<String, Long>> = emptyList(), onOpenFile: (Int) -> Unit = {}, onRemoveFile: ((Int) -> Unit)? = null, onAttach: (() -> Unit)? = null,
) {
    var choosing by rememberDraft { mutableStateOf(false) }
    val count = related.size + files.size
    val rows: List<Any> = related + files.indices.map { LinkedFile(it) }
    val adds = addable || onAttach != null
    Section(if (count == 0) "Liens et documents" else "Liens et documents · $count") {
        LimitedRows(rows, "liens et documents", shown = 4) { row ->
            when (row) {
                is Entry -> RelatedRow(row, HealthData.sameDay(entry, row), enabled, onOpen = { onOpen(row) }, onUnlink = { onUnlink(row) })
                is LinkedFile -> FileRow(files[row.index].first, enabled, onOpen = { onOpenFile(row.index) }, onRemove = onRemoveFile?.let { remove -> { remove(row.index) } })
            }
        }
        if (adds) {
            if (rows.isNotEmpty()) RowDivider()
            RelatedAction(Icons.Outlined.Add, "Ajouter un lien ou un document", enabled) { choosing = true }
        }
        if (rows.isEmpty() && !adds) Text("Aucun lien ni document.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp))
    }
    if (choosing && adds) ModalBottomSheet(onDismissRequest = { choosing = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Ajouter un lien ou un document", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            @Composable fun option(label: String, leading: @Composable () -> Unit, onClick: () -> Unit) = ListItem(
                headlineContent = { Text(label) }, leadingContent = leading,
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = enabled, role = Role.Button) { choosing = false; onClick() },
            )
            val tone = Tint.TEAL.tone()
            onAttach?.let { attach -> option("Joindre un PDF", { IconBadge(Icons.Outlined.AttachFile, tone, 36.dp) }, attach) }
            if (addable) {
                option("Lier à un élément du carnet", { IconBadge(Icons.Outlined.Link, tone, 36.dp) }, onLinkExisting)
                SectionLabel("Créer un élément lié", Modifier.padding(start = 24.dp, top = 12.dp, bottom = 4.dp))
                linkedKinds.forEach { c -> option(c.addLabel, { CategoryBadge(c, 36.dp) }) { onAddNew(c) } }
                Text("Le nouvel élément est créé déjà lié à ${if (Pregnancy.data(entry) != null) "cette grossesse" else thisRecord(entry.category)}.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            }
        }
    }
}

/** A PDF of the record, among its links: by its place in the record's files. */
private data class LinkedFile(val index: Int)

/**
 * What « Créer un élément lié » offers (board LienAjouter), in its order: what a consultation most often brings first, then the
 * other kinds. Only Carnet records are offered.
 */
private val linkedKinds = listOf(Category.PRESCRIPTION, Category.EXAM, Category.LAB, Category.CONSULTATION, Category.DOCUMENT, Category.VACCINE,
    Category.ALLERGY, Category.CONDITION, Category.MEASURE).filter { HealthData.isRecord(it) }

/** « cette consultation », « cet examen », « ce vaccin »: the record the new one is linked to. */
internal fun thisRecord(category: Category): String {
    val noun = category.addLabel.lowercase()
    val feminine = category in setOf(Category.PRESCRIPTION, Category.ALLERGY, Category.CONSULTATION, Category.MEASURE, Category.ACTIVITY,
        Category.MOOD, Category.SLEEP, Category.INTAKE, Category.DIAPER)
    return when {
        feminine -> "cette $noun"
        noun.first() in "aeéèêiîoôuh" -> "cet $noun"
        else -> "ce $noun"
    }
}

/** A PDF joined to the record: it opens on a tap; its menu removes it from the record, when it can be. */
@Composable private fun FileRow(name: String, enabled: Boolean, onOpen: () -> Unit, onRemove: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ListRow(
            name, supporting = "PDF joint", chevron = false,
            leading = { IconBadge(Icons.Outlined.PictureAsPdf, Tint.TEAL.tone(), 36.dp) },
            trailing = if (onRemove == null) null else { { IconButton(onClick = { menu = true }, enabled = enabled) { Icon(Icons.Outlined.MoreVert, "Options de $name") } } },
            modifier = Modifier.combinedClickable(role = Role.Button, onClickLabel = "Ouvrir le PDF", onLongClickLabel = if (onRemove != null) "Retirer le PDF" else null,
                onLongClick = if (enabled && onRemove != null) ({ menu = true }) else null, onClick = onOpen),
        )
        if (onRemove != null) DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Retirer le PDF") }, leadingIcon = { Icon(Icons.Outlined.LinkOff, null) }, enabled = enabled,
                onClick = { menu = false; onRemove() })
        }
    }
}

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
    var query by rememberDraft { mutableStateOf("") }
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
                        MiddleText("${Dates.display(e.date, short = true)} · ${e.category.addLabel}", maxLines = 1)
                        if (why != null) MiddleText(why, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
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
