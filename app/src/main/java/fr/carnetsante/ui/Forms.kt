package fr.carnetsante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.PendingPdf
import fr.carnetsante.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

private val sexes = listOf("unknown" to "Non renseigné", "female" to "Féminin", "male" to "Masculin", "other" to "Autre")
private val animalSexes = listOf("unknown" to "Non renseigné", "female" to "Femelle", "male" to "Mâle")
private val species = listOf("Chien", "Chat", "Lapin", "Cochon d'Inde", "Hamster", "Furet", "Cheval", "Oiseau", "Poisson", "Reptile", "Rongeur")

@OptIn(ExperimentalLayoutApi::class)
@Composable fun ProfileForm(prior: Profile?, onDismiss: () -> Unit, onSave: (Profile) -> Unit) {
    var name by rememberDraft { mutableStateOf(prior?.name.orEmpty()) }
    // Birth dates may be partial in imported FHIR files; only a full date can be shown in the calendar.
    var birth by rememberDraft { mutableStateOf(prior?.birthDate?.let(Dates::parseDay)) }
    val partialBirth = prior?.birthDate?.takeIf { it.isNotEmpty() && Dates.parseDay(it) == null }
    var gender by rememberDraft { mutableStateOf(prior?.gender ?: "unknown") }
    var kind by rememberDraft { mutableStateOf(prior?.kind ?: ProfileKind.HUMAN) }
    // Rule 9: an animal shows a line icon (an emoji of an older version is read as its icon), a person its initials.
    var icon by rememberDraft { mutableStateOf(prior?.takeIf { it.kind == ProfileKind.ANIMAL }?.let { AnimalIcon.stored(it.icon)?.code }.orEmpty()) }
    var iconTouched by rememberDraft { mutableStateOf(prior != null) }
    var kindOf by rememberDraft { mutableStateOf(prior?.species.orEmpty()) }
    // The social security number, typed as on the carte Vitale (spaces allowed); only a person has one.
    var nir by rememberDraft { mutableStateOf(prior?.nir?.let(Nir::format).orEmpty()) }
    // Rule 48: each error under its field.
    var nameError by rememberDraft { mutableStateOf("") }
    var nirError by rememberDraft { mutableStateOf("") }
    val animal = kind == ProfileKind.ANIMAL
    fun save() {
        if (name.isBlank()) { nameError = if (animal) "Indiquez son nom." else "Indiquez un nom ou un prénom."; return }
        if (!animal) Nir.problem(nir)?.let { nirError = it; return }
        val sex = if (animal && gender == "other") "unknown" else gender
        onSave(Profile(prior?.id ?: newId(), name.trim(), birth?.toString() ?: partialBirth.orEmpty(), sex, kind, if (animal) icon else "", if (animal) kindOf.trim() else "",
            nir = if (animal) "" else Nir.normalize(nir)))
    }
    FullScreenDialog(if (prior == null) "Nouveau profil" else "Modifier le profil", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val chosen = AnimalIcon.stored(icon)?.takeIf { animal }
            if (chosen != null) AnimalAvatar(chosen, 64.dp) else ProfileAvatar(name.ifBlank { "?" }, 64.dp)
            Column {
                Text(name.ifBlank { if (animal) "Nouvel animal" else "Nouveau membre" }, style = MaterialTheme.typography.titleLarge)
                Text(birth?.let { "${Dates.age(it.toString())} · naissance le ${Dates.display(it.toString())}" } ?: "Date de naissance facultative",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Rule 41 (mockup board Profils): Personne or Animal as two illustrated tiles.
        ChoiceTiles(FormTiles.profileKinds, if (animal) "animal" else "human", { code ->
            val k = if (code == "animal") ProfileKind.ANIMAL else ProfileKind.HUMAN
            // An animal is offered the icon of its species until one is chosen; a person keeps its initials.
            if (k == ProfileKind.ANIMAL && !iconTouched && icon.isEmpty()) icon = AnimalIcon.ofSpecies(kindOf).code
            kind = k
        })
        if (animal) Text("Un animal a ses propres médicaments et ses propres soignants (vétérinaires, cliniques), séparés de ceux des personnes.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ErrorField(if (animal) "Nom" else "Nom ou prénom", name, { name = it; nameError = "" }, nameError)
        if (animal) SuggestField("Espèce (facultatif)", kindOf, { kindOf = it.take(80); if (!iconTouched) icon = AnimalIcon.ofSpecies(kindOf).code }, species)
        // Rule 9 (board Profils): the initials or one of eight line icons, for an animal only.
        if (animal) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Icône", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconChoice(icon.isEmpty(), "Initiales", { icon = ""; iconTouched = true }) { Text(initials(name.ifBlank { "?" }), style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) }
                AnimalIcon.entries.forEach { a -> IconChoice(icon == a.code, a.label, { icon = a.code; iconTouched = true }) { Icon(animalGlyph(a), null, Modifier.size(26.dp)) } }
            }
        }
        DateField("Date de naissance", birth, { birth = it }, allowClear = true,
            supporting = partialBirth?.let { "Date importée incomplète ($it) : choisissez une date pour la préciser." } ?: "Dans le calendrier, touchez le mois et l'année en haut pour changer d'année, ou le crayon pour saisir la date.")
        ChoiceField("Sexe (facultatif)", if (animal && gender == "other") "unknown" else gender, if (animal) animalSexes else sexes) { gender = it }
        if (!animal) ErrorField("Numéro de sécurité sociale (facultatif)", nir, { nir = it.take(30); nirError = "" }, nirError, keyboard = KeyboardType.Ascii,
            supporting = "15 caractères, clé comprise. Il reste dans le coffre chiffré et n'apparaît que dans le PDF du résumé de santé.")
        Notice("Tous les profils de ce téléphone s'ouvrent avec le même déverrouillage.")
    }
}

/** One icon of [ProfileForm]: a circle, outlined when chosen. */
@Composable private fun IconChoice(selected: Boolean, label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    Surface(
        shape = androidx.compose.foundation.shape.CircleShape, border = border,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        modifier = Modifier.size(48.dp).selectable(selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
    ) { Box(contentAlignment = Alignment.Center) { content() } }
}

private enum class Precision(val label: String) { DAY("Jour exact"), MONTH("Mois"), YEAR("Année") }
private val monthNames = Month.entries.map { m -> m.value.toString() to m.getDisplayName(TextStyle.FULL_STANDALONE, Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) } }

/** Wording of the main fields for each category, so a form reads like the paper it replaces. */
private fun titleLabel(c: Category) = when (c) {
    Category.LAB -> "Nom du bilan"
    Category.EXAM -> "Intitulé (ex. IRM du genou droit)"
    Category.TREATMENT -> "Médicament (nom et dosage)"
    Category.PRESCRIPTION -> "Intitulé (facultatif)"
    Category.ALLERGY -> "Allergène (ex. pénicilline, arachide)"
    Category.VACCINE -> "Vaccin"
    Category.CONDITION -> "Antécédent (ex. asthme, appendicectomie)"
    Category.FAMILY -> "Maladie ou problème de santé"
    Category.CONSULTATION -> "Objet (facultatif)"
    else -> "Titre"
}
private fun dateLabel(c: Category) = when (c) {
    Category.TREATMENT -> "Début du traitement"; Category.ALLERGY -> "Découverte"; Category.CONDITION -> "Début"
    Category.VACCINE -> "Date d'injection"; Category.LAB -> "Date du prélèvement"; Category.PRESCRIPTION -> "Date de l'ordonnance"
    else -> "Date"
}
/** Title of the form: it names what is being added or changed, so no separate heading is needed. */
private fun formTitle(c: Category, new: Boolean) = when (c) {
    Category.LAB -> if (new) "Nouveau bilan" else "Modifier le bilan"
    Category.TREATMENT -> if (new) "Nouveau traitement" else "Modifier le traitement"
    Category.PRESCRIPTION -> if (new) "Nouvelle ordonnance" else "Modifier l'ordonnance"
    Category.ALLERGY -> if (new) "Nouvelle allergie" else "Modifier l'allergie"
    Category.VACCINE -> if (new) "Nouveau vaccin" else "Modifier le vaccin"
    Category.CONDITION -> if (new) "Nouvel antécédent" else "Modifier l'antécédent"
    Category.FAMILY -> "Antécédent familial"
    Category.CONSULTATION -> if (new) "Nouvelle consultation" else "Modifier la consultation"
    Category.EXAM -> if (new) "Nouvel examen" else "Modifier l'examen"
    Category.DOCUMENT -> "Modifier le document"
    else -> if (new) "Nouvelle saisie" else "Modifier"
}
/** Records whose date is often remembered only roughly: the precision choice is shown straight away. */
private val roughlyDated = setOf(Category.ALLERGY, Category.CONDITION, Category.VACCINE)
private fun practitionerLabel(c: Category) = when (c) {
    Category.LAB -> "Laboratoire (facultatif)"; Category.EXAM -> "Centre ou praticien (facultatif)"; Category.PRESCRIPTION -> "Prescripteur (facultatif)"
    Category.VACCINE -> "Vacciné par (facultatif)"; Category.TREATMENT -> "Prescrit par (facultatif)"
    else -> "Professionnel (facultatif)"
}

@OptIn(ExperimentalMaterial3Api::class)
/**
 * The form of a record. When notifications are off ([notificationsOff]), a treatment whose reminder is chosen says so under
 * the choice, and saving one whose reminder was just switched on calls [onAllowNotifications] to ask Android.
 *
 * Rule 61: a lab report or a prescription filled from a document read ([read]) opens with what was read
 * ([initialInput]); each field still equal to what was read carries its mark and opens its extract, and saving with fields
 * left to check asks once.
 */
@Composable fun EntryForm(
    prior: Entry?, initialCategory: Category = Category.MEASURE, onDismiss: () -> Unit, fixedMeasure: String? = null,
    notificationsOff: Boolean = false, onAllowNotifications: () -> Unit = {}, initialTitle: String = "", initialPractitioner: String = "",
    initialInput: ClinicalInput? = null, pdfs: List<PendingPdf> = emptyList(), onPickPdf: () -> Unit = {}, onDropPdf: (Int) -> Unit = {},
    attachEnabled: Boolean = true, dossierIds: Set<String>? = null, dossiers: List<Dossier> = emptyList(),
    onDossiers: (Set<String>) -> Unit = {}, onNewDossier: (String) -> Unit = {},
    medicationCard: (String) -> DirectoryCard? = { null },
    bookNow: Boolean = false, practitionerSpecialty: (String) -> String = { "" }, carnet: List<Entry> = emptyList(),
    linked: List<Entry> = emptyList(), onLinks: (Set<String>) -> Unit = {},
    appointmentReminders: String = "La veille à 18:00 et 2 h avant",
    // The 18th birthday of the person the entry belongs to (by default the profile shown): a weight dated from then has a floor.
    adultSince: LocalDate? = LocalAdultSince.current,
    // An animal's height may be a few centimetres.
    animal: Boolean = LocalAnimalProfile.current,
    read: ReadSource? = null,
    onSave: (ClinicalInput) -> Unit,
) {
    val category = prior?.category ?: initialInput?.category ?: initialCategory
    // A prescription's lines; an older one reads back as lines too (its posology becomes the first dose).
    var lines by rememberDraft { mutableStateOf(if (category != Category.PRESCRIPTION) emptyList() else prior?.let(Prescriptions::lines)?.ifEmpty { null } ?: initialInput?.lines?.ifEmpty { null } ?: listOf(PrescriptionLine(""))) }
    // A generated prescription title (« Ordonnance · A, B ») is left blank, so that it follows the lines again.
    var title by rememberDraft { mutableStateOf(prior?.title?.takeUnless { category == Category.PRESCRIPTION && Prescriptions.isDefaultTitle(it, lines) } ?: initialInput?.title ?: initialTitle) }
    val priorLocal = remember(prior) { prior?.date?.let { Dates.localDateTime(it) } }
    // « C'est pris : indiquer la date » opens an appointment to book on tomorrow, to be changed to its real day.
    var day by rememberDraft { mutableStateOf(if (bookNow) LocalDate.now().plusDays(1) else priorLocal?.toLocalDate() ?: initialInput?.date?.let(Dates::parseDay) ?: LocalDate.now()) }
    var time by rememberDraft { mutableStateOf(priorLocal?.toLocalTime()?.withSecond(0)?.withNano(0) ?: LocalTime.now().withSecond(0).withNano(0)) }
    // A measure keeps its stored date (even partial, from earlier versions) until its date or time field is changed.
    var dateTouched by rememberDraft { mutableStateOf(false) }
    // The stored date, or the one given to prefill a new record (a treatment created from a prescription dated « 2026-11 »).
    val startDate = prior?.date ?: initialInput?.date
    var precision by rememberDraft { mutableStateOf(when (startDate?.trim()?.length) { 4 -> Precision.YEAR; 7 -> Precision.MONTH; else -> Precision.DAY }) }
    // Switching an exact old date to « Mois » or « Année » keeps its month and year, not today's.
    val priorMonth = remember(prior) { Dates.monthYear(startDate, LocalDate.now()) }
    var year by rememberDraft { mutableStateOf(priorMonth.year.toString()) }
    var month by rememberDraft { mutableStateOf(priorMonth.monthValue.toString()) }
    var note by rememberDraft { mutableStateOf(prior?.notes.orEmpty()) }
    var professional by rememberDraft { mutableStateOf(prior?.practitioner ?: initialInput?.practitioner ?: initialPractitioner) }
    var measure by rememberDraft { mutableStateOf(prior?.healthType?.ifBlank { null } ?: fixedMeasure ?: if (initialCategory == Category.ACTIVITY) "Steps" else "Weight") }
    // A glucose or a blood pressure is typed in the unit chosen in Réglages: what is stored (mg/dL, mmHg) is shown in it.
    var value by rememberDraft { mutableStateOf(MeasureEntry.typed(measure, prior?.let { Clinical.value(it)?.toString() ?: Clinical.componentQuantities(it).firstOrNull()?.text("value") }.orEmpty())) }
    var second by rememberDraft { mutableStateOf(MeasureEntry.typed(measure, prior?.let { Clinical.componentQuantities(it).getOrNull(1)?.text("value") }.orEmpty())) }
    // What the form showed first: untouched, the stored values are saved as they were, not converted back from a rounded display.
    // B1: the values first shown, kept with the restored ones (rotation, lock): an edited value restored still counts as edited.
    val shownFirst = rememberDraft { value to second }
    var details by rememberDraft { mutableStateOf(prior?.let(Clinical::details) ?: initialInput?.details.orEmpty()) }
    // Values given to prefill (a document read) are kept exactly as given: the marks of rule 61 compare them as they are.
    var results by rememberDraft { mutableStateOf(prior?.let(Clinical::results)?.ifEmpty { null } ?: initialInput?.results?.ifEmpty { null }
        ?: if (category == Category.LAB && prior == null) listOf(ResultInput("")) else emptyList()) }
    var error by rememberDraft { mutableStateOf("") }
    // Rule 48: the field [error] is about (title, year, nextDose, booking), said under it; "" for an error no field holds,
    // said at the top.
    var errorAt by rememberDraft { mutableStateOf("") }
    fun errorOf(field: String) = if (errorAt == field) error else ""
    var valueError by rememberDraft { mutableStateOf("") }
    var timeError by rememberDraft { mutableStateOf("") }
    // A blood test or a consultation has a known day: the month/year choice stays one tap away instead of on top.
    var partialDate by rememberDraft { mutableStateOf(precision != Precision.DAY || category in roughlyDated) }
    val document = prior?.resource?.text("resourceType") == "DocumentReference"
    // A prescription is written line by line; one imported as a PDF keeps title, date and notes.
    val prescription = category == Category.PRESCRIPTION && !document
    // Lab and exam reports imported as PDF can receive their results; other documents keep title, date and notes.
    val reportFields = category in setOf(Category.LAB, Category.EXAM)
    val structured = !document || reportFields
    val numeric = !document && category in setOf(Category.MEASURE, Category.ACTIVITY)
    val metric = measures.single { it.type == measure }
    // A measure opened from its own screen needs no category, type, title or practitioner.
    val quick = fixedMeasure != null || (prior != null && numeric)
    // A treatment whose medication is known (edited, or started from the medication's page or a prescription line).
    val fixedMedication = rememberDraft { category == Category.TREATMENT && (prior?.title ?: initialInput?.title).orEmpty().isNotBlank() }
    // A consultation may have a time, and when it is still to come it is an appointment with its « À préparer » list (rule 22).
    val visit = category == Category.CONSULTATION && !document
    var visitTime by rememberDraft { mutableStateOf(if (visit) startDate?.takeIf { it.trim().length > 10 }?.let { Dates.localDateTime(it)?.toLocalTime()?.withSecond(0)?.withNano(0) } else null) }
    var prep by rememberDraft { mutableStateOf(Appointments.decode(details[Appointments.KEY].orEmpty())) }
    var prepDraft by rememberDraft { mutableStateOf("") }
    // « Pris » or « À prendre » (rule 22): an appointment to book has only an optional deadline, a day or a month.
    var toBook by rememberDraft { mutableStateOf(visit && !bookNow && details[Appointments.BOOKING] == Appointments.TO_BOOK) }
    var deadline by rememberDraft { mutableStateOf(if (toBook) details[Appointments.DEADLINE].orEmpty() else "") }
    // Rule 54: each appointment keeps its own « Me le rappeler » switch, on unless turned off.
    var remind by rememberDraft { mutableStateOf(details[Appointments.REMINDER] != Appointments.REMINDER_OFF) }
    // The form of an appointment (mockup « Saisie d'un rendez-vous »), chosen when it opens: one to book, or a consultation
    // dated today or later. A past consultation keeps the consultation form.
    val appointmentForm = rememberDraft { visit && (toBook || bookNow || (startDate != null && precision == Precision.DAY && !day.isBefore(LocalDate.now()))) }
    // A consultation noted today (one comes out of the practice) stays a consultation: only a later day turns its form into an appointment's.
    val appointment = visit && (toBook || (precision == Precision.DAY && (day.isAfter(LocalDate.now()) || (appointmentForm && !day.isBefore(LocalDate.now())))))
    // The practitioner whose card gave the title (« Repris de la fiche de Dr Martin »), while it is unchanged.
    var titleFrom by rememberDraft { mutableStateOf<Pair<String, String>?>(null) }
    var pendingLinks by rememberDraft { mutableStateOf(emptySet<String>()) }
    var bringing by rememberDraft { mutableStateOf(false) }; var linking by rememberDraft { mutableStateOf(false) }

    // A family history is not dated: it keeps the day it was noted.
    val undated = category == Category.FAMILY
    fun dateValue(): String = when {
        undated -> prior?.date ?: LocalDate.now().toString()
        // An appointment to book is dated the day it was noted; its deadline is apart.
        visit && toBook -> prior?.takeIf { Appointments.toBook(it) }?.date ?: LocalDate.now().toString()
        // Untouched dates keep their original text (seconds, offset or partial precision).
        numeric -> Dates.measureDate(prior?.date, day, time, dateTouched)
        precision == Precision.YEAR -> year.trim()
        precision == Precision.MONTH -> "${year.trim()}-${month.padStart(2, '0')}"
        visit -> visitTime?.let { Dates.dateTime(day, it) } ?: day.toString()
        prior != null && priorLocal != null && prior.date.length > 10 && day == priorLocal.toLocalDate() -> prior.date
        else -> day.toString()
    }
    fun defaultTitle(): String = when (category) {
        Category.CONSULTATION -> details["specialty"]?.takeIf { it.isNotBlank() }?.let { "Consultation · $it" } ?: "Consultation"
        Category.EXAM -> details["examType"].orEmpty()
        Category.LAB -> results.singleOrNull { !it.isBlank() }?.name.orEmpty().ifBlank { "Bilan biologique" }
        else -> if (numeric) metric.label else ""
    }
    // Rule 61: the marks of a form filled from a document read follow the values; a doubt lifted by « C'est juste » stays lifted.
    val proposal = read?.proposal
    var review by rememberDraft { mutableStateOf(ReadReview()) }
    var opened by rememberDraft { mutableStateOf<ReadOpened?>(null) }
    var unreadOpen by rememberDraft { mutableStateOf(false) }
    var unreadAdded by rememberDraft { mutableStateOf(emptySet<Int>()) }
    // « Enregistrer sans vérifier ? » is asked once.
    var askedSave by rememberDraft { mutableStateOf(false) }
    var confirmingSave by rememberDraft { mutableStateOf(false) }
    var resultRequest by remember { mutableStateOf<ResultFocusRequest?>(null) }
    // The form's [LocalFormChanged], for the sheets of a document read, composed outside its dialog: a value corrected, a line
    // added or a doubt lifted there makes the form ask before it is left, as any field does.
    val formChanged = remember { arrayOf<() -> Unit>({}) }
    val scope = rememberCoroutineScope()
    val dateBringer = remember { BringIntoViewRequester() }
    val practitionerBringer = remember { BringIntoViewRequester() }
    val linesBringer = remember { BringIntoViewRequester() }
    fun dateMark() = proposal?.let { ReadingForm.mark(it.date, dateValue(), review) }
    fun practitionerMark() = proposal?.let { ReadingForm.mark(it.practitioner, professional, review) }
    fun resultMark(r: ResultInput) = proposal?.let { ReadingForm.mark(ReadingForm.result(it, r), r, review) }
    fun lineMark(l: PrescriptionLine) = proposal?.let { ReadingForm.mark(ReadingForm.line(it, l), l, review) }
    val doubts = if (proposal == null) emptyList() else ReadingForm.doubts(proposal, dateValue(), professional, results, if (prescription) lines else emptyList(), review)
    val pending = ReadingForm.pending(doubts)
    fun openMark(field: ReadField, index: Int, name: String, mark: ReadMark?, value: String, proposed: Proposed<*>?, unit: String = "") {
        if (mark != null && proposed != null) opened = ReadOpened(field, index, name, mark, value, unit, proposed.evidence)
    }
    /** Leads to a field: a result's value takes the cursor, another field is scrolled into view (once the sheet is gone). */
    fun reveal(field: ReadField, index: Int) {
        scope.launch {
            delay(250)
            when (field) {
                ReadField.DATE -> dateBringer.bringIntoView()
                ReadField.PRACTITIONER -> practitionerBringer.bringIntoView()
                ReadField.RESULT -> { resultRequest = ResultFocusRequest(index, name = false) }
                ReadField.LINE -> linesBringer.bringIntoView()
            }
        }
    }
    /** « Vérifier »: the first field left to check, in the order of the form. */
    fun revealFirstDoubt() {
        val result = results.indexOfFirst { resultMark(it) == ReadMark.DOUBT }
        when {
            dateMark() == ReadMark.DOUBT -> reveal(ReadField.DATE, 0)
            practitionerMark() == ReadMark.DOUBT -> reveal(ReadField.PRACTITIONER, 0)
            result >= 0 -> reveal(ReadField.RESULT, result)
            prescription && lines.any { lineMark(it) == ReadMark.DOUBT } -> reveal(ReadField.LINE, 0)
        }
    }

    fun save() {
        if (doubts.isNotEmpty() && !askedSave) { askedSave = true; confirmingSave = true; return }
        val today = LocalDate.now()
        fun fail(field: String, text: String) { error = text; errorAt = field }
        if (title.isBlank() && defaultTitle().isBlank() && !prescription) {
            fail("title", when (category) {
                Category.ALLERGY -> "Indiquez l'allergène."; Category.VACCINE -> "Indiquez le vaccin."; Category.TREATMENT -> "Indiquez le médicament."
                Category.CONDITION -> "Indiquez l'antécédent."; Category.FAMILY -> "Indiquez la maladie ou le problème de santé."; Category.EXAM -> "Indiquez l'intitulé de l'examen."; else -> "Indiquez un titre."
            })
            return
        }
        // A year or a month typed by hand: four digits, not before 1900, and not in the future for what already happened.
        if (!numeric && !undated && !(visit && toBook) && precision != Precision.DAY) {
            val y = year.trim().toIntOrNull()
            if (y == null || year.trim().length != 4 || y < 1900) { fail("year", "Indiquez l'année sur quatre chiffres (par exemple ${today.year})."); return }
            val ahead = if (precision == Precision.YEAR) y > today.year else java.time.YearMonth.of(y, month.toIntOrNull()?.coerceIn(1, 12) ?: 1) > java.time.YearMonth.from(today)
            if (ahead && !visit) { fail("year", "Cette date est dans le futur."); return }
        }
        if (category == Category.VACCINE) Dates.parseDay(details["nextDose"].orEmpty())?.let { next ->
            val injected = if (precision == Precision.DAY) day else null
            if (injected != null && !next.isAfter(injected)) { fail("nextDose", "Le prochain rappel doit être après la date d'injection."); return }
        }
        if (visit && toBook && title.isBlank() && professional.isBlank()) { fail("booking", "Indiquez le soignant ou l'objet du rendez-vous à prendre."); return }
        // Rule 48: a wrong value is said under its field, which is outlined; the banner at the top is only for an error no field holds.
        if (numeric) MeasureEntry.check(measure, value, second, adult = adultSince != null && !day.isBefore(adultSince), animal = animal)?.let { valueError = it; return }
        // A measure is taken, never planned: a time later than now is said under the time.
        if (numeric && (prior == null || dateTouched)) MeasureEntry.checkWhen(java.time.LocalDateTime.of(day, time), java.time.LocalDateTime.now())?.let { timeError = it; return }
        // « 12,5 / 8 » as it is said in France (centimetres of mercury) is saved in mmHg: 125 / 80.
        val untouched = prior != null && measure == prior.healthType && (value to second) == shownFirst
        val (first, other) = when {
            untouched -> (Clinical.value(prior!!)?.toString() ?: Clinical.componentQuantities(prior).firstOrNull()?.text("value")).orEmpty() to Clinical.componentQuantities(prior).getOrNull(1)?.text("value").orEmpty()
            numeric -> MeasureEntry.normalized(measure, value, second)
            else -> value to second
        }
        // A treatment takes the route of its medication's card (the form no longer asks for it).
        val kept = if (category == Category.CONDITION && (details["clinicalStatus"] ?: "active") == "active") details - "endDate"
            else if (category == Category.TREATMENT) MedicationPage.withRoute(details, medicationCard(title.trim()))
            // A point written but not yet added is kept too.
            else if (visit) details + (Appointments.KEY to Appointments.encode(prep + listOfNotNull(prepDraft.trim().takeIf { it.isNotEmpty() }?.let { PrepItem(it) }))) +
                (Appointments.BOOKING to if (toBook) Appointments.TO_BOOK else "") + (Appointments.DEADLINE to if (toBook) deadline else "") +
                (Appointments.REMINDER to if (toBook || remind) "" else Appointments.REMINDER_OFF)
            else details
        val input = ClinicalInput(category, title.ifBlank { defaultTitle() }, dateValue(), note, professional, measure, first.replace(',', '.'), other.replace(',', '.'),
            details = if (structured && !prescription) kept else emptyMap(), results = if (reportFields) results.filterNot { it.isBlank() } else emptyList(),
            lines = if (prescription) lines else emptyList())
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input) } catch (e: IllegalArgumentException) { fail("", e.message ?: "Vérifiez la saisie."); return }
        onSave(input)
        val switchedOn = (category == Category.TREATMENT && input.details["reminder"] in Reminders.MODES && prior?.let { Clinical.details(it)["reminder"] } !in Reminders.MODES) ||
            (category == Category.VACCINE && !input.details["nextDose"].isNullOrEmpty() && prior?.let { Clinical.details(it)["nextDose"] }.isNullOrEmpty())
        if (notificationsOff && switchedOn) onAllowNotifications()
    }

    // Rule 61: what remains to check, above « Enregistrer ».
    val pendingFooter: (@Composable () -> Unit)? = if (pending == null) null else { { ReadPending(pending) } }
    FullScreenDialog(if (numeric) { if (prior != null) "Modifier" else if (quick) "Nouvelle mesure" else "Nouvelle saisie" }
        else if (appointmentForm) "Rendez-vous" else if (appointment) { if (prior == null) "Nouveau rendez-vous" else "Modifier le rendez-vous" } else formTitle(category, prior == null),
        onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save, footer = pendingFooter,
        // A document read opens the form filled: leaving it would lose the document, so it asks, and a lock keeps it.
        startsChanged = read != null) {
        // Rule 61 (boards SaisieBilanLu, SaisieOrdonnanceLue): the document read, what it was read as, what was read.
        if (read != null) ReadHeaderCard(read.sourceLine, ReadingForm.kindLine(read.proposal.kind), ReadingForm.summary(read.proposal, doubts.size), read.onChange)
        if (numeric) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryBadge(category, 44.dp)
            Text(if (quick) HealthData.label(measure) else category.addLabel, style = MaterialTheme.typography.titleLarge)
        }
        // An error no field holds (a check of the whole record), at the top: long forms (a full blood count) would otherwise hide it below the fold.
        // Also an error of a field folded away (the date of a new allergy, under « Plus de détails »): the fold may be closed.
        if (error.isNotEmpty() && (errorAt.isEmpty() || (errorAt == "year" && category == Category.ALLERGY && prior == null))) Notice(error, error = true)
        val changed = LocalFormChanged.current
        formChanged[0] = changed
        if (!document && !quick && numeric) ChoiceField("Mesure", measure, measures.filter { (it.type in setOf("Steps", "SleepSession", "ExerciseSession")) == (category == Category.ACTIVITY) }.map { it.type to it.label }) {
            measure = it; valueError = ""; if (title.isBlank() || measures.any { m -> m.label == title }) title = measures.single { m -> m.type == it }.label
        }
        val names = LocalDirectoryNames.current
        // A treatment names a medication (a prescription, in each of its lines): those of the directory are offered.
        val suggestions = Vocabulary.titleSuggestions(category) + if (category == Category.TREATMENT) names.medications else emptyList()
        if (appointmentForm) {
            // Rule 41 (mockup boards SaisieRendezVous and SaisieRendezVousAPrendre): two illustrated tiles.
            ChoiceTiles(FormTiles.booking, if (toBook) "toBook" else "booked", { toBook = it == "toBook"; error = "" })
            if (toBook) Text("Un rendez-vous à prendre reste dans « À venir » jusqu'à ce que vous indiquiez sa date.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // The practitioner first: their card gives the specialty, which titles the appointment.
            SuggestField(practitionerLabel(category), professional, { name ->
                professional = name; error = ""
                val from = practitionerSpecialty(name)
                if (from.isNotBlank() && (title.isBlank() || title == titleFrom?.second)) { title = from; titleFrom = name to from }
            }, names.practitioners, wrong = errorOf("booking").isNotEmpty())
            SuggestField("Spécialité ou objet (facultatif)", title, { title = it; error = "" }, suggestions,
                supporting = titleFrom?.takeIf { it.second == title }?.let { "Repris de la fiche de ${it.first}. Donne son titre au rendez-vous." }.takeIf { errorOf("booking").isEmpty() },
                wrong = errorOf("booking").isNotEmpty())
            if (errorOf("booking").isNotEmpty()) FieldError(errorOf("booking"))
        } else when {
            // A treatment started or edited from its medication names it already: shown, not asked again (mockup « Saisie d'un traitement »).
            fixedMedication -> MedicationHeader(title, medicationCard(title)?.let(MedicationPage::describe).orEmpty())
            numeric && quick && measure != "ExerciseSession" -> {}
            prescription -> {} // its title is optional and comes after the medications
            numeric -> Field(if (measure == "ExerciseSession" && category == Category.ACTIVITY) "Activité (ex. course, vélo)" else "Titre", title, { title = it })
            suggestions.isNotEmpty() && !document -> SuggestField(titleLabel(category), title, { title = it; error = "" }, suggestions, wrong = errorOf("title").isNotEmpty())
            else -> Field(if (document) "Titre du document" else titleLabel(category), title, { title = it; error = "" }, wrong = errorOf("title").isNotEmpty())
        }
        if (errorOf("title").isNotEmpty()) FieldError(errorOf("title"))

        // The date of an allergy is seldom known: it sits under « Plus de détails » (mockup board SaisieAllergieDetails).
        val dateInFold = category == Category.ALLERGY && prior == null
        val dateSection: @Composable () -> Unit = {
            if (undated) {
            } else if (numeric) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // A partial stored date has no day or time to show: the fields start from now, and the stored date is said below.
                    val stored = prior?.date?.takeIf { !dateTouched && priorLocal == null && it.isNotBlank() }?.let { "Date enregistrée : ${Dates.display(it)}" }
                    DateField("Date", day, { if (it != null) { day = it; dateTouched = true; timeError = "" } }, Modifier.weight(1.5f), supporting = stored, short = true)
                    TimeField("Heure", time, { time = it; dateTouched = true; timeError = "" }, Modifier.weight(1f))
                }
                if (timeError.isNotEmpty()) FieldError(timeError)
            } else if (appointmentForm && toBook) {
                DeadlineField(deadline) { deadline = it; error = "" }
            } else if (appointmentForm) {
                // Two fields of the same width: « Heure » stays on one line (its button removes it).
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DateField(dateLabel(category), day, { if (it != null) { day = it; error = "" } }, Modifier.weight(1f), pastOnly = false, short = true)
                    OptionalTimeField("Heure", visitTime, { visitTime = it }, Modifier.weight(1f))
                }
            } else if (!partialDate) {
                Column(Modifier.bringIntoViewRequester(dateBringer)) {
                    ReadFieldMark(dateMark()) { openMark(ReadField.DATE, 0, dateLabel(category), dateMark(), Dates.display(proposal?.date?.value.orEmpty()), proposal?.date) }
                    // A past consultation may have a time.
                    if (visit) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DateField(dateLabel(category), day, { if (it != null) { day = it; error = "" } }, Modifier.weight(1f), pastOnly = false, short = true)
                        OptionalTimeField("Heure", visitTime, { visitTime = it }, Modifier.weight(1f))
                    } else DateField(dateLabel(category), day, { if (it != null) { day = it; error = "" } })
                    TextButton(onClick = { partialDate = true }) { Text("Je ne connais que le mois ou l'année") }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(dateLabel(category), style = MaterialTheme.typography.labelLarge)
                    Text("Indiquez seulement ce dont vous êtes sûr.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Precision.entries.forEachIndexed { index, p ->
                        SegmentedButton(selected = precision == p, onClick = { if (precision != p) changed(); precision = p }, shape = SegmentedButtonDefaults.itemShape(index, Precision.entries.size)) { Text(p.label) }
                    }
                }
                when (precision) {
                    Precision.DAY -> DateField(dateLabel(category), day, { if (it != null) { day = it; error = "" } }, pastOnly = !visit)
                    Precision.MONTH -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ChoiceField("Mois", month, monthNames, Modifier.weight(1.4f)) { month = it; error = "" }
                        Field("Année", year, { year = it.filter(Char::isDigit).take(4); error = "" }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Number, wrong = errorOf("year").isNotEmpty())
                    }
                    Precision.YEAR -> Field("Année", year, { year = it.filter(Char::isDigit).take(4); error = "" }, keyboard = KeyboardType.Number, wrong = errorOf("year").isNotEmpty())
                }
                if (precision != Precision.DAY && errorOf("year").isNotEmpty()) FieldError(errorOf("year"))
            }

        }
        if (!dateInFold) dateSection()

        if (numeric) {
            val (firstWrong, secondWrong) = if (valueError.isEmpty()) false to false else MeasureEntry.wrongFields(measure, value, second)
            if (measure == "BloodPressure") Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CheckedField("Systolique (${MeasureUnits.unit(measure)})", value, { value = it; valueError = "" }, firstWrong, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                CheckedField("Diastolique (${MeasureUnits.unit(measure)})", second, { second = it; valueError = "" }, secondWrong, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
            } else if (measure in setOf("SleepSession", "ExerciseSession")) {
                // A duration is said in hours and minutes; it is stored in minutes.
                val total = value.replace(',', '.').toDoubleOrNull()?.toInt()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field("Heures", total?.let { (it / 60).toString() }.orEmpty(), { h -> value = MeasureEntry.minutes(h, total?.let { (it % 60).toString() }.orEmpty()) }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Number)
                    Field("Minutes", total?.let { (it % 60).toString() }.orEmpty(), { m -> value = MeasureEntry.minutes(total?.let { (it / 60).toString() }.orEmpty(), m) }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Number)
                }
                if (measure == "SleepSession") Text("Une période de sommeil : elle s'ajoute à celles déjà enregistrées pour la même nuit.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else CheckedField("Valeur (${MeasureUnits.unit(measure, metric.unit)})", value, { value = it; valueError = "" }, firstWrong, keyboard = KeyboardType.Decimal,
                supporting = MeasureEntry.hint(measure).takeIf { valueError.isEmpty() })
            if (valueError.isNotEmpty()) FieldError(valueError)
            if (measure == "Steps" && category == Category.ACTIVITY) Field("Durée de la période (minutes)", second, { second = it }, keyboard = KeyboardType.Number)
        }
        // An appointment names its specialty in its title (« Spécialité ou objet »).
        val hiddenFields = when { category == Category.TREATMENT -> setOf("route"); appointmentForm -> setOf("specialty"); else -> emptySet() }
        // Rule 10: the optional fields seldom used are folded under « Plus de détails » (mockup boards Saisie…Details).
        val folding = !numeric && !document
        val foldKeys = if (!folding) emptySet() else when {
            category == Category.TREATMENT -> setOf("status")
            category == Category.ALLERGY -> setOf("clinicalStatus", "verification")
            category == Category.VACCINE -> setOf("lot")
            category == Category.FAMILY -> setOf("onsetAge", "deceased")
            appointmentForm -> setOf("reason")
            else -> emptySet()
        }
        val allKeys = Vocabulary.fields(category).map { it.key }.toSet()
        if (structured && !numeric) DetailFields(category, details, notificationsOff, onAllowNotifications, hidden = hiddenFields + foldKeys,
            errors = errorOf("nextDose").takeIf { it.isNotEmpty() }?.let { mapOf("nextDose" to it) }.orEmpty()) { key, v -> details = details + (key to v); error = "" }
        if (appointmentForm && !toBook) {
            AppointmentReminderField(remind, appointmentReminders) { remind = it }
            if (remind && notificationsOff)
                Notice("Les notifications sont désactivées : ce rappel ne s'affichera pas.", icon = Icons.Outlined.NotificationsOff, actionLabel = "Autoriser", onAction = onAllowNotifications)
        }
        // An exam offers the names of the measurements already entered in this profile's exams.
        if (reportFields) ResultsEditor(category, results, { results = it; error = "" }, suggestions = if (category == Category.EXAM) names.examMeasures else emptyList(),
            mark = { r -> resultMark(r) },
            onMark = { r -> openMark(ReadField.RESULT, results.indexOf(r), r.name, resultMark(r), r.value, proposal?.let { ReadingForm.result(it, r) }, r.unit) },
            request = resultRequest, onRequest = { resultRequest = null },
            below = {
                val remaining = proposal?.unread?.withIndex()?.filter { it.index !in unreadAdded }.orEmpty()
                if (remaining.isNotEmpty()) UnreadCard(remaining.map { it.value }) { unreadOpen = true }
            })
        // The practitioner of a visit, a report or a prescription is part of the record; that of a treatment, an allergy or a vaccine is a detail.
        val practitionerShown = !quick && !appointmentForm && !undated
        val practitionerFolded = practitionerShown && folding && category !in setOf(Category.CONSULTATION, Category.LAB, Category.EXAM, Category.PRESCRIPTION)
        // A prescription reads like the paper: date, prescriber, then one card per medication.
        if (practitionerShown && !practitionerFolded) Column(Modifier.bringIntoViewRequester(practitionerBringer)) {
            ReadFieldMark(practitionerMark()) {
                openMark(ReadField.PRACTITIONER, 0, if (prescription) "Prescripteur" else "Laboratoire", practitionerMark(), proposal?.practitioner?.value.orEmpty(), proposal?.practitioner)
            }
            SuggestField(practitionerLabel(category), professional, { professional = it }, names.practitioners)
        }
        if (prescription) {
            val linesEditor: @Composable () -> Unit = {
                PrescriptionLinesEditor(lines, names.medications, mark = { l -> lineMark(l) },
                    onMark = { l -> openMark(ReadField.LINE, lines.indexOf(l), l.medication, lineMark(l), l.medication, proposal?.let { ReadingForm.line(it, l) }) }) { lines = it; error = "" }
            }
            if (read != null) Column(Modifier.bringIntoViewRequester(linesBringer), verticalArrangement = Arrangement.spacedBy(16.dp)) { linesEditor() } else linesEditor()
            // « Lecture avancée » offered while a posology read is left to complete (board SaisieOrdonnanceLue).
            read?.offer?.let { offer -> if (lines.any { ReadingForm.incomplete(it) && it.medication.isNotBlank() }) offer() }
            // A fixed hint: the field keeps its height while typing.
            Field("Intitulé (facultatif)", title, { title = it; error = "" }, supporting = "Si vide : « Ordonnance · » et les médicaments")
        }
        val prepShown = visit && (appointmentForm || appointment || prep.isNotEmpty())
        val optional: @Composable () -> Unit = {
            if (dateInFold) dateSection()
            if (foldKeys.isNotEmpty() && structured) DetailFields(category, details, notificationsOff, onAllowNotifications, hidden = allKeys - foldKeys) { key, v -> details = details + (key to v); error = "" }
            // An appointment's questions and documents to bring; a past consultation keeps its list, if it has one.
            if (prepShown) PrepEditor(prep, prepDraft, { prepDraft = it },
                onBring = if (appointmentForm && carnet.isNotEmpty()) { { bringing = true } } else null) { prep = it }
            if (practitionerFolded) SuggestField(practitionerLabel(category), professional, { professional = it }, names.practitioners)
            Field(when (category) {
                Category.TREATMENT, Category.PRESCRIPTION -> "Notes (conseils, effets ressentis…)"
                Category.LAB -> "Commentaire du laboratoire ou notes"
                else -> "Notes (facultatif)"
            }, note, { note = it }, 3)
            // An appointment links records from its form too (mockup « Saisie d'un rendez-vous »), saved with it.
            if (appointmentForm && carnet.isNotEmpty()) FormLinks(linked, carnet.filter { it.id in pendingLinks }, onRemove = { id -> pendingLinks = pendingLinks - id; onLinks(pendingLinks) },
                onAdd = { linking = true })
            // Any record may keep its PDFs (chosen here, saved with it); saving never depends on them.
            if (HealthData.isRecord(category) && !quick) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Document", style = MaterialTheme.typography.labelLarge)
                AttachmentSection(pdfs.map { it.name to it.bytes.size.toLong() }, onAdd = onPickPdf, onRemove = onDropPdf, enabled = attachEnabled)
            }
            // The record's dossiers ([dossierIds] null: none shown, its links are kept), saved with it.
            if (dossierIds != null && !quick) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Dossiers", style = MaterialTheme.typography.labelLarge)
                DossierPicker(dossiers, dossierIds, enabled = attachEnabled, onChange = onDossiers, onCreate = onNewDossier)
            }
        }
        if (folding) {
            val keyNames = mapOf("status" to "statut", "clinicalStatus" to "statut", "verification" to "diagnostic", "lot" to "numéro de lot",
                "onsetAge" to "âge au diagnostic", "deceased" to "décès", "reason" to "motif")
            val contents = foldContents(
                "date de découverte".takeIf { dateInFold }, *foldKeys.mapNotNull { keyNames[it] }.distinct().toTypedArray(),
                "à préparer".takeIf { prepShown },
                (when (category) { Category.TREATMENT -> "prescripteur"; Category.VACCINE -> "vacciné par"; else -> "professionnel" }).takeIf { practitionerFolded },
                "notes", "liens".takeIf { appointmentForm && carnet.isNotEmpty() }, "document".takeIf { HealthData.isRecord(category) && !quick },
                "dossiers".takeIf { dossierIds != null && !quick })
            // Nothing filled is ever hidden: a record edited with any of these opens with the fold open.
            val filled = !dossierIds.isNullOrEmpty() || pdfs.isNotEmpty() || linked.isNotEmpty() || prep.isNotEmpty() ||
                prior != null && (prior.notes.isNotBlank() || (practitionerFolded && prior.practitioner.isNotBlank()) || prior.attachmentIds.isNotEmpty() ||
                foldKeys.any { k -> details[k].orEmpty().let { v -> v.isNotBlank() && v != Vocabulary.fields(category).find { it.key == k }?.default } })
            MoreDetails(contents, initiallyOpen = filled) { optional() }
        } else optional()
        if (category == Category.PRESCRIPTION) Notice("La saisie décrit votre document ; elle ne constitue pas une prescription médicale.")
    }
    if (read != null) {
        opened?.let { o ->
            val valueField: (@Composable () -> Unit)? = if (o.field != ReadField.RESULT) null else {
                {
                    val r = results.getOrNull(o.index)
                    if (r != null) ReadValueField(if (r.unit.isBlank()) "Valeur" else "Valeur · ${r.unit}", r.value,
                        { v -> formChanged[0](); results = results.toMutableList().also { it[o.index] = r.copy(value = v) } }, doubt = resultMark(r) == ReadMark.DOUBT)
                }
            }
            // A value changed in the sheet is no longer the one read: « C'est juste » would vouch for what was not read.
            val stillRead = o.field != ReadField.RESULT || results.getOrNull(o.index)?.let { resultMark(it) } != null
            EvidenceSheet(o, read.crop, onDismiss = { opened = null }, onCorrect = { opened = null; reveal(o.field, o.index) },
                onConfirm = { formChanged[0](); review = review.confirm(o.evidence); opened = null }, confirmEnabled = stillRead,
                field = valueField, advanced = o.field == ReadField.LINE && ReadingForm.key(o.evidence) in read.advanced)
        }
        if (unreadOpen) {
            val remaining = proposal?.unread?.withIndex()?.filter { it.index !in unreadAdded }.orEmpty()
            UnreadSheet(remaining.map { it.value }, onAdd = { position ->
                val row = remaining[position]
                formChanged[0]()
                unreadAdded = unreadAdded + row.index
                results = results + ReadingForm.unread(row.value)
                resultRequest = ResultFocusRequest(results.size - 1, name = true)
                if (remaining.size == 1) unreadOpen = false
            }, onDismiss = { unreadOpen = false })
        }
        if (confirmingSave) AlertDialog(onDismissRequest = { confirmingSave = false }, title = { Text("Enregistrer sans vérifier ?") }, text = { Text(pending.orEmpty()) },
            confirmButton = { TextButton(onClick = { confirmingSave = false; save() }) { Text("Enregistrer") } },
            dismissButton = { TextButton(onClick = { confirmingSave = false; revealFirstDoubt() }) { Text("Vérifier") } })
    }
    val brought = Appointments.refs(prep)
    if (bringing) RelatedPicker(carnet.filter { it.id !in brought }, title = "Apporter un élément du carnet", onDismiss = { bringing = false }, onPick = { e ->
        prep = prep + PrepItem(Appointments.bringText(e, Dates.display(e.date, short = true)), ref = Appointments.refOf(e)); bringing = false
    })
    val linkedIds = linked.map { it.id }.toSet()
    if (linking) RelatedPicker(carnet.filter { it.id !in linkedIds && it.id !in pendingLinks }, onDismiss = { linking = false }, onPick = { e ->
        pendingLinks = pendingLinks + e.id; onLinks(pendingLinks); linking = false
    })
}

/**
 * « À prendre avant (facultatif) » of an appointment to book: a day from the calendar, or a month alone (« 2027-01 »);
 * empty, no deadline. Passed, the appointment is flagged late.
 */
@Composable private fun DeadlineField(deadline: String, onChange: (String) -> Unit) {
    val hint = "Un jour, ou seulement le mois. Passé ce délai, le rendez-vous est signalé en retard."
    var monthly by rememberDraft { mutableStateOf(deadline.length == 7) }
    Column {
        if (!monthly) {
            DateField("À prendre avant (facultatif)", Dates.parseDay(deadline), { onChange(it?.toString().orEmpty()) }, allowClear = true, pastOnly = false,
                supporting = hint, placeholder = "Sans délai")
            TextButton(onClick = { monthly = true; onChange(java.time.YearMonth.now().plusMonths(1).toString()) }) { Text("Seulement le mois") }
        } else {
            val ym = runCatching { java.time.YearMonth.parse(deadline) }.getOrNull() ?: java.time.YearMonth.now().plusMonths(1)
            Text("À prendre avant (facultatif)", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ChoiceField("Mois", ym.monthValue.toString(), monthNames, Modifier.weight(1.4f)) { onChange(ym.withMonth(it.toInt()).toString()) }
                ChoiceField("Année", ym.year.toString(), (0..5).map { (java.time.Year.now().value + it).toString().let { y -> y to y } }, Modifier.weight(1f)) { onChange(ym.withYear(it.toInt()).toString()) }
            }
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            Row {
                // A day of the month chosen (its last day, the deadline it meant), to change in the calendar.
                TextButton(onClick = { monthly = false; onChange(ym.atEndOfMonth().toString()) }) { Text("Un jour précis") }
                TextButton(onClick = { monthly = false; onChange("") }) { Text("Sans délai") }
            }
        }
    }
}

/** « Éléments liés » of an appointment's form: those already linked, read only, then those chosen here, each removable. */
@Composable private fun FormLinks(linked: List<Entry>, added: List<Entry>, onRemove: (String) -> Unit, onAdd: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Éléments liés", style = MaterialTheme.typography.labelLarge)
        CarnetCard {
            (linked + added).forEachIndexed { index, e ->
                if (index > 0) RowDivider()
                ListRow(e.title.ifBlank { e.category.addLabel }, supporting = "${Dates.display(e.date, short = true)} · ${e.category.addLabel}", strong = false,
                    leading = { CategoryBadge(e.category, 36.dp) },
                    trailing = if (e in added) { { IconButton(onClick = { onRemove(e.id) }) { Icon(Icons.Outlined.Close, "Retirer : ${e.title}") } } } else null)
            }
            if (linked.isNotEmpty() || added.isNotEmpty()) RowDivider()
            ActionItem(Icons.Outlined.Link, "Lier à un élément existant") { onAdd() }
        }
    }
}

@Composable fun DossierForm(prior: Dossier?, profileId: String, onDismiss: () -> Unit, onSave: (Dossier) -> Unit) {
    var title by rememberDraft { mutableStateOf(prior?.title.orEmpty()) }; var notes by rememberDraft { mutableStateOf(prior?.notes.orEmpty()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (prior == null) "Nouveau dossier" else "Modifier le dossier") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Titre", title, { title = it }, supporting = "Par exemple : Genou droit, Bilan annuel")
            Field("Contexte et notes", notes, { notes = it }, 3)
            Text("Rassemblez consultations, examens, résultats et documents sans les dupliquer.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { onSave(Dossier(prior?.id ?: newId(), profileId, title.trim(), notes)) }) { Text("Enregistrer") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}

/** The medication a treatment is for, with its form and route as its card gives them: the treatment inherits them. */
@Composable private fun MedicationHeader(name: String, description: String) {
    CarnetCard {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryBadge(Category.TREATMENT, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(listOf(description, "de la fiche du médicament").filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** « Rappel » of an appointment (rule 54, board SaisieRendezVous): one card, the amber bell of consultations and its switch. */
@Composable private fun AppointmentReminderField(on: Boolean, words: String, onChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Rappel", style = MaterialTheme.typography.labelLarge)
        val tone = Category.CONSULTATION.tone()
        Surface(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange)) {
            Row(Modifier.heightIn(min = 64.dp).padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp).background(tone.vivid, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Notifications, null, tint = tone.onVivid, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Me le rappeler", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(words, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(on, onCheckedChange = null)
            }
        }
    }
}
