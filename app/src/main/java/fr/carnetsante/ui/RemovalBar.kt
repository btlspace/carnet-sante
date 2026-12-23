package fr.carnetsante.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.PendingRemoval
import fr.carnetsante.core.Removal

/** The deletion waiting for « Annuler » (rule 56) and its button, for every page that can show the bar. */
class RemovalBarState(val removal: PendingRemoval, val onUndo: () -> Unit)
val LocalRemovalBar = compositionLocalOf<RemovalBarState?> { null }

/**
 * Rule 56 (boards SuppressionMenu, SuppressionAnnuler): the dark bar at the bottom after a deletion, « Consultation
 * supprimée », what went with it, and « Annuler »; a thin line runs out over the ten seconds. Drawn by the shell and by each
 * full-screen page, so that it shows over whichever page is on top.
 */
@Composable fun RemovalBar(modifier: Modifier = Modifier) {
    val state = LocalRemovalBar.current ?: return
    val removal = state.removal
    val left = remember(removal.key) { Animatable(1f) }
    LaunchedEffect(removal.key) { left.animateTo(0f, tween(Removal.MILLIS.toInt(), easing = LinearEasing)) }
    Box(modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(18.dp))
        .background(BarInk).semantics(mergeDescendants = false) { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(22.dp), tint = Color(0xFF9FB3AC))
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(removal.title, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                removal.detail?.let { Text(it, color = Color(0xFFC9D4CF), fontSize = 13.sp, lineHeight = 18.sp) }
            }
            TextButton(onClick = state.onUndo, modifier = Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = BarAction)) {
                Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
                Text("Annuler", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(left.value).height(3.dp).background(BarAction))
    }
}

private val BarInk = Color(0xFF14211D)
private val BarAction = Color(0xFF8CE8CF)
