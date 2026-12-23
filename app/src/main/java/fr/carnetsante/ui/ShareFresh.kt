package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.UiState
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.core.ShareLabels
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Rule 50, a shared profile stays up to date (mockup boards AccueilPartage, AccueilPartageTirer, AccueilPartageNouveau,
 * AccueilPartageHorsLigne): the freshness chip under the date of the three tabs, pull to refresh, the banners of what arrived and
 * of a store out of reach, and the « Nouveau » tag of an entry received from another phone.
 */

/** Where the tabs of a shared profile lead (rule 50): « Partage du profil » (the chip) and the Carnet's « Historique » (« Voir »). */
class ShareNav(val openShare: () -> Unit = {}, val openHistory: () -> Unit = {}, val openResume: (String) -> Unit = {})
val LocalShareNav = staticCompositionLocalOf { ShareNav() }

/** The entries of the profile on screen received from another phone and not yet seen, by id, with the phone's name (rule 50). */
val LocalFreshEntries = staticCompositionLocalOf<Map<String, String>> { emptyMap() }

/** True when the profile on screen is shared (never in the demo, rule 29). */
fun UiState.shownShared(): Boolean = !demo && selectedProfile in shares

/** The clock of the chips, ticking every 30 seconds. */
@Composable private fun ticking(): Long = produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }.value

/**
 * The freshness chip of a shared profile (rule 50), on the green band of a tab: « À jour · vérifié il y a 1 min »,
 * « Synchronisation… », « Hors ligne · à jour il y a 3 h ». A tap opens « Partage du profil ». Nothing for a profile not shared.
 */
@Composable fun ShareFreshChip(ui: UiState) {
    if (!ui.shownShared()) return
    val nav = LocalShareNav.current
    val now = ticking()
    val (fresh, label) = ShareLabels.freshness(ui.shares[ui.selectedProfile], ui.shareSyncing == ui.selectedProfile, now, ZoneId.systemDefault())
    val icon = when (fresh) {
        ShareLabels.Fresh.OK -> Icons.Outlined.Group
        ShareLabels.Fresh.SYNCING -> Icons.Outlined.Sync
        ShareLabels.Fresh.OFFLINE -> Icons.Outlined.CloudOff
        ShareLabels.Fresh.FAILED -> Icons.Outlined.PriorityHigh
        ShareLabels.Fresh.NEVER -> Icons.Outlined.Schedule
        ShareLabels.Fresh.WAITING -> Icons.Outlined.QrCodeScanner
        ShareLabels.Fresh.PAUSED -> Icons.Outlined.Pause
    }
    // Rule 60: « Partage en pause » opens « Reprendre le partage ».
    val profileId = ui.selectedProfile
    Surface(
        onClick = if (fresh == ShareLabels.Fresh.PAUSED) ({ nav.openResume(profileId) }) else nav.openShare, shape = RoundedCornerShape(16.dp), color = Color.White.copy(alpha = 0.16f), contentColor = Color.White,
        modifier = Modifier.padding(top = 12.dp).heightIn(min = 32.dp).semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold))
        }
    }
}

/**
 * Pull to refresh on a tab or a dated list of a shared profile (rule 50, board AccueilPartageTirer): the system's round indicator,
 * held until the sync ends. A profile not shared has no such gesture: [content] alone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ShareRefresh(ui: UiState, vm: CarnetViewModel, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    if (!ui.shownShared()) { Box(modifier, content = content); return }
    var pulling by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = pulling, state = state, modifier = modifier,
        onRefresh = {
            val job = vm.refreshShare()
            if (job != null) { pulling = true; scope.launch { try { job.join() } finally { pulling = false } } }
        },
        indicator = {
            PullToRefreshDefaults.Indicator(state = state, isRefreshing = pulling, modifier = Modifier.align(Alignment.TopCenter),
                containerColor = Color.White, color = MaterialTheme.colorScheme.primary)
        },
        content = content,
    )
}

/**
 * Under the band of Accueil (rule 50): « 2 nouveautés reçues » (board AccueilPartageNouveau), tinted, naming the phone, which fades
 * after 30 seconds or at a touch, « Voir » opening the Historique; or, when the store cannot be reached, « Stockage injoignable »
 * (board AccueilPartageHorsLigne) in neutral grey with « Réessayer ».
 */
/** True when [ShareBanners] has something to show for the profile on screen. */
fun shareBannerShown(ui: UiState): Boolean {
    if (!ui.shownShared()) return false
    val status = ui.shares[ui.selectedProfile]
    return (ui.shareNews[ui.selectedProfile]?.count(ui.snapshot) ?: 0) > 0 || (status != null && status.offline && status.error.isNotEmpty())
}

@Composable fun ShareBanners(ui: UiState, vm: CarnetViewModel) {
    if (!ui.shownShared()) return
    val profileId = ui.selectedProfile
    val status = ui.shares[profileId]
    val news = ui.shareNews[profileId]
    val count = news?.count(ui.snapshot) ?: 0
    val nav = LocalShareNav.current
    if (news != null && count > 0) {
        LaunchedEffect(profileId, news) { delay(30_000); vm.dismissShareNews(profileId) }
        val open = { vm.dismissShareNews(profileId); nav.openHistory() }
        ShareBanner(Icons.Outlined.Smartphone, MaterialTheme.colorScheme.primary, activeCardColor(), MaterialTheme.colorScheme.onPrimaryContainer,
            news.title(ui.snapshot), news.detail(ui.snapshot), "Voir", onAction = open, onClick = open)
    } else if (status != null && status.offline && status.error.isNotEmpty()) {
        ShareBanner(Icons.Outlined.CloudOff, fr.carnetsante.ui.SkippedGrey, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant,
            "Stockage injoignable", "Vos saisies restent ici et partiront au retour de la connexion.", "Réessayer",
            enabled = ui.shareSyncing != profileId, onAction = { vm.refreshShare() })
    }
}

@Composable private fun ShareBanner(
    icon: ImageVector, disc: Color, background: Color, detailColor: Color, title: String, detail: String, action: String,
    enabled: Boolean = true, onAction: () -> Unit, onClick: (() -> Unit)? = null,
) {
    Surface(color = background, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(
            Modifier.then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp))
                Text(detail, style = MaterialTheme.typography.bodySmall, color = detailColor)
            }
            TextButton(onClick = onAction, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(action, fontWeight = FontWeight.Bold) }
        }
    }
}

/** « Nouveau · Téléphone de Lou » (rule 50): under an entry received from another phone, until it has been seen. */
@Composable fun NewTag(phone: String) {
    Text(
        "Nouveau · $phone", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp).clip(RoundedCornerShape(11.dp)).background(activeCardColor()).padding(horizontal = 8.dp),
    )
}

/** The « Nouveau » tag of the entry [entryId], when it came from another phone and has not been seen yet. */
@Composable fun freshTag(entryId: String?): (@Composable () -> Unit)? =
    entryId?.let { LocalFreshEntries.current[it] }?.let { phone -> { NewTag(phone) } }
