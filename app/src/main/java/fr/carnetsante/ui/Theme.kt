package fr.carnetsante.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.Category

// Every surface token is set explicitly: the Material defaults are lavender and clash with the green brand.
private val Light = lightColorScheme(
    primary = Color(0xFF146D61), onPrimary = Color.White, primaryContainer = Color(0xFFB8EFE0), onPrimaryContainer = Color(0xFF00201B),
    secondary = Color(0xFF4A635D), onSecondary = Color.White, secondaryContainer = Color(0xFFCCE8E0), onSecondaryContainer = Color(0xFF06201B),
    tertiary = Color(0xFF436278), onTertiary = Color.White, tertiaryContainer = Color(0xFFC8E6FF), onTertiaryContainer = Color(0xFF001E2F),
    error = Color(0xFFBA1A1A), onError = Color.White, errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6FAF7), onBackground = Color(0xFF171D1B), surface = Color(0xFFF6FAF7), onSurface = Color(0xFF171D1B),
    surfaceVariant = Color(0xFFDAE5E0), onSurfaceVariant = Color(0xFF3F4946), outline = Color(0xFF6F7976), outlineVariant = Color(0xFFBEC9C4),
    surfaceDim = Color(0xFFD6DBD8), surfaceBright = Color(0xFFF6FAF7), surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F5F1), surfaceContainer = Color(0xFFEAEFEC), surfaceContainerHigh = Color(0xFFE4E9E6),
    surfaceContainerHighest = Color(0xFFDFE4E0), inverseSurface = Color(0xFF2C3230), inverseOnSurface = Color(0xFFEDF2EF),
    inversePrimary = Color(0xFF8CD5C0), surfaceTint = Color(0xFF146D61), scrim = Color.Black,
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8CD5C0), onPrimary = Color(0xFF00382F), primaryContainer = Color(0xFF005045), onPrimaryContainer = Color(0xFFA8F2DC),
    secondary = Color(0xFFB1CCC4), onSecondary = Color(0xFF1C3530), secondaryContainer = Color(0xFF334B46), onSecondaryContainer = Color(0xFFCCE8E0),
    tertiary = Color(0xFFABCAE4), onTertiary = Color(0xFF113348), tertiaryContainer = Color(0xFF2B4A5F), onTertiaryContainer = Color(0xFFC8E6FF),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1513), onBackground = Color(0xFFDEE4E0), surface = Color(0xFF0F1513), onSurface = Color(0xFFDEE4E0),
    surfaceVariant = Color(0xFF3F4946), onSurfaceVariant = Color(0xFFBEC9C4), outline = Color(0xFF89938F), outlineVariant = Color(0xFF3F4946),
    surfaceDim = Color(0xFF0F1513), surfaceBright = Color(0xFF353B39), surfaceContainerLowest = Color(0xFF0A0F0E),
    surfaceContainerLow = Color(0xFF171D1B), surfaceContainer = Color(0xFF1B211F), surfaceContainerHigh = Color(0xFF252B29),
    surfaceContainerHighest = Color(0xFF303634), inverseSurface = Color(0xFFDEE4E0), inverseOnSurface = Color(0xFF2C3230),
    inversePrimary = Color(0xFF146D61), surfaceTint = Color(0xFF8CD5C0), scrim = Color.Black,
)
private val CarnetShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp),
)

@Composable fun CarnetTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, shapes = CarnetShapes, content = content)
}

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
    Category.MEASURE, Category.ACTIVITY -> Hue.TEAL
    Category.LAB, Category.EXAM -> Hue.BLUE
    Category.TREATMENT, Category.PRESCRIPTION -> Hue.VIOLET
    Category.ALLERGY -> Hue.RED
    Category.VACCINE -> Hue.GREEN
    Category.CONDITION, Category.CONSULTATION -> Hue.AMBER
    Category.DOCUMENT, Category.OTHER -> Hue.GREY
}

@Composable @ReadOnlyComposable fun Category.tone(): Tone = if (isSystemInDarkTheme()) hue().dark else hue().light

val Category.icon: ImageVector get() = when (this) {
    Category.MEASURE -> Icons.Outlined.MonitorHeart
    Category.LAB -> Icons.Outlined.Science
    Category.TREATMENT -> Icons.Outlined.Medication
    Category.PRESCRIPTION -> Icons.Outlined.Receipt
    Category.ALLERGY -> Icons.Outlined.WarningAmber
    Category.VACCINE -> Icons.Outlined.Vaccines
    Category.CONDITION -> Icons.Outlined.History
    Category.CONSULTATION -> Icons.Outlined.MedicalServices
    Category.EXAM -> Icons.Outlined.Biotech
    Category.DOCUMENT -> Icons.Outlined.Description
    Category.ACTIVITY -> Icons.AutoMirrored.Outlined.DirectionsRun
    Category.OTHER -> Icons.Outlined.Category
}

/** Singular wording for the "add" sheet, where the category labels (plural) read oddly. */
val Category.addLabel: String get() = when (this) {
    Category.MEASURE -> "Mesure"
    Category.LAB -> "Résultat de biologie"
    Category.TREATMENT -> "Traitement"
    Category.PRESCRIPTION -> "Ordonnance"
    Category.ALLERGY -> "Allergie"
    Category.VACCINE -> "Vaccin"
    Category.CONDITION -> "Antécédent"
    Category.CONSULTATION -> "Consultation"
    Category.EXAM -> "Examen"
    Category.DOCUMENT -> "Document"
    Category.ACTIVITY -> "Activité ou sommeil"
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
