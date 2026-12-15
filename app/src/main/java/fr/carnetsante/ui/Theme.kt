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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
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
// Light scheme of the design system: a calm grey-green ground, white cards, pine green for actions and one rust
// accent ("error" slots) reserved for what needs attention: out-of-range results and severe allergies.
internal val CarnetLight = lightColorScheme(
    primary = Color(0xFF0B6B58), onPrimary = Color.White, primaryContainer = Color(0xFFD6EEE7), onPrimaryContainer = Color(0xFF0A4A3D),
    secondary = Color(0xFF55635E), onSecondary = Color.White, secondaryContainer = Color(0xFFD6EEE7), onSecondaryContainer = Color(0xFF0A4A3D),
    tertiary = Color(0xFF436278), onTertiary = Color.White, tertiaryContainer = Color(0xFFD6E7FA), onTertiaryContainer = Color(0xFF1D4A73),
    error = Color(0xFFB3400E), onError = Color.White, errorContainer = Color(0xFFFCEBE1), onErrorContainer = Color(0xFF8F320A),
    background = Color(0xFFF4F7F5), onBackground = Color(0xFF14211D), surface = Color(0xFFF4F7F5), onSurface = Color(0xFF14211D),
    surfaceVariant = Color(0xFFEAF1EE), onSurfaceVariant = Color(0xFF55635E), outline = Color(0xFF7C8984), outlineVariant = Color(0xFFDCE4E0),
    surfaceDim = Color(0xFFD9E0DC), surfaceBright = Color(0xFFF4F7F5), surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEAF1EE),
    surfaceContainerHighest = Color(0xFFE3EAE7), inverseSurface = Color(0xFF29322F), inverseOnSurface = Color(0xFFEDF2EF),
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

/** [mode] wins over the phone's setting; the status and navigation bar icons follow the palette shown. */
@Composable fun CarnetTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        // The navigation bar too: with three buttons, the phone's veil behind them is light or dark after this flag, not after the phone's theme.
        (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    }
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(colorScheme = if (dark) CarnetDark else CarnetLight, shapes = CarnetShapes, typography = CarnetType, content = content)
    }
}

/** Colour of the "within the lab's range" zone on range bars and charts (3:1 against its track in both themes). */
@Composable @ReadOnlyComposable fun rangeBandColor(): Color = if (LocalDarkTheme.current) Color(0xFF5FB8A2) else Color(0xFF2E8B76)

/** A colour pair for category badges, readable in both themes (contrast ≥ 4.5:1 for the icon on its container). */
data class Tone(val container: Color, val content: Color)

private enum class Hue(val light: Tone, val dark: Tone) {
    TEAL(Tone(Color(0xFFCDEFE6), Color(0xFF0B5147)), Tone(Color(0xFF1E4A42), Color(0xFFA8F2DC))),
    BLUE(Tone(Color(0xFFD6E7FA), Color(0xFF1D4A73)), Tone(Color(0xFF1F3A55), Color(0xFFC8E2FF))),
    VIOLET(Tone(Color(0xFFE6DEF8), Color(0xFF4A3B7A)), Tone(Color(0xFF3A3156), Color(0xFFE2D8FF))),
    RED(Tone(Color(0xFFFBDAD6), Color(0xFF8C1D18)), Tone(Color(0xFF5C2420), Color(0xFFFFDAD5))),
    GREEN(Tone(Color(0xFFDCEDC8), Color(0xFF2E5212)), Tone(Color(0xFF2F4421), Color(0xFFCDEBB2))),
    AMBER(Tone(Color(0xFFF8E3BF), Color(0xFF6B4500)), Tone(Color(0xFF4F3A12), Color(0xFFFFDDA6))),
    GREY(Tone(Color(0xFFE2E6E4), Color(0xFF3F4946)), Tone(Color(0xFF2F3533), Color(0xFFDAE5E0))),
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

@Composable @ReadOnlyComposable fun Tint.tone(): Tone {
    val hue = when (this) { Tint.TEAL -> Hue.TEAL; Tint.BLUE -> Hue.BLUE; Tint.VIOLET -> Hue.VIOLET; Tint.ROSE -> Hue.RED; Tint.GREEN -> Hue.GREEN; Tint.AMBER -> Hue.AMBER; Tint.GREY -> Hue.GREY }
    return if (LocalDarkTheme.current) hue.dark else hue.light
}

/** Badge colours of a category. Intakes wear those of the treatment row of « L'essentiel » (neutral container, primary icon): never the violet of sleep. */
@Composable @ReadOnlyComposable fun Category.tone(): Tone = when {
    this == Category.INTAKE -> MaterialTheme.colorScheme.let { Tone(it.surfaceContainerHigh, it.primary) }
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
 * Colour of a mood face, from red (1) to teal (5): a pale ground with the icon in the hue. A chosen face is filled
 * with [Tone.content] and draws its icon in [moodChosenIcon]. Neutral amber for an unknown level.
 */
@Composable @ReadOnlyComposable fun moodTone(level: Int): Tone {
    val dark = LocalDarkTheme.current
    return when (level) {
        1 -> if (dark) Tone(Color(0xFF4A1512), Color(0xFFFFB4AB)) else Tone(Color(0xFFFDECEA), Color(0xFF8C1D18))
        2 -> if (dark) Tone(Color(0xFF4A2410), Color(0xFFFFB68F)) else Tone(Color(0xFFFEF3EC), Color(0xFFB3400E))
        4 -> if (dark) Tone(Color(0xFF1F3510), Color(0xFFB5D99A)) else Tone(Color(0xFFEEF6E4), Color(0xFF2E5212))
        5 -> if (dark) Tone(Color(0xFF0A3A32), Color(0xFF8FD9C8)) else Tone(Color(0xFFE6F7F2), Color(0xFF0B5147))
        else -> if (dark) Tone(Color(0xFF3F2E00), Color(0xFFF2C14E)) else Tone(Color(0xFFFCF1DF), Color(0xFF6B4500))
    }
}

/** Icon colour on a chosen mood face: white on the full hue, the dark ground on the light hue of the dark theme. */
@Composable @ReadOnlyComposable fun moodChosenIcon(level: Int): Color = if (LocalDarkTheme.current) moodTone(level).container else Color.White

/** Face of a mood level, from 1 (very sad) to 5 (joyful); neutral for an unknown level. */
fun moodIcon(level: Int): ImageVector = when (level) {
    1 -> Icons.Outlined.SentimentVeryDissatisfied
    2 -> Icons.Outlined.SentimentDissatisfied
    4 -> Icons.Outlined.SentimentSatisfied
    5 -> Icons.Outlined.SentimentVerySatisfied
    else -> Icons.Outlined.SentimentNeutral
}
