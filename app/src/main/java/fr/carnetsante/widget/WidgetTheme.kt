package fr.carnetsante.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.material3.ColorProviders
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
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
internal val CardBackground: ColorProvider = DayNight(day = Color.White, night = Color(0xFF1B211F))
internal fun GlanceModifier.widgetCard(): GlanceModifier =
    background(CardBackground).cornerRadius(24.dp).padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)

/**
 * The card of a one-row widget (Humeur, Accès rapide, Bébé; rule 27): 72 dp of content drawn on one row of the home screen,
 * so no vertical padding, 12 dp on the sides.
 */
internal fun GlanceModifier.rowCard(): GlanceModifier = background(CardBackground).cornerRadius(24.dp).padding(horizontal = 12.dp)

/**
 * The sizes a one-row widget is drawn at (SizeMode.Responsive): short (words hidden) or not, narrow (shorter words) or
 * not. Glance picks the largest that fits the widget, and LocalSize is that size.
 */
internal val ONE_ROW_SIZES: Set<DpSize> = setOf(40f, 68f).flatMap { h -> listOf(220f, 300f, 340f, 360f).map { w -> DpSize(w.dp, h.dp) } }.toSet()

/** Under this height, a one-row widget drops the words under its discs and keeps the discs (rule 27). */
internal const val LABELS_MIN_HEIGHT = 68f

/** A colour that is the same in both themes. */
internal fun fixed(color: Color): ColorProvider = DayNight(day = color, night = color)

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
 * A mood face: the tinted disc with its face, or once chosen the vivid disc with a white face inside the green ring of
 * « done » (#2E9226), 2 dp away in the card's colour (mockup: Widgets et raccourcis). [size] is the disc's; the chosen one is 40 dp, its ring 48.
 */
@Composable internal fun MoodFace(level: Int, onClick: Action?, size: Dp, iconSize: Dp, selected: Boolean = false) {
    val (container, content, vivid) = moodTone(level)
    if (selected) {
        Box(GlanceModifier.size(48.dp).cornerRadius(24.dp).background(fixed(DoneGreen)).padding(2.dp).semantics { contentDescription = MOOD_LABELS[level - 1] },
            contentAlignment = Alignment.Center) {
            Box(GlanceModifier.size(44.dp).cornerRadius(22.dp).background(CardBackground).padding(2.dp), contentAlignment = Alignment.Center) {
                Box(GlanceModifier.size(40.dp).cornerRadius(20.dp).background(vivid), contentAlignment = Alignment.Center) {
                    Image(ImageProvider(MOOD_FACES[level - 1]), contentDescription = null, modifier = GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(OnDisc))
                }
            }
        }
        return
    }
    var modifier = GlanceModifier.size(size).cornerRadius(size / 2).background(container).semantics { contentDescription = MOOD_LABELS[level - 1] }
    if (onClick != null) modifier = modifier.clickable(onClick)
    Box(modifier, contentAlignment = Alignment.Center) {
        Image(ImageProvider(MOOD_FACES[level - 1]), contentDescription = null, modifier = GlanceModifier.size(iconSize), colorFilter = ColorFilter.tint(content))
    }
}

internal val MOOD_LABELS = listOf("Très mal", "Mal", "Moyen", "Bien", "Très bien")
internal val MOOD_FACES = listOf(R.drawable.ic_w_mood1, R.drawable.ic_w_mood2, R.drawable.ic_w_mood3, R.drawable.ic_w_mood4, R.drawable.ic_w_mood5)

/** A quick access: its full disc and the glyph on it, in the colours of its category on the « Ajouter » sheet (rule 43). */
internal class QuickTone(val disc: ColorProvider, val glyph: ColorProvider)

internal val MeasureTone = QuickTone(fixed(Color(0xFFDF3068)), OnDisc)
internal val IntakeTone = QuickTone(fixed(Color(0xFF0B6B58)), OnDisc)
internal val DocumentTone = QuickTone(fixed(Color(0xFF697873)), OnDisc)
internal val SearchTone = QuickTone(DayNight(day = Color(0xFFB9ECDD), night = Color(0xFF2B4C44)), DayNight(day = Color(0xFF0A4A3D), night = Color(0xFFB4E6D7)))

/**
 * One quick access, the width of its share of the row: a disc of [disc] with its glyph, and its word under it in 12 sp
 * unless [showLabel] is false (a row too short). The whole column, the row's height, is the touch target.
 */
@Composable internal fun RowScope.QuickButton(action: Action, icon: Int, label: String, spoken: String, tone: QuickTone, disc: Dp, glyph: Dp, showLabel: Boolean) {
    Column(
        GlanceModifier.defaultWeight().fillMaxHeight().clickable(action).semantics { contentDescription = spoken },
        horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(GlanceModifier.size(disc).cornerRadius(disc / 2).background(tone.disc), contentAlignment = Alignment.Center) {
            Image(ImageProvider(icon), contentDescription = null, modifier = GlanceModifier.size(glyph), colorFilter = ColorFilter.tint(tone.glyph))
        }
        if (showLabel) {
            Spacer(GlanceModifier.height(3.dp))
            Text(label, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
        }
    }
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
