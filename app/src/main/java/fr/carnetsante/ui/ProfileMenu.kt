package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.ShareDetails
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import java.time.LocalDate

/**
 * The profile menu, opened by the name at the top of a tab (boards MenuProfil, MenuProfilPartage, MenuProfilSombre; rules 28
 * and 39). It reads in three levels:
 * 1. a solid block in the colour of the tab band for the profile shown and what concerns it: « voir le profil », its share
 *    line when it is shared, and a quiet line « Envoyer une carte » (one paper: the share sheet at once; several: « Envoyer
 *    des papiers »);
 * 2. a white card « Changer de profil » with the other profiles (one tap switches) and « Ajouter un profil »;
 * 3. a quiet row outside any card, « Réglages de l'application ».
 * Each action is here once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ProfileSheet(
    ui: UiState, onDismiss: () -> Unit, onSendPaper: (String) -> Unit, onSendPapers: () -> Unit, onOpenProfile: () -> Unit, onSelect: (String) -> Unit,
    onAdd: () -> Unit, onSettings: () -> Unit, shareDetails: suspend (String) -> ShareDetails? = { null }, onShare: () -> Unit = {},
) {
    val dark = LocalDarkTheme.current
    val today = remember { LocalDate.now() }
    val subtitle = { p: Profile, mark: Boolean ->
        val state = if (!mark) "" else if (p.id in ui.shares) "partagé" else if (BabyLog.enabled(ui.snapshot, p, today)) "suivi bébé" else ""
        listOf(p.species.takeIf { p.animal }.orEmpty(), Dates.age(p.birthDate), state).filter { it.isNotBlank() }.joinToString(" · ")
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (dark) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.let { current ->
                CurrentProfileBlock(ui, current, subtitle(current, false), onOpenProfile, onSendPaper, onSendPapers, shareDetails, onShare)
            }
            val others = ui.snapshot.profiles.filter { it.id != ui.selectedProfile }.sortedBy { it.name.lowercase() }
            SectionLabel(if (others.isEmpty()) "Autres profils" else "Changer de profil", Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(color = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = cardBorder(), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column {
                    others.forEach { p ->
                        MenuRow(p.name, subtitle(p, true), onClickLabel = "Afficher ce profil", onClick = { onSelect(p.id) }) {
                            SharedMark(p.id in ui.shares, 40.dp, ring = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest) {
                                ProfileAvatar(p)
                            }
                        }
                        HorizontalDivider(color = if (dark) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.surfaceVariant)
                    }
                    MenuRow("Ajouter un profil", "Une personne ou un animal", titleColor = MaterialTheme.colorScheme.primary, enabled = !ui.busy, onClick = onAdd) {
                        val dash = MaterialTheme.colorScheme.outline
                        Box(Modifier.size(40.dp).drawBehind {
                            val w = 1.5.dp.toPx()
                            drawCircle(dash, radius = size.minDimension / 2 - w / 2, center = Offset(size.width / 2, size.height / 2),
                                style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
                        }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.PersonAdd, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            // Level 3: outside any card, in the ink of secondary text.
            MenuRow("Réglages de l'application", "Sauvegarde, sécurité, rappels, thème", chevron = true, onClick = onSettings,
                modifier = Modifier.padding(top = 12.dp), padding = PaddingValues(start = 32.dp, end = 24.dp, top = 8.dp, bottom = 8.dp)) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (dark) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.outlineVariant),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Settings, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Level 1 of the menu: the profile shown, in the tab band's colour, with the lines that concern it under hairlines. */
@Composable private fun CurrentProfileBlock(
    ui: UiState, current: Profile, facts: String, onOpenProfile: () -> Unit, onSendPaper: (String) -> Unit, onSendPapers: () -> Unit,
    shareDetails: suspend (String) -> ShareDetails?, onShare: () -> Unit,
) {
    val dark = LocalDarkTheme.current
    val band = tabBandColor()
    val muted = tabBandMuted()
    Surface(color = band, contentColor = Color.White, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 88.dp).clickable(role = Role.Button, onClickLabel = "Voir le profil", onClick = onOpenProfile)
                .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp)
                .semantics { contentDescription = "Voir le profil de ${current.name}" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // The avatar stands out in white on the band (pale green in the dark theme); an animal keeps its amber disc (rule 9).
                SharedMark(current.id in ui.shares, 56.dp, ring = band, disc = if (dark) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                    glyph = if (dark) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer) {
                    if (AnimalIcon.of(current) != null) ProfileAvatar(current, 56.dp)
                    else ProfileAvatar(current.name, 56.dp, container = if (dark) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                        content = if (dark) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    MiddleText(current.name, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp), fontWeight = FontWeight.Bold, maxLines = 2)
                    Text(listOf(facts, "voir le profil").filter { it.isNotBlank() }.joinToString(" · "), fontSize = 14.sp, lineHeight = 20.sp, color = muted)
                }
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = if (dark) 0.10f else 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp))
                }
            }
            // Board MenuProfilPartage: who the profile is shared with and its last sync, opening « Partage du profil ».
            if (current.id in ui.shares) {
                val details by produceState<ShareDetails?>(null, current.id, ui.shares[current.id]) { value = shareDetails(current.id) }
                val (head, state) = sharedRow(ui.shares[current.id], details?.others.orEmpty(), System.currentTimeMillis())
                BlockLine(Icons.Outlined.Groups, head, state, onClick = onShare)
            }
            // Rule 39: a quiet line, two touches from anywhere to the share sheet when the profile has one paper.
            val papers = remember(ui.snapshot, current.id) { Papers.list(ui.snapshot, current.id) }
            if (papers.isNotEmpty()) {
                val titles = remember(papers) { Papers.titles(papers) }
                val enabled = !ui.busy && !ui.demo
                if (papers.size == 1) {
                    val p = papers.single()
                    BlockLine(Icons.Outlined.CreditCard, Papers.sendLine(p, titles[p.id] ?: p.paper), "En PDF, par l’application de votre choix", enabled) { onSendPaper(p.id) }
                } else BlockLine(Icons.Outlined.CreditCard, "Envoyer une carte", papers.joinToString(", ") { titles[it.id] ?: it.paper }, enabled, onClick = onSendPapers)
            }
        }
    }
}

/** A line of the profile block: under a hairline, a line icon, a title and its muted subtitle, a small chevron. */
@Composable private fun BlockLine(icon: ImageVector, title: String, subtitle: String, enabled: Boolean = true, onClick: () -> Unit) {
    val hairline = Color.White.copy(alpha = if (LocalDarkTheme.current) 0.16f else 0.20f)
    val muted = tabBandMuted()
    Column(Modifier.padding(horizontal = 16.dp)) {
        HorizontalDivider(color = hairline)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 4.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val alpha = if (enabled) 1f else 0.5f
            Icon(icon, null, Modifier.size(20.dp), tint = LocalContentColor.current.copy(alpha = alpha))
            Column(Modifier.weight(1f)) {
                MiddleText(title, fontWeight = FontWeight.SemiBold, maxLines = 2, style = LocalTextStyle.current.copy(fontSize = 14.sp, lineHeight = 20.sp),
                    color = LocalContentColor.current.copy(alpha = alpha))
                if (subtitle.isNotEmpty()) MiddleText(subtitle, maxLines = 1, style = LocalTextStyle.current.copy(fontSize = 13.sp, lineHeight = 18.sp), color = muted.copy(alpha = alpha))
            }
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = LocalContentColor.current.copy(alpha = alpha))
        }
    }
}

/** A row of the menu's card or below it: [leading] (40 dp), a title and its subtitle, and a chevron for a page. */
@Composable private fun MenuRow(
    title: String, subtitle: String, modifier: Modifier = Modifier, titleColor: Color = Color.Unspecified, enabled: Boolean = true, chevron: Boolean = false,
    onClickLabel: String? = null, padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp), onClick: () -> Unit, leading: @Composable () -> Unit,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(enabled = enabled, role = Role.Button, onClickLabel = onClickLabel, onClick = onClick).padding(padding),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        leading()
        Column(Modifier.weight(1f)) {
            val alpha = if (enabled) 1f else 0.38f
            MiddleText(title, maxLines = 2, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
                color = titleColor.takeOrElse { MaterialTheme.colorScheme.onSurface }.copy(alpha = alpha))
            if (subtitle.isNotEmpty()) Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
        }
        if (chevron) Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
