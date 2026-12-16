package fr.carnetsante.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.carnetsante.R
import fr.carnetsante.ui.CarnetDark
import fr.carnetsante.ui.CarnetLight
import fr.carnetsante.ui.DoneGreen
import fr.carnetsante.ui.SkippedGrey
import androidx.glance.color.ColorProvider as DayNight

/** The app's colours (Theme.kt), light and dark, following the phone's theme (rule 24 of the mockup). */
internal val WidgetColors = ColorProviders(light = CarnetLight, dark = CarnetDark)

/** The widget's card: white, in dark the surface container of Theme.kt (Dark); 24 dp corners. */
private val CardBackground: ColorProvider = DayNight(day = Color.White, night = Color(0xFF1B211F))
internal fun GlanceModifier.widgetCard(): GlanceModifier =
    background(CardBackground).cornerRadius(24.dp).padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)

/** A colour that is the same in both themes. */
private fun fixed(color: Color): ColorProvider = DayNight(day = color, night = color)

/** White glyph of a full disc (rules 43 and 44), in both themes. */
internal val OnDisc: ColorProvider = fixed(Color.White)

/**
 * Mood faces 1 to 5, the Accueil's tones (Theme.kt, moodTone): the tinted ground, the face on it, then the vivid ground of
 * the chosen face, drawn in [OnDisc].
 */
internal fun moodTone(level: Int): Triple<ColorProvider, ColorProvider, ColorProvider> = when (level) {
    1 -> Triple(DayNight(Color(0xFFFFD9D6), Color(0xFF5A1A1C)), DayNight(Color(0xFFA3151B), Color(0xFFFF8A8C)), fixed(Color(0xFFDE3B40)))
    2 -> Triple(DayNight(Color(0xFFFFDCCD), Color(0xFF5A2A10)), DayNight(Color(0xFF8F320A), Color(0xFFFF9A5C)), fixed(Color(0xFFD45003)))
    4 -> Triple(DayNight(Color(0xFFBBEDC1), Color(0xFF163F14)), DayNight(Color(0xFF035E23), Color(0xFF7FD676)), fixed(Color(0xFF2E9226)))
    5 -> Triple(DayNight(Color(0xFFACEEDE), Color(0xFF0A4239)), DayNight(Color(0xFF045A4D), Color(0xFF5FD6BE)), fixed(Color(0xFF048E7A)))
    else -> Triple(DayNight(Color(0xFFFED6A9), Color(0xFF4D3605)), DayNight(Color(0xFF6F4100), Color(0xFFF2B13E)), fixed(Color(0xFFC57702)))
}

/**
 * The result of a dose (rule 44), which never looks like the « Pris » button that leads to it: a full green disc with a
 * check when it is taken, a full grey disc with a cross when it is not. Its word is written beside it by the caller.
 */
@Composable internal fun ResultDisc(taken: Boolean, size: Dp = 22.dp) {
    Box(GlanceModifier.size(size).cornerRadius(size / 2).background(fixed(if (taken) DoneGreen else SkippedGrey)), contentAlignment = Alignment.Center) {
        Image(ImageProvider(if (taken) R.drawable.ic_w_check else R.drawable.ic_w_close), contentDescription = null, modifier = GlanceModifier.size(size * 0.64f),
            colorFilter = ColorFilter.tint(OnDisc))
    }
}

/** The word of a result beside its [ResultDisc]: in ink, never in the green of actions. */
@Composable internal fun resultStyle() = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)

@Composable internal fun titleStyle() = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
@Composable internal fun bodyStyle() = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
@Composable internal fun detailStyle() = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp)
@Composable internal fun actionStyle() = TextStyle(color = GlanceTheme.colors.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
