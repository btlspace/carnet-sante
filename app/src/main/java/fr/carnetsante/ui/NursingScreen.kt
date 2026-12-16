package fr.carnetsante.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.carnetsante.core.*
import fr.carnetsante.nursing.RunningNursing
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

/** The current time in milliseconds, ticking each second while shown. */
@Composable internal fun tickingNow(): Long {
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(1000L - System.currentTimeMillis() % 1000L); value = System.currentTimeMillis() } }
    return now
}

/** What the timer screen and the Accueil card ask for. */
class NursingActions(val onSwitch: () -> Unit, val onPause: () -> Unit, val onResume: () -> Unit, val onFinish: () -> Unit, val onCancel: () -> Unit)

/**
 * « Tétée en cours » (mockup board TeteeEnCours, rule 40): the total in large, one tile per breast (the active one framed,
 * the other offering to switch), the previous breastfeeding, then Pause and Terminer anchored at the bottom and « Annuler
 * cette tétée », which asks first. [previous] is the last breastfeeding saved, if any.
 */
@Composable fun NursingScreen(running: RunningNursing, previous: BabyLog.Feeding?, actions: NursingActions, onBack: () -> Unit) {
    val now = tickingNow()
    val timer = running.timer
    val zone = ZoneId.systemDefault()
    var cancelling by remember { mutableStateOf(false) }
    val expired = timer.expired(now)
    FullScreenDialog("Tétée en cours", onBack, back = true, scroll = false) {
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Durée totale", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                Text(BabyUi.clock(timer.total(now)), style = MaterialTheme.typography.displayLarge.copy(fontSize = 64.sp, fontWeight = FontWeight.Bold))
                Text("Commencée à ${Dates.time(Instant.ofEpochMilli(timer.startedAt).atZone(zone).toLocalTime())}" + if (timer.paused) " · en pause" else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BreastTile("Gauche", timer.left(now), active = timer.side == "left", paused = timer.paused, switchLabel = "Passer à gauche", Modifier.weight(1f).fillMaxHeight(), actions.onSwitch)
                BreastTile("Droit", timer.right(now), active = timer.side == "right", paused = timer.paused, switchLabel = "Passer à droite", Modifier.weight(1f).fillMaxHeight(), actions.onSwitch)
            }
            if (expired) Notice("Le chrono s'est arrêté à ${BabyLog.MAX_FEED_MINUTES / 60} h. Terminez pour noter la tétée, durées à corriger si besoin.")
            previous?.let { p ->
                CarnetCard {
                    ListRow(previousLine(p), overline = "Tétée précédente · ${Dates.time(p.start.atZoneSameInstant(zone).toLocalTime())}",
                        leading = { IconBadge(BabyGlyphs.Drop, Category.FEEDING.tone(), 36.dp) })
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("Le chrono continue, téléphone verrouillé compris.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (timer.paused) OutlinedButton(onClick = actions.onResume, enabled = !expired, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Reprendre")
            } else OutlinedButton(onClick = actions.onPause, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.Pause, null); Spacer(Modifier.width(8.dp)); Text("Pause")
            }
            Button(onClick = actions.onFinish, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.Check, null); Spacer(Modifier.width(8.dp)); Text("Terminer")
            }
        }
        TextButton(onClick = { cancelling = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Annuler cette tétée", color = MaterialTheme.colorScheme.onSurface)
        }
    }
    if (cancelling) Confirm("Annuler cette tétée ?", "Le chrono s'arrête et rien n'est enregistré.", { cancelling = false }, confirmLabel = "Annuler la tétée", destructive = true) {
        cancelling = false; actions.onCancel()
    }
}

/** « 16 min, sein droit » or « Gauche 7 min, droit 6 min ». */
internal fun previousLine(f: BabyLog.Feeding): String = when {
    f.leftMinutes != null && f.rightMinutes != null && f.leftMinutes!! > 0 && f.rightMinutes!! > 0 -> "Gauche ${f.leftMinutes} min, droit ${f.rightMinutes} min"
    f.usedSides.size == 1 -> "${f.breastMinutes} min, sein ${BabyUi.sideLabel(f.usedSides.first())}"
    else -> "${f.breastMinutes} min"
}

/** One breast of the timer: its time, and either « En cours » (framed) or the button to switch to it. */
@Composable private fun BreastTile(label: String, ms: Long, active: Boolean, paused: Boolean, switchLabel: String, modifier: Modifier, onSwitch: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(20.dp), color = if (active) scheme.primaryContainer.copy(alpha = 0.7f) else scheme.surfaceContainerLowest,
        border = if (active) BorderStroke(2.dp, scheme.primary) else BorderStroke(1.dp, scheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(BabyUi.clock(ms), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold), color = if (active) scheme.onSurface else scheme.onSurfaceVariant)
            if (active) Row(Modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(scheme.primary))
                Spacer(Modifier.width(6.dp))
                Text(if (paused) "En pause" else "En cours", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            } else TextButton(onClick = onSwitch, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(switchLabel)
            }
        }
    }
}

/**
 * The green card at the head of Accueil while a breastfeeding is timed (mockup board AccueilBebe): its header opens the timer
 * (active breast and its time, the total at the end), then « Passer à … », Pause (or Reprendre) and Terminer.
 */
@Composable fun NursingCard(running: RunningNursing, actions: NursingActions, onOpen: () -> Unit) {
    val now = tickingNow()
    val timer = running.timer
    val scheme = MaterialTheme.colorScheme
    val active = if (timer.side == "left") "Gauche ${BabyUi.clock(timer.left(now))}" else "Droit ${BabyUi.clock(timer.right(now))}"
    val other = if (timer.side == "left") "droit ${BabyUi.clock(timer.right(now))}" else "gauche ${BabyUi.clock(timer.left(now))}"
    // A pale green card framed in the green of actions (rule 43): under the band of the tab, a full green card would read as a second band.
    val ink = if (LocalDarkTheme.current) scheme.onPrimaryContainer else scheme.onSurface
    Surface(color = activeCardColor(), contentColor = ink, shape = RoundedCornerShape(24.dp), border = BorderStroke(2.dp, scheme.primary), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Surface(onClick = onOpen, color = Color.Transparent, contentColor = ink, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                modifier = Modifier.semantics { contentDescription = "Tétée en cours, ouvrir le chrono" }) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (timer.paused) "Tétée en pause" else "Tétée en cours", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("$active · $other", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(BabyUi.clock(timer.total(now)), style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold))
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.padding(start = 4.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val outline = ButtonDefaults.outlinedButtonColors(contentColor = if (LocalDarkTheme.current) scheme.primary else scheme.onPrimaryContainer)
                val border = BorderStroke(1.dp, scheme.primary)
                OutlinedButton(onClick = actions.onSwitch, colors = outline, border = border, modifier = Modifier.weight(1.4f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (timer.side == "left") "Passer à droite" else "Passer à gauche", maxLines = 1)
                }
                OutlinedButton(onClick = if (timer.paused) actions.onResume else actions.onPause, colors = outline, border = border, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (timer.paused) "Reprendre" else "Pause", maxLines = 1) }
                Button(onClick = actions.onFinish,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Terminer", maxLines = 1) }
            }
        }
    }
}
