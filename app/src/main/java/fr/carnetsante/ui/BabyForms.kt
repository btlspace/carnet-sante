package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Tiles and words of the baby forms (mockup boards SaisieRepas and SaisieCouche, rule 40). */
internal object BabyUi {
    /** The two kinds of meal of the form; a bottle's content says which [BabyLog.feedingKinds] it is. */
    val mealTypes = listOf(TileOption("breast", "Tétée", BabyGlyphs.Drop, Tint.TEAL), TileOption("bottle", "Biberon", BabyGlyphs.Bottle, Tint.VIOLET))
    /** A bottle's content: breast milk is « bottle-breast-milk », the others « bottle-other » with that milk. */
    val bottleContents = listOf(
        TileOption("breast-milk", "Lait maternel", BabyGlyphs.Heart, Tint.ROSE), TileOption("formula", "Lait infantile", BabyGlyphs.Tin, Tint.AMBER),
        TileOption("water", "Eau", BabyGlyphs.Glass, Tint.BLUE), TileOption("other", "Autre", BabyGlyphs.Dots, Tint.GREY),
    )
    val sides = listOf(TileOption("left", "Gauche", BabyGlyphs.BreastLeft, Tint.TEAL), TileOption("right", "Droit", BabyGlyphs.BreastRight, Tint.TEAL),
        TileOption("both", "Les deux", BabyGlyphs.BreastBoth, Tint.TEAL))
    val diaperContents = listOf(
        TileOption("pee", "Pipi", BabyGlyphs.Pee, Tint.BLUE), TileOption("stool", "Selles", BabyGlyphs.Stool, Tint.AMBER),
        TileOption("both", "Les deux", BabyGlyphs.Pee, Tint.BLUE, secondIcon = BabyGlyphs.Stool, secondTint = Tint.AMBER),
        TileOption("dry", "Sèche", BabyGlyphs.Diaper, Tint.GREY),
    )
    val peeAmounts = listOf(TileOption("little", "Un peu", BabyGlyphs.Pee1, Tint.BLUE), TileOption("normal", "Normale", BabyGlyphs.Pee2, Tint.BLUE),
        TileOption("lot", "Beaucoup", BabyGlyphs.Pee3, Tint.BLUE))
    val stoolAmounts = listOf(TileOption("little", "Un peu", BabyGlyphs.Stool1, Tint.AMBER), TileOption("normal", "Normale", BabyGlyphs.Stool2, Tint.AMBER),
        TileOption("lot", "Beaucoup", BabyGlyphs.Stool3, Tint.AMBER))
    val consistencies = listOf(
        TileOption("liquid", "Liquide", BabyGlyphs.Liquid, Tint.AMBER), TileOption("soft", "Molle", BabyGlyphs.Soft, Tint.AMBER),
        TileOption("seedy", "Grumeleuse", BabyGlyphs.Seedy, Tint.AMBER), TileOption("pasty", "Pâteuse", BabyGlyphs.Pasty, Tint.AMBER),
        TileOption("formed", "Moulée", BabyGlyphs.Formed, Tint.AMBER), TileOption("hard", "Dure", BabyGlyphs.Hard, Tint.AMBER),
    )

    /** The colour of a stool swatch, the same in both themes: it shows the colour itself. */
    fun swatch(code: String): Color = when (code) {
        "mustard" -> Color(0xFFD4A017); "golden" -> Color(0xFFE8B931); "green" -> Color(0xFF5E7D2B); "brown" -> Color(0xFF7A4E26)
        "orange" -> Color(0xFFD9782B); "black" -> Color(0xFF2B2622); "red" -> Color(0xFFB3261E)
        "pale-yellow" -> Color(0xFFF1E6B2); "beige" -> Color(0xFFE3D3B5); else -> Color(0xFFDAD8D0)
    }
    /** The check drawn on a chosen swatch: dark on the light colours, white on the dark ones. */
    fun swatchInk(code: String): Color = if (code in setOf("green", "brown", "black", "red")) Color.White else Color(0xFF14211D)
    /** The swatch's label, as the mockup writes it. */
    fun colorLabel(code: String): String = when (code) {
        "red" -> "Rouge ou sang"; "white-grey" -> "Blanc ou gris mastic"; else -> BabyLog.label(BabyLog.colors, code)
    }

    /** « il y a 12 min », « il y a 2 h 05 », « il y a 1 j »: the time since [from], at [now]. */
    fun since(from: java.time.OffsetDateTime, now: java.time.ZonedDateTime): String {
        val minutes = java.time.Duration.between(from.toInstant(), now.toInstant()).toMinutes().coerceAtLeast(0)
        return when {
            minutes < 1 -> "à l'instant"
            minutes < 60 -> "il y a $minutes min"
            minutes < 24 * 60 -> "il y a ${minutes / 60} h ${"%02d".format(minutes % 60)}"
            else -> "il y a ${minutes / (24 * 60)} j"
        }
    }
    /** « 07:32 » or « 1:07:32 »: a timer's minutes and seconds. */
    fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
    /** « 08:10 », « hier, 08:10 » or « lun. 14 déc., 08:10 »: the « Plus tôt » tile once a moment is chosen. */
    fun earlier(at: LocalDateTime, today: LocalDate): String = when (at.toLocalDate()) {
        today -> Dates.time(at.toLocalTime())
        today.minusDays(1) -> "hier, ${Dates.time(at.toLocalTime())}"
        else -> "${at.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.FRENCH))}, ${Dates.time(at.toLocalTime())}"
    }
    /** « lundi 14 décembre, à 08:10 » (with the year when it is not this one): where an entry will be filed. */
    fun filedOn(at: LocalDateTime, today: LocalDate = LocalDate.now()): String {
        val pattern = if (at.year == today.year) "EEEE d MMMM" else "EEEE d MMMM yyyy"
        val day = at.format(java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.FRENCH))
        return "${if (at.dayOfMonth == 1) day.replaceFirst(" 1 ", " 1er ") else day}, à ${Dates.time(at.toLocalTime())}"
    }
    /** A bottle's end at [end], for a start at [at]: the same day, or the next one when the hour is earlier (past midnight). */
    fun bottleEnd(at: LocalDateTime, end: LocalTime): LocalDateTime =
        LocalDateTime.of(at.toLocalDate(), end).let { if (it.isBefore(at.withSecond(0).withNano(0))) it.plusDays(1) else it }
    /** « 12 min, de 14:35 à 14:47. »: a bottle with its start and end (board SaisieRepasChrono). */
    fun bottleSpan(at: LocalDateTime, end: LocalTime): String {
        val minutes = java.time.Duration.between(at.withSecond(0).withNano(0), bottleEnd(at, end)).toMinutes()
        return "$minutes min, de ${Dates.time(at.toLocalTime())} à ${Dates.time(end)}."
    }
    fun sideLabel(side: String): String = when (side) { "left" -> "gauche"; "right" -> "droit"; else -> "les deux" }
}

/**
 * When a meal or a diaper was (board SaisieRepasPlusTot, rule 48): now (the default) or « Plus tôt », which shows the day in three
 * chips (Aujourd'hui, Hier, Autre jour, which opens the calendar), then the hour, and a sentence that says where the entry will be
 * filed. An entry being edited can change its day too. [what] names the entry in that sentence (« Ce repas », « Cette couche »).
 */
@Composable internal fun WhenTiles(now: Boolean, at: LocalDateTime, onNow: () -> Unit, onEarlier: (LocalDateTime) -> Unit, what: String = "Ce repas",
    end: BottleEnd? = null) {
    val today = LocalDate.now()
    ChoiceTiles(
        listOf(TileOption("now", "Maintenant", BabyGlyphs.Clock, Tint.TEAL, supporting = Dates.time(LocalTime.now())),
            TileOption("earlier", "Plus tôt", BabyGlyphs.Earlier, Tint.GREY, supporting = if (now) "jour et heure" else BabyUi.earlier(at, today))),
        if (now) "now" else "earlier",
        // « Plus tôt » starts on today at the current minute; the day and the hour below then move it.
        { code -> if (code == "now") onNow() else if (now) onEarlier(LocalDateTime.now().withSecond(0).withNano(0)) },
    )
    if (!now) EarlierDay(at, today, onEarlier, what, end)
}

/**
 * The end of a bottle under « Plus tôt » (boards SaisieRepasPlusTot and SaisieRepasChrono, rule 40): the hour, or null (optional),
 * and whether it comes from the timer.
 */
class BottleEnd(val value: LocalTime?, val fromTimer: Boolean, val onChange: (LocalTime?) -> Unit)

/** The day chips, the hour and « Ce repas sera rangé au lundi 14 décembre, à 08:10. » under a chosen « Plus tôt ». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun EarlierDay(at: LocalDateTime, today: LocalDate, onChange: (LocalDateTime) -> Unit, what: String, end: BottleEnd?) {
    var calendar by remember { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    val day = at.toLocalDate()
    // A day and an hour that would be in the future are brought back: today at an hour still to come is taken as yesterday.
    fun moveTo(date: LocalDate, time: LocalTime) {
        val chosen = LocalDateTime.of(date, time)
        onChange(if (chosen.isAfter(LocalDateTime.now())) chosen.minusDays(1) else chosen)
    }
    // Today keeps today, at the current minute when the hour is still to come; another day keeps the hour.
    fun pickDay(date: LocalDate) {
        val time = at.toLocalTime()
        if (date == today && LocalDateTime.of(today, time).isAfter(LocalDateTime.now())) onChange(LocalDateTime.of(today, LocalTime.now().withSecond(0).withNano(0)))
        else moveTo(date, time)
    }
    val chosenChip = when (day) { today -> "today"; today.minusDays(1) -> "yesterday"; else -> "other" }
    Row(Modifier.fillMaxWidth().semantics { contentDescription = "Jour" }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("today" to "Aujourd'hui", "yesterday" to "Hier", "other" to "Autre jour").forEach { (code, label) ->
            val chosen = code == chosenChip
            FilterChip(chosen, onClick = {
                changed()
                when (code) {
                    "today" -> pickDay(today)
                    "yesterday" -> onChange(LocalDateTime.of(today.minusDays(1), at.toLocalTime()))
                    else -> calendar = true
                }
            }, label = { Text(label, maxLines = 1) },
                leadingIcon = if (chosen) { { Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) } } else null,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(24.dp))
        }
    }
    // A bottle: Début and Fin (optional) side by side; the sentence then gives its length.
    if (end == null) TimeField("Heure", at.toLocalTime(), { moveTo(day, it) })
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TimeField("Début", at.toLocalTime(), { moveTo(day, it) }, Modifier.weight(1f))
        EndField(end, at, Modifier.weight(1f))
    }
    val filed = "$what sera rangé${if (what.startsWith("Cette")) "e" else ""} au ${BabyUi.filedOn(at)}."
    val endAt = end?.value
    val sentence = when {
        end == null || endAt == null -> filed
        end.fromTimer -> "${BabyUi.bottleSpan(at, endAt)} Heures reprises du chrono, à corriger si besoin."
        else -> "${BabyUi.bottleSpan(at, endAt)} $filed"
    }
    Text(sentence, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
    if (calendar) {
        val state = rememberDatePickerState(initialSelectedDateMillis = Dates.toPickerMillis(day), yearRange = minOf(day.year, today.year - 5)..today.year, selectableDates = PastDays)
        DatePickerDialog(
            onDismissRequest = { calendar = false },
            confirmButton = {
                TextButton(onClick = { state.selectedDateMillis?.let { changed(); pickDay(Dates.fromPickerMillis(it)) }; calendar = false },
                    enabled = state.selectedDateMillis != null) { Text("Valider") }
            },
            dismissButton = { TextButton(onClick = { calendar = false }) { Text("Annuler") } },
        ) { DatePicker(state = state, title = { Text("Jour", Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) }) }
    }
}

/** « Fin (facultatif) »: empty until an hour is picked, then with a cross to take it away. */
@Composable private fun EndField(end: BottleEnd, at: LocalDateTime, modifier: Modifier) {
    var open by rememberDraft { mutableStateOf(false) }
    val changed = LocalFormChanged.current
    PickerField("Fin (facultatif)", end.value?.let(Dates::time).orEmpty(), "Heure", Icons.Outlined.Schedule, { open = true }, modifier,
        onClear = end.value?.let { { changed(); end.onChange(null) } })
    if (open) TimePickerDialog("Fin", end.value ?: at.toLocalTime(), { open = false }) { changed(); end.onChange(it); open = false }
}

/** Today and the days before it: a meal or a diaper is never noted in advance. */
@OptIn(ExperimentalMaterial3Api::class)
private object PastDays : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= Dates.toPickerMillis(LocalDate.now())
    override fun isSelectableYear(year: Int) = year <= LocalDate.now().year
}

/** A label above a group of the form, with « (facultatif) » in a lighter weight when [optional]. */
@Composable internal fun FormLabel(text: String, optional: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, style = MaterialTheme.typography.labelLarge)
        if (optional) Text(" (facultatif)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A heading between the parts of a long form (« Pipi », « Selles »). */
@Composable private fun FormPart(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp))
}

/** The date a form starts on: the entry's, or now. */
private fun startOf(prior: Entry?, presetStart: String?): Pair<Boolean, LocalDateTime> {
    val given = (presetStart ?: prior?.date)?.let { Dates.localDateTime(it) }?.withSecond(0)?.withNano(0)
    return (given == null) to (given ?: LocalDateTime.now().withSecond(0).withNano(0))
}

/**
 * « Nouveau repas » (mockup board SaisieRepas, rule 40): Type (Tétée or Biberon), then for a bottle its content, the volume
 * drunk with the recent volumes in one touch, the prepared volume folded away, the milk's name; for a breastfeeding the breast
 * and the minutes on each side, never a volume. [preset] fills a breastfeeding from the timer (side, minutes, end) and
 * [presetStart] its start; [recent] gives the recent volumes of a content, [milkName] the last name of a milk, [lastContent] the
 * content of the last bottle, chosen by default on a new bottle. A bottle noted « Plus tôt » has a Début and an optional Fin;
 * [preset] fills them from the bottle timer. [onChrono], when a timer can start, shows « Chronométrer ce biberon » under
 * « Maintenant » on a new bottle (board SaisieRepas): it gets the chosen content and what was already typed (volumes, milk
 * name, note), which [preset] and [presetNote] give back when the timer ends.
 */
@Composable fun FeedingForm(
    prior: Entry?, onDismiss: () -> Unit, recent: (kind: String, milk: String?) -> List<Int>, milkName: (String) -> String,
    preset: Map<String, String> = emptyMap(), presetStart: String? = null, initialType: String? = null, lastContent: String? = null,
    onChrono: ((content: String, draft: Map<String, String>, note: String) -> Unit)? = null, presetNote: String = "", onSave: (ClinicalInput) -> Unit,
) {
    val start = remember { prior?.let(BabyLog::details).orEmpty() + preset }
    var type by rememberDraft { mutableStateOf(when (start[BabyLog.KIND]) { "breast" -> "breast"; null -> initialType ?: "breast"; else -> "bottle" }) }
    var content by rememberDraft { mutableStateOf(when (start[BabyLog.KIND]) { "bottle-other" -> start[BabyLog.MILK] ?: "formula"; "bottle-breast-milk" -> "breast-milk"; else -> lastContent ?: "formula" }) }
    var volume by rememberDraft { mutableStateOf(start[BabyLog.VOLUME].orEmpty()) }
    var prepared by rememberDraft { mutableStateOf(start[BabyLog.PREPARED].orEmpty()) }
    var showPrepared by rememberDraft { mutableStateOf(prepared.isNotEmpty()) }
    var side by rememberDraft { mutableStateOf(start[BabyLog.SIDE]) }
    var left by rememberDraft { mutableStateOf(start[BabyLog.LEFT].orEmpty()) }
    var right by rememberDraft { mutableStateOf(start[BabyLog.RIGHT].orEmpty()) }
    var name by rememberDraft { mutableStateOf(start[BabyLog.MILK_NAME] ?: if (prior == null) milkName(content) else "") }
    var nameFilled by rememberDraft { mutableStateOf(prior == null && start[BabyLog.MILK_NAME] == null && name.isNotEmpty()) }
    val (wasNow, startAt) = rememberDraft { startOf(prior, presetStart) }
    var now by rememberDraft { mutableStateOf(wasNow) }
    var at by rememberDraft { mutableStateOf(startAt) }
    // A bottle's end (rule 40): from the timer, or the one saved; a breastfeeding's comes from its own timer, below.
    // The saved (or timed) end, offset and seconds included: kept with its start while the hours are left as they are, so that a
    // bottle over the change of clock, or an imported start with seconds, keeps a valid end.
    val endText = start[BabyLog.END]?.takeIf { start[BabyLog.KIND] != "breast" }
    val initialEnd = remember { endText?.let { Dates.localDateTime(it) }?.toLocalTime()?.withSecond(0)?.withNano(0) }
    var end by rememberDraft { mutableStateOf(initialEnd) }
    val endFromTimer = preset[BabyLog.END] != null && preset[BabyLog.KIND] != "breast"
    var note by rememberDraft { mutableStateOf(prior?.notes ?: presetNote) }
    var error by rememberDraft { mutableStateOf("") }
    val kind = if (type == "breast") "breast" else if (content == "breast-milk") "bottle-breast-milk" else "bottle-other"
    val milk = content.takeIf { kind == "bottle-other" }
    val volumes = remember(kind, milk) { recent(kind, milk) }

    fun keepsTimes() = type == "bottle" && !now && at == startAt && endText != null && end == initialEnd
    // A bottle with a changed end saves its start to the minute, as the end: an imported start with seconds would fall after it.
    fun dateValue(): String = when {
        now && prior == null -> nowDateTime()
        keepsTimes() -> presetStart ?: prior?.date ?: Dates.dateTime(at.toLocalDate(), at.toLocalTime())
        prior != null && !now && at == startAt && (type == "breast" || end == null) -> prior.date
        else -> Dates.dateTime(at.toLocalDate(), at.toLocalTime())
    }
    fun save() {
        val details = buildMap {
            put(BabyLog.KIND, kind)
            if (kind == "breast") {
                side?.let { put(BabyLog.SIDE, it) }
                if (side != "right") put(BabyLog.LEFT, left.trim())
                if (side != "left") put(BabyLog.RIGHT, right.trim())
                // The end comes from the timer; it no longer holds once the start was moved.
                start[BabyLog.END]?.takeIf { at == startAt }?.let { put(BabyLog.END, it) }
            } else {
                // Only under « Plus tôt »: « Maintenant » notes a bottle without its length.
                if (keepsTimes()) put(BabyLog.END, endText!!)
                else end?.takeIf { !now }?.let { e -> BabyUi.bottleEnd(at, e).let { put(BabyLog.END, Dates.dateTime(it.toLocalDate(), it.toLocalTime())) } }
                put(BabyLog.VOLUME, volume.trim())
                if (showPrepared) put(BabyLog.PREPARED, prepared.trim())
                milk?.let { put(BabyLog.MILK, it) }
                if (milk == "formula" || milk == "other") put(BabyLog.MILK_NAME, name.trim())
            }
        }.filterValues { it.isNotEmpty() }
        val input = ClinicalInput(Category.FEEDING, "", dateValue(), notes = note.trim(), practitioner = prior?.practitioner.orEmpty(), details = details)
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input); onSave(input) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie." }
    }

    FullScreenDialog(if (prior == null) "Nouveau repas" else "Modifier le repas", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        // A bottle given back by its timer (« Terminer » or « Annuler ce chrono ») counts as changed: the lock keeps it, and
        // leaving it asks first; after « Annuler ce chrono » nothing else holds it.
        val changed = LocalFormChanged.current
        LaunchedEffect(Unit) { if (prior == null && preset.isNotEmpty() && preset[BabyLog.KIND] != "breast") changed() }
        if (error.isNotEmpty()) Notice(error, error = true)
        FormLabel("Type")
        ChoiceTiles(BabyUi.mealTypes, type, { type = it ?: type; error = "" })
        if (type == "bottle") {
            FormLabel("Contenu")
            ChoiceTiles(BabyUi.bottleContents, content, { c ->
                content = c ?: content; error = ""
                // The name of the last bottle of that milk, unless one was typed.
                if (name.isEmpty() || nameFilled) { name = milkName(content); nameFilled = name.isNotEmpty() }
            })
            FormLabel("Volume bu")
            VolumeStepper(volume) { volume = it; error = "" }
            if (volumes.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    volumes.forEach { v ->
                        val chosen = volume.trim() == v.toString()
                        val changed = LocalFormChanged.current
                        FilterChip(chosen, onClick = { changed(); volume = v.toString(); error = "" }, label = { Text("$v mL", maxLines = 1) },
                            leadingIcon = if (chosen) { { Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) } } else null,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(24.dp))
                    }
                    repeat(4 - volumes.size) { Spacer(Modifier.weight(1f)) }
                }
                val what = BabyUi.bottleContents.find { it.code == content }?.label?.lowercase().orEmpty()
                Text("Volumes récents. ${volumes.first()} mL est celui du dernier biberon de $what.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!showPrepared) TextButton(onClick = { showPrepared = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Volume préparé (pour calculer le reste)")
            } else Field("Volume préparé", prepared, { prepared = it.filter(Char::isDigit).take(4); error = "" }, keyboard = KeyboardType.Number, suffix = "mL",
                supporting = "Le reste est calculé : préparé moins bu.")
        } else {
            FormLabel("Sein")
            ChoiceTiles(BabyUi.sides, side, { side = it; error = "" }, columns = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (side != "right") Field("Durée à gauche", left, { left = it.filter(Char::isDigit).take(3); error = "" }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Number, suffix = "min")
                if (side != "left") Field("Durée à droite", right, { right = it.filter(Char::isDigit).take(3); error = "" }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Number, suffix = "min")
            }
        }
        FormLabel("Quand")
        WhenTiles(now, at, onNow = { now = true; at = LocalDateTime.now().withSecond(0).withNano(0); error = "" }, onEarlier = { now = false; at = it; error = "" },
            what = if (type == "breast") "Cette tétée" else "Ce repas", end = if (type == "bottle") BottleEnd(end, endFromTimer, { end = it; error = "" }) else null)
        if (type == "bottle" && now && prior == null && preset.isEmpty() && onChrono != null) ChronoRow {
            val draft = buildMap {
                put(BabyLog.VOLUME, volume.trim())
                if (showPrepared) put(BabyLog.PREPARED, prepared.trim())
                if (milk == "formula" || milk == "other") put(BabyLog.MILK_NAME, name.trim())
            }.filterValues { it.isNotEmpty() }
            onChrono(content, draft, note.trim())
        }
        if (type == "breast" && preset.isNotEmpty()) Text("Durées et heure reprises du chrono, à corriger si besoin.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (type == "bottle" && (content == "formula" || content == "other")) {
            Field("Nom du lait (facultatif)", name, { name = it; nameFilled = false; error = "" },
                supporting = if (nameFilled) "Repris du dernier biberon de ${BabyUi.bottleContents.find { it.code == content }?.label?.lowercase()}." else null)
        }
        Field("Note (facultatif)", note, { note = it; error = "" }, 3)
    }
}

/** « Chronométrer ce biberon » (board SaisieRepas): optional, it starts the bottle timer; the form then closes on the timer. */
@Composable private fun ChronoRow(onClick: () -> Unit) {
    CarnetCard(onClick = onClick) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Icons.Outlined.Timer, Tint.VIOLET.tone(), 36.dp)
            Column(Modifier.weight(1f)) {
                Text("Chronométrer ce biberon", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text("Facultatif : note le début, la fin et la durée", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** « − 120 + mL »: the volume drunk, by 10 mL steps or typed. */
@Composable private fun VolumeStepper(value: String, onChange: (String) -> Unit) {
    val changed = LocalFormChanged.current
    val n = value.trim().toIntOrNull()
    fun step(by: Int) { changed(); onChange(((n ?: if (by > 0) 0 else 10) + by).coerceIn(0, BabyLog.MAX_VOLUME_ML).toString()) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedIconButton(onClick = { step(-10) }, modifier = Modifier.size(56.dp), enabled = (n ?: 0) > 0) { Icon(Icons.Outlined.Remove, "Moins 10 mL") }
        OutlinedTextField(value, { changed(); onChange(it.filter(Char::isDigit).take(4)) }, singleLine = true, modifier = Modifier.width(112.dp),
            textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Bold),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = MaterialTheme.shapes.small)
        OutlinedIconButton(onClick = { step(10) }, modifier = Modifier.size(56.dp)) { Icon(Icons.Outlined.Add, "Plus 10 mL") }
        Text("mL", style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * « Nouvelle couche » (mockup board SaisieCouche, rule 40): one choice (Pipi, Selles, Les deux, Sèche) and when; the rest is
 * optional: the amount of pee, the stool's colour in words, its consistency and amount, a note. The three pale colours of the
 * carnet's card show its sentence: saving one raises « À surveiller » on Accueil until « C'est vu ».
 */
@Composable fun DiaperForm(prior: Entry?, onDismiss: () -> Unit, existing: List<Document> = emptyList(), profileId: String = prior?.profileId.orEmpty(),
    onView: (Document) -> Unit = {}, picked: android.net.Uri? = null, onPickedTaken: () -> Unit = {}, quick: DiaperQuick? = null,
    onSave: (ClinicalInput, List<NewPhoto>, Set<String>) -> Unit) {
    val start = remember { prior?.let(BabyLog::details).orEmpty() }
    var content by rememberDraft { mutableStateOf(start[BabyLog.CONTENT]) }
    var pee by rememberDraft { mutableStateOf(start[BabyLog.PEE]) }
    var color by rememberDraft { mutableStateOf(start[BabyLog.COLOR]) }
    var consistency by rememberDraft { mutableStateOf(start[BabyLog.CONSISTENCY]) }
    var amount by rememberDraft { mutableStateOf(start[BabyLog.STOOL_AMOUNT]) }
    val (wasNow, startAt) = rememberDraft { startOf(prior, null) }
    var now by rememberDraft { mutableStateOf(wasNow) }
    var at by rememberDraft { mutableStateOf(startAt) }
    var note by rememberDraft { mutableStateOf(prior?.notes.orEmpty()) }
    var error by rememberDraft { mutableStateOf("") }
    var added by rememberDraft { mutableStateOf(listOf<NewPhoto>()) }
    var removed by rememberDraft { mutableStateOf(setOf<String>()) }
    var photoWorking by remember { mutableStateOf(false) }
    val hasPee = content == "pee" || content == "both"
    val hasStool = content == "stool" || content == "both"

    // The moment of a diaper saved by its first tap: « Terminé » keeps it while « Maintenant » stays chosen.
    var quickDate by rememberDraft { mutableStateOf<String?>(null) }
    fun dateValue(): String = if (now && prior == null) quickDate.takeIf { quick?.savedAt != null } ?: nowDateTime() else if (prior != null && !now && at == startAt) prior.date else Dates.dateTime(at.toLocalDate(), at.toLocalTime())
    fun input(): ClinicalInput {
        val peeToo = content == "pee" || content == "both"
        val stoolToo = content == "stool" || content == "both"
        val details = buildMap {
            content?.let { put(BabyLog.CONTENT, it) }
            if (peeToo) pee?.let { put(BabyLog.PEE, it) }
            if (stoolToo) { color?.let { put(BabyLog.COLOR, it) }; consistency?.let { put(BabyLog.CONSISTENCY, it) }; amount?.let { put(BabyLog.STOOL_AMOUNT, it) } }
            // « C'est vu » stays while the stool stays pale (the core drops it otherwise).
            start[BabyLog.SEEN]?.let { put(BabyLog.SEEN, it) }
        }
        return ClinicalInput(Category.DIAPER, "", dateValue(), notes = note.trim(), practitioner = prior?.practitioner.orEmpty(), details = details)
    }
    fun save() {
        val input = input()
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input); onSave(input, added, removed) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie." }
    }

    val saved = quick?.savedAt
    FullScreenDialog(if (prior == null) "Nouvelle couche" else "Modifier la couche", onDismiss, confirmLabel = if (saved != null) "Terminé" else "Enregistrer",
        confirmEnabled = !photoWorking, onConfirm = ::save) {
        if (error.isNotEmpty()) Notice(error, error = true)
        FormLabel("Contenu")
        // Rule 17 (board SaisieCouche): on a new diaper, the first tap on its content saves it at once; the rest completes it.
        if (quick != null) Text("Un appui enregistre la couche. Le reste est facultatif.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChoiceTiles(BabyUi.diaperContents, content, { content = it; error = ""; if (quick != null && saved == null && it != null) input().let { first -> quickDate = first.date; quick.onTap(first) } })
        if (saved != null) QuickSavedBanner("Couche notée à $saved", enabled = quick.undoEnabled) { quick.onUndo(); content = null; quickDate = null }
        FormLabel("Quand")
        WhenTiles(now, at, onNow = { now = true; at = LocalDateTime.now().withSecond(0).withNano(0); error = "" }, onEarlier = { now = false; at = it; error = "" },
            what = "Cette couche")
        // Rule 40: the content is enough; quantity, colour, consistency, photos and note are folded under « Plus de détails ».
        // A saved diaper opens its form unfolded (board SaisieCoucheDetails): its page's pencil and « Ajouter des détails » lead there.
        MoreDetails("Quantité, couleur et consistance des selles, photos, note", initiallyOpen = prior != null) {
            if (hasPee) {
                FormPart("Pipi")
                FormLabel("Quantité", optional = true)
                ChoiceTiles(BabyUi.peeAmounts, pee, { pee = it }, columns = 3, allowClear = true)
            }
            if (hasStool) {
                FormPart("Selles")
                FormLabel("Couleur", optional = true)
                StoolColors(color) { color = it }
                if (color in BabyLog.paleColors) Notice("${BabyLog.PALE_NOTICE} Une alerte restera sur l'Accueil jusqu'à « C'est vu ».")
                FormLabel("Consistance", optional = true)
                ChoiceTiles(BabyUi.consistencies, consistency, { consistency = it }, columns = 3, allowClear = true)
                FormLabel("Quantité", optional = true)
                ChoiceTiles(BabyUi.stoolAmounts, amount, { amount = it }, columns = 3, allowClear = true)
            }
            FormPart("Photos et note")
            val photoTitle = { "Couche du ${Dates.display(dateValue(), short = true)}" }
            PhotosField(existing.filterNot { it.id in removed }, added, title = photoTitle, fileName = { photoTitle().replace(':', 'h').replace(" · ", " ") + ".pdf" }, profileId = profileId,
                onAdd = { added = added + it }, onRemoveExisting = { removed = removed + it.id }, onRemoveAdded = { p -> added = added.filterNot { it === p }; p.pdf.bytes.fill(0) },
                onView = onView, onError = { error = it }, picked = picked, onPickedTaken = onPickedTaken, onWorking = { photoWorking = it })
            Field("Note (facultatif)", note, { note = it; error = "" }, 3)
        }
    }
}

/** The colours of the stool, always named in words: seven, then the three pale ones of the carnet's card under their own line. */
@Composable private fun StoolColors(selected: String?, onPick: (String?) -> Unit) {
    val changed = LocalFormChanged.current
    val pick: (String) -> Unit = { code -> changed(); onPick(if (code == selected) null else code) }
    val regular = BabyLog.colors.map { it.code }.filterNot { it in BabyLog.paleColors }
    val pale = BabyLog.colors.map { it.code }.filter { it in BabyLog.paleColors }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        regular.chunked(4).forEach { line -> Row(Modifier.fillMaxWidth()) {
            line.forEach { Swatch(it, it == selected, Modifier.weight(1f)) { pick(it) } }
            repeat(4 - line.size) { Spacer(Modifier.weight(1f)) }
        } }
        Text("Décolorées, selon la carte du carnet de santé", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth()) {
            pale.forEach { Swatch(it, it == selected, Modifier.weight(1f)) { pick(it) } }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable private fun Swatch(code: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val label = BabyUi.colorLabel(code)
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).then(if (chosen) Modifier.background(scheme.primaryContainer.copy(alpha = 0.7f)).border(2.dp, scheme.primary, RoundedCornerShape(14.dp)) else Modifier)
            .selectable(chosen, role = Role.RadioButton, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = label }
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(BabyUi.swatch(code)).border(1.dp, scheme.outline.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
            if (chosen) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = BabyUi.swatchInk(code))
        }
        Text(label, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal, maxLines = 2)
    }
}

/**
 * The baby forms wired to the vault, for [prior] (an edit) or a new meal or diaper of [profileId]: what [VaultEntryForm] opens
 * for a meal or a diaper. [endsNursing], the start of the timer the meal comes from: that timer is forgotten once the meal is saved.
 */
@Composable fun VaultBabyForm(prior: Entry?, category: Category, profileId: String, ui: fr.carnetsante.UiState, vm: fr.carnetsante.CarnetViewModel, onClose: () -> Unit,
    preset: Map<String, String> = emptyMap(), presetStart: String? = null, initialType: String? = null, endsNursing: Long? = null,
    presetNote: String = "", onChronoStarted: (() -> Unit)? = null) {
    val owner = prior?.profileId ?: profileId
    val context = androidx.compose.ui.platform.LocalContext.current
    val timers = fr.carnetsante.nursing.NursingTimers
    val running by remember(context) { timers.state(context) }.collectAsState()
    val profiles = ui.snapshot.profiles.mapTo(HashSet()) { it.id }
    // Rule 40: one timer at a time; while one runs (or a real one, from the demo), the row is not offered.
    val free = remember(running, ui.demo, profiles) { timers.free(context, ui.demo, profiles) }
    val chrono: ((String, Map<String, String>, String) -> Unit)? = if (prior == null && free) { content, draft, note ->
        // The volumes are kept with the timer too (numbers only, review B31): they come back if Android closes the app meanwhile.
        if (timers.start(context, owner, ui.demo, NursingTimer.BOTTLE, profiles, content, timers.bottleVolumes(draft))) {
            // The milk name and the note stay in memory only (never in the preferences), for the form that ends the timer.
            timers.current(context)?.let { timers.bottleDraft = fr.carnetsante.nursing.BottleDraft(it.timer.startedAt, draft, note) }
            onClose()
            // Outside Accueil, the timer is not opened over the page: it waits on Accueil and in the notification.
            onChronoStarted?.invoke() ?: vm.message("Chrono du biberon lancé : il est sur l'Accueil et dans la notification.")
        }
    } else null
    val extras = fr.carnetsante.EntryExtras(profileId = owner, endsNursing = endsNursing)
    if (category == Category.FEEDING) FeedingForm(prior, onClose,
        recent = { kind, milk -> BabyLog.recentVolumes(ui.snapshot, owner, kind, milk) },
        milkName = { milk -> BabyLog.lastMilkName(ui.snapshot, owner, milk) }, preset = preset, presetStart = presetStart, initialType = initialType,
        lastContent = BabyLog.lastBottleContent(ui.snapshot, owner), onChrono = chrono, presetNote = presetNote) {
        if (vm.saveEntry(it, prior, extras)) onClose()
    } else {
        val existing = prior?.attachmentIds.orEmpty().mapNotNull { id -> ui.snapshot.documents.find { it.id == id } }
        // The form owns the images picked while it is open: one picked for a form closed meanwhile, or before the
        // process was recreated, never reaches another one.
        val token = androidx.compose.runtime.saveable.rememberSaveable { java.util.UUID.randomUUID().toString() }
        val pending by vm.pickedPhoto.collectAsState()
        val picked = pending?.takeIf { it.first == token }?.second
        DisposableEffect(token) {
            vm.photoForm = token
            onDispose { if (vm.photoForm == token) vm.photoForm = null; if (vm.pickedPhoto.value?.first == token) vm.pickedPhoto.value = null }
        }
        // A new diaper is saved by its first tap under a known id (rule 17): « Terminé » then completes it, « Annuler » removes it.
        val quickId = androidx.compose.runtime.saveable.rememberSaveable { fr.carnetsante.core.newId() }
        var tappedAt by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
        // Said saved only once it is in the carnet; a save that failed lets the next tap try again.
        val stored = ui.snapshot.entries.any { it.id == quickId }
        LaunchedEffect(ui.busy, stored) { if (tappedAt != null && !stored && !ui.busy) tappedAt = null }
        val savedAt = tappedAt.takeIf { stored }
        val quick = if (prior == null) DiaperQuick(savedAt, onTap = { input ->
            if (vm.saveEntry(input, null, extras.copy(id = quickId))) tappedAt = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        }, onUndo = { if (!ui.busy) { vm.deleteEntry(quickId, false); tappedAt = null } }, undoEnabled = !ui.busy) else null
        DiaperForm(prior, onClose, existing, owner, onView = { vm.viewDocument(it.id, it.profileId) }, picked = picked, onPickedTaken = { if (vm.pickedPhoto.value?.first == token) vm.pickedPhoto.value = null }, quick = quick) { input, added, removed ->
            val quickSaved = if (tappedAt != null) ui.snapshot.entries.find { it.id == quickId } else null
            if (tappedAt != null && quickSaved == null) { vm.message("La couche est encore en cours d'enregistrement. Réessayez dans un instant."); return@DiaperForm }
            if (vm.saveEntry(input, quickSaved ?: prior, extras.copy(pdfs = added.map { it.pdf }, detach = removed))) onClose()
        }
    }
}

/**
 * A diaper saved by one tap (rule 17): [savedAt] (« 14:20 ») once it is in the carnet, null before; [onTap] saves the first
 * content chosen, [onUndo] removes that diaper again.
 */
class DiaperQuick(val savedAt: String?, val onTap: (ClinicalInput) -> Unit, val onUndo: () -> Unit, val undoEnabled: Boolean = true)

/** « Couche notée à 14:20 · Annuler » (board SaisieCouche): the green of what is done, and the way back. */
@Composable fun QuickSavedBanner(text: String, enabled: Boolean = true, onUndo: () -> Unit) {
    Surface(color = DoneGreen.copy(alpha = 0.16f), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()
        .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(32.dp).background(DoneGreen, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = Color.White)
            }
            Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onUndo, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("Annuler", textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline) }
        }
    }
}
