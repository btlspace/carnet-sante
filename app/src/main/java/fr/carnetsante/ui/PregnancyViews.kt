package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.EntryExtras
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId

/** What Accueil shows of an ongoing pregnancy (mockup « Accueil, grossesse en cours », rule 38). [visits] are the appointments of its steps. */
data class PregnancyHome(val entryId: String, val weeks: String, val line: String, val progress: List<Float>, val next: String?, val visits: Set<String>, val description: String)

/** Whether « Ajouter » offers « Grossesse » for the selected profile: a person not noted as male, without a pregnancy going on. */
fun pregnancyOffered(ui: UiState): Boolean = ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.let { Pregnancy.offered(ui.snapshot, it) } == true

object PregnancyUi {
    private fun short(day: LocalDate) = Dates.display(day.toString(), short = true)

    /** The section of Accueil for [profileId] on [today], or null without an ongoing pregnancy. */
    fun home(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId): PregnancyHome? {
        val entry = Pregnancy.current(snapshot, profileId) ?: return null
        val data = Pregnancy.data(entry) ?: return null
        val views = Pregnancy.views(snapshot, entry, today, zone)
        val next = Pregnancy.next(views)?.let { v ->
            when (v.state) {
                StepState.BOOKED -> v.day?.let { "${v.step.label} · ${short(it)}" } ?: v.step.label
                StepState.TO_BOOK -> "${v.step.label} · à prendre avant le ${short(v.to)}"
                else -> v.step.label
            }
        }
        val weeks = Pregnancy.weeksText(data.start, today)
        val line = "${Pregnancy.monthText(data.start, today)} · terme prévu le ${short(Pregnancy.due(data.start))}"
        return PregnancyHome(entry.id, weeks, line, Pregnancy.progress(data.start, today), next,
            views.filter { it.state == StepState.BOOKED || it.state == StepState.TO_BOOK }.mapNotNull { it.entry?.id }.toSet(),
            "Grossesse, $weeks, $line" + next?.let { ", prochaine étape : $it" }.orEmpty())
    }

    /** Weight and blood pressure since the start of the pregnancy (measures already in the carnet): the last value, its day and, for the weight, the change since the first one. */
    fun tiles(snapshot: Snapshot, profileId: String, start: LocalDate, end: LocalDate?, zone: ZoneId): List<HomeTile> = listOf("Weight", "BloodPressure").mapNotNull { type ->
        val list = HealthData.series(snapshot, profileId, type).filter { e -> HealthData.day(e, zone)?.let { !it.isBefore(start) && (end == null || !it.isAfter(end)) } == true }
        val last = list.firstOrNull() ?: return@mapNotNull null
        val day = HealthData.day(last, zone) ?: return@mapNotNull null
        val points = HealthData.chartPoints(list.take(2000), zone)
        val change = if (type == "Weight" && points.size >= 2) (points.last().second.first() - points.first().second.first()).let { d ->
            " · ${if (d < 0) "−" else "+"} ${HealthData.number(kotlin.math.abs(d), 1)} kg"
        } else ""
        HomeTile(type, HealthData.summary(last), short(day) + change, points)
    }

    /** « 6 étapes · à partir du 14 janv. », « En cours · 1 faite sur 6 », « 6 faites sur 6 »: the line under a trimester's name. */
    fun groupLine(views: List<StepView>, today: LocalDate, current: Boolean): String {
        val n = views.size
        val done = views.count { it.state == StepState.DONE }
        val steps = if (n == 1) "1 étape" else "$n étapes"
        val count = when (done) { 0 -> steps; 1 -> "1 faite sur $n"; else -> "$done faites sur $n" }
        val from = views.minOfOrNull { it.from }
        return when {
            current -> "En cours · $count"
            done == 0 && from != null && from.isAfter(today) && views.first().step.group != StepGroup.AFTER -> "$steps · à partir du ${short(from)}"
            else -> count
        }
    }
}

/** The three-part bar of the trimesters (mockup « Suivi de grossesse »): each part filled as far as the pregnancy has gone. Decorative: the text beside it says the same. */
@Composable fun TrimesterBar(progress: List<Float>, modifier: Modifier = Modifier, labels: Boolean = true) {
    val tone = Category.CONDITION.tone()
    Row(modifier.fillMaxWidth().clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("1er trimestre", "2e trimestre", "3e trimestre").forEachIndexed { index, label ->
            val part = progress.getOrElse(index) { 0f }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(tone.container)) {
                    if (part > 0f) Box(Modifier.fillMaxWidth(part).fillMaxHeight().clip(CircleShape).background(tone.content))
                }
                if (labels) Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    color = if (part > 0f) tone.content else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** « Grossesse » on Accueil: how far it is, the due date, the trimesters and the next step; it opens the follow-up page. */
@Composable fun HomePregnancy(home: PregnancyHome, onOpen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Grossesse")
        CarnetCard(onClick = onOpen) {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = home.description }) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).clearAndSetSemantics { }) {
                        Text(home.weeks, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        MiddleText(home.line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
                TrimesterBar(home.progress, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp))
                if (home.next != null) {
                    RowDivider()
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).clearAndSetSemantics { }) {
                        Text("Prochaine étape", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MiddleText(home.next, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    }
                }
            }
        }
    }
}

/** The round mark that opens a step's row: its state, said by shape and icon as well as colour. */
@Composable private fun StepBadge(state: StepState) {
    val scheme = MaterialTheme.colorScheme
    val amber = Category.CONSULTATION.tone()
    val size = Modifier.size(36.dp).clearAndSetSemantics { }
    when (state) {
        StepState.DONE -> Box(size.background(scheme.primaryContainer, CircleShape), Alignment.Center) { Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = scheme.onPrimaryContainer) }
        StepState.BOOKED -> Box(size.background(amber.container, CircleShape), Alignment.Center) { Icon(Icons.Outlined.EventAvailable, null, Modifier.size(20.dp), tint = amber.content) }
        StepState.TO_BOOK -> Box(size.drawBehind {
            val stroke = 1.5.dp.toPx()
            drawCircle(amber.content, radius = (this.size.minDimension - stroke) / 2, style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
        }, Alignment.Center) { Icon(Icons.Outlined.Call, null, Modifier.size(18.dp), tint = amber.content) }
        StepState.CURRENT -> Box(size.border(2.dp, scheme.primary, CircleShape), Alignment.Center) { Box(Modifier.size(8.dp).background(scheme.primary, CircleShape)) }
        StepState.UPCOMING -> Box(size.border(2.dp, scheme.outlineVariant, CircleShape), Alignment.Center) { Box(Modifier.size(6.dp).background(scheme.onSurfaceVariant, CircleShape)) }
        StepState.UNRECORDED -> Box(size.border(2.dp, scheme.outlineVariant, CircleShape))
        StepState.SKIPPED -> Box(size.background(scheme.surfaceContainerHigh, CircleShape), Alignment.Center) { Icon(Icons.Outlined.Remove, null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant) }
    }
}

/** A trimester of the calendar: its name and count, folded or unfolded. */
@Composable private fun GroupHeader(label: String, line: String, expanded: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) "Replier" else "Déplier", onClick = onToggle)
        .semantics { stateDescription = if (expanded) "Déplié" else "Replié" }.heightIn(min = 60.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The form of a pregnancy (mockup « Saisie d'une grossesse »): one date, the one the person knows, and the two others
 * computed under it; then the number of babies, who follows it and notes. A date corrected later keeps what was noted on the steps.
 */
@Composable fun PregnancyForm(prior: Entry?, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit) {
    val known = remember(prior) { prior?.let(Pregnancy::data) }
    val today = LocalDate.now()
    var basis by rememberSaveable { mutableStateOf(known?.basis ?: PregnancyBasis.LMP) }
    val initialDate = remember(prior) { known?.let { Pregnancy.entered(it.basis, it.start) } }
    var date by remember { mutableStateOf(initialDate) }
    var babies by rememberSaveable { mutableIntStateOf((known?.babies ?: 1).coerceIn(1, 3)) }
    var practitioner by rememberSaveable { mutableStateOf(prior?.practitioner.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(prior?.notes.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    val changed = LocalFormChanged.current
    // The date read back for a due date can differ by a day from the start it was computed from: left untouched, the start is kept.
    val start = date?.let { d -> if (known != null && basis == known.basis && d == initialDate) known.start else Pregnancy.start(basis, d) }
    fun save() {
        val s = start ?: run { error = "Indiquez une date."; return }
        // A pregnancy already noted keeps a start that has become older than the bound: only a new date is checked.
        if (s != known?.start) Pregnancy.startError(s, today)?.let { error = it; return }
        onSave(Pregnancy.input(s, basis, babies, practitioner, notes, prior))
    }
    FullScreenDialog("Grossesse", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Je connais", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                PregnancyBasis.entries.forEachIndexed { index, b ->
                    SegmentedButton(selected = basis == b, onClick = { if (basis != b) { changed(); date = start?.let { Pregnancy.entered(b, it) }; basis = b; error = null } },
                        shape = SegmentedButtonDefaults.itemShape(index, PregnancyBasis.entries.size), icon = {}) { Text(b.label, maxLines = 2, style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
        DateField(basis.dateLabel, date, { date = it; error = null }, pastOnly = basis != PregnancyBasis.DUE,
            supporting = "La date pourra être corrigée après l'échographie du 1er trimestre.")
        error?.let { Notice(it, error = true) }
        if (start != null && (start == known?.start || Pregnancy.startError(start, today) == null)) {
            val tone = Category.CONDITION.tone()
            Surface(color = tone.container.copy(alpha = 0.5f).compositeOver(MaterialTheme.colorScheme.background), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Column {
                    if (basis != PregnancyBasis.CONCEPTION) { FactRow("Début de grossesse", Dates.display(start.toString(), short = true)); RowDivider() }
                    if (basis != PregnancyBasis.DUE) { FactRow("Terme prévu", Dates.display(Pregnancy.due(start).toString(), short = true)); RowDivider() }
                    FactRow("Aujourd'hui", "${Pregnancy.weeksText(start, today)} · ${Pregnancy.monthText(start, today)}")
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Nombre de bébés", style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(1 to "1", 2 to "2", 3 to "3 ou plus").forEachIndexed { index, (n, label) ->
                    SegmentedButton(selected = babies == n, onClick = { if (babies != n) changed(); babies = n }, shape = SegmentedButtonDefaults.itemShape(index, 3)) { Text(label) }
                }
            }
        }
        SuggestField("Suivie par (facultatif)", practitioner, { practitioner = it }, LocalDirectoryNames.current.practitioners)
        Field("Notes (facultatif)", notes, { notes = it }, lines = 3)
    }
}

/**
 * [PregnancyForm] wired to the vault: a new pregnancy goes in [profileId], an edited one stays in its own profile.
 * [onClose] runs once it is saved; a save refused because another operation is running keeps the form open.
 */
@Composable fun VaultPregnancyForm(prior: Entry?, profileId: String, vm: CarnetViewModel, onClose: () -> Unit) {
    PregnancyForm(prior, onDismiss = onClose) { input -> if (vm.saveEntry(input, prior, EntryExtras(profileId = profileId))) onClose() }
}

/**
 * The follow-up page of a pregnancy (mockup « Suivi de grossesse », rule 38): a band with how far it is and the due date,
 * the calendar of the steps by trimester (the current one unfolded), weight and blood pressure since its start, its linked
 * records, its facts, where the landmarks come from, then « Fin de grossesse ». A closed pregnancy reads the same, without
 * the progress. An imported one is read only.
 */
@Composable fun PregnancyPage(entry: Entry, ui: UiState, vm: CarnetViewModel, onDismiss: () -> Unit, onAllowNotifications: () -> Unit = {}) {
    val data = remember(entry) { Pregnancy.data(entry) } ?: return
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now()
    val ongoing = Pregnancy.ongoing(entry)
    val editable = entry.source == Source.MANUAL
    val views = remember(ui.snapshot, entry, today) { Pregnancy.views(ui.snapshot, entry, today, zone) }
    val related = remember(ui.snapshot, entry) { ui.snapshot.relatedTo(entry.id) }
    val practitionerCard = remember(ui.snapshot, entry) { Directory.practitionerOf(ui.snapshot, entry) }
    var editing by remember { mutableStateOf(false) }; var confirm by remember { mutableStateOf(false) }; var closing by remember { mutableStateOf(false) }
    var stepCode by remember { mutableStateOf<String?>(null) }
    // A step being turned into an appointment, or linked to a record of the carnet.
    var booking by remember { mutableStateOf<StepView?>(null) }; var linkingStep by remember { mutableStateOf<StepView?>(null) }
    var openedRelated by remember { mutableStateOf<String?>(null) }; var editingRelated by remember { mutableStateOf<Entry?>(null) }
    var newRelated by remember { mutableStateOf<Category?>(null) }; var linking by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<DirectoryCard?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    val pick = LocalPicker.current
    // The trimester going on is unfolded; a closed pregnancy opens folded, unless its steps after the birth are still running.
    val currentGroup = when {
        !ongoing -> StepGroup.AFTER.takeIf { g -> views.any { it.step.group == g && (it.state == StepState.CURRENT || it.state == StepState.UPCOMING || it.state == StepState.BOOKED || it.state == StepState.TO_BOOK) } }
        Pregnancy.month(data.start, today) > 9 -> StepGroup.AFTER
        else -> StepGroup.entries[Pregnancy.trimester(data.start, today) - 1]
    }
    var expanded by rememberSaveable(entry.id) { mutableStateOf(setOfNotNull(currentGroup?.name)) }
    fun mark(mark: StepMark, link: String? = null) { vm.saveEntry(Pregnancy.withMark(entry, mark), entry, EntryExtras(links = setOfNotNull(link))) }

    FullScreenDialog("", onDismiss, back = true, actions = {
        if (editable) IconButton(onClick = { editing = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Edit, "Modifier") }
        IconButton(onClick = { confirm = true }, enabled = !ui.busy) { Icon(Icons.Outlined.DeleteOutline, "Supprimer du carnet") }
    }) {
        val tone = Category.CONDITION.tone()
        Surface(color = tone.container.copy(alpha = 0.5f).compositeOver(MaterialTheme.colorScheme.background), shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconBadge(Icons.Outlined.FavoriteBorder, tone, 40.dp)
                    Text(if (ongoing) "Grossesse en cours" else "Grossesse", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = tone.content)
                }
                if (ongoing) {
                    Text(Pregnancy.weeksText(data.start, today), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp).semantics { heading() })
                    Text("${Pregnancy.monthText(data.start, today)} · ${Pregnancy.trimesterText(data.start, today)}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    TrimesterBar(Pregnancy.progress(data.start, today), Modifier.padding(top = 16.dp))
                    HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 14.dp), color = tone.content.copy(alpha = 0.2f))
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Terme prévu", style = MaterialTheme.typography.bodySmall)
                            Text(Dates.display(Pregnancy.due(data.start).toString(), short = true), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(Pregnancy.dueIn(data.start, today).replaceFirstChar { it.titlecase(java.util.Locale.FRENCH) }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.Bottom))
                    }
                } else {
                    val end = data.end?.let { Dates.display(it.toString(), short = true) }
                    Text(if (end != null) "Terminée le $end" else "Terminée", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp).semantics { heading() })
                    Text("Commencée le ${Dates.display(data.start.toString(), short = true)}", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (!entry.active) Notice("Supprimé à la source : l'historique est conservé dans le carnet.", error = true)

        Section("Calendrier du suivi") {
            val groups = StepGroup.entries.map { g -> g to views.filter { it.step.group == g } }.filter { it.second.isNotEmpty() }
            groups.forEachIndexed { index, (group, list) ->
                if (index > 0) RowDivider()
                val open = group.name in expanded
                GroupHeader(group.label, PregnancyUi.groupLine(list, today, current = ongoing && group == currentGroup), open) { expanded = if (open) expanded - group.name else expanded + group.name }
                // What does not concern her goes last, greyed.
                if (open) list.sortedBy { it.state == StepState.SKIPPED }.forEach { view ->
                    RowDivider()
                    val text = Pregnancy.stateText(view, today)
                    ListRow(view.step.label, supporting = text, strong = false, onClick = { stepCode = view.step.code }, leading = { StepBadge(view.state) },
                        modifier = if (view.state == StepState.SKIPPED) Modifier.semantics { stateDescription = "Sans objet" } else Modifier)
                }
            }
        }

        val tiles = remember(ui.snapshot, entry) { PregnancyUi.tiles(ui.snapshot, entry.profileId, data.start, data.end, zone) }
        if (tiles.isNotEmpty()) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel(if (ongoing) "Depuis le début de la grossesse" else "Pendant la grossesse")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                tiles.forEach { TileCard(it, Modifier.weight(1f), onClick = null) }
                if (tiles.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        if (editable || related.isNotEmpty()) RelatedSection(entry, related, onOpen = { openedRelated = it.id }, onUnlink = { vm.unrelate(entry.id, it.id) },
            onAddNew = { newRelated = it }, onLinkExisting = { linking = true }, enabled = !ui.busy, addable = editable)

        // As on any record: PDFs can be joined at any time, each opens in the secure viewer and is removed after a confirmation.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("Documents")
            val files = entry.attachmentIds.map { id -> ui.snapshot.documents.find { it.id == id }.let { (it?.name ?: "Document") to (it?.size ?: 0L) } }
            AttachmentSection(files, onAdd = { pick("attach:${entry.id}") }, onRemove = { removing = entry.attachmentIds[it] }, enabled = !ui.busy,
                onOpen = { vm.viewDocument(entry.attachmentIds[it], entry.profileId) })
        }

        Section("Informations") {
            if (data.basis == PregnancyBasis.LMP) { FactRow("Dernières règles", Dates.display(Pregnancy.lastPeriod(data.start).toString(), short = true)); RowDivider() }
            FactRow("Début de grossesse", Dates.display(data.start.toString(), short = true))
            if (data.babies > 1) { RowDivider(); FactRow("Nombre de bébés", if (data.babies >= 3) "3 ou plus" else "2") }
            if (entry.practitioner.isNotBlank()) {
                RowDivider()
                val card = practitionerCard
                if (card != null) ListRow(entry.practitioner, overline = "Suivie par", strong = false, onClick = { opened = card }) else FactRow("Suivie par", entry.practitioner)
            }
            if (entry.source != Source.MANUAL) { RowDivider(); FactRow("Source", listOf(entry.source.label, entry.sourceLabel).filter { it.isNotBlank() }.distinct().joinToString(" · ")) }
        }
        if (entry.notes.isNotBlank()) Section("Notes") { ReadText(entry.notes) }
        Text("Les étapes sont des repères, calculés à partir de vos dates d'après ${Pregnancy.SOURCE}. Votre médecin ou votre sage-femme adapte le suivi à votre situation.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        if (ongoing && editable) OutlinedButton(onClick = { closing = true }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Fin de grossesse") }
    }

    stepCode?.let { code ->
        views.find { it.step.code == code }?.let { view ->
            StepSheet(view, weeks = if (ongoing) Pregnancy.weeksText(data.start, today) else null, today = today, enabled = editable && !ui.busy, editable = editable,
                onDismiss = { stepCode = null },
                onBook = { stepCode = null; booking = view },
                onDone = { stepCode = null; mark(StepMark(code, Pregnancy.DONE, today.toString(), view.mark?.ref)) },
                onLink = { stepCode = null; linkingStep = view },
                onSkip = { stepCode = null; mark(StepMark(code, Pregnancy.SKIPPED, ref = view.mark?.ref)) },
                // Back to what its dates and its link say.
                onReset = { stepCode = null; mark(StepMark(code, ref = view.mark?.ref)) },
                onOpenLinked = { stepCode = null; openedRelated = view.entry?.id },
                onUnlink = { stepCode = null; mark(StepMark(code, view.mark?.state.orEmpty(), view.mark?.date.orEmpty())) })
        }
    }
    booking?.let { view ->
        // An appointment to book, named after the step, due before the end of its period when that is still ahead.
        val deadline = view.to.takeIf { !it.isBefore(today) }?.toString().orEmpty()
        VaultEntryForm(null, ui, vm, onClose = { booking = null }, initialCategory = Category.CONSULTATION, onAllowNotifications = onAllowNotifications,
            initialInput = ClinicalInput(Category.CONSULTATION, view.step.label, today.toString(), practitioner = if (view.step.code.startsWith("consult")) entry.practitioner else "",
                details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to deadline)),
            relatedTo = entry.id, profileId = entry.profileId, pregnancyStep = entry.id to view.step.code)
    }
    linkingStep?.let { view ->
        RelatedPicker(remember(ui.snapshot, entry) { HealthData.carnetRecords(ui.snapshot, entry.profileId, entry.id) }, title = "Relier à : ${view.step.label}",
            onDismiss = { linkingStep = null }, enabled = !ui.busy, onPick = { record ->
                mark(StepMark(view.step.code, view.mark?.state.orEmpty(), view.mark?.date.orEmpty(), Appointments.refOf(record)), link = record.id)
                linkingStep = null
            })
    }
    if (editing) VaultPregnancyForm(entry, entry.profileId, vm) { editing = false }
    if (closing) EndSheet(data.start, today, entry.notes, enabled = !ui.busy, onDismiss = { closing = false }) { end, birth, notes ->
        if (vm.saveEntry(Pregnancy.closed(entry, end, birth, notes), entry)) closing = false
    }
    newRelated?.let { c ->
        VaultEntryForm(null, ui, vm, onClose = { newRelated = null }, initialCategory = c, initialInput = HealthData.linkedInput(entry, c), relatedTo = entry.id, profileId = entry.profileId)
    }
    if (linking) RelatedPicker(remember(ui.snapshot, entry) { HealthData.relatedCandidates(ui.snapshot, entry) },
        onPick = { vm.relate(entry.id, it.id); linking = false }, onDismiss = { linking = false }, enabled = !ui.busy,
        suggestions = remember(ui.snapshot, entry) { HealthData.linkSuggestions(ui.snapshot, entry) })
    openedRelated?.let { id ->
        ui.snapshot.entries.find { it.id == id }?.let { other -> EntryDetails(other, ui, vm, onDismiss = { openedRelated = null }, onEdit = { editingRelated = other; openedRelated = null }, onAllowNotifications = onAllowNotifications) }
    }
    editingRelated?.let { e -> VaultEntryForm(e, ui, vm, onClose = { editingRelated = null }) }
    opened?.let { c -> OpenedCard(c, entry.profileId, ui, vm, onDismiss = { opened = null }, onAllowNotifications = onAllowNotifications) }
    removing?.let { id ->
        val name = ui.snapshot.documents.find { it.id == id }?.name ?: "Ce document"
        Confirm("Retirer ce PDF ?", "« $name » ne sera plus joint à cet élément. Le fichier chiffré est effacé s'il n'est joint à aucun autre élément.", onDismiss = { removing = null }, confirmLabel = "Retirer", destructive = true) { vm.detach(entry.id, id); removing = null }
    }
    if (confirm) Confirm("Supprimer cette grossesse ?", "Le suivi et ses liens seront retirés du carnet. Les rendez-vous et les éléments liés restent dans le carnet.",
        onDismiss = { confirm = false }, confirmLabel = "Supprimer", destructive = true) { vm.deleteEntry(entry.id, false); confirm = false; onDismiss() }
}

/**
 * A step of the follow-up (mockup « Étape du suivi »): its period, what it is in one line, then what can be done with it:
 * book it (an appointment « à prendre »), tick it, link a record of the carnet, or set it aside. A step already noted
 * offers to open its record and to undo. Read only for an imported pregnancy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun StepSheet(view: StepView, weeks: String?, today: LocalDate, enabled: Boolean, editable: Boolean, onDismiss: () -> Unit, onBook: () -> Unit,
    onDone: () -> Unit, onLink: () -> Unit, onSkip: () -> Unit, onReset: () -> Unit, onOpenLinked: () -> Unit, onUnlink: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(view.step.label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text("Du ${Dates.display(view.from.toString(), short = true)} au ${Dates.display(view.to.toString(), short = true)}", style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
                Text(listOfNotNull(view.step.period, weeks?.let { "vous êtes à $it" }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(view.step.hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                if (view.state == StepState.DONE || view.state == StepState.SKIPPED || view.entry != null)
                    Text(Pregnancy.stateText(view, today), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
            }
            val linked = view.entry
            val marked = view.mark?.state.orEmpty()
            if (linked != null) ActionItem(Icons.AutoMirrored.Outlined.OpenInNew, if (Appointments.isVisit(linked)) "Ouvrir le rendez-vous" else "Ouvrir l'élément relié", supporting = linked.title, onClick = onOpenLinked)
            if (editable) {
                if (linked == null && marked.isEmpty()) Button(onClick = onBook, enabled = enabled, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp).heightIn(min = 52.dp)) {
                    Icon(Icons.Outlined.CalendarToday, null); Spacer(Modifier.width(8.dp)); Text("Prendre rendez-vous")
                }
                if (marked != Pregnancy.DONE && view.state != StepState.DONE) ActionItem(Icons.Outlined.Check, "C'est fait", enabled = enabled, onClick = onDone)
                if (linked == null) ActionItem(Icons.Outlined.Link, "Relier un élément du carnet", enabled = enabled, onClick = onLink)
                else ActionItem(Icons.Outlined.LinkOff, "Retirer le lien de cette étape", supporting = "L'élément reste dans le carnet et dans les éléments liés.", enabled = enabled, onClick = onUnlink)
                when (marked) {
                    Pregnancy.DONE -> ActionItem(Icons.AutoMirrored.Outlined.Undo, "Annuler « C'est fait »", enabled = enabled, onClick = onReset)
                    Pregnancy.SKIPPED -> ActionItem(Icons.AutoMirrored.Outlined.Undo, "Rétablir cette étape", enabled = enabled, onClick = onReset)
                    else -> if (linked == null) ActionItem(Icons.Outlined.Remove, "Sans objet pour moi", enabled = enabled, onClick = onSkip)
                }
            }
        }
    }
}

/** « Fin de grossesse »: a date, today by default; « Naissance » and a note are optional, and nothing asks why. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EndSheet(start: LocalDate, today: LocalDate, priorNotes: String, enabled: Boolean, onDismiss: () -> Unit, onSave: (LocalDate, Boolean, String) -> Unit) {
    var end by remember { mutableStateOf(today) }
    var birth by rememberSaveable { mutableStateOf(false) }
    var notes by rememberSaveable { mutableStateOf(priorNotes) }
    val error = Pregnancy.endError(start, end, today)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Fin de grossesse", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() })
            Text("La grossesse passe dans vos antécédents, avec son calendrier et ses éléments liés.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            DateField("Date", end, { if (it != null) end = it })
            if (error != null) Notice(error, error = true)
            CarnetCard { CheckRow("Naissance", birth, { birth = it }, supporting = "Facultatif. Garde les deux étapes d'après la naissance, comptées à partir de cette date.") }
            Field("Notes (facultatif)", notes, { notes = it }, lines = 2)
            Button(onClick = { onSave(end, birth, notes) }, enabled = enabled && error == null, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Enregistrer") }
        }
    }
}
