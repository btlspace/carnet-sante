package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.BackupBlock
import fr.carnetsante.core.Entry
import fr.carnetsante.core.Snapshot

/**
 * Review B9, mockup board ReglagesSauvegardeDocument: one document whose file can no longer be read stops the backup. Its record
 * (the one that holds it as an attachment), or null for a paper of a profile or a document no record holds.
 */
internal fun blockedHolder(snapshot: Snapshot, block: BackupBlock): Entry? = snapshot.entries.firstOrNull { block.documentId in it.attachmentIds }

/** « Consultation · Pédiatrie, 12 déc. 2026 », « Papiers de Léo »: where the blocked document is. */
internal fun blockedPlace(snapshot: Snapshot, block: BackupBlock): String {
    val holder = blockedHolder(snapshot, block)
    if (holder != null) return "${holder.category.addLabel} · ${holder.title}" + if (holder.date.isNotBlank()) ", ${Dates.display(holder.date, short = true)}" else ""
    val document = snapshot.documents.find { it.id == block.documentId }
    val profile = snapshot.profiles.find { it.id == document?.profileId }?.name?.let(::firstName).orEmpty()
    return if (document?.paper?.isNotEmpty() == true) "Papiers de $profile" else profile
}

/** True while the blocked document is still in the carnet: once replaced or removed, the alert has nothing more to say. */
internal fun blockStillThere(snapshot: Snapshot, block: BackupBlock?): Boolean = block != null && snapshot.documents.any { it.id == block.documentId }

/**
 * The alert of board ReglagesSauvegardeDocument (rule 48): the file named, what stays safe, the document with its record (a tap
 * opens it, [onOpen]), then what a backup without it holds, « Sauvegarder sans ce document » ([onWithout]) as the main action and
 * « Réessayer » ([onRetry], left out when the page already has it).
 */
@Composable fun BackupBlockPanel(
    block: BackupBlock, snapshot: Snapshot, busy: Boolean, onWithout: () -> Unit, onRetry: (() -> Unit)?, onOpen: ((Entry) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val holder = blockedHolder(snapshot, block)
    val open: (() -> Unit)? = if (holder != null && onOpen != null) { { onOpen(holder) } } else null
    ErrorPanel(
        "Un document bloque la sauvegarde", "« ${block.name} » ne peut plus être lu. Tout le reste du carnet est intact.", modifier,
        note = "Sans lui, la sauvegarde contient tout le reste et dit qu'il manque 1 document. Remplacez le fichier sur sa page pour le sauvegarder aussi.",
        subject = { BlockedDocumentRow(block.name, blockedPlace(snapshot, block), open) },
    ) {
        Button(onClick = onWithout, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Sauvegarder sans ce document") }
        if (onRetry != null) TextButton(onClick = onRetry, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Réessayer") }
    }
}

/** The blocked document: a grey disc with the file mark, its name, where it is, and a chevron when its record opens. */
@Composable private fun BlockedDocumentRow(name: String, place: String, onClick: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Ouvrir", onClick = onClick) else Modifier)
            .heightIn(min = 56.dp).padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(scheme.onSurfaceVariant), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Description, null, Modifier.size(20.dp), tint = scheme.surface)
        }
        Column(Modifier.weight(1f)) {
            MiddleText(name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
            if (place.isNotBlank()) Text(place, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        if (onClick != null) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
    }
}
