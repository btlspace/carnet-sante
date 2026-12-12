package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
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
import androidx.glance.unit.ColorProvider
import fr.carnetsante.R
import fr.carnetsante.core.DoseState
import fr.carnetsante.core.WidgetDose
import fr.carnetsante.core.fhirDateTime
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.quickIntent
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.ui.graphics.Color
import androidx.glance.color.ColorProvider as DayNight

/**
 * « Carnet santé » tout-en-un (mockup: Widgets et raccourcis, 12 déc. 2026): the next dose with « Pris », the five mood
 * faces and the four quick actions, in one compact 4 × 2 widget. Same rule 27 as the three others, whose models and
 * actions it reuses: it reads only the stores outside the vault, and what it records waits for the next unlock.
 */
class AllInOneWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val tick = currentState<Preferences>()[Widgets.TICK]
            val doses = remember(tick) { DosesModel.load(context) }
            val mood = remember(tick) { MoodModel.load(context) }
            GlanceTheme(colors = WidgetColors) { AllInOneContent(doses, mood) }
        }
    }
}

class AllInOneWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AllInOneWidget()
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE)
private val MOODS = listOf("Très mal", "Mal", "Moyen", "Bien", "Très bien")
private val FACES = listOf(R.drawable.ic_w_mood1, R.drawable.ic_w_mood2, R.drawable.ic_w_mood3, R.drawable.ic_w_mood4, R.drawable.ic_w_mood5)
private val QUICK = listOf(
    Triple(QuickAction.MEASURE, R.drawable.ic_w_measure, "Ajouter une mesure"),
    Triple(QuickAction.INTAKE, R.drawable.ic_w_pill, "Noter une prise"),
    Triple(QuickAction.DOCUMENT, R.drawable.ic_w_document, "Ajouter un document"),
    Triple(QuickAction.SEARCH, R.drawable.ic_w_search, "Rechercher"),
)
private val Divider: ColorProvider = DayNight(day = Color(0xFFE9EFEC), night = Color(0xFF303634))

@Composable
private fun AllInOneContent(doses: DosesModel, mood: MoodModel) {
    // Rows that fit inside the card's 16 dp of vertical padding: the dose (52) always, then the divider and the faces (1 + 48),
    // then the quick actions (48). A widget made smaller keeps the first ones.
    val content = LocalSize.current.height.value - 16f
    Column(GlanceModifier.fillMaxSize().widgetCard(), verticalAlignment = Alignment.CenterVertically) {
        DoseLine(doses)
        if (content >= 101f) {
            Box(GlanceModifier.fillMaxWidth().height(1.dp).padding(end = 4.dp).background(Divider)) {}
            MoodLine(mood)
        }
        if (content >= 149f) QuickLine()
    }
}

/** The dose to answer first: the oldest one due, else the next to come; or what is left to say when there is none. */
@Composable
private fun DoseLine(model: DosesModel) {
    val context = LocalContext.current
    val open = actionStartActivity(quickIntent(context, QuickAction.TODAY))
    val first = model.doses.filter { it.state == DoseState.DUE }.minByOrNull { it.at.toInstant() }
        ?: model.doses.filter { it.state == DoseState.UPCOMING }.minByOrNull { it.at.toInstant() }
    val answered = model.doses.count { !it.open }
    val (title, detail) = when {
        model.doses.isEmpty() -> "Aucun rappel aujourd'hui" to "Les rappels se règlent sur la page d'un médicament"
        first == null -> "Tout est noté" to model.next?.let { nextText(it) }
        // The time stays visible with a name too: two doses of one treatment must not look alike.
        else -> {
            val time = first.at.format(TIME)
            val state = if (first.state == DoseState.DUE) "À prendre" else "À venir"
            first.label.ifEmpty { "Prise de $time" } to
                "${if (first.label.isEmpty()) state else "$state, $time"} · $answered sur ${model.doses.size}"
        }
    }
    Row(GlanceModifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(GlanceModifier.defaultWeight().clickable(open), verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(R.drawable.ic_carnet), contentDescription = null, modifier = GlanceModifier.size(24.dp))
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(title, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                if (detail != null) Text(detail, style = detailStyle(), maxLines = 1)
            }
        }
        when {
            first?.state == DoseState.DUE -> TakeButton(first, title)
            model.doses.isNotEmpty() && first == null -> Image(ImageProvider(R.drawable.ic_w_check_circle), contentDescription = null,
                modifier = GlanceModifier.size(22.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.primary))
            else -> {}
        }
        Spacer(GlanceModifier.width(4.dp))
    }
}

@Composable
private fun TakeButton(dose: WidgetDose, title: String) {
    val params = actionParametersOf(TakeDoseAction.ID to dose.id, TakeDoseAction.AT to fhirDateTime(dose.at.toOffsetDateTime()))
    Box(
        GlanceModifier.height(40.dp).cornerRadius(20.dp).background(GlanceTheme.colors.primary).clickable(actionRunCallback<TakeDoseAction>(params))
            .padding(horizontal = 14.dp).semantics { contentDescription = "Pris, $title" },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(R.drawable.ic_w_check), contentDescription = null, modifier = GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary))
            Spacer(GlanceModifier.width(6.dp))
            Text("Pris", style = TextStyle(color = GlanceTheme.colors.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium))
        }
    }
}

/** The five faces; once one is touched, that face and « Changer » for [fr.carnetsante.core.QuickAccess.MOOD_SHOWN]. */
@Composable
private fun MoodLine(model: MoodModel) {
    val shown = model.shown
    Row(GlanceModifier.fillMaxWidth().height(48.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (shown == null) {
            (1..5).forEach { level ->
                if (level > 1) Spacer(GlanceModifier.defaultWeight())
                Face(level, actionRunCallback<NoteMoodAction>(actionParametersOf(NoteMoodAction.LEVEL to level)))
            }
        } else {
            Face(shown.level, null, selected = true)
            Spacer(GlanceModifier.width(10.dp))
            Text("${MOODS[shown.level - 1]}, noté à ${model.shownAt}", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1, modifier = GlanceModifier.defaultWeight())
            Box(GlanceModifier.height(48.dp).padding(horizontal = 12.dp).clickable(actionRunCallback<ChangeMoodAction>()), contentAlignment = Alignment.Center) {
                Text("Changer", style = detailStyle())
            }
        }
    }
}

@Composable
private fun Face(level: Int, onClick: Action?, selected: Boolean = false) {
    val (container, content) = moodTone(level)
    var modifier = GlanceModifier.size(40.dp).cornerRadius(20.dp).background(if (selected) content else container)
        .semantics { contentDescription = MOODS[level - 1] }
    if (onClick != null) modifier = modifier.clickable(onClick)
    Box(modifier, contentAlignment = Alignment.Center) {
        Image(ImageProvider(FACES[level - 1]), contentDescription = null, modifier = GlanceModifier.size(24.dp),
            colorFilter = ColorFilter.tint(if (selected) GlanceTheme.colors.surface else content))
    }
}

/** Mesure, Prise, Document, Rechercher: icons only, each opens the app (unlock), then the form. */
@Composable
private fun QuickLine() {
    val context = LocalContext.current
    Row(GlanceModifier.fillMaxWidth().height(48.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        QUICK.forEachIndexed { i, (action, icon, label) ->
            if (i > 0) Spacer(GlanceModifier.defaultWeight())
            Box(
                GlanceModifier.size(40.dp).cornerRadius(20.dp).background(GlanceTheme.colors.primaryContainer)
                    .clickable(actionStartActivity(quickIntent(context, action))).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Image(ImageProvider(icon), contentDescription = null, modifier = GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer))
            }
        }
    }
}

private fun nextText(at: ZonedDateTime): String {
    val today = ZonedDateTime.now(at.zone).toLocalDate()
    val day = when (at.toLocalDate()) { today -> "aujourd'hui"; today.plusDays(1) -> "demain"; else -> "le ${at.format(DAY)}" }
    return "Prochaine prise $day à ${at.format(TIME)}"
}
