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
    override val sizeMode = SizeMode.Exact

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
    val labels = LocalSize.current.height.value >= LABELS_MIN_HEIGHT
    Row(GlanceModifier.fillMaxSize().rowCard(), verticalAlignment = Alignment.CenterVertically) {
        QUICK_ACCESSES.forEach { quick ->
            QuickButton(actionStartActivity(quickIntent(context, quick.action)), quick.icon, quick.label, quick.spoken, quick.tone, disc = 40.dp, glyph = 22.dp, showLabel = labels)
        }
    }
}
