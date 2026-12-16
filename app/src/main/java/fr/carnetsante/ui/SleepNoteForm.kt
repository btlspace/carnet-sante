package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import fr.carnetsante.SleepDiaryDoc
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The note of one night: its wake-up date, what the phone recorded (read only), the hours of the sleep diary (bedtime,
 * lights off, falling asleep, awakenings, wake-up, getting up, then the sleepiness and naps of the day), the quality and
 * notes (mockup « Ma nuit : carnet du sommeil »). No hour is required; a note needs the quality or at least one hour. One
 * note per night: [noteFor] gives the note already saved for a date, and another one than [prior] is refused. [night]
 * describes [wakeDate]; when another date is chosen, the summary is hidden rather than shown for the wrong night.
 */
@Composable fun SleepNoteForm(prior: Entry?, wakeDate: LocalDate, night: Night?, noteFor: (LocalDate) -> Entry?, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val initial = remember(prior) { SleepDiaries.of(prior)?.let { SleepDiaries.clocks(it, zone) } ?: DiaryClocks() }
    var day by rememberDraft { mutableStateOf(prior?.date?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: wakeDate) }
    var level by rememberDraft { mutableStateOf(prior?.let(Journal::level)) }
    var note by rememberDraft { mutableStateOf(prior?.notes.orEmpty()) }
    var clocks by rememberDraft { mutableStateOf(initial) }
    var error by rememberDraft { mutableStateOf("") }
    fun edit(change: DiaryClocks) { clocks = change; error = "" }

    fun save() {
        if (noteFor(day)?.let { it.id != prior?.id } == true) { error = "Une note existe déjà pour cette nuit : modifiez-la depuis l'historique."; return }
        // Untouched hours keep their stored instants and offsets, without being placed again by the clock: they stay valid
        // even when the phone has changed time zone since.
        val kept = prior?.takeIf { clocks == initial && day.toString() == it.date.take(10) }
        val details = if (kept != null) SleepDiaries.details(kept) else {
            val diary = try { SleepDiaries.resolve(day, clocks, zone) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez les heures."; return }
            SleepDiaries.details(diary, zone)
        }
        if (level == null && details.isEmpty()) { error = "Choisissez la qualité de la nuit ou notez au moins une heure."; return }
        val input = ClinicalInput(Category.SLEEP, prior?.title?.ifBlank { null } ?: "Nuit", day.toString(), notes = note.trim(), value = level?.toString().orEmpty(), details = details)
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input); onSave(input) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie." }
    }

    FullScreenDialog("Ma nuit", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        val changed = LocalFormChanged.current
        if (error.isNotEmpty()) Notice(error, error = true)
        DateField("Date du réveil", day, { if (it != null) { day = it; error = "" } }, supporting = JournalData.nightLabel(day), short = true)
        if (day == wakeDate) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("Sommeil enregistré")
            CarnetCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NightSummary(night)
                    val sources = night?.sessions.orEmpty().map { it.sourceLabel.ifBlank { it.source.label } }.distinct()
                    if (sources.isNotEmpty()) Text("Source : ${sources.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // The phone's first sleep and last wake fill the two hours it can know; the others stay to be noted.
                    night?.let { Sleep.bounds(it, zone) }?.let { (asleep, awake) ->
                        OutlinedButton(onClick = {
                            changed(); edit(clocks.copy(onset = asleep.atZone(zone).toLocalTime().withSecond(0).withNano(0), wake = awake.atZone(zone).toLocalTime().withSecond(0).withNano(0)))
                        }) { Text("Reprendre ces heures") }
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Le soir")
            NightHourField("Coucher", clocks.bed, LocalTime.of(23, 0)) { edit(clocks.copy(bed = it)) }
            NightHourField("Extinction des lumières", clocks.lightsOff, clocks.bed ?: LocalTime.of(23, 0)) { edit(clocks.copy(lightsOff = it)) }
            NightHourField("Endormissement", clocks.onset, clocks.lightsOff ?: clocks.bed ?: LocalTime.of(23, 30), supporting = "Heure estimée") { edit(clocks.copy(onset = it)) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Le matin")
            NightHourField("Réveil", clocks.wake, LocalTime.of(7, 0)) { edit(clocks.copy(wake = it)) }
            NightHourField("Lever", clocks.rise, clocks.wake ?: LocalTime.of(7, 0)) { edit(clocks.copy(rise = it)) }
            val summary = runCatching { SleepDiaryDoc.summary(SleepDiaries.resolve(day, clocks, zone)) }.getOrDefault("")
            if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        }
        CarnetCard {
            Box(Modifier.padding(16.dp)) {
                // Rule 41 (mockup board SaisieNuit): five faces in the violet of sleep.
                TileField("Qualité de la nuit", FormTiles.sleepQualities(Vocabulary.sleepQualities), level?.toString(), { code -> code?.let { level = it.toInt() }; error = "" }, columns = 5)
            }
        }
        // Rule 17 (mockup boards SaisieNuit and SaisieNuitDetails): the awakenings, the day after and the notes under « Plus de détails ».
        MoreDetails("Réveils dans la nuit, somnolence et siestes, notes",
            initiallyOpen = initial.awakenings.isNotEmpty() || initial.daytime.isNotEmpty() || prior?.notes?.isNotBlank() == true) {
            AwakeningsEditor(clocks.awakenings) { edit(clocks.copy(awakenings = it)) }
            DaytimeEditor(clocks.daytime) { edit(clocks.copy(daytime = it)) }
            Field("Notes", note, { note = it; error = "" }, 3)
        }
        Text("Aucune heure n'est obligatoire : notez ce dont vous vous souvenez.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
    }
}
