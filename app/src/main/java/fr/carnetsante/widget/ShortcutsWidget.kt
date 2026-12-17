package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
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
 * « Accès rapide » (mockup: Widgets et raccourcis, rule 27): Mesure, Prise, Document, Rechercher, on one row of the home
 * screen (72 dp), each disc in the colour of its category on the « Ajouter » sheet. Shows nothing from the carnet; each
 * button opens the app, which asks for the unlock, then the form.
 */
class ShortcutsWidget : GlanceAppWidget() {
    // Responsive, not Exact: on the launcher tested, Exact gave the widget its landscape height and hid the words.
    override val sizeMode = SizeMode.Responsive(ONE_ROW_SIZES)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { GlanceTheme(colors = WidgetColors) { ShortcutsContent() } }
    }
}

class ShortcutsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ShortcutsWidget()
}

/** The four accesses of the « Ajouter » sheet: action, glyph, word on the widget, spoken name, colours. */
internal class Quick(val action: QuickAction, val icon: Int, val label: String, val spoken: String, val tone: QuickTone)

internal val QUICK_ACCESSES = listOf(
    Quick(QuickAction.MEASURE, R.drawable.ic_w_measure, "Mesure", "Ajouter une mesure", MeasureTone),
    Quick(QuickAction.INTAKE, R.drawable.ic_w_pill, "Prise", "Noter une prise", IntakeTone),
    Quick(QuickAction.DOCUMENT, R.drawable.ic_w_document, "Document", "Ajouter un document", DocumentTone),
    Quick(QuickAction.SEARCH, R.drawable.ic_w_search, "Rechercher", "Rechercher", SearchTone),
)

@Composable
private fun ShortcutsContent() {
    val context = LocalContext.current
    val size = LocalSize.current
    val labels = size.height.value >= LABELS_MIN_HEIGHT
    // « Rechercher » needs about 64 dp at 12 sp: on a narrow widget, « Chercher », as on the tout-en-un.
    val short = size.width.value < 300f // the narrow buckets of ONE_ROW_SIZES
    Row(GlanceModifier.fillMaxSize().rowCard(), verticalAlignment = Alignment.CenterVertically) {
        QUICK_ACCESSES.forEach { quick ->
            val label = if (short && quick.action == QuickAction.SEARCH) "Chercher" else quick.label
            QuickButton(actionStartActivity(quickIntent(context, quick.action)), quick.icon, label, quick.spoken, quick.tone, disc = 40.dp, glyph = 22.dp, showLabel = labels)
        }
    }
}
