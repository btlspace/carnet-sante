package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.VaultCheckMark
import fr.carnetsante.core.Document
import fr.carnetsante.core.Entry
import fr.carnetsante.core.FileSizes
import fr.carnetsante.core.Snapshot
import fr.carnetsante.core.VaultCheck
import fr.carnetsante.core.VaultRead
import java.time.Instant
import java.time.ZoneId

private const val CHECK_TASK = "Vérification du coffre…"

/** « IRM du genou, 3 mars 2025 · Camille », « Papiers de Léo »: where a document of the vault is. */
internal fun documentPlace(snapshot: Snapshot, document: Document): String {
    val who = snapshot.profiles.find { it.id == document.profileId }?.name?.let(::firstName).orEmpty()
    if (document.paper.isNotEmpty()) return "Papiers de $who"
    val holder = snapshot.entries.firstOrNull { document.id in it.attachmentIds } ?: return who
    val date = if (holder.date.isNotBlank()) ", ${Dates.display(holder.date, short = true)}" else ""
    return holder.title + date + if (who.isNotEmpty() && snapshot.profiles.size > 1) " · $who" else ""
}

/** « Vérification précédente : 2 novembre, rien à signaler. », or the first time on this phone. */
internal fun previousCheckLabel(before: VaultCheckMark?, zone: ZoneId = ZoneId.systemDefault()): String {
    val advice = "À refaire avant de changer de téléphone, ou après une restauration."
    if (before == null) return "Première vérification sur ce téléphone. $advice"
    val day = Dates.display(Instant.ofEpochMilli(before.at).atZone(zone).toLocalDate().toString())
    val found = if (before.problems == 0) "rien à signaler" else VaultCheck.count(before.problems, "point à voir", "points à voir")
    return "Vérification précédente : $day, $found. $advice"
}

/**
 * « Vérifier le coffre » (mockup boards VerifierCoffre and VerifierCoffreProbleme, rule 58): the check starts as the page opens,
 * then says in plain words what was read. Green when everything opens; amber otherwise (the carnet stays usable), with a way
 * out for each problem: an unreadable document opens its record ([onOpen]), where the file is replaced; files without a record
 * are seen one by one, kept or deleted. Nothing is repaired or deleted without the person (rule 48).
 */
@Composable fun VaultCheckScreen(ui: UiState, vm: CarnetViewModel, onBack: () -> Unit, onOpen: (Entry) -> Unit) {
    var orphansPage by rememberSaveable { mutableStateOf(false) }
    var dropping by remember { mutableStateOf<Set<String>?>(null) }
    // Once per opening of the page (not again after a rotation); the view model drops the previous result as it starts.
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!started) { started = vm.checkVault() } }
    val running = ui.busy && ui.task == CHECK_TASK
    val result = ui.vaultCheck
    val snapshot = ui.snapshot
    // Only what is still in the carnet: a file replaced or removed since the check is no longer listed.
    val unreadable = remember(result, snapshot) { result?.unreadable.orEmpty().mapNotNull { id -> snapshot.documents.find { it.id == id } } }
    val orphans = remember(result, snapshot) { result?.orphans.orEmpty().mapNotNull { id -> snapshot.documents.find { it.id == id } } }
    if (orphansPage && orphans.isNotEmpty()) {
        OrphanFiles(ui, vm, orphans, onBack = { orphansPage = false }, onDrop = { dropping = it })
    } else {
        BackHandler(onBack = onBack)
        Column(Modifier.fillMaxSize()) {
            SubHeader("Vérifier le coffre", onBack)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when {
                    running || result == null -> CheckHero(
                        Tint.GREY.tone(), null, if (running) "Vérification en cours" else "Pas encore vérifié",
                        if (running) "Chaque note et chaque document sont relus" else "Une autre opération est en cours : réessayez dans un instant",
                    )
                    // Decided on what is still in the carnet: a file replaced since the check no longer counts.
                    result.aside == 0 && unreadable.isEmpty() && orphans.isEmpty() -> CheckFine(result)
                    else -> CheckProblems(ui, result, unreadable, orphans, onOpen, onSee = { orphansPage = true }, onDrop = { dropping = it })
                }
                if (result != null && !running) Text(previousCheckLabel(ui.vaultCheckBefore), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
                OutlinedButton(onClick = vm::checkVault, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Outlined.Refresh, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text(if (result == null) "Vérifier" else "Vérifier de nouveau", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    dropping?.let { ids ->
        val size = orphans.filter { it.id in ids }.sumOf { it.size }
        val what = if (ids.size == 1) "ce fichier" else "ces ${ids.size} fichiers"
        Confirm("Supprimer $what ?", "Aucun élément ne les utilise. ${FileSizes.label(size)} libérés sur ce téléphone.", { dropping = null },
            confirmLabel = "Supprimer", destructive = true) { vm.dropOrphans(ids); dropping = null }
    }
}

/** The band at the top of the page: a disc in the tone's vivid colour, a title and what it means (rule 44: the state in words, not in colour alone). */
@Composable private fun CheckHero(tone: Tone, icon: ImageVector?, title: String, text: String) {
    val ground = tone.bandGround()
    Row(
        Modifier.fillMaxWidth().background(ground, RoundedCornerShape(24.dp)).padding(horizontal = 16.dp, vertical = 18.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(56.dp).background(tone.vivid, CircleShape), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, null, Modifier.size(28.dp), tint = Color.White)
            else CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = tone.content)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = tone.content)
        }
    }
}

/** A line of « Ce qui a été relu », with its green check (board VerifierCoffre). */
@Composable private fun CheckedRow(title: String, text: String) {
    ListRow(title, supporting = text, trailing = {
        Box(Modifier.size(28.dp).background(DoneGreen, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Check, "Vérifié", Modifier.size(16.dp), tint = Color.White)
        }
    })
}

/** Board VerifierCoffre: everything opens. */
@Composable private fun CheckFine(result: VaultCheck.Result) {
    CheckHero(Tint.GREEN.tone(), Icons.Outlined.VerifiedUser, "Tout se lit correctement", VaultCheck.durationLabel(result.millis))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("Ce qui a été relu")
        CarnetCard {
            CheckedRow(VaultCheck.count(result.entries, "élément"),
                "Chaque note se déchiffre, " + if (result.profiles > 1) "dans les ${result.profiles} profils" else "dans le profil")
            RowDivider()
            CheckedRow(VaultCheck.count(result.documents, "document"),
                if (result.documents == 0) "Aucun PDF ni photo dans le coffre" else "Chaque PDF et chaque photo s'ouvre en entier · ${FileSizes.label(result.bytes)}")
            RowDivider()
            CheckedRow("Aucun fichier oublié", "Tout fichier du coffre appartient à un élément")
        }
    }
    Notice("La vérification se fait sur ce téléphone, sans connexion. Elle ne modifie rien.", icon = Icons.Outlined.Lock)
}

/** Board VerifierCoffreProbleme: what does not open, and what nothing uses any more, each with its way out. */
@Composable private fun CheckProblems(
    ui: UiState, result: VaultCheck.Result, unreadable: List<Document>, orphans: List<Document>,
    onOpen: (Entry) -> Unit, onSee: () -> Unit, onDrop: (Set<String>) -> Unit,
) {
    val title = when {
        unreadable.isNotEmpty() -> if (unreadable.size == 1) "1 document ne s'ouvre plus" else "${unreadable.size} documents ne s'ouvrent plus"
        result.aside > 0 -> if (result.aside == 1) "1 élément ne se lit pas" else "${result.aside} éléments ne se lisent pas"
        else -> VaultCheck.count(orphans.size, "fichier sans élément", "fichiers sans élément")
    }
    val readable = result.documents - unreadable.size
    CheckHero(Tint.AMBER.tone(), Icons.Outlined.WarningAmber, title,
        "Tout le reste se lit : ${VaultCheck.count(result.entries, "élément")}, ${VaultCheck.count(readable, "document")}")
    if (unreadable.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("Documents illisibles · ${unreadable.size}")
        CarnetCard {
            unreadable.forEachIndexed { i, doc ->
                if (i > 0) RowDivider()
                val holder = ui.snapshot.entries.firstOrNull { doc.id in it.attachmentIds }
                ListRow(doc.name, supporting = documentPlace(ui.snapshot, doc), supportingLines = 1, onClick = holder?.let { { onOpen(it) } },
                    leading = { Icon(Icons.Outlined.Description, null, tint = MaterialTheme.colorScheme.error) })
            }
        }
        Text(if (unreadable.any { it.paper.isNotEmpty() }) "Les notes elles-mêmes sont intactes : seul le fichier joint est abîmé. Ouvrez l'élément pour remplacer le fichier ; un papier se remplace depuis la page Profil."
            else "Les notes elles-mêmes sont intactes : seul le fichier joint est abîmé. Ouvrez l'élément pour remplacer le fichier.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
    }
    if (result.aside > 0) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel("Éléments mis de côté · ${result.aside}")
        CarnetCard { ReadText(VaultRead.asideMessage(result.aside)) }
    }
    if (orphans.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val size = FileSizes.label(orphans.sumOf { it.size })
        SectionLabel("Fichiers sans élément · ${orphans.size}")
        CarnetCard {
            ListRow("${VaultCheck.count(orphans.size, "fichier")} · $size",
                supporting = "Restes d'un import ou d'une suppression interrompue. Plus aucun élément ne les utilise.", supportingLines = 3,
                leading = { Icon(Icons.Outlined.FolderOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
            RowDivider()
            ListRow("Les voir un par un", supporting = "Pour garder ceux qui comptent", onClick = onSee,
                leading = { Icon(Icons.Outlined.Visibility, null, tint = MaterialTheme.colorScheme.primary) })
            RowDivider()
            val what = if (orphans.size == 1) "Supprimer ce fichier" else "Supprimer ces ${orphans.size} fichiers"
            ActionItem(Icons.Outlined.Delete, what, "Libère $size", enabled = !ui.busy, destructive = true) { onDrop(orphans.mapTo(HashSet()) { it.id }) }
        }
    }
    Text("Rien n'est supprimé ni réparé sans vous.", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
}

/** « Les voir un par un »: each file without a record, opened on a touch, kept as a document or deleted. */
@Composable private fun OrphanFiles(ui: UiState, vm: CarnetViewModel, orphans: List<Document>, onBack: () -> Unit, onDrop: (Set<String>) -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        SubHeader("Fichiers sans élément", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Touchez un fichier pour l'ouvrir. « Garder » le range dans les documents de son profil, daté d'aujourd'hui.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            CarnetCard {
                orphans.forEachIndexed { i, doc ->
                    if (i > 0) RowDivider()
                    ListRow(doc.name, supporting = "${FileSizes.label(doc.size)} · ${documentPlace(ui.snapshot, doc)}", supportingLines = 1,
                        onClick = { vm.viewDocument(doc.id, doc.profileId) }, chevron = false,
                        leading = { Icon(Icons.Outlined.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        below = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { vm.keepOrphan(doc.id) }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Garder") }
                                TextButton(onClick = { onDrop(setOf(doc.id)) }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp),
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Supprimer") }
                            }
                        })
                }
            }
        }
    }
}
