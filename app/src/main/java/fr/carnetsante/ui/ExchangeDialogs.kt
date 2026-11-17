package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.PendingPdf
import fr.carnetsante.core.*
import java.time.LocalDate

@Composable fun PdfImportDialog(pdf: PendingPdf, busy: Boolean, profileName: String, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit) {
    var title by remember { mutableStateOf(pdf.name.removeSuffix(".pdf")) }; var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var error by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(Category.DOCUMENT) }; var notes by remember { mutableStateOf("") }; var practitioner by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Classer le PDF") }, text = {
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(pdf.name, style = MaterialTheme.typography.bodySmall)
            Text("Profil : $profileName", style = MaterialTheme.typography.titleSmall)
            Field("Titre du document", title, { title = it }); Field("Date clinique (AAAA-MM-JJ)", date, { date = it })
            ChoiceField("Rubrique", category.name, listOf(Category.DOCUMENT, Category.EXAM, Category.LAB, Category.PRESCRIPTION, Category.CONSULTATION).map { it.name to it.label }) { category = Category.valueOf(it) }
            Field("Professionnel (facultatif)", practitioner, { practitioner = it }); Field("Notes", notes, { notes = it }, 2)
            Text("Le PDF original sera conservé dans le coffre. L'extraction automatique n'est pas activée.", style = MaterialTheme.typography.bodySmall)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = { if (title.isBlank() || !validDate(date)) error = "Vérifiez le titre et la date." else onSave(ClinicalInput(category, title, date, notes, practitioner)) }) { Text("Ajouter au carnet") } }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Annuler") } })
}
@Composable fun ImportDialog(preview: ImportPreview, profiles: List<Profile>, busy: Boolean, onDismiss: () -> Unit, onImport: (Map<String, String>, Boolean) -> Unit) {
    var mapping by remember(preview) { mutableStateOf(preview.patients.associate { it.key to "new" }) }
    var replace by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Vérifier l'import FHIR") }, text = {
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${preview.resources.size} ressources · ${preview.patients.size} patient(s)")
            Text("Vérifiez l'identité avant d'associer chaque patient à un profil. Les doublons identiques seront ignorés.")
            preview.patients.forEach { patient ->
                Text("${patient.name} ${patient.birthDate}", style = MaterialTheme.typography.titleSmall)
                ChoiceField("Destination", mapping[patient.key] ?: "new", listOf("new" to "Créer un profil pour ce patient") + profiles.map { it.id to it.name }) { choice -> mapping = mapping + (patient.key to choice) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(replace, { replace = it }); Text("Remplacer les versions différentes déjà présentes") }
            preview.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Text("Les fichiers externes ne seront pas téléchargés.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = { onImport(mapping, replace) }) { Text("Confirmer l'import") } }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Annuler") } })
}
@Composable fun ExportDialog(selection: Selection, snapshot: Snapshot, busy: Boolean, onDismiss: () -> Unit, onExport: (String, CharArray) -> Unit) {
    var format by remember { mutableStateOf("pdf") }; var secret by remember { mutableStateOf("") }; var repeat by remember { mutableStateOf("") }
    val backup = format == "backup"
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Exporter vos données") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (backup) "Sauvegarde de tout le coffre : ${snapshot.profiles.size} profil(s), documents et liens." else "${snapshot.profiles.find { it.id == selection.profileId }?.name.orEmpty()} · ${snapshot.select(selection).size} élément(s) sélectionné(s)")
            ChoiceField("Format", format, listOf("pdf" to "PDF — synthèse lisible", "json" to "FHIR R4 / JSON", "csv" to "CSV — tableaux par rubrique", "zip" to "ZIP — FHIR, tableaux et PDF", "backup" to "Sauvegarde chiffrée (.csbk)")) { format = it }
            if (backup) {
                SecretField(secret) { secret = it }
                OutlinedTextField(repeat, { repeat = it }, label = { Text("Confirmer la phrase secrète") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Au moins 12 caractères. Conservez cette phrase séparément : sans elle, la sauvegarde sera irrécupérable.", style = MaterialTheme.typography.bodySmall)
            } else Text("Ce fichier sera lisible hors du coffre. Choisissez une destination et des destinataires de confiance.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (format == "csv") Text("Une rubrique : fichier CSV. Plusieurs rubriques : archive ZIP de tableaux CSV.", style = MaterialTheme.typography.bodySmall)
            if (format == "pdf") Text("Les PDF originaux sont inclus dans l'export ZIP ; la synthèse contient leur index.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(enabled = !busy && (!backup || (secret.length >= 12 && secret == repeat)) && (backup || snapshot.profiles.any { it.id == selection.profileId }), onClick = { onExport(format, secret.toCharArray()); secret = ""; repeat = "" }) { Text("Choisir la destination") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
@Composable fun RestoreDialog(busy: Boolean, onDismiss: () -> Unit, onRestore: (CharArray) -> Unit) {
    var secret by remember { mutableStateOf("") }; var confirmed by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Restaurer une sauvegarde") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("La sauvegarde remplacera tous les profils de ce coffre. Son intégrité et les pièces jointes seront vérifiées avant remplacement.")
            SecretField(secret) { secret = it }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(confirmed, { confirmed = it }); Text("Je souhaite remplacer le contenu actuel du coffre.") }
            Text("Health Connect devra être associé à nouveau. Les anciennes mesures ne seront pas republiées automatiquement.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(enabled = !busy && confirmed && secret.isNotEmpty(), onClick = { onRestore(secret.toCharArray()); secret = "" }) { Text("Vérifier et restaurer") } }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Annuler") } })
}
