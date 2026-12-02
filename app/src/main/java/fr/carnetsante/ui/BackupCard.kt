package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.BackupAdvice
import fr.carnetsante.BackupPolicy
import fr.carnetsante.BackupState
import java.time.LocalDate

/** Reminder to back up the vault, shown at the top of the summary. [onBackup] opens the export dialog on the backup format. */
@Composable fun BackupCard(state: BackupState, advice: BackupAdvice, today: LocalDate, onBackup: () -> Unit, onLater: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tone = if (advice == BackupAdvice.URGE) Tone(scheme.errorContainer, scheme.onErrorContainer) else Tone(scheme.surfaceContainerHigh, scheme.primary)
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBadge(Icons.Outlined.Shield, tone)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(BackupPolicy.title(state, advice, today), style = MaterialTheme.typography.titleMedium)
                    Text(BackupPolicy.text(state, advice), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onLater) { Text("Plus tard") }
                Button(onClick = onBackup) { Text("Sauvegarder") }
            }
        }
    }
}
