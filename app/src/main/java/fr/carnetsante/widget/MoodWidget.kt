package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import fr.carnetsante.core.PendingMood
import fr.carnetsante.core.QuickAccess
import fr.carnetsante.core.fhirDateTime
import fr.carnetsante.core.newId
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.QuickStore
import fr.carnetsante.quick.quickIntent
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * « Humeur » (mockup: Widgets et raccourcis, rule 27): one face noted at once, as on the Accueil (rule 17), without
 * opening the vault, on one row of the home screen (72 dp). The note waits in [QuickStore] and joins the journal at the next
 * unlock; the widget shows it for [QuickAccess.MOOD_SHOWN] on the same row, with « Détails » (opens the app) and
 * « Changer » (withdraws it while it waits).
 */
class MoodWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(ONE_ROW_SIZES)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val tick = currentState<Preferences>()[Widgets.TICK]
            val model = remember(tick) { MoodModel.load(context) }
            GlanceTheme(colors = WidgetColors) { MoodContent(model) }
        }
    }
}

class MoodWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MoodWidget()
}

internal data class MoodModel(val shown: PendingMood?, val shownAt: String, val waiting: Boolean) {
    companion object {
        fun load(context: Context, now: OffsetDateTime = OffsetDateTime.now()): MoodModel {
            val store = QuickStore(context)
            val mood = store.shownMood()
            val at = mood?.let { runCatching { OffsetDateTime.parse(it.recordedAt) }.getOrNull() }
            // Shown for a while after the tap; a time ahead of the clock (changed meanwhile) is not shown. Past that, the copy
            // kept for the display is erased: the mood itself stays queued until the unlock merges it.
            if (mood == null || at == null || mood.level !in 1..5 || at.isAfter(now.plusMinutes(5)) || !at.plus(QuickAccess.MOOD_SHOWN).isAfter(now)) {
                if (mood != null) store.clearShownMood()
                return MoodModel(null, "", false)
            }
            return MoodModel(mood, at.atZoneSameInstant(ZoneId.systemDefault()).format(TIME), mood in store.pendingMoods())
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")

/** One row of the home screen (72 dp): the five faces, no title; once one is touched, that face and its two actions. */
@Composable
private fun MoodContent(model: MoodModel) {
    val shown = model.shown
    Row(GlanceModifier.fillMaxSize().rowCard().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (shown == null) {
            (1..5).forEach { level ->
                if (level > 1) Spacer(GlanceModifier.defaultWeight())
                MoodFace(level, actionRunCallback<NoteMoodAction>(actionParametersOf(NoteMoodAction.LEVEL to level)), size = 48.dp, iconSize = 28.dp)
            }
        } else {
            val context = LocalContext.current
            val details = actionStartActivity(quickIntent(context, QuickAction.MOOD, shown.id))
            // The face, « Détails » and « Changer » take about 200 dp. Under 340 dp wide, « Détails » goes: the face and the
            // words open the details themselves, and the time stays readable. Under 360 dp, the shorter words.
            val width = LocalSize.current.width.value
            val compact = width < 340f
            val narrow = width < 360f
            Row(GlanceModifier.defaultWeight().height(48.dp).clickable(details).semantics { contentDescription = "Ajouter des détails" },
                verticalAlignment = Alignment.CenterVertically) {
                MoodFace(shown.level, null, size = 40.dp, iconSize = 24.dp, selected = true)
                Spacer(GlanceModifier.width(if (compact) 8.dp else 12.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Text(if (narrow) "${MOOD_LABELS[shown.level - 1]} · ${model.shownAt}" else "${MOOD_LABELS[shown.level - 1]}, noté à ${model.shownAt}",
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = if (compact) 14.sp else 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    if (!compact) Text(if (model.waiting) "Ajouté à l'ouverture" else "Dans le journal", style = detailStyle(), maxLines = 1)
                }
            }
            if (!compact) {
                Box(GlanceModifier.height(48.dp).padding(horizontal = 8.dp).clickable(details), contentAlignment = Alignment.Center) {
                    Text("Détails", style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 14.sp, fontWeight = FontWeight.Bold))
                }
            }
            Box(GlanceModifier.height(48.dp).padding(horizontal = 8.dp).clickable(actionRunCallback<ChangeMoodAction>()), contentAlignment = Alignment.Center) {
                Text("Changer", style = detailStyle())
            }
        }
    }
}

/** A face touched: the mood is queued outside the vault and shown on the widget. */
class NoteMoodAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val level = parameters[LEVEL]?.takeIf { it in 1..5 } ?: return
        QuickStore(context).addMood(PendingMood(level, fhirDateTime(OffsetDateTime.now()), newId()))
        Widgets.refreshNow(context)
    }

    companion object { val LEVEL = ActionParameters.Key<Int>("level") }
}

/**
 * « Changer »: the faces again. A mood still waiting is withdrawn, so that the next face replaces it; one already in the
 * journal stays there (it is changed in the app).
 */
class ChangeMoodAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val store = QuickStore(context)
        store.shownMood()?.let { store.removeMoods(listOf(it)) }
        store.clearShownMood()
        Widgets.refreshNow(context)
    }
}
