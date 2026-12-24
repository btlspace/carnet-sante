package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.ZoneId

/** What the « Ajouter » sheet leads to (rule 14): a daily note, a record of a category, or a document. */
sealed interface AddChoice {
    data object Intake : AddChoice
    data object Measure : AddChoice
    data object Mood : AddChoice
    data object Night : AddChoice
    data class Baby(val category: Category) : AddChoice
    data object Appointment : AddChoice
    data class Record(val category: Category) : AddChoice
    data object Pregnancy : AddChoice
    data object Practitioner : AddChoice
    /** « Scanner un document »: a photo or a PDF, read on the phone. */
    data object ScanDocument : AddChoice
    data object Qr : AddChoice
}

/** One tile of the sheet: its words, its illustration on the vivid tone of its category, and where it leads. */
private class AddTile(val label: String, val icon: ImageVector, val tone: @Composable () -> Tone, val choice: AddChoice)

/**
 * The one « Ajouter » sheet of the three tabs (mockup board Ajouter, rule 14): « Pour aujourd'hui » (prise, mesure, humeur,
 * nuit; for a baby, repas and couche instead of humeur and nuit; for an animal, prise and mesure), « Dans le carnet » (one
 * illustrated tile per rubrique, the icons of the Carnet tab) and « Depuis un document » (« Scanner un document », QR code).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AddSheet(daily: Boolean, baby: Boolean, pregnancy: Boolean, onDismiss: () -> Unit, onChoice: (AddChoice) -> Unit) {
    val today = buildList {
        if (baby) {
            add(AddTile("Repas", BabyGlyphs.Drop, { Category.FEEDING.tone() }, AddChoice.Baby(Category.FEEDING)))
            add(AddTile("Couche", BabyGlyphs.Diaper, { Category.DIAPER.tone() }, AddChoice.Baby(Category.DIAPER)))
        }
        add(AddTile("Prise", Icons.Outlined.Medication, { Category.INTAKE.tone() }, AddChoice.Intake))
        add(AddTile("Mesure", Icons.Outlined.MonitorHeart, { Category.MEASURE.tone() }, AddChoice.Measure))
        if (daily) {
            add(AddTile("Humeur", Icons.Outlined.Mood, { Category.MOOD.tone() }, AddChoice.Mood))
            add(AddTile("Nuit", Icons.Outlined.Bedtime, { Category.SLEEP.tone() }, AddChoice.Night))
        }
    }
    val record = { c: Category, label: String -> AddTile(label, c.icon, { c.tone() }, AddChoice.Record(c)) }
    val carnet = buildList {
        add(AddTile("Rendez-vous", Icons.Outlined.EventAvailable, { Category.CONSULTATION.tone() }, AddChoice.Appointment))
        add(record(Category.CONSULTATION, "Consultation"))
        add(record(Category.PRESCRIPTION, "Ordonnance"))
        add(record(Category.LAB, "Bilan sanguin"))
        add(record(Category.EXAM, "Examen"))
        add(record(Category.VACCINE, "Vaccin"))
        add(record(Category.ALLERGY, "Allergie"))
        add(record(Category.TREATMENT, "Traitement"))
        add(record(Category.CONDITION, "Antécédent"))
        add(record(Category.FAMILY, "Antécédent familial"))
        add(AddTile("Document", Category.DOCUMENT.icon, { Category.DOCUMENT.tone() }, AddChoice.ScanDocument))
        add(AddTile("Soignant ou lieu", DirectoryKind.PRACTITIONER.icon, { DirectoryKind.PRACTITIONER.tone() }, AddChoice.Practitioner))
        if (pregnancy) add(AddTile("Grossesse", Icons.Outlined.FavoriteBorder, { Category.CONDITION.tone() }, AddChoice.Pregnancy))
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        // Opened whole and scrollable: a short or landscape screen reaches every tile.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Ajouter", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() })
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Fermer") }
            }
            SheetLabel("Pour aujourd'hui")
            TileGrid(today, columns = 4, onChoice)
            SheetLabel("Dans le carnet")
            TileGrid(carnet, columns = 3, onChoice)
            SheetLabel("Depuis un document")
            CarnetCard(onClick = { onChoice(AddChoice.ScanDocument) }) {
                ListRow("Scanner un document", supporting = "Photo ou PDF · ordonnance, bilan, compte rendu", leading = { IconBadge(Icons.Outlined.DocumentScanner, Category.INTAKE.tone()) })
            }
            CarnetCard(onClick = { onChoice(AddChoice.Qr) }) {
                ListRow("Scanner un QR code", supporting = "Certificat de vaccination, résumé de santé", leading = { IconBadge(Icons.Outlined.QrCodeScanner, Category.INTAKE.tone()) })
            }
        }
    }
}

@Composable private fun SheetLabel(text: String) =
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 6.dp))

/** Tiles [columns] per row, as tall as the tallest of their row (a label on two lines). */
@Composable private fun TileGrid(tiles: List<AddTile>, columns: Int, onChoice: (AddChoice) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(columns).forEach { line ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { tile ->
                    Surface(onClick = { onChoice(tile.choice) }, modifier = Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Column(Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconBadge(tile.icon, tile.tone())
                            Text(tile.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
                        }
                    }
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * The sheet and what it opens, for the tab that shows « Ajouter »: the form of the tile chosen, « Scanner un document » or
 * the QR code scanner. [onDone] once the sheet or its form is closed.
 */
@Composable fun AddFlow(ui: UiState, vm: CarnetViewModel, @Suppress("UNUSED_PARAMETER") onPick: (String) -> Unit, onAllowNotifications: () -> Unit, onDone: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now()
    var choice by rememberDraft { mutableStateOf<AddChoice?>(null) }
    var measureType by rememberDraft { mutableStateOf<String?>(null) }
    val baby = remember(ui.snapshot, ui.selectedProfile) { BabyHomeData.of(ui.snapshot, ui.selectedProfile, today, zone) != null }
    val daily = HomeData.daily(ui.snapshot, ui.selectedProfile) && !baby
    val treatments = remember(ui.snapshot, ui.selectedProfile) { HealthData.current(ui.snapshot, ui.selectedProfile, Category.TREATMENT) }
    when (val c = choice) {
        null -> AddSheet(daily, baby, pregnancyOffered(ui), onDismiss = onDone) { picked ->
            when (picked) {
                AddChoice.ScanDocument -> { onDone(); vm.openScan() }
                AddChoice.Qr -> { onDone(); vm.openScanner() }
                else -> choice = picked
            }
        }
        AddChoice.Intake -> IntakeForm(null, treatments, null, onDismiss = onDone) { if (vm.saveEntry(it)) onDone() }
        AddChoice.Mood -> MoodForm(null, null, onDismiss = onDone) { if (vm.saveEntry(it)) onDone() }
        AddChoice.Night -> {
            val night = remember(ui.snapshot, ui.selectedProfile) { Sleep.night(ui.snapshot, ui.selectedProfile, today, zone) }
            val prior = night?.note
            SleepNoteForm(prior, today, night, noteFor = { Sleep.night(ui.snapshot, ui.selectedProfile, it, zone)?.note }, onDismiss = onDone) {
                if (vm.saveEntry(it, prior)) onDone()
            }
        }
        AddChoice.Measure -> {
            val type = measureType
            if (type == null) AddMeasureSheet(onDismiss = onDone) { measureType = it }
            else EntryForm(null, if (type in HealthData.activityTypes) Category.ACTIVITY else Category.MEASURE, onDismiss = onDone, fixedMeasure = type,
                notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { if (vm.saveEntry(it)) onDone() }
        }
        is AddChoice.Baby -> VaultBabyForm(null, c.category, ui.selectedProfile, ui, vm, onClose = onDone)
        AddChoice.Appointment -> VaultEntryForm(null, ui, vm, onClose = onDone, initialCategory = Category.CONSULTATION,
            initialInput = ClinicalInput(Category.CONSULTATION, "", today.plusDays(1).toString()), onAllowNotifications = onAllowNotifications)
        is AddChoice.Record -> VaultEntryForm(null, ui, vm, onClose = onDone, initialCategory = c.category, onAllowNotifications = onAllowNotifications)
        AddChoice.Pregnancy -> VaultPregnancyForm(null, ui.selectedProfile, vm) { onDone() }
        AddChoice.Practitioner -> DirectoryForm(null, DirectoryKind.PRACTITIONER, ui.selectedProfile, ui.snapshot.directory, animal = ui.snapshot.isAnimal(ui.selectedProfile),
            onDismiss = onDone) { item, _ -> if (vm.saveDirectoryItem(item)) onDone() }
        AddChoice.ScanDocument, AddChoice.Qr -> LaunchedEffect(Unit) { onDone() }
    }
}
