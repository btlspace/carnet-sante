package fr.carnetsante.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Why a chosen file could not be imported (rule 48, board ErreurImport). */
enum class ImportProblem { PROTECTED, NOT_PDF, TOO_LARGE, UNREADABLE }

/** A failed import: the file's name as the picker gave it, why, and the technical words kept under « Détails techniques ». */
data class ImportFailure(val file: String, val problem: ImportProblem, val technical: String = "")

/** The words of each problem, the ways out, testable without a view. */
object ImportErrors {
    /** The problem of an import that threw [message] (the text of [checkPdf] or of the reader). */
    fun problemOf(message: String?): ImportProblem = when {
        message == null -> ImportProblem.UNREADABLE
        "trop volumineux" in message -> ImportProblem.TOO_LARGE
        "PDF valide" in message -> ImportProblem.NOT_PDF
        else -> ImportProblem.UNREADABLE
    }

    /** « « bilan.pdf » est protégé par un mot de passe. » */
    fun sentence(failure: ImportFailure): String {
        val name = failure.file.ifBlank { null }?.let { "« $it »" } ?: "Ce fichier"
        return when (failure.problem) {
            ImportProblem.PROTECTED -> "$name est protégé par un mot de passe."
            ImportProblem.NOT_PDF -> "$name n'est pas un PDF."
            ImportProblem.TOO_LARGE -> "$name dépasse 25 Mo, la taille acceptée."
            ImportProblem.UNREADABLE -> "$name est abîmé ou dans un format que l'application ne lit pas."
        }
    }

    /** What to do instead, in one sentence. */
    fun remedy(problem: ImportProblem): String = when (problem) {
        ImportProblem.PROTECTED -> "Enregistrez une copie du PDF sans mot de passe, puis choisissez cette copie."
        ImportProblem.NOT_PDF -> "Choisissez un fichier PDF. Une photo ou un document Word s'enregistre d'abord en PDF."
        ImportProblem.TOO_LARGE -> "Réduisez sa taille (par exemple en l'enregistrant en qualité « écran »), puis choisissez la copie."
        ImportProblem.UNREADABLE -> "Ouvrez-le sur le téléphone pour vérifier qu'il s'affiche, puis enregistrez-en une copie en PDF."
    }
}

/**
 * The page of a failed import (mockup board ErreurImport, rule 48): what happened in one title, why in one sentence, that
 * nothing was changed, the ways out, the technical words folded, then « Choisir un autre fichier ».
 */
@Composable fun ImportErrorScreen(failure: ImportFailure, onDismiss: () -> Unit, onChooseAgain: () -> Unit) {
    var details by rememberDraft(failure) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val alert = alertTone()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = scheme.surface) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Fermer") }
                    Text("Importer un document", style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(alert.container), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Description, null, Modifier.size(30.dp), tint = alert.content)
                    }
                    Text("Ce fichier n'a pas pu être lu", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                    Text(ImportErrors.sentence(failure), style = MaterialTheme.typography.bodyLarge)
                    Text("Rien n'a été ajouté à votre carnet, et le fichier n'a pas été modifié.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    CarnetCard {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Icon(remedyIcon(failure.problem), null, Modifier.size(22.dp), tint = scheme.primary)
                            Text(ImportErrors.remedy(failure.problem), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                    }
                    if (failure.technical.isNotBlank()) {
                        Row(Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { details = !details }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Détails techniques", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Icon(if (details) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, if (details) "Masquer" else "Afficher", Modifier.size(20.dp))
                        }
                        AnimatedVisibility(details) {
                            Text(failure.technical, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                }
                Button(onClick = onChooseAgain, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp).heightIn(min = 56.dp)) { Text("Choisir un autre fichier") }
            }
        }
    }
}

private fun remedyIcon(problem: ImportProblem): ImageVector = when (problem) {
    ImportProblem.PROTECTED -> Icons.Outlined.LockOpen
    ImportProblem.NOT_PDF -> Icons.Outlined.Description
    ImportProblem.TOO_LARGE -> Icons.Outlined.Compress
    ImportProblem.UNREADABLE -> Icons.Outlined.SearchOff
}
