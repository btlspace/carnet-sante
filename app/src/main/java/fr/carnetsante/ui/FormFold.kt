package fr.carnetsante.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/**
 * « Plus de détails » of a form (mockup boards Saisie…Details, rules 10, 17 and 40): the optional fields seldom used, folded
 * under a card that says what it holds ([contents], « Statut, prescripteur, notes, document, dossiers »). Open, the card
 * reads « Moins de détails » and the fields follow it. [initiallyOpen] when one of them already holds something (a record
 * edited with notes): nothing filled is ever hidden.
 */
@Composable fun MoreDetails(contents: String, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CarnetCard(onClick = { open = !open }) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics { stateDescription = if (open) "Ouvert" else "Fermé" }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(if (open) "Moins de détails" else "Plus de détails", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    if (!open && contents.isNotEmpty()) Text(contents, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        AnimatedVisibility(open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        }
    }
}

/** « Statut, prescripteur, notes » from the names of what a fold holds, the first capitalised. */
fun foldContents(vararg parts: String?): String =
    parts.filterNotNull().filter { it.isNotBlank() }.joinToString(", ").replaceFirstChar { it.uppercase() }
