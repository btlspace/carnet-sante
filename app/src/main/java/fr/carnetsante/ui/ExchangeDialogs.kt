package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.PendingPdf
import fr.carnetsante.core.*
import java.time.LocalDate

private val pdfCategories = listOf(Category.DOCUMENT, Category.EXAM, Category.LAB, Category.PRESCRIPTION, Category.CONSULTATION)

@Composable fun PdfImportDialog(pdf: PendingPdf, busy: Boolean, profileName: String, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit) {
    var title by remember { mutableStateOf(pdf.name.removeSuffix(".pdf").removeSuffix(".PDF")) }
    var date by remember { mutableStateOf<LocalDate?>(LocalDate.now()) }
    var error by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(Category.DOCUMENT) }; var notes by remember { mutableStateOf("") }; var practitioner by remember { mutableStateOf("") }
    FullScreenDialog("Classer le document", onDismiss, confirmLabel = "Ajouter", confirmEnabled = !busy, dismissible = !busy, onConfirm = {
        val day = date
        if (title.isBlank() || day == null) error = "Indiquez un titre et une date." else onSave(ClinicalInput(category, title.trim(), day.toString(), notes, practitioner))
    }) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Outlined.PictureAsPdf, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.error)
                Column(Modifier.weight(1f)) {
                    Text(pdf.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Pour $profileName · ${"%.1f".format(java.util.Locale.FRANCE, pdf.bytes.size / 1_048_576.0)} Mo", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text("Type de document", style = MaterialTheme.typography.titleSmall)
        Column(Modifier.fillMaxWidth()) {
            pdfCategories.forEach { c -> RadioRow(c.addLabel, category == c, { category = c }) }
        }
        Field("Titre du document", title, { title = it; error = "" })
        DateField("Date du document", date, { date = it }, supporting = "Date de l'examen, de la consultation ou du résultat.")
        Field("Professionnel ou laboratoire (facultatif)", practitioner, { practitioner = it })
        Field("Notes", notes, { notes = it }, 2)
        Notice("Le PDF original est chiffré dans le coffre. L'extraction automatique du contenu n'est pas encore disponible.", icon = Icons.Outlined.Lock)
        if (error.isNotEmpty()) Notice(error, error = true)
    }
}

@Composable fun ImportDialog(preview: ImportPreview, profiles: List<Profile>, busy: Boolean, onDismiss: () -> Unit, onImport: (Map<String, String>, Boolean) -> Unit) {
    var mapping by remember(preview) { mutableStateOf(preview.patients.associate { it.key to "new" }) }
    var replace by remember { mutableStateOf(false) }
    FullScreenDialog("Vérifier l'import FHIR", onDismiss, confirmLabel = "Importer", confirmEnabled = !busy, dismissible = !busy, onConfirm = { onImport(mapping, replace) }) {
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
    Triple("pdf", "PDF de synthèse", "Une page pour le médecin : allergies, traitements, antécédents, biologie hors normes, vaccins, puis le détail."),
    Triple("zip", "Archive ZIP complète", "FHIR, tableaux CSV et PDF originaux."),
    Triple("json", "FHIR R4 (JSON)", "Pour un autre logiciel de santé."),
    Triple("csv", "Tableaux CSV", "Pour un tableur ; une archive si plusieurs rubriques."),
    Triple("backup", "Sauvegarde chiffrée (.csbk)", "Tout le coffre, pour restaurer sur un autre téléphone."),
)

@Composable fun ExportDialog(selection: Selection, snapshot: Snapshot, busy: Boolean, onDismiss: () -> Unit, initialFormat: String = "pdf", onExport: (String, CharArray) -> Unit) {
    var format by remember { mutableStateOf(initialFormat) }; var secret by remember { mutableStateOf("") }; var repeat by remember { mutableStateOf("") }
    val backup = format == "backup"
    val valid = !busy && (!backup || (secret.length >= 12 && secret == repeat)) && (backup || snapshot.profiles.any { it.id == selection.profileId })
    // The PDF leaves the journal notes out (they have their own export): the count says what the file will hold.
    val selected = snapshot.select(selection).let { all -> if (format == "pdf") all.filter { it.category !in Journal.categories } else all }
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Outlined.IosShare, null) }, title = { Text("Exporter") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (backup) "Tout le coffre : ${snapshot.profiles.size} profil${if (snapshot.profiles.size > 1) "s" else ""}, documents et liens."
                else "${snapshot.profiles.find { it.id == selection.profileId }?.name.orEmpty()} · ${selected.size} élément(s) sélectionné(s)",
                style = MaterialTheme.typography.bodyMedium,
            )
            exportFormats.forEach { (id, label, detail) -> RadioRow(label, format == id, { format = id }, detail) }
            if (backup) {
                SecretField(secret, { secret = it })
                SecretField(repeat, { repeat = it }, label = "Confirmer la phrase secrète")
                val hint = when {
                    secret.isNotEmpty() && secret.length < 12 -> "Encore ${12 - secret.length} caractère(s) au minimum."
                    repeat.isNotEmpty() && repeat != secret -> "Les deux phrases ne correspondent pas."
                    else -> "Au moins 12 caractères. Sans cette phrase, la sauvegarde est irrécupérable."
                }
                Text(hint, style = MaterialTheme.typography.bodySmall, color = if (secret.isNotEmpty() && !valid && !busy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            } else Notice("Ce fichier sera lisible hors du coffre. Choisissez une destination et des destinataires de confiance.", icon = Icons.Outlined.LockOpen)
        }
    }, confirmButton = { TextButton(enabled = valid, onClick = { onExport(format, secret.toCharArray()); secret = ""; repeat = "" }) { Text("Choisir la destination") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}

@Composable fun RestoreDialog(busy: Boolean, onDismiss: () -> Unit, onRestore: (CharArray) -> Unit) {
    var secret by remember { mutableStateOf("") }; var confirmed by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, icon = { Icon(Icons.Outlined.SettingsBackupRestore, null) }, title = { Text("Restaurer une sauvegarde") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("La sauvegarde remplacera tous les profils de ce coffre. Son intégrité et les pièces jointes seront vérifiées avant remplacement.")
            SecretField(secret, { secret = it })
            CheckRow("Je souhaite remplacer le contenu actuel du coffre", confirmed, { confirmed = it })
            Text("Health Connect devra être associé à nouveau. Les anciennes mesures ne seront pas republiées automatiquement.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(enabled = !busy && confirmed && secret.isNotEmpty(), onClick = { onRestore(secret.toCharArray()); secret = "" }) { Text("Vérifier et restaurer") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Annuler") } })
}
