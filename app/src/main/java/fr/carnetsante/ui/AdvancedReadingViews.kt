package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.carnetsante.core.AdvancedModel
import fr.carnetsante.core.DownloadState
import fr.carnetsante.core.ModelDownload

/**
 * « Lecture avancée des ordonnances » (mockup page Carnet, row « Lecture avancée »): what the actions of its pages do.
 * [start] is the only one that reaches the network, after « Télécharger et activer ».
 */
class AdvancedActions(
    val start: () -> Unit, val setWifiOnly: (Boolean) -> Unit, val pause: () -> Unit, val resume: () -> Unit,
    val cancel: () -> Unit, val setAnalyse: (Boolean) -> Unit, val delete: () -> Unit,
)

/**
 * The page of « Lecture avancée »: the consent (board LectureAvancee) while the model is not there ([DownloadState.Off],
 * [DownloadState.Failed]), the download (board LectureAvanceeTelechargement) while it comes, then « Activée » (board
 * LectureAvanceeActive). [free]: the bytes free on the phone. [inDialog]: drawn above a form, with its own header.
 */
@Composable fun AdvancedReadingScreen(
    state: DownloadState, wifiOnly: Boolean, analyse: Boolean, free: Long, actions: AdvancedActions, onBack: () -> Unit,
    inDialog: Boolean = false,
) {
    Column(Modifier.fillMaxSize()) {
        if (inDialog) Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") }
            Text("Lecture avancée", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
        } else SubHeader("Lecture avancée", onBack)
        when (state) {
            DownloadState.Off, is DownloadState.Failed -> ConsentPage(state as? DownloadState.Failed, wifiOnly, free, actions, onBack)
            is DownloadState.Running, is DownloadState.Waiting, is DownloadState.Paused -> DownloadPage(state, wifiOnly, actions)
            is DownloadState.Ready -> ActivePage(state, analyse, actions)
        }
    }
}

/** [AdvancedReadingScreen] above the form of a document read (« En savoir plus » of [AdvancedOfferCard]): the form stays behind. */
@Composable fun AdvancedReadingDialog(state: DownloadState, wifiOnly: Boolean, analyse: Boolean, free: Long, actions: AdvancedActions, onBack: () -> Unit) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.safeDrawingPadding()) { AdvancedReadingScreen(state, wifiOnly, analyse, free, actions, onBack, inDialog = true) }
        }
    }
}

/** The coloured band at the top of each page: a disc, a title, a line, and [extra] below (the progress of a download). */
@Composable private fun Hero(icon: ImageVector, tone: Tone, title: String, text: String, extra: (@Composable () -> Unit)? = null) {
    Row(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tone.container)
        .padding(horizontal = 16.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(tone.vivid), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(28.dp), tint = tone.onVivid) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = tone.content, modifier = Modifier.padding(top = 2.dp))
            extra?.invoke()
        }
    }
}

/** A step of « Avant de télécharger » and of the download: a full disc, a title, a line. */
@Composable private fun Step(icon: ImageVector, disc: Color, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = Color.White) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A row with a switch, the whole row toggling it. */
@Composable private fun SwitchRow(icon: ImageVector, title: String, supporting: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListRow(title, supporting = supporting, strong = true, onClick = { onChange(!checked) }, chevron = false,
        leading = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailing = { Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.semantics { contentDescription = title }) })
}

@Composable private fun Foot(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable private fun ColumnScope.ConsentPage(failed: DownloadState.Failed?, wifiOnly: Boolean, free: Long, actions: AdvancedActions, onBack: () -> Unit) {
    val missing = ModelDownload.spaceMissing(free)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Hero(Icons.Outlined.AutoAwesome, Tint.VIOLET.tone(), "Compléter les ordonnances",
            "Un modèle d'IA installé sur ce téléphone comprend les posologies que la lecture simple laisse vides.")
        failed?.let { Box(Modifier.padding(horizontal = 16.dp)) { Notice(ModelDownload.failure(it.reason, free), error = true, icon = Icons.Outlined.ErrorOutline) } }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionLabel("Avant de télécharger")
            CarnetCard {
                Step(Icons.Outlined.Download, MaterialTheme.colorScheme.primary, "${ModelDownload.size(AdvancedModel.BYTES)} à télécharger, une seule fois", missing ?: ModelDownload.space(free))
                RowDivider()
                Step(Icons.Outlined.Public, Tint.AMBER.tone().vivid, "Depuis ${AdvancedModel.HOST}",
                    "C'est le site qui héberge le modèle. Il verra l'adresse internet de ce téléphone, et rien de votre carnet.")
                RowDivider()
                Step(Icons.Outlined.Lock, Tint.GREEN.tone().vivid, "Vos documents restent ici", "Le modèle lit sur le téléphone. Aucun document, aucun texte n'est envoyé.")
                RowDivider()
                Step(Icons.Outlined.DeleteOutline, Tint.GREY.tone().vivid, "Supprimable à tout moment", "Dans Réglages. La lecture simple continue de marcher sans lui.")
            }
            Spacer(Modifier.height(10.dp))
            CarnetCard { SwitchRow(Icons.Outlined.Wifi, "En Wi-Fi uniquement", "Le téléchargement attend le Wi-Fi", wifiOnly, actions.setWifiOnly) }
        }
    }
    Foot {
        Button(onClick = actions.start, enabled = missing == null || failed != null, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(if (failed != null && failed.reason != fr.carnetsante.core.DownloadFailure.SPACE) "Réessayer" else "Télécharger et activer",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Pas maintenant", style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable private fun ColumnScope.DownloadPage(state: DownloadState, wifiOnly: Boolean, actions: AdvancedActions) {
    val done = when (state) { is DownloadState.Running -> state.done; is DownloadState.Waiting -> state.done; is DownloadState.Paused -> state.done; else -> 0L }
    val line = when (state) {
        is DownloadState.Running -> ModelDownload.progress(state)
        is DownloadState.Waiting -> "En attente du Wi-Fi"
        else -> "En pause"
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Hero(Icons.Outlined.Download, Tone(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.primary, Color.White),
            "Téléchargement", line) {
            LinearProgressIndicator(progress = { ModelDownload.percent(done) / 100f },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).semantics { contentDescription = "Téléchargement du modèle, ${ModelDownload.percent(done)} %" })
        }
        Box(Modifier.padding(horizontal = 16.dp)) {
            CarnetCard {
                Step(Icons.Outlined.Wifi, MaterialTheme.colorScheme.primary, if (wifiOnly) "En Wi-Fi" else "En Wi-Fi ou en données mobiles",
                    "S'il se coupe, le téléchargement reprend où il en était.")
                RowDivider()
                Step(Icons.Outlined.VerifiedUser, Tint.GREY.tone().vivid, "Vérifié à l'arrivée",
                    "Le fichier est comparé à l'empreinte attendue. S'il ne correspond pas, il est supprimé.")
                RowDivider()
                Step(Icons.Outlined.PhoneAndroid, Tint.GREY.tone().vivid, "Vous pouvez continuer", "La lecture simple marche pendant ce temps. Vous serez prévenu à la fin.")
            }
        }
    }
    Foot {
        if (state is DownloadState.Paused) Button(onClick = actions.resume, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text("Reprendre", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        } else OutlinedButton(onClick = actions.pause, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text("Mettre en pause", style = MaterialTheme.typography.titleMedium)
        }
        TextButton(onClick = actions.cancel, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text("Annuler le téléchargement", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable private fun ColumnScope.ActivePage(state: DownloadState.Ready, analyse: Boolean, actions: AdvancedActions) {
    var confirming by remember { mutableStateOf(false) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Hero(Icons.Outlined.Check, Tint.GREEN.tone(), "Activée", "Les ordonnances scannées passent par une analyse de 10 à 30 secondes, que vous pouvez arrêter.")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CarnetCard {
                SwitchRow(Icons.Outlined.AutoAwesome, "Analyser les ordonnances", "Seulement les posologies non comprises", analyse, actions.setAnalyse)
                RowDivider()
                ListRow("Modèle installé", supporting = ModelDownload.installed(state), leading = { Icon(Icons.Outlined.Memory, null, tint = MaterialTheme.colorScheme.primary) })
                RowDivider()
                ListRow("Hors du coffre et des sauvegardes", supporting = "Ce n'est pas une donnée de santé : il n'est ni sauvegardé, ni partagé",
                    leading = { Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.primary) })
            }
            CarnetCard {
                ListRow("Supprimer le modèle", supporting = "Libère ${ModelDownload.size(AdvancedModel.BYTES)}. La lecture simple reste.", onClick = { confirming = true }, chevron = false,
                    leading = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) })
            }
        }
    }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Supprimer le modèle ?") },
        text = { Text("La lecture avancée sera désactivée. Vous pourrez le télécharger à nouveau.") },
        confirmButton = { TextButton(onClick = { confirming = false; actions.delete() }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Annuler") } })
}

/**
 * The violet card of a prescription read (board SaisieOrdonnanceLue), under « Ajouter un médicament », when a posology was
 * not understood and the model is not there: « Non merci » ([onDismiss]) puts it away for good, « En savoir plus » ([onMore])
 * opens the consent page above the form.
 */
@Composable fun AdvancedOfferCard(onDismiss: () -> Unit, onMore: () -> Unit) {
    val violet = Tint.VIOLET.tone()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(violet.container).padding(start = 14.dp, top = 14.dp, end = 8.dp, bottom = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(violet.vivid), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(22.dp), tint = violet.onVivid)
            }
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Text("Une posologie n'a pas été comprise", style = MaterialTheme.typography.titleMedium)
                Text("La lecture avancée peut la compléter, avec un modèle installé sur ce téléphone.", style = MaterialTheme.typography.bodyMedium, color = violet.content)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Non merci", color = violet.content, fontWeight = FontWeight.SemiBold) }
            TextButton(onClick = onMore, modifier = Modifier.heightIn(min = 48.dp)) { Text("En savoir plus", color = violet.content, fontWeight = FontWeight.Bold) }
        }
    }
}
