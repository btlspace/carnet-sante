package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import fr.carnetsante.R
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.quickIntent
import androidx.glance.color.ColorProvider as DayNight

/**
 * « Bébé » (mockup: Widgets et raccourcis, rule 27): Tétée, Biberon, Couche. Shows nothing from the carnet, not even the
 * baby's name; each button opens the app, which asks for the unlock, then the form, on the baby whose tracking is on.
 */
class BabyWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { GlanceTheme(colors = WidgetColors) { BabyContent() } }
    }
}

class BabyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BabyWidget()
}

/** The mockup's full discs, the same in both themes, with a white glyph ([OnDisc]). */
private fun disc(color: Long) = DayNight(day = Color(color), night = Color(color))

private data class BabyButton(val action: QuickAction, val icon: Int, val label: String, val spoken: String, val color: Long)

private val BUTTONS = listOf(
    BabyButton(QuickAction.BABY_BREAST, R.drawable.ic_w_drop, "Tétée", "Noter une tétée", 0xFFDF3068),
    BabyButton(QuickAction.BABY_BOTTLE, R.drawable.ic_w_bottle, "Biberon", "Noter un biberon", 0xFF127EEE),
    BabyButton(QuickAction.BABY_DIAPER, R.drawable.ic_w_diaper, "Couche", "Noter une couche", 0xFF048E7A),
)

@Composable
private fun BabyContent() {
    val context = LocalContext.current
    Row(GlanceModifier.fillMaxSize().widgetCard().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BUTTONS.forEach { button ->
            Column(
                GlanceModifier.defaultWeight().clickable(actionStartActivity(quickIntent(context, button.action))).padding(vertical = 4.dp)
                    .semantics { contentDescription = button.spoken },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(GlanceModifier.size(48.dp).cornerRadius(24.dp).background(disc(button.color)), contentAlignment = Alignment.Center) {
                    Image(ImageProvider(button.icon), contentDescription = null, modifier = GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(OnDisc))
                }
                Spacer(GlanceModifier.height(6.dp))
                Text(button.label, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
            }
        }
    }
}
