package fr.carnetsante.widget

import android.content.Context
import androidx.compose.runtime.Composable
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import fr.carnetsante.R
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.quickIntent

/**
 * « Accès rapide » (mockup: Widgets et raccourcis, rule 27): Mesure, Prise, Document, Rechercher. Shows nothing from the
 * carnet; each button opens the app, which asks for the unlock, then the form.
 */
class ShortcutsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { GlanceTheme(colors = WidgetColors) { ShortcutsContent() } }
    }
}

class ShortcutsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ShortcutsWidget()
}

private val BUTTONS = listOf(
    Triple(QuickAction.MEASURE, R.drawable.ic_w_measure, "Mesure"),
    Triple(QuickAction.INTAKE, R.drawable.ic_w_pill, "Prise"),
    Triple(QuickAction.DOCUMENT, R.drawable.ic_w_document, "Document"),
    Triple(QuickAction.SEARCH, R.drawable.ic_w_search, "Rechercher"),
)

@Composable
private fun ShortcutsContent() {
    val context = LocalContext.current
    Row(GlanceModifier.fillMaxSize().widgetCard().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BUTTONS.forEach { (action, icon, label) ->
            Column(
                GlanceModifier.defaultWeight().clickable(actionStartActivity(quickIntent(context, action))).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(GlanceModifier.size(48.dp).cornerRadius(24.dp).background(GlanceTheme.colors.primaryContainer), contentAlignment = Alignment.Center) {
                    Image(ImageProvider(icon), contentDescription = null, modifier = GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer))
                }
                Spacer(GlanceModifier.height(6.dp))
                Text(label, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
            }
        }
    }
}
