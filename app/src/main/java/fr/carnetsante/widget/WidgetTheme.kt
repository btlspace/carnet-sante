package fr.carnetsante.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.padding
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.carnetsante.ui.CarnetDark
import fr.carnetsante.ui.CarnetLight
import androidx.glance.color.ColorProvider as DayNight

/** The app's colours (Theme.kt), light and dark, following the phone's theme (rule 24 of the mockup). */
internal val WidgetColors = ColorProviders(light = CarnetLight, dark = CarnetDark)

/** The widget's card: white, in dark the surface container of Theme.kt (Dark); 24 dp corners. */
private val CardBackground: ColorProvider = DayNight(day = Color.White, night = Color(0xFF1B211F))
internal fun GlanceModifier.widgetCard(): GlanceModifier =
    background(CardBackground).cornerRadius(24.dp).padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)

/** Mood faces 1 to 5, the Accueil's tones (Theme.kt): container, then content. */
internal fun moodTone(level: Int): Pair<ColorProvider, ColorProvider> = when (level) {
    1 -> DayNight(Color(0xFFFDECEA), Color(0xFF4A1512)) to DayNight(Color(0xFF8C1D18), Color(0xFFFFB4AB))
    2 -> DayNight(Color(0xFFFEF3EC), Color(0xFF4A2410)) to DayNight(Color(0xFFB3400E), Color(0xFFFFB68F))
    4 -> DayNight(Color(0xFFEEF6E4), Color(0xFF1F3510)) to DayNight(Color(0xFF2E5212), Color(0xFFB5D99A))
    5 -> DayNight(Color(0xFFE6F7F2), Color(0xFF0A3A32)) to DayNight(Color(0xFF0B5147), Color(0xFF8FD9C8))
    else -> DayNight(Color(0xFFFCF1DF), Color(0xFF3F2E00)) to DayNight(Color(0xFF6B4500), Color(0xFFF2C14E))
}

@Composable internal fun titleStyle() = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
@Composable internal fun bodyStyle() = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
@Composable internal fun detailStyle() = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp)
@Composable internal fun actionStyle() = TextStyle(color = GlanceTheme.colors.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
