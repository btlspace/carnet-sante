package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import kotlinx.serialization.json.*
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

@Composable fun ChoiceField(label: String, selected: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(options.find { it.first == selected }?.second ?: "Choisir") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; onSelect(id) }) }
        }
    }
}
@Composable fun Field(label: String, value: String, onChange: (String) -> Unit, lines: Int = 1) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = lines == 1, minLines = lines, modifier = Modifier.fillMaxWidth())
}
@Composable fun ProfileForm(prior: Profile?, onDismiss: () -> Unit, onSave: (Profile) -> Unit) {
    var name by remember { mutableStateOf(prior?.name.orEmpty()) }
    var birth by remember { mutableStateOf(prior?.birthDate.orEmpty()) }
    var gender by remember { mutableStateOf(prior?.gender ?: "unknown") }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (prior == null) "Nouveau profil" else "Modifier le profil") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Nom ou prénom", name, { name = it }); Field("Naissance (AAAA-MM-JJ, facultatif)", birth, { birth = it })
            ChoiceField("Sexe administratif FHIR", gender, listOf("unknown" to "Non renseigné", "female" to "Féminin", "male" to "Masculin", "other" to "Autre")) { gender = it }
            Text("Ce profil partage le verrouillage du coffre familial.", style = MaterialTheme.typography.bodySmall)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(onClick = {
        if (name.isBlank() || (birth.isNotBlank() && (!validDate(birth) || birth.length > 10))) error = "Vérifiez le nom et la date de naissance."
        else onSave(Profile(prior?.id ?: newId(), name.trim(), birth, gender))
    }) { Text("Enregistrer") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
@Composable fun EntryForm(prior: Entry?, initialCategory: Category = Category.MEASURE, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit) {
    var category by remember { mutableStateOf(prior?.category ?: initialCategory) }
    var title by remember { mutableStateOf(prior?.title.orEmpty()) }
    var date by remember { mutableStateOf(prior?.date ?: OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString()) }
    var note by remember { mutableStateOf(prior?.notes.orEmpty()) }
    var professional by remember { mutableStateOf(prior?.practitioner.orEmpty()) }
    var measure by remember { mutableStateOf(prior?.healthType?.ifBlank { null } ?: "Weight") }
    var value by remember { mutableStateOf(prior?.let { Clinical.value(it)?.toString() ?: it.resource.array("component").firstOrNull()?.jsonObject?.obj("valueQuantity")?.text("value") }.orEmpty()) }
    var second by remember { mutableStateOf(prior?.resource?.array("component")?.getOrNull(1)?.jsonObject?.obj("valueQuantity")?.text("value").orEmpty()) }
    var unit by remember { mutableStateOf(prior?.let { Clinical.unit(it) }.orEmpty()) }
    var low by remember { mutableStateOf(prior?.resource?.array("referenceRange")?.firstOrNull()?.jsonObject?.obj("low")?.text("value").orEmpty()) }
    var high by remember { mutableStateOf(prior?.resource?.array("referenceRange")?.firstOrNull()?.jsonObject?.obj("high")?.text("value").orEmpty()) }
    var error by remember { mutableStateOf("") }
    val document = prior?.resource?.text("resourceType") == "DocumentReference"
    val numeric = !document && category in setOf(Category.MEASURE, Category.ACTIVITY, Category.LAB)
    val metric = measures.single { it.type == measure }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (prior == null) "Ajouter au carnet" else "Modifier la saisie") }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (prior == null) ChoiceField("Rubrique", category.name, Category.entries.filter { it !in setOf(Category.DOCUMENT, Category.OTHER) }.map { it.name to it.label }) { category = Category.valueOf(it); if (category == Category.ACTIVITY) measure = "Steps" }
            if (!document && category in setOf(Category.MEASURE, Category.ACTIVITY)) ChoiceField("Mesure", measure, measures.filter { (it.type in setOf("Steps", "SleepSession", "ExerciseSession")) == (category == Category.ACTIVITY) }.map { it.type to it.label }) { measure = it; if (title.isBlank() || measures.any { m -> m.label == title }) title = measures.single { m -> m.type == it }.label }
            Field("Titre", title, { title = it })
            Field(if (numeric) "Date, heure et fuseau (ex. 2026-11-17T09:00:00+01:00)" else "Date (AAAA, AAAA-MM ou AAAA-MM-JJ)", date, { date = it })
            if (numeric) {
                Field(if (category == Category.LAB) "Valeur" else if (measure == "BloodPressure") "Systolique (mmHg)" else "Valeur (${metric.unit})", value, { value = it })
                if (measure == "BloodPressure" && category != Category.LAB) Field("Diastolique (mmHg)", second, { second = it })
                if (measure == "Steps" && category == Category.ACTIVITY) Field("Durée de la période (minutes)", second, { second = it })
                if (category == Category.LAB) {
                    Field("Unité indiquée par le laboratoire", unit, { unit = it })
                    Field("Référence basse (facultatif)", low, { low = it }); Field("Référence haute (facultatif)", high, { high = it })
                }
            }
            Field("Professionnel (facultatif)", professional, { professional = it })
            Field("Notes, posologie déclarée ou contexte", note, { note = it }, 3)
            if (category == Category.PRESCRIPTION) Text("La saisie décrit votre document ; elle ne constitue pas une prescription médicale.", style = MaterialTheme.typography.bodySmall)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(onClick = {
        val input = ClinicalInput(category, title.ifBlank { if (numeric && category != Category.LAB) metric.label else "" }, date, note, professional, measure, value, second, unit, low, high)
        try { if (prior == null) Clinical.create("preview", input) else Clinical.revise(prior, input); onSave(input) } catch (e: IllegalArgumentException) { error = e.message ?: "Vérifiez la saisie." }
    }) { Text("Enregistrer") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
@Composable fun DossierForm(prior: Dossier?, profileId: String, onDismiss: () -> Unit, onSave: (Dossier) -> Unit) {
    var title by remember { mutableStateOf(prior?.title.orEmpty()) }; var notes by remember { mutableStateOf(prior?.notes.orEmpty()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (prior == null) "Nouveau dossier de suivi" else "Modifier le dossier") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Titre — ex. Genou droit", title, { title = it }); Field("Contexte et notes", notes, { notes = it }, 3)
            Text("Rassemblez consultations, examens, résultats et documents sans les dupliquer.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { onSave(Dossier(prior?.id ?: newId(), profileId, title.trim(), notes)) }) { Text("Enregistrer") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
@Composable fun Confirm(title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) }, confirmButton = { TextButton(onClick = onConfirm) { Text("Confirmer") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
@Composable fun SecretField(secret: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = secret, onValueChange = onChange, label = { Text("Phrase secrète") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
}
