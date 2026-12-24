package fr.carnetsante.ui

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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.ExportChoice
import fr.carnetsante.ExportPeriod
import fr.carnetsante.BackupBlock
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.PendingPdf
import fr.carnetsante.ReadOutcome
import fr.carnetsante.ReadResult
import fr.carnetsante.SummaryDoc
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import java.time.LocalDate

/**
 * « Classer le document » (board LectureEchec): a PDF received, or a document read that opened no form ([read]: why, in a
 * banner, and the date and practitioner it proposed). The document is kept whatever happens; « Reprendre la photo »
 * ([onRetake]) is offered only for photos that could not be read ([ReadOutcome.UNREADABLE]).
 */
@Composable fun PdfImportDialog(
    pdf: PendingPdf, busy: Boolean, @Suppress("UNUSED_PARAMETER") profileName: String, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit,
    read: ReadResult? = null, onRetake: (() -> Unit)? = null,
) {
    val today = remember { LocalDate.now() }
    val photos = read?.photos == true
    val proposedDate = read?.proposal?.date?.value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    var title by rememberDraft { mutableStateOf(if (photos) "Document du ${Dates.display(today.toString(), short = true)}" else pdf.name.removeSuffix(".pdf").removeSuffix(".PDF")) }
    var date by rememberDraft { mutableStateOf<LocalDate?>(proposedDate ?: today) }
    var error by rememberDraft { mutableStateOf("") }
    var category by rememberDraft { mutableStateOf(Category.DOCUMENT) }
    var practitioner by rememberDraft { mutableStateOf(read?.proposal?.practitioner?.value.orEmpty()) }
    // Photos taken in the app exist nowhere else: like a form filled from a reading, this one asks before it is left and a
    // lock keeps it (with its document), even before a field is touched.
    FullScreenDialog("Classer le document", onDismiss, confirmLabel = "Ajouter au carnet", confirmEnabled = !busy, dismissible = !busy, startsChanged = photos, onConfirm = {
        val day = date
        if (title.isBlank() || day == null) error = "Indiquez un titre et une date." else onSave(ClinicalInput(category, title.trim(), day.toString(), "", practitioner.trim()))
    }) {
        // « Reprendre la photo » only for photos that could not be read: a stop, a long or an unavailable reading is no blur.
        read?.let { r -> ReadFailureBanner(r, onRetake.takeIf { r.photos && r.outcome == ReadOutcome.UNREADABLE }) }
        val pages = read?.pages ?: 0
        val source = when {
            read == null || pages <= 0 -> pdf.name
            photos -> ReadingForm.sourceLine("Photo du ${Dates.display(today.toString(), short = true)}", pages, photos = false)
            else -> ReadingForm.sourceLine(pdf.name, pages, photos = false)
        }
        CarnetCard {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shape = MaterialTheme.shapes.medium) {
                    Icon(FormGlyphs.Report, null, Modifier.padding(10.dp).size(24.dp))
                }
                Column(Modifier.weight(1f)) {
                    MiddleText(source, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    Text("Rangé dans le coffre chiffré", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        TileField("Type de document", FormTiles.documentKinds, category.name, { code -> code?.let { c -> category = Category.valueOf(c) } }, columns = 3)
        Field("Titre", title, { title = it; error = "" })
        DateField("Date du document", date, { date = it; error = "" }, short = true)
        Field("Soignant ou laboratoire (facultatif)", practitioner, { practitioner = it })
        if (error.isNotEmpty()) Notice(error, error = true)
    }
}

/** Why a document read opened no form (board LectureEchec); nothing when the reading was stopped. */
@Composable private fun ReadFailureBanner(read: ReadResult, onRetake: (() -> Unit)?) {
    val (head, text) = when (read.outcome) {
        ReadOutcome.UNREADABLE -> "Je n'ai pas pu lire ce document" to
            "Il est peut-être manuscrit, flou ou d'un autre genre. Il est gardé : classez-le à la main${if (onRetake != null) ", ou reprenez la photo" else ""}."
        ReadOutcome.TOO_LONG -> "Ce document est trop long pour être lu" to
            "Il a ${read.pages} pages et la lecture s'arrête à 10. Il est gardé : classez-le à la main."
        ReadOutcome.UNAVAILABLE -> "La lecture n'est pas disponible sur ce téléphone" to "Le document est gardé : classez-le à la main."
        ReadOutcome.STOPPED, ReadOutcome.READ -> return
    }
    val tone = Tint.AMBER.tone()
    Surface(color = tone.container, contentColor = tone.content, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = if (onRetake == null) 14.dp else 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                IconBadge(Icons.Outlined.DocumentScanner, tone)
                Column(Modifier.weight(1f)) {
                    Text(head, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (onRetake != null) TextButton(onClick = onRetake, colors = ButtonDefaults.textButtonColors(contentColor = tone.content), modifier = Modifier.align(Alignment.End)) {
                Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Reprendre la photo", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable fun ImportDialog(preview: ImportPreview, profiles: List<Profile>, busy: Boolean, onDismiss: () -> Unit, onImport: (Map<String, String>, Boolean) -> Unit, qr: ScannedQr? = null) {
    var mapping by rememberDraft(preview) { mutableStateOf(preview.patients.associate { it.key to "new" }) }
    var replace by rememberDraft { mutableStateOf(false) }
    FullScreenDialog(if (qr != null) "Vérifier le QR code" else "Vérifier l'import FHIR", onDismiss, confirmLabel = "Importer", confirmEnabled = !busy, dismissible = !busy, onConfirm = { onImport(mapping, replace) }) {
        if (qr != null) ScannedCardHeader(qr)
        Text("${preview.resources.size} ressource${if (preview.resources.size > 1) "s" else ""} · ${preview.patients.size} patient${if (preview.patients.size > 1) "s" else ""}", style = MaterialTheme.typography.titleMedium)
        Text("Vérifiez l'identité avant d'associer chaque patient à un profil. Les doublons identiques seront ignorés.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        preview.patients.forEach { patient ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ProfileAvatar(patient.name)
                        Column {
                            Text(patient.name, style = MaterialTheme.typography.titleSmall)
                            if (patient.birthDate.isNotBlank()) Text("Né(e) le ${Dates.display(patient.birthDate)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    ChoiceField("Destination", mapping[patient.key] ?: "new", listOf("new" to "Créer un nouveau profil") + profiles.map { it.id to it.name }) { choice -> mapping = mapping + (patient.key to choice) }
                }
            }
        }
        CheckRow("Remplacer les versions différentes", replace, { replace = it }, supporting = "Sinon, un élément déjà présent sous une autre version bloque l'import.")
        preview.warnings.forEach { Notice(it, error = true) }
        Notice("Les fichiers externes référencés ne seront pas téléchargés.")
    }
}

private val exportFormats = listOf(
    Triple("pdf", "Carnet détaillé (PDF)", "Les éléments choisis, rubrique par rubrique, pour un soignant."),
    Triple("zip", "Archive complète (ZIP)", "FHIR, tableaux et documents PDF d'origine."),
    Triple("json", "Fichier d'échange de santé", "Format FHIR, lu par les autres logiciels de santé."),
    Triple("csv", "Tableaux CSV", "Pour un tableur ; une archive si plusieurs rubriques."),
    Triple("backup", "Sauvegarde chiffrée (.csbk)", "Tout le coffre, pour restaurer sur un autre téléphone."),
)
private val exportTitles = mapOf("pdf" to "Carnet détaillé", "zip" to "Archive complète", "json" to "Fichier d'échange de santé", "csv" to "Tableaux CSV", "backup" to "Sauvegarde chiffrée")
private const val READABLE = "Ce fichier sera lisible hors du coffre. Choisissez une destination et des destinataires de confiance."

private fun elements(n: Int) = if (n == 0) "Aucun élément" else "$n élément${if (n > 1) "s" else ""}"

/** One line of the « Exporter » page: what is exported, and for what. */
@Composable fun ExportRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, detail: String, enabled: Boolean = true, onClick: () -> Unit) {
    ListRow(label, supporting = detail, onClick = if (enabled) onClick else null, chevron = true, leading = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) })
}

/**
 * The « Exporter » page (mockup board Exporter, rule 36), the one way out of the carnet: the exports are sorted by who
 * reads them (a carer, another software, oneself for the backup) and each line opens its own options. [initial] opens
 * one of them at once: "summary", "pdf", "journal", "sleep", "json", "csv", "zip" or "backup"; leaving it then closes the page.
 * [onQr] adds « Résumé en QR code ».
 */
@Composable fun ExportMenu(ui: UiState, vm: CarnetViewModel, onDismiss: () -> Unit, initial: String? = null, onQr: (() -> Unit)? = null, skip: Set<String> = emptySet()) {
    if (refusedInDemo(onDismiss)) return
    var step by rememberDraft { mutableStateOf(initial) }
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }
    // An option page goes back to the list it was opened from; opened directly, it closes.
    val back: () -> Unit = { if (initial == null) step = null else onDismiss() }
    // B21: an option page stays open while its file is made, and after a failure, with what was chosen and typed.
    val run = rememberExportRun(vm, ui.busy, onDismiss)
    // The record of a blocked document and its form survive rotation and lock like any form (AGENTS.md, rememberDraft).
    var opened by rememberDraft { mutableStateOf<String?>(null) }
    var editing by rememberDraft { mutableStateOf<Entry?>(null) }
    // A failure is said on the page it happened on only.
    LaunchedEffect(step) { run.failed = false }
    when (val current = step) {
        null -> FullScreenDialog("Exporter", onDismiss) {
            profile?.let { Text("Carnet de ${it.name}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp)) }
            Section("Pour un soignant") {
                ExportRow(Icons.Outlined.MedicalInformation, "Résumé de santé", "Une page PDF : allergies, traitements, antécédents, vaccins", profile != null) { step = "summary" }
                onQr?.let { open -> ExportRow(Icons.Outlined.QrCode2, "Résumé en QR code", "À faire scanner, sans fichier", profile != null) { onDismiss(); open() } }
                ExportRow(Icons.Outlined.PictureAsPdf, "Carnet détaillé", "PDF des rubriques et de la période de votre choix", profile != null) { step = "pdf" }
                ExportRow(Icons.Outlined.Mood, "Humeur, sommeil et prises", "PDF ou tableau, par semaine ou par mois", profile != null) { step = "journal" }
                ExportRow(Icons.Outlined.Bedtime, "Carnet du sommeil", "PDF pour une consultation du sommeil : agenda et moyennes", profile != null) { step = "sleep" }
            }
            Section("Pour un autre logiciel") {
                ExportRow(Icons.Outlined.DataObject, "Fichier d'échange de santé", "Format FHIR, lu par les autres logiciels de santé", profile != null) { step = "json" }
                ExportRow(Icons.Outlined.TableChart, "Tableaux CSV", "Pour un tableur", profile != null) { step = "csv" }
                ExportRow(Icons.Outlined.FolderZip, "Archive complète (ZIP)", "FHIR, tableaux et documents PDF d'origine", profile != null) { step = "zip" }
            }
            Section("Sauvegarde") {
                ExportRow(Icons.Outlined.Lock, "Sauvegarde chiffrée", "Tout le coffre, protégé par une phrase secrète") { step = "backup" }
            }
            Notice("Sauf la sauvegarde chiffrée, un fichier exporté se lit hors du coffre. Choisissez une destination et des destinataires de confiance.", icon = Icons.Outlined.LockOpen)
        }
        "summary" -> if (profile == null) LaunchedEffect(Unit) { back() } else SummaryExportDialog(profile, ui.snapshot, ui.busy, back, onPreview = { vm.previewSummary(profile.id, it) }, failed = run.failed) { run.start { vm.exportSummary(profile.id, it) } }
        "journal" -> JournalExportDialog(ui.selectedProfile, profile?.name.orEmpty(), (Journal.categories - BabyLog.categories), ui.busy, back, { request, format -> run.start { vm.exportJournal(request, format) } }, back = initial == null, failed = run.failed)
        "sleep" -> {
            val zone = remember { java.time.ZoneId.systemDefault() }
            SleepDiaryExportDialog(profile?.name.orEmpty(), ui.busy,
                noted = { from, to -> SleepDiaryReport.nights(ui.snapshot, ui.selectedProfile, from, to, zone).count { it.diary != null } }, onDismiss = back, failed = run.failed) { from, to ->
                run.start { vm.exportSleepDiary(ui.selectedProfile, from, to) }
            }
        }
        else -> ExportDialog(ui.selectedProfile, ui.snapshot, ui.busy, back, initialFormat = current, fixedFormat = true, back = initial == null, failed = run.failed,
            block = ui.backupBlock.takeIf { blockStillThere(ui.snapshot, it) }, initialSkip = skip, onOpen = { opened = it.id },
        ) { format, selection, password, without ->
            run.start { vm.export(format, selection, password, without) }
        }
    }
    // The record of the document that stopped the backup (board ReglagesSauvegardeDocument), over the backup page.
    opened?.let { id ->
        val entry = ui.snapshot.entries.find { it.id == id }
        if (entry == null) LaunchedEffect(Unit) { opened = null } else EntryDetails(entry, ui, vm, { opened = null }, { editing = entry; opened = null })
    }
    editing?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editing = null }) }
}

/**
 * Options of the health summary of [profile] (mockup board ExporterResume, rule 37): the sections to print, each with what
 * it holds, and the social security number, printed unless unchecked. [onPreview] shows the page before it leaves the vault.
 */
@Composable fun SummaryExportDialog(profile: Profile, snapshot: Snapshot, busy: Boolean, onDismiss: () -> Unit, onPreview: (SummaryDoc.Options) -> Unit, failed: Boolean = false, onExport: (SummaryDoc.Options) -> Unit) {
    var unchecked by rememberDraft { mutableStateOf(emptySet<Category>()) }
    var nir by rememberDraft { mutableStateOf(true) }
    val offered = remember(snapshot, profile.id) { SummaryDoc.offered(snapshot, profile.id) }
    val entries = remember(snapshot, profile.id) { SummaryDoc.summaryEntries(snapshot, profile.id) }
    val options = SummaryDoc.Options(offered.filterNot { it in unchecked }.toSet(), nir && profile.nir.isNotEmpty())
    val valid = !busy && options.sections.isNotEmpty()
    FullScreenDialog("Résumé de santé", onDismiss, confirmLabel = if (failed) ExportProgress.RETRY else "Choisir la destination", confirmEnabled = valid, onConfirm = { if (valid) onExport(options) }, back = true, confirmLeave = false) {
        if (failed) Notice(ExportProgress.FAILED, error = true)
        Section("Contenu") {
            Column(Modifier.padding(vertical = 4.dp)) {
                offered.forEach { c -> CheckRow(SummaryDoc.titles.getValue(c), c !in unchecked, { on -> unchecked = if (on) unchecked - c else unchecked + c }, supporting = elements(entries[c].orEmpty().size)) }
            }
        }
        Text("Une rubrique vide reste écrite, par exemple « Aucune allergie connue du carnet » : le soignant voit qu'elle n'a pas été oubliée.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        Section("Identité") {
            ListRow(profile.name, supporting = SummaryDoc.identity(profile, LocalDate.now()).ifEmpty { null }, leading = { ProfileAvatar(profile) })
            if (profile.nir.isNotEmpty()) CheckRow("Numéro de sécurité sociale", nir, { nir = it }, supporting = Nir.masked(profile.nir))
        }
        if (options.sections.isEmpty()) Notice("Choisissez au moins une rubrique.", error = true)
        OutlinedButton(onClick = { onPreview(options) }, enabled = valid, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Visibility, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Aperçu")
        }
        Notice(READABLE, icon = Icons.Outlined.LockOpen)
    }
}

/**
 * Options of an export of the carnet of [profileId]: which categories and which period (the encrypted backup ignores both:
 * it holds the whole vault). With [fixedFormat] the format is [initialFormat], chosen on the « Exporter » page; without
 * it (a dossier's export) the format is chosen here. [dossierId] limits the export to the records of one dossier. The
 * dialog builds the [Selection] handed to [onExport].
 */
@Composable fun ExportDialog(
    profileId: String, snapshot: Snapshot, busy: Boolean, onDismiss: () -> Unit, initialFormat: String = "pdf", dossierId: String? = null,
    fixedFormat: Boolean = false, back: Boolean = false, failed: Boolean = false,
    /** The document that stopped the last backup (review B9, board ReglagesSauvegardeDocument), said after a failed backup. */
    block: BackupBlock? = null,
    /** The documents a backup leaves out from the start (« Sauvegarder sans ce document » from Réglages). */
    initialSkip: Set<String> = emptySet(),
    onOpen: ((Entry) -> Unit)? = null,
    onExport: (format: String, selection: Selection, password: CharArray, skip: Set<String>) -> Unit,
) {
    if (refusedInDemo(onDismiss)) return
    var format by rememberDraft { mutableStateOf(initialFormat) }; var secret by remember { mutableStateOf("") }; var repeat by remember { mutableStateOf("") }
    // Unchecked rather than checked categories: a category offered later (another format) starts checked.
    var unchecked by rememberDraft { mutableStateOf(emptySet<Category>()) }
    var period by rememberDraft { mutableStateOf(ExportPeriod.ALL) }; var from by rememberDraft { mutableStateOf<LocalDate?>(null) }; var to by rememberDraft { mutableStateOf<LocalDate?>(null) }
    val backup = format == "backup"
    // Documents left out of this backup, chosen at each backup (never kept): each one adds to it.
    var skip by rememberDraft { mutableStateOf(initialSkip) }
    val skipped = snapshot.documents.filter { it.id in skip }
    val profileName = snapshot.profiles.find { it.id == profileId }?.name
    val inDossier = dossierId?.let { id -> snapshot.select(Selection(profileId, dossierId = id)).map { it.category }.toSet() }
    val available = ExportChoice.available(snapshot, profileId, format).filter { inDossier == null || it in inDossier }
    val chosen = available.filterNot { it in unchecked }.toSet()
    val bounds = ExportChoice.bounds(period, LocalDate.now(), from, to)
    val selection = bounds?.let { ExportChoice.selection(profileId, chosen, available, it).copy(dossierId = dossierId) }
    val choiceValid = chosen.isNotEmpty() && selection != null
    val valid = !busy && (if (backup) secret.length >= 12 && secret == repeat else profileName != null && choiceValid)
    // Counts follow the period; the PDF leaves the journal notes out (they have their own export): the total says what the file will hold.
    val counts = snapshot.select(Selection(profileId, dossierId = dossierId, from = bounds?.first.orEmpty(), to = bounds?.second.orEmpty())).groupingBy { it.category }.eachCount()
    val selected = selection?.let { snapshot.select(it) }.orEmpty().let { all -> if (format == "pdf") all.filter { it.category !in Journal.categories } else all }
    // B21: the passphrase stays typed until the page closes, after the file is handed over: a failed attempt is tried again as is.
    FullScreenDialog(if (fixedFormat) exportTitles[format] ?: "Exporter" else "Exporter", onDismiss, confirmLabel = if (failed) ExportProgress.RETRY else "Choisir la destination", confirmEnabled = valid, onConfirm = {
        val chosenSelection = if (backup) Selection(profileId) else selection
        if (valid && chosenSelection != null) onExport(format, chosenSelection, secret.toCharArray(), if (backup) skip else emptySet())
    }, back = back, confirmLeave = false) {
        val blocked = block?.takeIf { backup && failed && it.documentId !in skip }
        if (blocked != null) BackupBlockPanel(blocked, snapshot, busy, onRetry = null, onOpen = onOpen, onWithout = {
            val without = skip + blocked.documentId
            skip = without
            if (valid) onExport(format, Selection(profileId), secret.toCharArray(), without)
        })
        else if (failed) Notice(ExportProgress.FAILED, error = true)
        if (fixedFormat) exportFormats.find { it.first == format }?.let { Text(it.third, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp)) }
        else Section("Format") {
            Column(Modifier.padding(vertical = 4.dp)) { exportFormats.forEach { (id, label, detail) -> RadioRow(label, format == id, { format = id }, detail) } }
        }
        if (!backup) {
            Section("Rubriques") {
                if (available.isEmpty()) Text("Aucun élément à exporter.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                else Column(Modifier.padding(vertical = 4.dp)) {
                    CheckRow("Tout sélectionner", chosen.size == available.size, { on -> unchecked = if (on) emptySet() else available.toSet() })
                    available.forEach { c -> CheckRow(c.label, c in chosen, { on -> unchecked = if (on) unchecked - c else unchecked + c }, supporting = elements(counts[c] ?: 0)) }
                }
            }
            Section("Période") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceField("Période", period.name, ExportPeriod.entries.map { it.name to it.label }) { period = ExportPeriod.valueOf(it) }
                    if (period == ExportPeriod.CUSTOM) {
                        DateField("Du", from, { from = it }, allowClear = true, short = true)
                        DateField("Au", to, { to = it }, allowClear = true, short = true)
                    }
                }
            }
        }
        Text(
            if (backup) "Tout le coffre : ${snapshot.profiles.size} profil${if (snapshot.profiles.size > 1) "s" else ""}, documents et liens." +
                (if (skipped.isEmpty()) "" else " Sauf ${skipped.joinToString(", ") { "« ${it.name} »" }}, illisible${if (skipped.size > 1) "s" else ""} : la sauvegarde dira qu'il manque ${if (skipped.size > 1) "${skipped.size} documents" else "1 document"}.")
            else "${profileName.orEmpty()} · ${selected.size} élément${if (selected.size > 1) "s" else ""} sélectionné${if (selected.size > 1) "s" else ""}",
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 8.dp),
        )
        if (backup) {
            SecretField(secret, { secret = it })
            SecretField(repeat, { repeat = it }, label = "Confirmer la phrase secrète")
            val hint = when {
                secret.isNotEmpty() && secret.length < 12 -> "Encore ${12 - secret.length} caractère(s) au minimum."
                repeat.isNotEmpty() && repeat != secret -> "Les deux phrases ne correspondent pas."
                else -> "Au moins 12 caractères. Sans cette phrase, la sauvegarde est irrécupérable."
            }
            Text(hint, style = MaterialTheme.typography.bodySmall, color = if (secret.isNotEmpty() && !valid && !busy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            if (available.isNotEmpty() && !choiceValid) Notice("Choisissez au moins une rubrique et une période valide.", error = true)
            Notice(READABLE, icon = Icons.Outlined.LockOpen)
        }
    }
}
