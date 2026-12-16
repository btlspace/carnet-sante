package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.ShareAuthors
import fr.carnetsante.UiState
import fr.carnetsante.core.ChangeKind
import fr.carnetsante.core.Entry
import fr.carnetsante.core.ShareHistory
import fr.carnetsante.core.ShareVersion
import java.time.ZoneId

/**
 * Rule 52, who did what (mockup boards ConsultationAuteur, ElementModifs, PartageActivite): the author line of an element of a
 * shared profile, its « Modifications » page, and « Activité du profil ». The phone that acts wears a full sapin disc, the others
 * a grey one: no colour per person (rule 43).
 */

/** The disc of a phone: full sapin for this phone, grey for the others. */
@Composable private fun PhoneDisc(own: Boolean, size: Dp = 40.dp) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(size).clip(CircleShape).background(if (own) scheme.primary else scheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Smartphone, null, Modifier.size(size * 0.5f), tint = if (own) scheme.onPrimary else scheme.onSurface)
    }
}

/**
 * Under the band of a record of a shared profile (board ConsultationAuteur): « Noté par Téléphone de Lou », « 12 déc. à 11:40 ·
 * modifié 2 fois depuis »; a tap opens « Modifications ». Nothing for a profile not shared, or when nothing is known of the record.
 */
@Composable fun EntryAuthorRow(entry: Entry, ui: UiState, vm: CarnetViewModel) {
    if (ui.demo || entry.profileId !in ui.shares) return
    val row = "ENTRY/${entry.id}"
    var authors by remember(entry.profileId) { mutableStateOf<ShareAuthors?>(null) }
    var versions by remember(row) { mutableStateOf<List<ShareVersion>>(emptyList()) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(row, ui.snapshot, ui.shares[entry.profileId]) {
        authors = vm.shareAuthors(entry.profileId)
        versions = vm.rowHistory(entry.profileId, row)
    }
    val who = authors ?: return
    val zone = remember { ZoneId.systemDefault() }
    val line = ShareHistory.author(versions, who.creators[row], who.own, who.names, System.currentTimeMillis(), zone) ?: return
    val creator = versions.lastOrNull { it.kind == ChangeKind.CREATE }?.device ?: who.creators[row]
    Surface(onClick = { open = true }, enabled = versions.isNotEmpty(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Row(Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PhoneDisc(own = creator == who.own, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(line.first, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                if (line.second.isNotEmpty()) Text(line.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (versions.isNotEmpty()) Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (open) ElementChanges(versions, who, ui.busy, onRevert = { vm.revertVersion(it); open = false }, onDismiss = { open = false })
}

/** The tag of a version (board ElementModifs): « Version actuelle » for the latest, else what it did. */
private fun versionTag(version: ShareVersion, latest: Boolean): String = when {
    latest -> "Version actuelle"
    version.kind == ChangeKind.CREATE -> "Création"
    version.kind == ChangeKind.DELETE -> "Suppression"
    else -> ShareHistory.verb(version).replaceFirstChar(Char::uppercase)
}

/**
 * « Modifications » of one element (board ElementModifs): its versions, the latest first, each with its author, its time, what
 * changed (the value before struck through) and « Revenir à cette version » on the older ones, which makes a new version.
 */
/** The version a share conflict replaced (board PartageConflitsModifie, « Comparer les versions »): where and when, and its values. */
data class ReplacedVersion(val from: String, val changes: List<fr.carnetsante.core.ShareConflictView.Change>)

@Composable fun ElementChanges(
    versions: List<ShareVersion>, authors: ShareAuthors, busy: Boolean, onRevert: (ShareVersion) -> Unit, onDismiss: () -> Unit,
    /** Opened from a conflict: the version it replaced, shown first (it may never have been in the carnet). */
    replaced: ReplacedVersion? = null,
) {
    val zone = remember { ZoneId.systemDefault() }
    val now = System.currentTimeMillis()
    val scheme = MaterialTheme.colorScheme
    var confirm by remember { mutableStateOf<ShareVersion?>(null) }
    FullScreenDialog("Modifications", onDismiss, back = true) {
        versions.firstOrNull()?.let { latest ->
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(ShareHistory.element(latest), style = MaterialTheme.typography.titleLarge)
                Text("${versions.size} version${if (versions.size > 1) "s" else ""}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
        replaced?.let { r ->
            CarnetCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column {
                        Text("Version remplacée par le conflit", style = MaterialTheme.typography.titleMedium)
                        if (r.from.isNotEmpty()) Text(r.from.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                    r.changes.forEach { change ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(change.label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            Text(change.lost.ifBlank { "Vide" }, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
                        }
                    }
                    Text("Elle se reprend à la main si besoin, en modifiant l'élément.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        versions.forEachIndexed { index, version ->
            CarnetCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PhoneDisc(own = version.device == authors.own)
                        Column(Modifier.weight(1f)) {
                            Text(ShareHistory.who(version.device, authors.own, authors.names), style = MaterialTheme.typography.titleMedium)
                            Text(ShareHistory.moment(version.at, now, zone), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                        Text(versionTag(version, index == 0), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
                            color = if (index == 0) scheme.onPrimaryContainer else scheme.onSurface, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (index == 0) activeCardColor() else scheme.surfaceContainerHighest).padding(horizontal = 10.dp))
                    }
                    ShareHistory.changes(version, zone).forEach { change ->
                        Column(Modifier.fillMaxWidth().border(1.dp, scheme.outlineVariant, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(change.label, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            Text(change.value, style = MaterialTheme.typography.bodyLarge)
                        }
                        change.before?.let { before ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text("${change.label}, avant", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                Text(before, style = MaterialTheme.typography.bodyLarge.copy(textDecoration = TextDecoration.LineThrough), color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (index > 0 && version.kind != ChangeKind.DELETE && versions.first().kind != ChangeKind.DELETE) OutlinedButton(onClick = { confirm = version }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Revenir à cette version")
                    }
                }
            }
        }
        Text("Revenir à une version en crée une nouvelle : rien n'est effacé de l'historique. Le texte de chaque version est gardé ; un document supprimé ne l'est pas.",
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
    confirm?.let { version ->
        Confirm("Revenir à cette version ?", "L'élément reprend les valeurs de cette version. La version actuelle reste dans l'historique.",
            onDismiss = { confirm = null }, confirmLabel = "Revenir à cette version") { confirm = null; onRevert(version) }
    }
}

/**
 * « Activité du profil » (board PartageActivite), from « Partage du profil »: everything that changed, by day, filtered by phone
 * (« Tout », each other phone, « Ce téléphone »). Each line opens the versions of its element.
 */
@Composable fun ProfileActivityScreen(ui: UiState, vm: CarnetViewModel, profileId: String, onBack: () -> Unit) {
    var authors by remember(profileId) { mutableStateOf<ShareAuthors?>(null) }
    var versions by remember(profileId) { mutableStateOf<List<ShareVersion>?>(null) }
    var filter by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<String?>(null) }
    var rowVersions by remember { mutableStateOf<List<ShareVersion>>(emptyList()) }
    LaunchedEffect(profileId, ui.snapshot, ui.shares[profileId]) {
        authors = vm.shareAuthors(profileId)
        versions = vm.shareHistory(profileId)
    }
    LaunchedEffect(opened, ui.snapshot) { rowVersions = opened?.let { vm.rowHistory(profileId, it) }.orEmpty() }
    val zone = remember { ZoneId.systemDefault() }
    val now = remember(versions) { System.currentTimeMillis() }
    val who = authors
    // Up to 1 000 lines: grouped once per list and filter, drawn lazily.
    val days = remember(versions, filter, now) {
        versions.orEmpty().filter { filter == null || it.device == filter }.groupBy { ShareHistory.dayHeading(it.at, now, zone) }.toList()
    }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Activité du profil", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (who != null) item(key = "filters") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val chips = listOf<Pair<String?, String>>(null to "Tout") + who.names.filterKeys { it != who.own }.map { (id, name) -> id to name.ifBlank { "Un autre téléphone" } } + (who.own to "Ce téléphone")
                    chips.forEach { (id, label) -> FilterChip(selected = filter == id, onClick = { filter = id }, label = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp)) }
                }
            }
            if (versions != null && days.isEmpty()) item(key = "empty") {
                Text("Aucune modification enregistrée pour l'instant. L'activité commence avec les changements faits depuis cette version de l'app.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
            }
            // A day is one card, as on the board, cut into slices of 30 lines so a day of a big import still draws lazily.
            if (who != null) days.forEach { (day, list) ->
                list.chunked(30).forEachIndexed { slice, part ->
                    item(key = "day:$day:$slice") {
                        val rows: @Composable ColumnScope.() -> Unit = {
                            part.forEachIndexed { i, v ->
                                if (i > 0) RowDivider()
                                ListRow(ShareHistory.element(v), supporting = "${ShareHistory.who(v.device, who.own, who.names)} · ${ShareHistory.verb(v)} à ${ShareHistory.clock(v.at, zone)}",
                                    leading = { PhoneDisc(own = v.device == who.own) }, onClick = { rowVersions = emptyList(); opened = v.row })
                            }
                        }
                        if (slice == 0) Section(day, content = rows) else CarnetCard(content = rows)
                    }
                }
            }
            item(key = "footnote") {
                Text("Chaque ligne ouvre les versions de l'élément. L'activité est gardée sur chaque téléphone du partage.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 16.dp))
            }
        }
    }
    // Only the versions of the element tapped (never those of the previous one while they load).
    if (opened != null && who != null && rowVersions.firstOrNull()?.row == opened)
        ElementChanges(rowVersions, who, ui.busy, onRevert = { vm.revertVersion(it); opened = null }, onDismiss = { opened = null })
}
