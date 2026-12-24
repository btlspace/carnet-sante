package fr.carnetsante.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import fr.carnetsante.core.Category

// Every surface token is set explicitly: the Material defaults are lavender and clash with the green brand.
// Light scheme of the design system (rule 43): a grey-green ground deep enough for the white cards to stand out,
// pine green for actions and one rust accent ("error" slots) reserved for what needs attention: out-of-range
// results and severe allergies.
internal val CarnetLight = lightColorScheme(
    primary = Color(0xFF0B6B58), onPrimary = Color.White, primaryContainer = Color(0xFFB9ECDD), onPrimaryContainer = Color(0xFF0A4A3D),
    secondary = Color(0xFF55635E), onSecondary = Color.White, secondaryContainer = Color(0xFFB9ECDD), onSecondaryContainer = Color(0xFF0A4A3D),
    tertiary = Color(0xFF436278), onTertiary = Color.White, tertiaryContainer = Color(0xFFC9E0FE), onTertiaryContainer = Color(0xFF004B96),
    error = Color(0xFFB3400E), onError = Color.White, errorContainer = Color(0xFFFFDCCD), onErrorContainer = Color(0xFF8F320A),
    background = Color(0xFFECF1EE), onBackground = Color(0xFF14211D), surface = Color(0xFFECF1EE), onSurface = Color(0xFF14211D),
    surfaceVariant = Color(0xFFE1EAE6), onSurfaceVariant = Color(0xFF55635E), outline = Color(0xFF7C8984), outlineVariant = Color(0xFFDCE4E0),
    surfaceDim = Color(0xFFD9E0DC), surfaceBright = Color(0xFFECF1EE), surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFE1EAE6),
    surfaceContainerHighest = Color(0xFFD9E3DE), inverseSurface = Color(0xFF29322F), inverseOnSurface = Color(0xFFEDF2EF),
    inversePrimary = Color(0xFF8CD5C0), surfaceTint = Color(0xFF0B6B58), scrim = Color.Black,
)
internal val CarnetDark = darkColorScheme(
    primary = Color(0xFF8CD5C0), onPrimary = Color(0xFF00382F), primaryContainer = Color(0xFF005045), onPrimaryContainer = Color(0xFFA8F2DC),
    secondary = Color(0xFFB1CCC4), onSecondary = Color(0xFF1C3530), secondaryContainer = Color(0xFF334B46), onSecondaryContainer = Color(0xFFCCE8E0),
    tertiary = Color(0xFFABCAE4), onTertiary = Color(0xFF113348), tertiaryContainer = Color(0xFF2B4A5F), onTertiaryContainer = Color(0xFFC8E6FF),
    error = Color(0xFFFFB59A), onError = Color(0xFF5A1D00), errorContainer = Color(0xFF6E2A0C), onErrorContainer = Color(0xFFFFDBCF),
    background = Color(0xFF0F1513), onBackground = Color(0xFFDEE4E0), surface = Color(0xFF0F1513), onSurface = Color(0xFFDEE4E0),
    surfaceVariant = Color(0xFF3F4946), onSurfaceVariant = Color(0xFFBEC9C4), outline = Color(0xFF89938F), outlineVariant = Color(0xFF3F4946),
    surfaceDim = Color(0xFF0F1513), surfaceBright = Color(0xFF353B39), surfaceContainerLowest = Color(0xFF0A0F0E),
    surfaceContainerLow = Color(0xFF171D1B), surfaceContainer = Color(0xFF1B211F), surfaceContainerHigh = Color(0xFF252B29),
    surfaceContainerHighest = Color(0xFF303634), inverseSurface = Color(0xFFDEE4E0), inverseOnSurface = Color(0xFF2C3230),
    inversePrimary = Color(0xFF146D61), surfaceTint = Color(0xFF8CD5C0), scrim = Color.Black,
)
private val CarnetShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(28.dp),
)

// Tabular figures ("tnum") keep columns of values aligned.
private fun type(size: Int, line: Int, weight: FontWeight, spacing: Double = 0.0) =
    TextStyle(fontFamily = CarnetFont, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp, fontFeatureSettings = "tnum")
private val CarnetType = Typography(
    displayLarge = type(52, 60, FontWeight.Bold, -0.8), displayMedium = type(44, 52, FontWeight.Bold, -0.8), displaySmall = type(36, 44, FontWeight.Bold, -0.4),
    headlineLarge = type(32, 40, FontWeight.Bold, -0.3), headlineMedium = type(28, 36, FontWeight.Bold, -0.2), headlineSmall = type(24, 32, FontWeight.Bold),
    titleLarge = type(20, 26, FontWeight.Bold), titleMedium = type(16, 22, FontWeight.SemiBold), titleSmall = type(14, 20, FontWeight.SemiBold),
    bodyLarge = type(16, 24, FontWeight.Normal), bodyMedium = type(14, 20, FontWeight.Normal), bodySmall = type(13, 18, FontWeight.Normal),
    labelLarge = type(14, 20, FontWeight.SemiBold), labelMedium = type(13, 18, FontWeight.SemiBold), labelSmall = type(12, 16, FontWeight.Medium),
)

/** The theme chosen in the settings: the phone's (default), always light or always dark. */
enum class ThemeMode(val label: String) { SYSTEM("Système"), LIGHT("Clair"), DARK("Sombre") }

/** Whether the dark palette is shown: the chosen [ThemeMode], or the phone's when it is [ThemeMode.SYSTEM]. */
val LocalDarkTheme = staticCompositionLocalOf { false }

/** True while the green band of a tab sits under the status bar (rule 43): its icons are then light in both themes. Set by the shell alone. */
internal val bandUnderStatusBar = mutableStateOf(false)

/** [mode] wins over the phone's setting; the status and navigation bar icons follow the palette shown, and the status bar's the band of a tab. */
@Composable fun CarnetTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val view = LocalView.current
    val band = bandUnderStatusBar.value
    if (!view.isInEditMode) SideEffect {
        // The navigation bar too: with three buttons, the phone's veil behind them is light or dark after this flag, not after the phone's theme.
        (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).apply { isAppearanceLightStatusBars = !dark && !band; isAppearanceLightNavigationBars = !dark } }
    }
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(colorScheme = if (dark) CarnetDark else CarnetLight, shapes = CarnetShapes, typography = CarnetType, content = content)
    }
}

/**
 * Rule 44: a result never looks like the action that leads to it, nor like another result. Done (a dose taken, a step
 * of a follow-up) is a full green disc with a check; not done (a dose skipped) a full grey disc with a cross; an alert
 * a full rust disc. White glyphs, the same values in both themes (4:1, 4.6:1 and 4.2:1 with white).
 */
val DoneGreen = Color(0xFF2E9226)
val SkippedGrey = Color(0xFF697873)
val AlertRust = Color(0xFFD45003)

/** Ground of a detail band in the tone of its category (rule 43): the full tint in the light theme, half of it over the ground in the dark one. */
@Composable @ReadOnlyComposable fun Tone.bandGround(): Color = if (LocalDarkTheme.current) container.copy(alpha = 0.5f).compositeOver(MaterialTheme.colorScheme.background) else container

/** Colours of an alert badge: the rust tint and text of the theme, a full rust disc under a white glyph. */
@Composable @ReadOnlyComposable fun alertTone(): Tone = MaterialTheme.colorScheme.let { Tone(it.errorContainer, it.onErrorContainer, AlertRust, Color.White, it.error) }

/** Ground of the band that carries the bar and the title of the three tabs (rule 43): pine green, deeper in the dark theme. Text on it is white, secondary text [tabBandMuted]. */
@Composable @ReadOnlyComposable fun tabBandColor(): Color = if (LocalDarkTheme.current) Color(0xFF0B4F42) else Color(0xFF0B6B58)
@Composable @ReadOnlyComposable fun tabBandMuted(): Color = if (LocalDarkTheme.current) Color(0xFFA8E6D5) else Color(0xFFBFE9DD)

/** Ground of a card that shows something running (a feed being timed, rule 43): a pale green framed in the green of actions, so it never reads as a second band under the tab's. */
@Composable @ReadOnlyComposable fun activeCardColor(): Color = if (LocalDarkTheme.current) MaterialTheme.colorScheme.primaryContainer else Color(0xFFD3F2E8)

/** True inside the band of a tab: text is white there, and secondary text takes [tabBandMuted] (see [mutedInk]). */
val LocalOnBand = compositionLocalOf { false }

/** The ink of secondary text: the theme's, or the band's inside the band of a tab. */
@Composable @ReadOnlyComposable fun mutedInk(): Color = if (LocalOnBand.current) tabBandMuted() else MaterialTheme.colorScheme.onSurfaceVariant

/** Colour of the "within the lab's range" zone on range bars and charts (3:1 against its track in both themes). */
@Composable @ReadOnlyComposable fun rangeBandColor(): Color = if (LocalDarkTheme.current) Color(0xFF5FB8A2) else Color(0xFF2E8B76)

/**
 * Colours of a category (rule 43), three tones. [container] and [content] are the tinted pair of tags, dates and
 * detail bands: text in [content] on [container] reaches 6:1. [vivid] is the ground of a badge, under a glyph in
 * [onVivid] (3.4:1 at least, never running text), the same in both themes. [line] is the stroke of a curve, 3:1 at
 * least against the card. A pair built without the last three shows its badge inverted, at the pair's own contrast.
 */
data class Tone(val container: Color, val content: Color, val vivid: Color = content, val onVivid: Color = container, val line: Color = vivid)

private enum class Hue(vivid: Long, tint: Long, deep: Long, darkTint: Long, darkText: Long, darkLine: Long) {
    TEAL(0xFF048E7A, 0xFFACEEDE, 0xFF045A4D, 0xFF1E4A42, 0xFFA8F2DC, 0xFF2FC4A8),
    BLUE(0xFF127EEE, 0xFFC9E0FE, 0xFF004B96, 0xFF1F3A55, 0xFFC8E2FF, 0xFF5AA5FF),
    VIOLET(0xFF8663E6, 0xFFDED8FF, 0xFF52339B, 0xFF3A3156, 0xFFE2D8FF, 0xFFA78BFF),
    RED(0xFFDF3068, 0xFFFED0D7, 0xFF91003B, 0xFF5C2420, 0xFFFFDAD5, 0xFFF0567F),
    GREEN(0xFF2E9226, 0xFFBBEDC1, 0xFF035E23, 0xFF2F4421, 0xFFCDEBB2, 0xFF4CB944),
    AMBER(0xFFC57702, 0xFFFED6A9, 0xFF6F4100, 0xFF4F3A12, 0xFFFFDDA6, 0xFFF0A63A),
    GREY(0xFF697873, 0xFFDCE3E0, 0xFF3F4946, 0xFF2F3533, 0xFFDAE5E0, 0xFF9AA8A3);

    val light = Tone(Color(tint), Color(deep), Color(vivid), Color.White, Color(vivid))
    val dark = Tone(Color(darkTint), Color(darkText), Color(vivid), Color.White, Color(darkLine))
}

private fun Category.hue(): Hue = when (this) {
    // Rule 40: meals wear the teal of measures, diapers the blue of lab results.
    Category.MEASURE, Category.ACTIVITY, Category.FEEDING -> Hue.TEAL
    Category.LAB, Category.EXAM, Category.DIAPER -> Hue.BLUE
    Category.TREATMENT, Category.PRESCRIPTION, Category.SLEEP -> Hue.VIOLET
    Category.ALLERGY -> Hue.RED
    Category.VACCINE -> Hue.GREEN
    Category.CONDITION, Category.FAMILY, Category.CONSULTATION, Category.MOOD -> Hue.AMBER
    // Not used for intakes: see [tone].
    Category.DOCUMENT, Category.OTHER, Category.INTAKE -> Hue.GREY
}

/** The tints of the choice tiles' discs (rules 40 and 41): the category hues by name, never a new colour. Rose is the red of allergies, green that of vaccines. */
enum class Tint { TEAL, BLUE, VIOLET, ROSE, GREEN, AMBER, GREY }

/** The tile tint of a category: its own hue, so a tile and its pastille never differ. */
fun Category.tint(): Tint = when (hue()) {
    Hue.TEAL -> Tint.TEAL
    Hue.BLUE -> Tint.BLUE
    Hue.VIOLET -> Tint.VIOLET
    Hue.RED -> Tint.ROSE
    Hue.GREEN -> Tint.GREEN
    Hue.AMBER -> Tint.AMBER
    Hue.GREY -> Tint.GREY
}

@Composable @ReadOnlyComposable fun Tint.tone(): Tone {
    val hue = when (this) { Tint.TEAL -> Hue.TEAL; Tint.BLUE -> Hue.BLUE; Tint.VIOLET -> Hue.VIOLET; Tint.ROSE -> Hue.RED; Tint.GREEN -> Hue.GREEN; Tint.AMBER -> Hue.AMBER; Tint.GREY -> Hue.GREY }
    return if (LocalDarkTheme.current) hue.dark else hue.light
}

/** Colours of a category. Intakes wear the pine green of actions (neutral container, primary text, full green badge): never the violet of sleep. */
@Composable @ReadOnlyComposable fun Category.tone(): Tone = when {
    this == Category.INTAKE -> MaterialTheme.colorScheme.let { Tone(it.surfaceContainerHigh, it.primary, if (LocalDarkTheme.current) Color(0xFF12806A) else it.primary, Color.White, it.primary) }
    LocalDarkTheme.current -> hue().dark
    else -> hue().light
}

/**
 * Colours of the sleep stages, in the order deep, light, REM, awake, other: violets from the densest (deep) to the
 * lightest (light), the tertiary blue for REM, amber for awake and the outline grey for time without stage detail.
 * Each one reaches 3:1 against the card in both themes; the stages bar also names them, never colour alone.
 */
@Composable @ReadOnlyComposable fun sleepStageColors(): List<Color> {
    val scheme = MaterialTheme.colorScheme
    return if (LocalDarkTheme.current) listOf(lerp(Hue.VIOLET.dark.container, Hue.VIOLET.dark.content, 0.4f), Hue.VIOLET.dark.content, scheme.tertiary, Hue.AMBER.dark.content, scheme.outline)
    else listOf(Hue.VIOLET.light.content, lerp(Hue.VIOLET.light.content, Hue.VIOLET.light.container, 0.45f), scheme.tertiary, lerp(Hue.AMBER.light.content, Hue.AMBER.light.container, 0.3f), scheme.outline)
}

/**
 * Colours of the sleep agenda on the Sommeil screen: time in bed and sleep in the violet of sleep, sleepiness in amber
 * with its outline, the sleep measured by the phone in the neutral outline (mockup « Suivi › Sommeil »).
 */
@Composable @ReadOnlyComposable fun agendaPalette(): fr.carnetsante.AgendaPalette {
    val scheme = MaterialTheme.colorScheme
    val violet = if (LocalDarkTheme.current) Hue.VIOLET.dark else Hue.VIOLET.light
    val amber = if (LocalDarkTheme.current) Hue.AMBER.dark else Hue.AMBER.light
    return fr.carnetsante.AgendaPalette(scheme.onSurface.toArgb(), scheme.onSurfaceVariant.toArgb(), scheme.outlineVariant.toArgb(), violet.container.toArgb(), violet.content.toArgb(),
        amber.content.toArgb(), amber.container.toArgb(), scheme.outline.toArgb())
}

val Category.icon: ImageVector get() = when (this) {
    Category.MEASURE -> Icons.Outlined.MonitorHeart
    Category.LAB -> Icons.Outlined.Science
    Category.TREATMENT -> Icons.Outlined.Medication
    Category.PRESCRIPTION -> Icons.Outlined.Receipt
    Category.ALLERGY -> Icons.Outlined.WarningAmber
    Category.VACCINE -> Icons.Outlined.Vaccines
    Category.CONDITION -> Icons.Outlined.History
    Category.FAMILY -> Icons.Outlined.FamilyRestroom
    Category.CONSULTATION -> Icons.Outlined.MedicalServices
    Category.EXAM -> Icons.Outlined.Biotech
    Category.DOCUMENT -> Icons.Outlined.Description
    Category.ACTIVITY -> Icons.AutoMirrored.Outlined.DirectionsRun
    Category.MOOD -> Icons.Outlined.Mood
    Category.SLEEP -> Icons.Outlined.Bedtime
    Category.INTAKE -> Icons.Outlined.Medication
    Category.FEEDING -> Icons.Outlined.WaterDrop
    Category.DIAPER -> Icons.Outlined.BabyChangingStation
    Category.OTHER -> Icons.Outlined.Category
}

/** Singular wording for the "add" sheet, where the category labels (plural) read oddly. */
val Category.addLabel: String get() = when (this) {
    Category.MEASURE -> "Mesure"
    Category.LAB -> "Bilan biologique"
    Category.TREATMENT -> "Traitement"
    Category.PRESCRIPTION -> "Ordonnance"
    Category.ALLERGY -> "Allergie"
    Category.VACCINE -> "Vaccin"
    Category.CONDITION -> "Antécédent"
    Category.FAMILY -> "Antécédent familial"
    Category.CONSULTATION -> "Consultation"
    Category.EXAM -> "Examen"
    Category.DOCUMENT -> "Document"
    Category.ACTIVITY -> "Activité ou sommeil"
    Category.MOOD -> "Humeur"
    Category.SLEEP -> "Note de sommeil"
    Category.INTAKE -> "Prise de médicament"
    Category.FEEDING -> "Repas"
    Category.DIAPER -> "Couche"
    Category.OTHER -> "Autre"
}

/** Icon and colour of a measure type, shared by the measures and profile screens. */
fun measureIcon(type: String): ImageVector = when (type) {
    "BloodPressure" -> Icons.Outlined.Bloodtype
    "HeartRate" -> Icons.Outlined.MonitorHeart
    "BloodGlucose" -> Icons.Outlined.WaterDrop
    "OxygenSaturation" -> Icons.Outlined.Air
    "BodyTemperature" -> Icons.Outlined.Thermostat
    "Weight" -> Icons.Outlined.MonitorWeight
    "Height" -> Icons.Outlined.Height
    "HeadCircumference" -> Icons.Outlined.ChildCare
    "Steps" -> Icons.AutoMirrored.Outlined.DirectionsWalk
    "SleepSession" -> Icons.Outlined.Bedtime
    "ExerciseSession" -> Icons.Outlined.FitnessCenter
    else -> Icons.Outlined.Straighten
}

@Composable @ReadOnlyComposable fun measureTone(type: String): Tone = when (type) {
    "BloodPressure", "HeartRate" -> Category.ALLERGY.tone()
    "BloodGlucose", "OxygenSaturation" -> Category.LAB.tone()
    "BodyTemperature" -> Category.CONSULTATION.tone()
    "SleepSession" -> Category.TREATMENT.tone()
    "Steps", "ExerciseSession" -> Category.VACCINE.tone()
    else -> Category.MEASURE.tone()
}

/**
 * Colours of a mood face, from red (1) to teal (5): a tinted ground with the face in the deep tone. A chosen face is
 * filled with [Tone.vivid] and drawn in white, in both themes. Neutral amber for an unknown level.
 */
@Composable @ReadOnlyComposable fun moodTone(level: Int): Tone {
    val dark = LocalDarkTheme.current
    fun tone(tint: Long, deep: Long, darkTint: Long, darkText: Long, vivid: Long) =
        if (dark) Tone(Color(darkTint), Color(darkText), Color(vivid), Color.White, Color(darkText)) else Tone(Color(tint), Color(deep), Color(vivid), Color.White, Color(vivid))
    return when (level) {
        1 -> tone(0xFFFFD9D6, 0xFFA3151B, 0xFF5A1A1C, 0xFFFF8A8C, 0xFFDE3B40)
        2 -> tone(0xFFFFDCCD, 0xFF8F320A, 0xFF5A2A10, 0xFFFF9A5C, 0xFFD45003)
        4 -> tone(0xFFBBEDC1, 0xFF035E23, 0xFF163F14, 0xFF7FD676, 0xFF2E9226)
        5 -> tone(0xFFACEEDE, 0xFF045A4D, 0xFF0A4239, 0xFF5FD6BE, 0xFF048E7A)
        else -> tone(0xFFFED6A9, 0xFF6F4100, 0xFF4D3605, 0xFFF2B13E, 0xFFC57702)
    }
}

/** Icon colour on a chosen mood face: white on the vivid tone, in both themes. */
@Composable @ReadOnlyComposable fun moodChosenIcon(level: Int): Color = moodTone(level).onVivid

/** Face of a mood level, from 1 (very sad) to 5 (joyful); neutral for an unknown level. */
fun moodIcon(level: Int): ImageVector = when (level) {
    1 -> Icons.Outlined.SentimentVeryDissatisfied
    2 -> Icons.Outlined.SentimentDissatisfied
    4 -> Icons.Outlined.SentimentSatisfied
    5 -> Icons.Outlined.SentimentVerySatisfied
    else -> Icons.Outlined.SentimentNeutral
}
