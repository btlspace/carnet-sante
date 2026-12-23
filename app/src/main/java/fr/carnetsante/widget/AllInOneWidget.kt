package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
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
import androidx.glance.color.ColorProvider as DayNight

/**
 * « Carnet santé » tout-en-un (mockup: Widgets et raccourcis, 17 déc. 2026), 4 × 2: the dose to note in a band (its time
 * large, « Pris » in white), lighter for a dose to come, green once all is noted; the five mood faces; the four quick
 * accesses, labelled, in the colours of the « Ajouter » sheet. Same rule 27 as the three others, whose models and
 * actions it reuses: it reads only the stores outside the vault, and what it records waits for the next unlock.
 */
class AllInOneWidget : GlanceAppWidget() {
    // Responsive: the heights at which a row appears (band; + faces; + quick accesses without words; as drawn, 186 dp).
    override val sizeMode = SizeMode.Responsive(setOf(72f, 126f, 172f, 186f).flatMap { h -> listOf(DpSize(250.dp, h.dp), DpSize(340.dp, h.dp)) }.toSet())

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

/** The band of the dose (mockup: Widgets et raccourcis, 17 déc. 2026): its ground, its ink, and its detail's ink. */
private class Band(val ground: ColorProvider, val ink: ColorProvider, val detail: ColorProvider = ink)

/** A dose to note: pine green, white « Pris » (in dark, the light pine of Theme.kt with a deep « Pris »). */
private val DueBand = Band(DayNight(day = Color(0xFF0B6B58), night = Color(0xFF8CD5C0)), DayNight(day = Color.White, night = Color(0xFF00382F)))
private val TakeGround: ColorProvider = DayNight(day = Color.White, night = Color(0xFF00382F))
private val TakeInk: ColorProvider = DayNight(day = Color(0xFF0B6B58), night = Color(0xFF8CD5C0))
/** A dose still to come: the same band, lighter, without « Pris » until its time. */
private val SoonBand = Band(DayNight(day = Color(0xFFB9ECDD), night = Color(0xFF2B4C44)), DayNight(day = Color(0xFF0A4A3D), night = Color(0xFFB4E6D7)))
/** Everything noted: the green of « done » (rule 44). */
private val DoneBand = Band(DayNight(day = Color(0xFFBBEDC1), night = Color(0xFF163F14)), DayNight(day = Color(0xFF035E23), night = Color(0xFF7FD676)))
/** No reminder: discreet, still opening the carnet. */
private val NoneBand = Band(DayNight(day = Color(0xFFECF1EE), night = Color(0xFF262C2A)), DayNight(day = Color(0xFF14211D), night = Color(0xFFDEE4E0)),
    DayNight(day = Color(0xFF55635E), night = Color(0xFFBEC9C4)))
private val BellGround: ColorProvider = DayNight(day = Color(0xFFDCE3E0), night = Color(0xFF3F4946))
private val BellInk: ColorProvider = DayNight(day = Color(0xFF3F4946), night = Color(0xFFDEE4E0))

private const val PAD = 8f
private const val BAND = 56f
private const val MOOD = 48f
private const val QUICK = 54f
/** The quick row with its words needs a 32 dp disc, 3 dp and a 16 dp line; below that, the discs alone (48 dp target). */
private const val QUICK_LABELLED = 51f

@Composable
private fun AllInOneContent(doses: DosesModel, mood: MoodModel) {
    // 186 dp as drawn: 8 + band 56 + 6 + faces 48 + 6 + quick accesses 54 + 8. A shorter widget tightens the gaps, then
    // drops the words of the quick accesses, then the quick accesses, then the faces; the band always stays.
    val height = LocalSize.current.height.value
    val content = height - 2 * PAD
    val gap = if (content >= BAND + MOOD + QUICK + 12f) 6f else 2f
    val showMood = content >= BAND + gap + MOOD
    val quickRoom = content - BAND - MOOD - 2 * gap
    val quick = if (showMood) quickRoom.coerceAtMost(QUICK) else 0f
    Column(GlanceModifier.fillMaxSize().background(CardBackground).cornerRadius(24.dp).padding(PAD.dp), verticalAlignment = Alignment.CenterVertically) {
        DoseBand(doses)
        if (showMood) {
            Spacer(GlanceModifier.height(gap.dp))
            MoodLine(mood)
        }
        if (quick >= 44f) {
            Spacer(GlanceModifier.height(gap.dp))
            QuickLine(quick, labels = quick >= QUICK_LABELLED)
        }
    }
}

/** The dose to answer first: the oldest one due, else the next to come; or what is left to say when there is none. */
@Composable
private fun DoseBand(model: DosesModel) {
    val context = LocalContext.current
    val open = actionStartActivity(quickIntent(context, QuickAction.TODAY))
    val due = model.doses.filter { it.state == DoseState.DUE || it.state == DoseState.UNANSWERED }.minByOrNull { it.at.toInstant() }
    val first = due ?: model.doses.filter { it.state == DoseState.UPCOMING }.minByOrNull { it.at.toInstant() }
    val answered = model.doses.count { !it.open }
    val band = when {
        model.doses.isEmpty() -> NoneBand
        first == null -> DoneBand
        due != null -> DueBand
        else -> SoonBand
    }
    val (title, detail) = when {
        model.doses.isEmpty() -> "Aucun rappel aujourd'hui" to "Ils se règlent sur la page d'un médicament"
        first == null -> "Tout est noté" to (model.next?.let { nextText(it) } ?: "Pour aujourd'hui")
        // A named reminder (« Rappel avec le nom ») shows its name; the time stays, large, so two doses never look alike.
        first.label.isNotEmpty() -> first.label to "${if (due != null) "À prendre" else "À venir"} · $answered sur ${model.doses.size}"
        else -> (if (due != null) "Prise à prendre" else "Prise à venir") to "$answered sur ${model.doses.size} ${if (answered > 1) "notées" else "notée"}"
    }
    Row(GlanceModifier.fillMaxWidth().height(BAND.dp).cornerRadius(18.dp).background(band.ground).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(GlanceModifier.defaultWeight().height(BAND.dp).clickable(open).padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                first != null -> Text(first.at.format(TIME), style = TextStyle(color = band.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                model.doses.isEmpty() -> Box(GlanceModifier.size(32.dp).cornerRadius(16.dp).background(BellGround), contentAlignment = Alignment.Center) {
                    Image(ImageProvider(R.drawable.ic_w_bell), contentDescription = null, modifier = GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(BellInk))
                }
                else -> ResultDisc(taken = true, size = 32.dp)
            }
            Spacer(GlanceModifier.width(12.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(title, style = TextStyle(color = band.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                Text(detail, style = TextStyle(color = band.detail, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            }
        }
        if (due != null) TakeButton(due)
    }
}

@Composable
private fun TakeButton(dose: WidgetDose) {
    val params = actionParametersOf(TakeDoseAction.ID to dose.id, TakeDoseAction.AT to fhirDateTime(dose.at.toOffsetDateTime()))
    Box(
        GlanceModifier.height(48.dp).cornerRadius(24.dp).background(TakeGround).clickable(actionRunCallback<TakeDoseAction>(params))
            .padding(start = 14.dp, end = 18.dp).semantics { contentDescription = "Pris, ${dose.label.ifEmpty { "prise" }} de ${dose.at.format(TIME)}" },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(R.drawable.ic_w_check), contentDescription = null, modifier = GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(TakeInk))
            Spacer(GlanceModifier.width(6.dp))
            Text("Pris", style = TextStyle(color = TakeInk, fontSize = 15.sp, fontWeight = FontWeight.Bold))
        }
    }
}

/** The five faces; once one is touched, that face and « Changer » for [fr.carnetsante.core.QuickAccess.MOOD_SHOWN]. */
@Composable
private fun MoodLine(model: MoodModel) {
    val shown = model.shown
    Row(GlanceModifier.fillMaxWidth().height(MOOD.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (shown == null) {
            (1..5).forEach { level ->
                if (level > 1) Spacer(GlanceModifier.defaultWeight())
                MoodFace(level, actionRunCallback<NoteMoodAction>(actionParametersOf(NoteMoodAction.LEVEL to level)), size = 44.dp, iconSize = 26.dp)
            }
        } else {
            MoodFace(shown.level, null, size = 40.dp, iconSize = 24.dp, selected = true)
            Spacer(GlanceModifier.width(10.dp))
            Text("${MOOD_LABELS[shown.level - 1]}, noté à ${model.shownAt}", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                maxLines = 1, modifier = GlanceModifier.defaultWeight())
            Box(GlanceModifier.height(48.dp).padding(horizontal = 10.dp).clickable(actionRunCallback<ChangeMoodAction>()), contentAlignment = Alignment.Center) {
                Text("Changer", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp))
            }
        }
    }
}

/** Mesure, Prise, Document, Chercher: labelled, each in the colour of its category; each opens the app (unlock), then the form. */
@Composable
private fun QuickLine(height: Float, labels: Boolean) {
    val context = LocalContext.current
    Row(GlanceModifier.fillMaxWidth().height(height.dp), verticalAlignment = Alignment.CenterVertically) {
        QUICK_ACCESSES.forEach { quick ->
            // « Chercher »: the shorter word of the four, so that each fits a quarter of a narrow widget.
            val label = if (quick.action == QuickAction.SEARCH) "Chercher" else quick.label
            QuickButton(actionStartActivity(quickIntent(context, quick.action)), quick.icon, label, quick.spoken, quick.tone, disc = 32.dp, glyph = 18.dp, showLabel = labels)
        }
    }
}

private fun nextText(at: ZonedDateTime): String {
    val today = ZonedDateTime.now(at.zone).toLocalDate()
    val day = when (at.toLocalDate()) { today -> "aujourd'hui"; today.plusDays(1) -> "demain"; else -> "le ${at.format(DAY)}" }
    return "Prochaine prise $day à ${at.format(TIME)}"
}
