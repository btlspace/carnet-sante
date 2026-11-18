package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

private val sexes = listOf("unknown" to "Non renseigné", "female" to "Féminin", "male" to "Masculin", "other" to "Autre")

@Composable fun ProfileForm(prior: Profile?, onDismiss: () -> Unit, onSave: (Profile) -> Unit) {
    var name by remember { mutableStateOf(prior?.name.orEmpty()) }
    // Birth dates may be partial in imported FHIR files; only a full date can be shown in the calendar.
    var birth by remember { mutableStateOf(prior?.birthDate?.let(Dates::parseDay)) }
    val partialBirth = prior?.birthDate?.takeIf { it.isNotEmpty() && Dates.parseDay(it) == null }
    var gender by remember { mutableStateOf(prior?.gender ?: "unknown") }
    var error by remember { mutableStateOf("") }
    fun save() {
        if (name.isBlank()) { error = "Indiquez un nom ou un prénom."; return }
        onSave(Profile(prior?.id ?: newId(), name.trim(), birth?.toString() ?: partialBirth.orEmpty(), gender))
    }
    FullScreenDialog(if (prior == null) "Nouveau profil" else "Modifier le profil", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ProfileAvatar(name.ifBlank { "?" }, 64.dp)
            Column {
                Text(name.ifBlank { "Nouveau membre" }, style = MaterialTheme.typography.titleLarge)
                Text(birth?.let { "${Dates.age(it.toString())} · né(e) le ${Dates.display(it.toString())}" } ?: "Date de naissance facultative",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Field("Nom ou prénom", name, { name = it; error = "" })
        DateField("Date de naissance", birth, { birth = it }, allowClear = true,
            supporting = partialBirth?.let { "Date importée incomplète ($it) : choisissez une date pour la préciser." } ?: "Dans le calendrier, touchez le mois et l'année en haut pour changer d'année, ou le crayon pour saisir la date.")
        ChoiceField("Sexe (facultatif)", gender, sexes) { gender = it }
        Notice("Tous les profils de ce téléphone s'ouvrent avec le même déverrouillage.")
        if (error.isNotEmpty()) Notice(error, error = true)
    }
}

private enum class Precision(val label: String) { DAY("Jour"), MONTH("Mois"), YEAR("Année") }
private val monthNames = Month.entries.map { m -> m.value.toString() to m.getDisplayName(TextStyle.FULL_STANDALONE, Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) } }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun EntryForm(prior: Entry?, initialCategory: Category = Category.MEASURE, onDismiss: () -> Unit, fixedMeasure: String? = null, onSave: (ClinicalInput) -> Unit) {
    var category by remember { mutableStateOf(prior?.category ?: initialCategory) }
    var title by remember { mutableStateOf(prior?.title.orEmpty()) }
    val priorLocal = remember(prior) { prior?.date?.let { Dates.localDateTime(it) } }
    var day by remember { mutableStateOf(priorLocal?.toLocalDate() ?: LocalDate.now()) }
    var time by remember { mutableStateOf(priorLocal?.toLocalTime()?.withSecond(0)?.withNano(0) ?: LocalTime.now().withSecond(0).withNano(0)) }
    var precision by remember { mutableStateOf(when (prior?.date?.length) { 4 -> Precision.YEAR; 7 -> Precision.MONTH; else -> Precision.DAY }) }
    var year by remember { mutableStateOf(prior?.date?.takeIf { it.length == 4 || it.length == 7 }?.take(4) ?: LocalDate.now().year.toString()) }
    var month by remember { mutableStateOf(prior?.date?.takeIf { it.length == 7 }?.substring(5, 7)?.toIntOrNull()?.toString() ?: LocalDate.now().monthValue.toString()) }
    var note by remember { mutableStateOf(prior?.notes.orEmpty()) }
    var professional by remember { mutableStateOf(prior?.practitioner.orEmpty()) }
    var measure by remember { mutableStateOf(prior?.healthType?.ifBlank { null } ?: fixedMeasure ?: if (initialCategory == Category.ACTIVITY) "Steps" else "Weight") }
    var value by remember { mutableStateOf(prior?.let { Clinical.value(it)?.toString() ?: it.resource.array("component").firstOrNull()?.jsonObject?.obj("valueQuantity")?.text("value") }.orEmpty()) }
    var second by remember { mutableStateOf(prior?.resource?.array("component")?.getOrNull(1)?.jsonObject?.obj("valueQuantity")?.text("value").orEmpty()) }
    var unit by remember { mutableStateOf(prior?.let { Clinical.unit(it) }.orEmpty()) }
    var low by remember { mutableStateOf(prior?.resource?.array("referenceRange")?.firstOrNull()?.jsonObject?.obj("low")?.text("value").orEmpty()) }
    var high by remember { mutableStateOf(prior?.resource?.array("referenceRange")?.firstOrNull()?.jsonObject?.obj("high")?.text("value").orEmpty()) }
    var error by remember { mutableStateOf("") }
    val document = prior?.resource?.text("resourceType") == "DocumentReference"
    val numeric = !document && category in setOf(Category.MEASURE, Category.ACTIVITY, Category.LAB)
    val metric = measures.single { it.type == measure }
    // A measure opened from its own screen needs no category, type, title or practitioner.
    val quick = fixedMeasure != null || (prior != null && category in setOf(Category.MEASURE, Category.ACTIVITY))

    fun dateValue(): String = when {
        // Untouched dates keep their original text (seconds, offset or partial precision).
        numeric -> if (prior != null && priorLocal != null && prior.date.length > 10 && day == priorLocal.toLocalDate() && time == priorLocal.toLocalTime().withSecond(0).withNano(0)) prior.date else Dates.dateTime(day, time)
        precision == Precision.YEAR -> year.trim()
        precision == Precision.MONTH -> "${year.trim()}-${month.padStart(2, '0')}"
        prior != null && priorLocal != null && prior.date.length > 10 && day == priorLocal.toLocalDate() -> prior.date
        else -> day.toString()
    }
    fun save() {
        val input = ClinicalInput(category, title.ifBlank { if (numeric && category != Category.LAB) metric.label else "" }, dateValue(), note, professional, measure, value.replace(',', '.'), second.replace(',', '.'), unit, low.replace(',', '.'), high.replace(',', '.'))
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input); onSave(input) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie." }
    }

    FullScreenDialog(if (prior != null) "Modifier" else if (quick) "Nouvelle mesure" else "Nouvelle saisie", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryBadge(category, 44.dp)
            Text(if (quick) HealthData.label(measure) else category.addLabel, style = MaterialTheme.typography.titleLarge)
        }
        if (!document && !quick && category in setOf(Category.MEASURE, Category.ACTIVITY)) ChoiceField("Mesure", measure, measures.filter { (it.type in setOf("Steps", "SleepSession", "ExerciseSession")) == (category == Category.ACTIVITY) }.map { it.type to it.label }) {
            measure = it; if (title.isBlank() || measures.any { m -> m.label == title }) title = measures.single { m -> m.type == it }.label
        }
        if (!quick || measure == "ExerciseSession") Field(if (measure == "ExerciseSession" && category == Category.ACTIVITY) "Activité (ex. course, vélo)" else "Titre", title, { title = it })

        if (numeric) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DateField("Date", day, { if (it != null) day = it }, Modifier.weight(1.5f), short = true)
                TimeField("Heure", time, { time = it }, Modifier.weight(1f))
            }
        } else {
            Text("Date connue au", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Precision.entries.forEachIndexed { index, p ->
                    SegmentedButton(selected = precision == p, onClick = { precision = p }, shape = SegmentedButtonDefaults.itemShape(index, Precision.entries.size)) { Text(p.label) }
                }
            }
            when (precision) {
                Precision.DAY -> DateField("Date", day, { if (it != null) day = it })
                Precision.MONTH -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChoiceField("Mois", month, monthNames, Modifier.weight(1.4f)) { month = it }
                    Field("Année", year, { year = it.filter(Char::isDigit).take(4) }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Number)
                }
                Precision.YEAR -> Field("Année", year, { year = it.filter(Char::isDigit).take(4) }, keyboard = KeyboardType.Number, supporting = "Pour un antécédent ou un vaccin dont seule l'année est connue.")
            }
        }

        if (numeric) {
            val bloodPressure = measure == "BloodPressure" && category != Category.LAB
            if (bloodPressure) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("Systolique (mmHg)", value, { value = it }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                Field("Diastolique (mmHg)", second, { second = it }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
            } else Field(when {
                category == Category.LAB -> "Valeur"
                measure in setOf("SleepSession", "ExerciseSession") -> "Durée (minutes)"
                else -> "Valeur (${metric.unit})"
            }, value, { value = it }, keyboard = KeyboardType.Decimal)
            if (measure == "Steps" && category == Category.ACTIVITY) Field("Durée de la période (minutes)", second, { second = it }, keyboard = KeyboardType.Number)
            if (category == Category.LAB) {
                Field("Unité indiquée par le laboratoire", unit, { unit = it })
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field("Réf. basse", low, { low = it }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                    Field("Réf. haute", high, { high = it }, modifier = Modifier.weight(1f), keyboard = KeyboardType.Decimal)
                }
            }
        }
        if (!quick) Field("Professionnel (facultatif)", professional, { professional = it })
        Field(if (category in setOf(Category.TREATMENT, Category.PRESCRIPTION)) "Notes, posologie déclarée ou contexte" else "Notes (facultatif)", note, { note = it }, 3)
        if (category == Category.PRESCRIPTION) Notice("La saisie décrit votre document ; elle ne constitue pas une prescription médicale.")
        if (error.isNotEmpty()) Notice(error, error = true)
    }
}

@Composable fun DossierForm(prior: Dossier?, profileId: String, onDismiss: () -> Unit, onSave: (Dossier) -> Unit) {
    var title by remember { mutableStateOf(prior?.title.orEmpty()) }; var notes by remember { mutableStateOf(prior?.notes.orEmpty()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (prior == null) "Nouveau dossier de suivi" else "Modifier le dossier") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Titre", title, { title = it }, supporting = "Par exemple : Genou droit, Bilan annuel")
            Field("Contexte et notes", notes, { notes = it }, 3)
            Text("Rassemblez consultations, examens, résultats et documents sans les dupliquer.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { onSave(Dossier(prior?.id ?: newId(), profileId, title.trim(), notes)) }) { Text("Enregistrer") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
