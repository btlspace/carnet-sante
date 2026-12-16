package fr.carnetsante.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.PaperDraft
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import java.io.File
import java.time.LocalDate

/*
 * « Cartes et papiers » of a profile (mockup rule 39, boards Profil, MenuProfil, PapierAjouter, PapierAjouterDeuxieme,
 * PapierModifier, PapierPhoto and PapierEnvoyer): the carte Vitale, the carte mutuelle… kept in the vault, opened in the
 * secure viewer and sent through the Android share sheet as PDFs named « Carte Vitale – Camille Martin.pdf ». Two papers
 * of the same kind are told apart by a name (« MGEN »), or else by a number (« Carte mutuelle 2 », see [Papers.titles]).
 */

/** The offered kind [paper] is (or begins with, for a label typed before papers had a name), by its key. */
private fun kindKey(paper: Document): String = Vocabulary.key(Papers.kindOf(paper.paper, false) ?: Papers.kindOf(paper.paper, true) ?: paper.paper)

private fun paperIcon(paper: Document): ImageVector = when (kindKey(paper)) {
    Vocabulary.key("Carte Vitale"), Vocabulary.key("Carte mutuelle"), Vocabulary.key("Assurance") -> Icons.Outlined.CreditCard
    Vocabulary.key("Pièce d’identité"), Vocabulary.key("Passeport"), Vocabulary.key("Carte d’identification") -> Icons.Outlined.Badge
    else -> Icons.Outlined.Description
}

/** The tint of a paper's badge by its type (rule 43), so that the eye finds the card to send: green for the Carte Vitale, blue for the mutuelle and the insurance, violet for an attestation, amber for an identity paper, grey otherwise. */
private fun paperTint(paper: Document): Tint = when (kindKey(paper)) {
    Vocabulary.key("Carte Vitale") -> Tint.GREEN
    Vocabulary.key("Carte mutuelle"), Vocabulary.key("Assurance") -> Tint.BLUE
    Vocabulary.key("Attestation de droits") -> Tint.VIOLET
    Vocabulary.key("Pièce d’identité"), Vocabulary.key("Passeport"), Vocabulary.key("Carte d’identification") -> Tint.AMBER
    else -> Tint.GREY
}

/** « Valable jusqu’au 31 déc. 2026 · 280 ko » (« Validité dépassée · 31 déc. 2026 » once passed), else « Ajouté le 3 déc. 2026 · 312 ko ». */
private fun paperFacts(paper: Document, today: LocalDate): Pair<String, Boolean> {
    val expired = Papers.expired(paper, today)
    val validity = paper.validUntil.takeIf { it.isNotEmpty() }?.let { if (expired) "Validité dépassée · ${Dates.display(it, short = true)}" else "Valable jusqu’au ${Dates.display(it, short = true)}" }
    // The validity says more than the day added: only one of them is shown.
    val added = paper.added.takeIf { it.isNotEmpty() }?.let { "${if (Papers.feminine(paper.paper)) "Ajoutée" else "Ajouté"} le ${Dates.display(it, short = true)}" }
    return listOfNotNull(validity ?: added, FileSizes.label(paper.size)).joinToString(" · ") to expired
}

/** How a paper is read out: its kind and its name (« Carte mutuelle MGEN »), or its label alone. */
private fun spoken(paper: Document, title: String): String = Papers.kindLine(paper, title)?.let { "$it $title" } ?: title

/** The section « Cartes et papiers » of the profile page: one row per paper, « Ajouter… » and « Envoyer plusieurs papiers ». */
@Composable fun PapersSection(ui: UiState, vm: CarnetViewModel, profile: Profile) {
    val papers = remember(ui.snapshot, profile.id) { Papers.list(ui.snapshot, profile.id) }
    val titles = remember(papers) { Papers.titles(papers) }
    val today = remember { LocalDate.now() }
    var adding by rememberDraft { mutableStateOf(false) }
    var editing by rememberDraft { mutableStateOf<Document?>(null) }
    var removing by rememberDraft { mutableStateOf<Document?>(null) }
    var sending by remember { mutableStateOf(false) }
    val pick = LocalPicker.current
    SectionLabel("Cartes et papiers", Modifier.padding(top = 14.dp))
    if (papers.isNotEmpty()) CarnetCard {
        papers.forEachIndexed { index, paper ->
            if (index > 0) RowDivider()
            val (facts, expired) = paperFacts(paper, today)
            val title = titles[paper.id] ?: paper.paper
            val spoken = spoken(paper, title)
            Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clickable(enabled = !ui.busy, role = Role.Button, onClickLabel = "Ouvrir") { vm.viewDocument(paper.id, paper.profileId) }
                        .heightIn(min = 64.dp).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    IconBadge(paperIcon(paper), paperTint(paper).tone())
                    Column(Modifier.weight(1f)) {
                        MiddleText(title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        // Named, the paper shows its kind below its name (rule 39).
                        Papers.kindLine(paper, title)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(facts, style = MaterialTheme.typography.bodySmall, color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { vm.sharePapers(listOf(paper.id)) }, enabled = !ui.busy, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Share, "Envoyer $spoken", tint = MaterialTheme.colorScheme.primary)
                }
                Box {
                    var menu by remember { mutableStateOf(false) }
                    IconButton(onClick = { menu = true }, enabled = !ui.busy, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.MoreVert, "Plus d’actions pour $spoken") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Renommer ou changer la validité") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; editing = paper })
                        DropdownMenuItem(text = { Text("Supprimer", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { menu = false; removing = paper })
                    }
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AttachmentSection(emptyList(), onAdd = { if (ui.demo) vm.message(fr.carnetsante.DemoLimits.IMPORT) else adding = true }, onRemove = {}, label = "Ajouter une carte ou un papier", enabled = !ui.busy, hint = "Photo ou PDF, pour l’envoyer en deux touchers")
        if (papers.size >= 2) OutlinedButton(onClick = { sending = true }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Envoyer plusieurs papiers")
        }
    }
    if (adding) PaperSheet(profile, null, taken = { Papers.hasKind(ui.snapshot, profile.id, it) }, onDismiss = { adding = false }) { label, name, validUntil, source ->
        adding = false
        vm.startPaper(PaperDraft(profile.id, label, validUntil, camera = source == PaperSource.CAMERA, name = name))
        when (source) { PaperSource.PHOTOS -> pick("paperphotos"); PaperSource.PDF -> pick("paperpdf"); PaperSource.CAMERA, null -> Unit }
    }
    editing?.let { paper ->
        PaperSheet(profile, paper, taken = { false }, onDismiss = { editing = null }) { label, name, validUntil, _ -> editing = null; vm.updatePaper(paper.id, label, name, validUntil) }
    }
    removing?.let { paper ->
        Confirm("Supprimer « ${titles[paper.id] ?: paper.paper} » ?", "Le fichier sera supprimé du coffre de ${profile.name}. Les copies déjà envoyées ne sont pas concernées.", { removing = null },
            confirmLabel = "Supprimer", destructive = true) { vm.removePaper(paper.id); removing = null }
    }
    if (sending) PaperSendSheet(papers, profile, onDismiss = { sending = false }) { ids -> sending = false; vm.sharePapers(ids) }
}

enum class PaperSource { CAMERA, PHOTOS, PDF }

/**
 * Adds a paper (mockup board PapierAjouter): which one (the profile's usual kinds or « Autre… »), until when it is valid,
 * then where it comes from. When the profile already holds a paper of the chosen kind ([taken]), its name is asked to
 * tell them apart (board PapierAjouterDeuxieme). With [prior], the same sheet changes its kind, its optional name or its
 * validity, without sources (board PapierModifier).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun PaperSheet(
    profile: Profile, prior: Document?, taken: (kind: String) -> Boolean, onDismiss: () -> Unit,
    onDone: (label: String, name: String, validUntil: String, source: PaperSource?) -> Unit,
) {
    val kinds = remember(profile.animal) { Papers.kinds(profile.animal) }
    // A label typed before papers had a name (« Carte mutuelle MGEN ») opens as its kind and its name.
    val (initial, initialName) = remember(prior) {
        when {
            prior == null -> "" to ""
            prior.paperName.isNotEmpty() -> prior.paper to prior.paperName
            else -> Papers.split(prior.paper, profile.animal)
        }
    }
    var kind by rememberDraft { mutableStateOf(if (prior == null) kinds.first() else kinds.find { Vocabulary.key(it) == Vocabulary.key(initial) } ?: OTHER) }
    var other by rememberDraft { mutableStateOf(if (kind == OTHER) initial else "") }
    var name by rememberDraft { mutableStateOf(initialName) }
    var validUntil by rememberDraft { mutableStateOf(prior?.validUntil?.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)) }
    val label = (if (kind == OTHER) other else kind).trim()
    val ready = label.isNotEmpty() && label.length <= Papers.MAX_LABEL
    val card = Vocabulary.key(label).startsWith("carte") || label.isEmpty()
    val second = prior == null && label.isNotEmpty() && taken(label)
    val sentName = if (prior != null || second) name.trim() else ""
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (prior == null) "Ajouter une carte ou un papier" else if (card) "Modifier la carte" else "Modifier le papier", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                val intro = if (prior == null) "Pour ${profile.name}. Il reste dans le coffre chiffré et ne part que si vous l’envoyez."
                    else listOfNotNull("${prior.paper} de ${profile.name}", prior.added.takeIf { it.isNotEmpty() }?.let { "${if (Papers.feminine(prior.paper)) "ajoutée" else "ajouté"} le ${Dates.display(it, short = true)}" }).joinToString(", ") + "."
                Text(intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Rule 41 (mockup board PapierAjouter): each kind of paper as an illustrated tile.
                TileField("Quel papier ?", (kinds + OTHER).map(FormTiles::paperKind), kind, { kind = it ?: kind }, columns = 3)
                if (kind == OTHER) Field("Nom du papier", other, { other = it.take(Papers.MAX_LABEL) }, supporting = "Par exemple : Ordonnance de lunettes")
                // Rule 39: a second paper of a kind gets a name (asked on adding it, always offered when changing one).
                if (second) Field(if (card) "Nom de cette carte" else "Nom de ce papier", name, { name = it.take(Papers.MAX_LABEL) },
                    supporting = "Pour la distinguer de l’autre ${label.replaceFirstChar { it.lowercase() }}.")
                if (prior != null) Field("Nom · facultatif", name, { name = it.take(Papers.MAX_LABEL) }, supporting = "La mutuelle ou la personne couverte, par exemple.")
                DateField("Valable jusqu’au", validUntil, { validUntil = it }, allowClear = true, pastOnly = false, placeholder = "Facultatif", supporting = "Une carte mutuelle se renouvelle souvent chaque année")
            }
            if (prior == null) {
                SectionLabel("D’où vient-il ?", Modifier.padding(start = 24.dp, bottom = 4.dp))
                PaperSourceRow(Icons.Outlined.PhotoCamera, "Photographier la carte", "Le recto, puis le verso si besoin", ready) { onDone(label, sentName, validUntil?.toString().orEmpty(), PaperSource.CAMERA) }
                PaperSourceRow(Icons.Outlined.Image, "Choisir des photos", "Une à quatre photos du téléphone", ready) { onDone(label, sentName, validUntil?.toString().orEmpty(), PaperSource.PHOTOS) }
                PaperSourceRow(Icons.Outlined.PictureAsPdf, "Choisir un PDF", "Une attestation téléchargée, par exemple", ready) { onDone(label, sentName, validUntil?.toString().orEmpty(), PaperSource.PDF) }
            } else {
                Button(onClick = { onDone(label, sentName, validUntil?.toString().orEmpty(), null) }, enabled = ready, modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth().heightIn(min = 48.dp)) { Text("Enregistrer") }
            }
        }
    }
}

private const val OTHER = "Autre…"

@Composable private fun PaperSourceRow(icon: ImageVector, title: String, supporting: String, enabled: Boolean, onClick: () -> Unit) {
    ListRow(title, supporting = supporting, onClick = if (enabled) onClick else null, chevron = true, modifier = Modifier.padding(horizontal = 8.dp),
        leading = { IconBadge(icon, Category.MEASURE.tone()) })
}

/** « Envoyer des papiers » (mockup board PapierEnvoyer): the papers to send, the valid ones checked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun PaperSendSheet(papers: List<Document>, profile: Profile, onDismiss: () -> Unit, onSend: (List<String>) -> Unit) {
    val today = remember { LocalDate.now() }
    val titles = remember(papers) { Papers.titles(papers) }
    val files = remember(papers, profile) { Papers.fileNames(papers, profile) }
    var chosen by rememberDraft { mutableStateOf(papers.filterNot { Papers.expired(it, today) }.map { it.id }.toSet()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Envoyer des papiers", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Chaque papier part en PDF à son nom, par l’application que vous choisissez ensuite.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                papers.forEach { p ->
                    val title = titles[p.id] ?: p.paper
                    val file = files[p.id] ?: Papers.fileName(p, profile, title)
                    CheckRow(title, p.id in chosen, { on -> chosen = if (on) chosen + p.id else chosen - p.id },
                        supporting = if (Papers.expired(p, today)) "Validité dépassée · $file" else file)
                }
            }
            Text("Le destinataire les reçoit en clair : choisissez une messagerie ou une adresse de confiance.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp))
            val n = chosen.size
            Button(onClick = { onSend(papers.map { it.id }.filter { it in chosen }) }, enabled = n > 0, modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (n <= 1) "Envoyer" else "Envoyer $n papiers")
            }
        }
    }
}

/**
 * « Envoyer une carte » of the profile menu: one chip per paper, which opens the share sheet at once. Each chip carries
 * the solid pastille of its kind (icon and tint) and its label, the name alone when it has one (rule 39, board MenuProfil).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun PaperChips(papers: List<Document>, enabled: Boolean, onSend: (Document) -> Unit) {
    if (papers.isEmpty()) return
    val titles = remember(papers) { Papers.titles(papers) }
    SectionLabel("Envoyer une carte", Modifier.padding(start = 16.dp, top = 12.dp))
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        papers.forEach { p ->
            val title = titles[p.id] ?: p.paper
            val tone = paperTint(p).tone()
            AssistChip(onClick = { onSend(p) }, enabled = enabled, label = { MiddleText(title, maxLines = 1) },
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Envoyer ${spoken(p, title)}" },
                leadingIcon = {
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(tone.vivid), contentAlignment = Alignment.Center) {
                        Icon(paperIcon(p), null, Modifier.size(16.dp), tint = tone.onVivid)
                    }
                })
        }
    }
}

/** Hands the papers written by [CarnetViewModel.sharePapers] to the Android share sheet, once. */
@Composable fun PaperShareEffect(ui: UiState, vm: CarnetViewModel) {
    val context = LocalContext.current
    LaunchedEffect(ui.paperShare) {
        val files = ui.paperShare ?: return@LaunchedEffect
        vm.paperShareLaunched()
        sharePdfs(context, files)
    }
}

private fun sharePdfs(context: Context, files: List<File>) {
    if (files.isEmpty()) return
    val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.exports", it) }
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
    send.setType("application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(files.first().name, uris.first()).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
    runCatching { context.startActivity(Intent.createChooser(send, if (uris.size == 1) "Envoyer ${files.single().nameWithoutExtension}" else "Envoyer ${uris.size} papiers")) }
}
