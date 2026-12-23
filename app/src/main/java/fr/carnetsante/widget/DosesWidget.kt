package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.datastore.preferences.core.Preferences
import fr.carnetsante.R
import fr.carnetsante.core.DoseState
import fr.carnetsante.core.PendingIntake
import fr.carnetsante.core.QuickAccess
import fr.carnetsante.core.WidgetDose
import fr.carnetsante.core.fhirDateTime
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.QuickStore
import fr.carnetsante.quick.quickIntent
import fr.carnetsante.reminders.ReminderNotifications
import fr.carnetsante.reminders.ReminderStore
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * « Prises du jour » (mockup: Widgets et raccourcis, rule 27): today's doses of the reminded treatments, « Pris » in one
 * touch. Reads only the reminders' store outside the vault: no medication name unless its reminder is « Rappel avec le nom ».
 * The answer waits with the notifications' answers and is merged at the next unlock.
 */
class DosesWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val tick = currentState<Preferences>()[Widgets.TICK]
            val model = remember(tick) { DosesModel.load(context) }
            GlanceTheme(colors = WidgetColors) { DosesContent(model) }
        }
    }
}

class DosesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DosesWidget()
}

internal data class DosesModel(val doses: List<WidgetDose>, val next: ZonedDateTime?) {
    companion object {
        fun load(context: Context, now: ZonedDateTime = ZonedDateTime.now()): DosesModel {
            val store = ReminderStore(context)
            val schedules = store.schedules()
            val doses = QuickAccess.doses(schedules, QuickStore(context).doneDoses(now.toLocalDate(), now.zone), store.pending(), store.alarms().mapValues { it.value.answered }, now)
            val endOfDay = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).minusSeconds(1)
            return DosesModel(doses, if (doses.none { it.open }) QuickAccess.nextDose(schedules, endOfDay) else null)
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE)

@Composable
private fun DosesContent(model: DosesModel) {
    val context = LocalContext.current
    val open = quickIntent(context, QuickAction.TODAY)
    Column(GlanceModifier.fillMaxSize().widgetCard()) {
        val answered = model.doses.count { !it.open }
        Row(GlanceModifier.fillMaxWidth().height(40.dp).clickable(actionStartActivity(open)).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(R.drawable.ic_carnet), contentDescription = null, modifier = GlanceModifier.size(24.dp))
            Spacer(GlanceModifier.width(8.dp))
            Text("Prises du jour", style = titleStyle(), modifier = GlanceModifier.defaultWeight())
            if (model.doses.isNotEmpty()) Text("$answered sur ${model.doses.size}", style = detailStyle())
        }
        when {
            model.doses.isEmpty() -> Message("Aucun rappel de prise aujourd'hui", "Les rappels se règlent sur la page d'un médicament.")
            model.doses.none { it.open } -> Message("Tout est noté pour aujourd'hui", model.next?.let { nextText(it) }, done = true)
            else -> {
                // As many rows as fit: the doses still open first (the oldest due first), then shown in time order.
                val rows = ((LocalSize.current.height.value - 56f) / 56f).toInt().coerceAtLeast(1)
                val shown = model.doses.sortedWith(compareBy<WidgetDose> { !it.open }.thenBy { it.at.toInstant() }).take(rows).sortedBy { it.at.toInstant() }
                shown.forEach { DoseRow(it) }
            }
        }
    }
}

@Composable
private fun Message(title: String, detail: String?, done: Boolean = false) {
    Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            Text(title, style = bodyStyle(), maxLines = 2)
            if (detail != null) Text(detail, style = detailStyle(), maxLines = 2)
        }
        if (done) ResultDisc(taken = true, size = 24.dp)
    }
}

private fun nextText(at: ZonedDateTime): String {
    val today = ZonedDateTime.now(at.zone).toLocalDate()
    val day = when (at.toLocalDate()) { today -> "aujourd'hui"; today.plusDays(1) -> "demain"; else -> "le ${at.format(DAY)}" }
    return "Prochaine prise $day à ${at.format(TIME)}"
}

@Composable
private fun DoseRow(dose: WidgetDose) {
    val time = dose.at.format(TIME)
    val title = dose.label.ifEmpty { "Prise de $time" }
    val state = when (dose.state) {
        DoseState.TAKEN, DoseState.ANSWERED, DoseState.SKIPPED -> "Notée"
        DoseState.DUE -> "À prendre"
        // Rule 54: past the late bound, unanswered; still answered from here.
        DoseState.UNANSWERED -> "Sans réponse"
        DoseState.UPCOMING -> "À venir"
    }
    Row(GlanceModifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(time, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold), modifier = GlanceModifier.width(52.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(title, style = bodyStyle(), maxLines = 1)
            Text(state, style = detailStyle(), maxLines = 1)
        }
        when (dose.state) {
            DoseState.DUE, DoseState.UNANSWERED -> TakeButton(dose, title)
            // Rule 44: a result is a disc and a word in ink, feminine as the dose (« Prise », « Non prise »), never the look of the « Pris » button.
            DoseState.TAKEN, DoseState.SKIPPED -> Row(GlanceModifier.height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                ResultDisc(taken = dose.state == DoseState.TAKEN)
                Spacer(GlanceModifier.width(6.dp))
                Text(if (dose.state == DoseState.TAKEN) "Prise" else "Non prise", style = resultStyle())
            }
            // Answered in the app, which the widget does not open (rule 27): it knows there is an answer, not which one.
            DoseState.ANSWERED -> Box(GlanceModifier.height(48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Image(ImageProvider(R.drawable.ic_w_check_circle), contentDescription = null, modifier = GlanceModifier.size(22.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant))
            }
            DoseState.UPCOMING -> {}
        }
    }
}

@Composable
private fun TakeButton(dose: WidgetDose, title: String) {
    val params = actionParametersOf(TakeDoseAction.ID to dose.id, TakeDoseAction.AT to fhirDateTime(dose.at.toOffsetDateTime()))
    Box(
        GlanceModifier.height(48.dp).cornerRadius(24.dp).background(GlanceTheme.colors.primary).clickable(actionRunCallback<TakeDoseAction>(params))
            .padding(horizontal = 18.dp).semantics { contentDescription = "Pris, $title" },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(R.drawable.ic_w_check), contentDescription = null, modifier = GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary))
            Spacer(GlanceModifier.width(6.dp))
            Text("Pris", style = TextStyle(color = GlanceTheme.colors.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium))
        }
    }
}

/** « Pris » from the widget: queued as a notification's answer would be, never in the vault; its notification goes away. */
class TakeDoseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[ID] ?: return
        val at = parameters[AT] ?: return
        ReminderStore(context).addPending(PendingIntake(id, at, "completed", fhirDateTime(OffsetDateTime.now())))
        ReminderNotifications.cancel(context, id, at)
        Widgets.refreshNow(context)
    }

    companion object {
        val ID = ActionParameters.Key<String>("id")
        val AT = ActionParameters.Key<String>("at")
    }
}
