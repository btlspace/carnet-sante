package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import fr.carnetsante.R
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.quickIntent

/**
 * « Bébé » (mockup: Widgets et raccourcis, rule 27): Tétée, Biberon, Couche, on one row of the home screen (72 dp). Shows
 * nothing from the carnet, not even the baby's name; each button opens the app, which asks for the unlock, then the form,
 * on the baby whose tracking is on.
 */
class BabyWidget : GlanceAppWidget() {
    // Responsive, not Exact: on the launcher tested, Exact gave the widget its landscape height and hid the words.
    override val sizeMode = SizeMode.Responsive(ONE_ROW_SIZES)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { GlanceTheme(colors = WidgetColors) { BabyContent() } }
    }
}

class BabyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BabyWidget()
}

/** The mockup's full discs, the same in both themes, with a white glyph ([OnDisc]). */
private fun disc(color: Long) = QuickTone(fixed(Color(color)), OnDisc)

private val BUTTONS = listOf(
    Quick(QuickAction.BABY_BREAST, R.drawable.ic_w_drop, "Tétée", "Noter une tétée", disc(0xFFDF3068)),
    Quick(QuickAction.BABY_BOTTLE, R.drawable.ic_w_bottle, "Biberon", "Noter un biberon", disc(0xFF127EEE)),
    Quick(QuickAction.BABY_DIAPER, R.drawable.ic_w_diaper, "Couche", "Noter une couche", disc(0xFF048E7A)),
)

@Composable
private fun BabyContent() {
    val context = LocalContext.current
    val labels = LocalSize.current.height.value >= LABELS_MIN_HEIGHT
    Row(GlanceModifier.fillMaxSize().rowCard(), verticalAlignment = Alignment.CenterVertically) {
        BUTTONS.forEach { button ->
            QuickButton(actionStartActivity(quickIntent(context, button.action)), button.icon, button.label, button.spoken, button.tone, disc = 40.dp, glyph = 22.dp, showLabel = labels)
        }
    }
}
