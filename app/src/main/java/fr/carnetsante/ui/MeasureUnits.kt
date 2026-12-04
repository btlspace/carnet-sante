package fr.carnetsante.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How a blood glucose is written; the carnet stores mg/dL. */
enum class GlucoseUnit(val label: String, val perMgDl: Double, val decimals: Int, val example: String) {
    G_L("g/L", 0.01, 2, "0,98"), MG_DL("mg/dL", 1.0, 0, "98"), MMOL_L("mmol/L", 1 / 18.016, 1, "5,4")
}
/** How a blood pressure is written; the carnet stores mmHg. « 12,4 / 7,8 », as it is said in France, is in cmHg. */
enum class PressureUnit(val label: String, val perMmHg: Double, val decimals: Int, val example: String) {
    MMHG("mmHg", 1.0, 0, "125 et 80"), CMHG("cmHg", 0.1, 1, "12,5 et 8")
}

/**
 * The units measures are typed and shown in (mockup « Réglages », « Unités »): by default those of the phone's country,
 * then what the person chose in Réglages. Nothing stored changes: values stay in mg/dL and mmHg in the carnet, in the
 * exports and towards Health Connect; only what is read and typed is converted.
 */
object MeasureUnits {
    // The stored units until [fr.carnetsante.UnitSettings] reads the country and the choice: tests and previews see plain values.
    var glucose by mutableStateOf(GlucoseUnit.MG_DL)
    var pressure by mutableStateOf(PressureUnit.MMHG)

    private val gramsPerLitre = setOf("FR", "MC", "DZ", "MA", "TN")
    private val milligramsPerDecilitre = setOf(
        "US", "DE", "AT", "BE", "ES", "IT", "PT", "GR", "PL", "TR", "JP", "KR", "IN", "BR", "MX", "AR", "CL", "CO", "PE", "VE", "IL", "EG", "SA", "AE", "TH", "PH", "ID", "TW",
    )
    /** The unit a country's laboratories and meters use for glucose; mmol/L, the international unit, when unknown. */
    fun defaultGlucose(country: String): GlucoseUnit = when (country.uppercase()) {
        in gramsPerLitre -> GlucoseUnit.G_L
        in milligramsPerDecilitre -> GlucoseUnit.MG_DL
        else -> GlucoseUnit.MMOL_L
    }
    /** Blood pressure is measured in mmHg everywhere; cmHg stays a choice. */
    fun defaultPressure(@Suppress("UNUSED_PARAMETER") country: String): PressureUnit = PressureUnit.MMHG

    private fun factor(type: String?): Double? = when (type) { "BloodGlucose" -> glucose.perMgDl; "BloodPressure" -> pressure.perMmHg; else -> null }
    /** True for the types whose unit is chosen. */
    fun converts(type: String?): Boolean = factor(type) != null
    /** The unit [type] is shown in; [fallback] for the types that have one unit only. */
    fun unit(type: String?, fallback: String = ""): String = when (type) { "BloodGlucose" -> glucose.label; "BloodPressure" -> pressure.label; else -> fallback }
    /** Decimals of a shown value; null for the types that are not converted. */
    fun decimals(type: String?): Int? = when (type) { "BloodGlucose" -> glucose.decimals; "BloodPressure" -> pressure.decimals; else -> null }
    /** A stored value (mg/dL, mmHg) in the unit shown. */
    fun shown(type: String?, stored: Double): Double = stored * (factor(type) ?: 1.0)
    /** A value typed in the unit shown, as it is stored. */
    fun stored(type: String?, shown: Double): Double = shown / (factor(type) ?: 1.0)
}
