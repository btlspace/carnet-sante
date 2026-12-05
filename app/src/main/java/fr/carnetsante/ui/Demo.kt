package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.DemoLimits

/**
 * While the demo carnet is open (mockup rule 29): says why an action is refused, in place of doing it. Null outside the
 * demo. Read by the dialogs that would let data out (exports, backup), whatever screen opens them.
 */
val LocalDemoRefusal = staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * Shown instead of an export dialog in the demo: nothing opens, the refusal is said once (mockup « Accueil en mode démo »,
 * export icon). Returns true when the caller must draw nothing.
 */
@Composable fun refusedInDemo(onDismiss: () -> Unit): Boolean {
    val refuse = LocalDemoRefusal.current ?: return false
    LaunchedEffect(Unit) { refuse(DemoLimits.EXPORT); onDismiss() }
    return true
}

/** The dark band under the top bar on every screen of the demo (mockup « Accueil en mode démo »), in the inverse colours of the theme. */
@Composable fun DemoBanner(busy: Boolean, onQuit: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = RoundedCornerShape(16.dp),
        // In landscape the phone's buttons are on the side: the band stays clear of them, « Quitter » included.
        modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
    ) {
        // Tight enough for its text to hold on two lines on a phone (mockup: 56 high).
        Row(Modifier.heightIn(min = 56.dp).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Science, null, tint = MaterialTheme.colorScheme.inversePrimary)
            Column(Modifier.weight(1f)) {
                Text("Mode démo", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("Données fictives, séparées de votre carnet", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.85f))
            }
            Button(onClick = onQuit, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.inverseOnSurface, contentColor = MaterialTheme.colorScheme.inverseSurface)) {
                Text("Quitter", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** « Quitter la démo ? » (mockup « Quitter la démo »): erases the sample carnet and starts the tour again. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun QuitDemoSheet(busy: Boolean, onDismiss: () -> Unit, onQuit: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Quitter la démo ?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Text("Le carnet d'exemple de Camille, Léo et Filou est effacé de ce téléphone, avec ce que vous y avez ajouté.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Rien n'est sorti de la démo : aucun export, aucun échange avec Health Connect, aucune notification de rappel. Votre carnet n'a pas été touché.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onQuit, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Commencer mon carnet", style = MaterialTheme.typography.titleMedium) }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Rester dans la démo") }
            }
        }
    }
}
