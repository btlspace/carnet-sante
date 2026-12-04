package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.Text
import fr.carnetsante.R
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
 * opening the vault. The note waits in [QuickStore] and joins the journal at the next unlock; the widget shows it for
 * [QuickAccess.MOOD_SHOWN], with « Ajouter des détails » (opens the app) and « Changer » (withdraws it while it waits).
 */
class MoodWidget : GlanceAppWidget() {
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
private val LABELS = listOf("Très mal", "Mal", "Moyen", "Bien", "Très bien")
private val FACES = listOf(R.drawable.ic_w_mood1, R.drawable.ic_w_mood2, R.drawable.ic_w_mood3, R.drawable.ic_w_mood4, R.drawable.ic_w_mood5)

@Composable
private fun MoodContent(model: MoodModel) {
    val shown = model.shown
    Column(GlanceModifier.fillMaxSize().widgetCard(), verticalAlignment = Alignment.CenterVertically) {
        if (shown == null) {
            Text("Comment allez-vous ?", style = titleStyle(), modifier = GlanceModifier.padding(top = 4.dp, bottom = 4.dp))
            Row(GlanceModifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                (1..5).forEach { level ->
                    if (level > 1) Spacer(GlanceModifier.defaultWeight())
                    Face(level, actionRunCallback<NoteMoodAction>(actionParametersOf(NoteMoodAction.LEVEL to level)))
                }
            }
        } else {
            val context = LocalContext.current
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Face(shown.level, null, selected = true)
                Spacer(GlanceModifier.width(12.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Text("${LABELS[shown.level - 1]}, noté à ${model.shownAt}", style = bodyStyle(), maxLines = 1)
                    Text(if (model.waiting) "Ajouté au journal au prochain déverrouillage" else "Dans le journal", style = detailStyle(), maxLines = 2)
                }
            }
            Row(GlanceModifier.fillMaxWidth().padding(start = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.height(48.dp).padding(horizontal = 12.dp).clickable(actionStartActivity(quickIntent(context, QuickAction.MOOD, shown.id))), contentAlignment = Alignment.Center) {
                    Text("Ajouter des détails", style = actionStyle())
                }
                Box(GlanceModifier.height(48.dp).padding(horizontal = 12.dp).clickable(actionRunCallback<ChangeMoodAction>()), contentAlignment = Alignment.Center) {
                    Text("Changer", style = detailStyle())
                }
            }
        }
    }
}

@Composable
private fun Face(level: Int, onClick: androidx.glance.action.Action?, selected: Boolean = false) {
    val (container, content) = moodTone(level)
    var modifier = GlanceModifier.size(if (selected) 48.dp else 52.dp).cornerRadius(26.dp)
        .background(if (selected) content else container).semantics { contentDescription = LABELS[level - 1] }
    if (onClick != null) modifier = modifier.clickable(onClick)
    Box(modifier, contentAlignment = Alignment.Center) {
        Image(ImageProvider(FACES[level - 1]), contentDescription = null, modifier = GlanceModifier.size(30.dp),
            colorFilter = ColorFilter.tint(if (selected) GlanceTheme.colors.surface else content))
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
