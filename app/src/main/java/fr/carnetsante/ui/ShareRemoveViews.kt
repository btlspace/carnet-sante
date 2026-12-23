package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.ShareDetails
import fr.carnetsante.SharePhone
import fr.carnetsante.core.ShareEnded
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Rule 55: removing a phone from a share (boards PartageRetirer, PartageRetireFait, PartageRetireVu, PartageCleChangee).

/** « mercredi 23 déc. à 14:05 »: when a phone closed the share. */
internal fun endedAt(at: Long): String =
    Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEEE d MMM 'à' HH:mm", Locale.FRENCH))

/** The tinted band under the bar of these boards (`.hero2`): a full disc, the title, a line under it. */
@Composable private fun Hero(icon: ImageVector, disc: Color, background: Color, title: String, line: String, lineColor: Color) {
    Surface(color = background, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(26.dp), tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp), modifier = Modifier.semantics { heading() })
                Text(line, style = MaterialTheme.typography.bodyMedium, color = lineColor)
            }
        }
    }
}

/** One step of « Ce qui va se passer » (`.stp`): a small full disc, a title and its sentence. */
@Composable private fun Step(icon: ImageVector, disc: Color, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(18.dp), tint = Color.White) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The white bottom bar of a confirmation (`.big1` buttons): the main action, then « Annuler » or another way out. */
@Composable private fun BottomActions(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

/**
 * Board PartageRetirer: what removing [phone] does (new key and the old folder erased; it keeps what it has; this copy stays), the
 * recovery key to make again, then « Retirer ce téléphone » in rust and « Annuler ». [error] is the reason of a refusal (rule 48):
 * offline, or the store refused.
 */
@Composable fun ShareRemoveScreen(
    profileName: String, phone: SharePhone, others: Int, busy: Boolean, error: String?, onRemove: () -> Unit, onCancel: () -> Unit,
) {
    val first = firstName(profileName)
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        SubHeader("Retirer un téléphone", onCancel)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hero(Icons.Outlined.Smartphone, AlertRust, scheme.errorContainer, phone.name, "Partage de $profileName", scheme.onErrorContainer)
            Section("Ce qui va se passer") {
                Step(Icons.Outlined.Key, scheme.primary, "Le partage change de clé",
                    "${phone.name} ne pourra plus rien lire ni envoyer. Le dossier d'avant est effacé du stockage.")
                RowDivider()
                Step(Icons.Outlined.Inventory2, SkippedGrey, "Il garde ce qu'il a déjà reçu",
                    "$first reste sur ${phone.name} tel qu'il est maintenant. Rien ne peut être effacé à distance.")
                RowDivider()
                Step(Icons.Outlined.Check, scheme.primary, "Votre copie ne change pas",
                    if (others == 0) "Vous restez seul sur ce partage. Il continue de protéger $first, et vous pourrez inviter de nouveau."
                    else "Les autres téléphones scannent une fois le nouveau QR code, en personne. Rien de ce qu'ils ont noté n'est perdu.")
            }
            ShareNotice(Icons.Outlined.Key, "La clé de secours de ce carnet devra être refaite : l'ancienne n'ouvrira plus $first.")
            if (error != null) ShareWarn(Icons.Outlined.CloudOff, "$error Rien n'a été changé.")
        }
        BottomActions {
            Button(onClick = onRemove, enabled = !busy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)) {
                Icon(Icons.Outlined.PersonRemove, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(if (busy) "Retrait en cours…" else "Retirer ce téléphone", style = MaterialTheme.typography.titleMedium)
            }
            TextButton(onClick = onCancel, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Annuler", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            }
        }
    }
}

/**
 * Board PartageRetireFait: [name] is removed; « Refaire la clé de secours » first, the phones left, « Inviter un téléphone »,
 * what the removed phone keeps, « Terminé ». [closed] false: the old folder is erased at the next sync.
 */
@Composable fun ShareRemovedScreen(
    name: String, closed: Boolean, details: ShareDetails?, onRecoveryKey: () -> Unit, onInvite: () -> Unit, onDone: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val phones = details?.phones.orEmpty()
    Column(Modifier.fillMaxSize()) {
        SubHeader("Partage du profil", onDone)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hero(Icons.Outlined.Check, scheme.primary, activeCardColor(), "$name est retiré",
                if (closed) "Nouvelle clé en place · ancien dossier effacé" else "Nouvelle clé en place · l'ancien dossier sera effacé à la prochaine synchro",
                scheme.onPrimaryContainer)
            Section("À faire maintenant") {
                ListRow("Refaire la clé de secours", supporting = "L'ancienne n'ouvre plus ce profil",
                    leading = { IconBadge(Icons.Outlined.Key, alertTone()) }, onClick = onRecoveryKey)
            }
            Section("Téléphones du partage · ${1 + phones.size}") {
                ListRow(details?.deviceName?.ifEmpty { null } ?: "Ce téléphone", supporting = if (phones.isEmpty()) "Ce téléphone · seul sur le partage" else "Ce téléphone",
                    leading = { Icon(Icons.Outlined.Smartphone, null, tint = scheme.primary) })
                phones.forEach { p ->
                    RowDivider()
                    ListRow(p.name, supporting = "Scanne une fois le nouveau QR code", leading = { Icon(Icons.Outlined.Smartphone, null, tint = scheme.primary) })
                }
                RowDivider()
                ListRow("Inviter un téléphone", supporting = "Avec le nouveau QR code, en personne",
                    leading = { Icon(Icons.Outlined.QrCode2, null, tint = scheme.primary) }, onClick = onInvite)
            }
            Text("Si $name avait des modifications pas encore envoyées, elles restent chez lui et n'arriveront pas. L'activité du profil garde ce qu'il a fait jusqu'ici.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
        }
        BottomActions { SharePrimaryButton("Terminé", onClick = onDone) }
    }
}

/**
 * Boards PartageRetireVu ([ended] removed: this phone no longer belongs to the share; keep the profile alone, join again, or
 * delete it here) and PartageCleChangee (the share changed its key: scan the new QR code once, or later). Nothing was erased.
 */
@Composable fun ShareEndedScreen(
    profileName: String, ended: ShareEnded, pending: Int, busy: Boolean, onKeep: () -> Unit, onScan: () -> Unit, onDelete: () -> Unit, onBack: () -> Unit,
) {
    val first = firstName(profileName)
    val scheme = MaterialTheme.colorScheme
    val by = ended.by.ifBlank { "Un autre téléphone" }
    val waiting = when (pending) { 0 -> "Rien n'est perdu."; 1 -> "Rien n'est perdu. 1 modification attend d'être envoyée."; else -> "Rien n'est perdu. $pending modifications attendent d'être envoyées." }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Partage du profil", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (ended.removed) {
                Hero(Icons.Outlined.LinkOff, SkippedGrey, scheme.surfaceContainerHigh, "Ce téléphone ne fait plus partie du partage",
                    "Retiré par $by, ${endedAt(ended.at)}", scheme.onSurfaceVariant)
                Section("Ce qui reste") {
                    Step(Icons.Outlined.Person, scheme.primary, "$first est toujours ici", "Tel qu'il était, documents compris. Rien n'a été effacé.")
                    RowDivider()
                    Step(Icons.Outlined.SyncDisabled, SkippedGrey, "Plus rien n'est échangé",
                        "Ce que vous notez reste sur ce téléphone." + when (pending) { 0 -> ""; 1 -> " La modification pas encore envoyée reste ici aussi."; else -> " Les $pending modifications pas encore envoyées restent ici aussi." })
                }
                Section("Et maintenant") {
                    ListRow("Garder $first sur ce téléphone", supporting = "Un profil comme les autres, sans partage",
                        leading = { IconBadge(Icons.Outlined.Check, Tint.GREEN.tone()) }, onClick = if (busy) null else onKeep)
                    RowDivider()
                    ListRow("Rejoindre de nouveau", supporting = "Si c'était une erreur : scannez le nouveau QR code",
                        leading = { IconBadge(Icons.Outlined.QrCodeScanner, Tint.TEAL.tone()) }, onClick = if (busy) null else onScan)
                    RowDivider()
                    ListRow("Supprimer $first de ce téléphone", supporting = "Demande une confirmation",
                        leading = { IconBadge(Icons.Outlined.Delete, alertTone()) }, onClick = if (busy) null else onDelete)
                }
            } else {
                Hero(Icons.Outlined.Key, Tint.AMBER.tone().vivid, Tint.AMBER.tone().container, "Le partage a changé de clé",
                    "$by a retiré un téléphone, ${endedAt(ended.at)}", scheme.onSurfaceVariant)
                Section("Ce qui reste") {
                    Step(Icons.Outlined.Person, scheme.primary, "$first est toujours ici", waiting)
                    RowDivider()
                    Step(Icons.Outlined.QrCodeScanner, scheme.primary, "Un QR code à scanner, une fois",
                        "Demandez à $by d'afficher le nouveau QR code. Le partage reprend aussitôt, avec ce qui attendait.")
                }
                Text("D'ici là, l'Accueil de $first affiche « Partage en attente » à la place de « À jour ».",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
        if (!ended.removed) BottomActions {
            SharePrimaryButton("Scanner le nouveau QR code", Icons.Outlined.QrCodeScanner, enabled = !busy, onClick = onScan)
            TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Plus tard", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
            }
        }
    }
}
