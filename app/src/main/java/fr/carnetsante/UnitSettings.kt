package fr.carnetsante

import android.content.Context
import fr.carnetsante.ui.GlucoseUnit
import fr.carnetsante.ui.MeasureUnits
import fr.carnetsante.ui.PressureUnit

/**
 * The units chosen in the settings for blood glucose and blood pressure. Until a choice is made, the units of the phone's
 * country (its region setting) apply. Not secret: a unit says nothing of the person.
 */
class UnitSettings(context: Context) {
    private val prefs = context.getSharedPreferences("carnet_settings", Context.MODE_PRIVATE)

    init {
        val country = context.resources.configuration.locales[0]?.country.orEmpty()
        MeasureUnits.glucose = GlucoseUnit.entries.find { it.name == prefs.getString(KEY_GLUCOSE, null) } ?: MeasureUnits.defaultGlucose(country)
        MeasureUnits.pressure = PressureUnit.entries.find { it.name == prefs.getString(KEY_PRESSURE, null) } ?: MeasureUnits.defaultPressure(country)
    }

    fun set(unit: GlucoseUnit) { prefs.edit().putString(KEY_GLUCOSE, unit.name).apply(); MeasureUnits.glucose = unit }
    fun set(unit: PressureUnit) { prefs.edit().putString(KEY_PRESSURE, unit.name).apply(); MeasureUnits.pressure = unit }

    private companion object {
        const val KEY_GLUCOSE = "unit_glucose"
        const val KEY_PRESSURE = "unit_pressure"
    }
}
