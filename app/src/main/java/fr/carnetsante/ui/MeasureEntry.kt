package fr.carnetsante.ui

import fr.carnetsante.core.Clinical
import fr.carnetsante.core.measures

/**
 * What a measure typed by hand must look like before it is saved: plausible bounds, said in the message, and the French way
 * of saying a blood pressure (« 12,5 / 8 », centimetres of mercury) turned into mmHg. Pure functions, tested on the JVM.
 * Imported measures (Health Connect, FHIR) are not checked here: they are kept as their source wrote them.
 */
object MeasureEntry {
    /** The lowest value accepted by hand for each type, in the unit it is stored in; the highest is the type's `max`. */
    private val lowest = mapOf("BloodPressure" to 40.0, "HeartRate" to 20.0, "BloodGlucose" to 10.0, "OxygenSaturation" to 50.0, "BodyTemperature" to 25.0,
        // A newborn, even premature, or a small animal: « 1,75 » typed in metres for a height is not taken for 1,75 cm.
        "Height" to 20.0, "HeadCircumference" to 15.0, "Weight" to 0.01)
    /** An animal's height may be a few centimetres (a cat at the withers is 25, a hamster 5). */
    private const val ANIMAL_HEIGHT = 2.0
    private const val LOWEST_DIASTOLIC = 20.0
    /** Below this, a blood pressure was typed in cmHg. */
    private const val CMHG_BELOW = 31.0

    private fun number(text: String): Double? = text.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun plain(value: Double): String = java.math.BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    /**
     * The values as they are saved, from the unit chosen in Réglages: a glucose in g/L or mmol/L becomes mg/dL, a blood
     * pressure in cmHg becomes mmHg. A blood pressure typed the French way (« 12,5 » and « 8 ») while mmHg is chosen is
     * read as cmHg too: no pressure is that low in mmHg.
     */
    fun normalized(type: String, value: String, second: String): Pair<String, String> {
        if (type == "BloodGlucose") return (number(value)?.let { plain(MeasureUnits.stored(type, it)) } ?: value) to second
        if (type != "BloodPressure") return value to second
        val s = number(value); val d = number(second)
        if (s == null || d == null || s <= 0 || d <= 0) return value to second
        if (MeasureUnits.pressure == PressureUnit.CMHG || (s < CMHG_BELOW && d < CMHG_BELOW)) return plain(s * 10) to plain(d * 10)
        return value to second
    }

    /** A stored value as it is typed again in the form: in the unit chosen, with a comma. Other types and unreadable texts are kept. */
    fun typed(type: String, stored: String): String {
        if (!MeasureUnits.converts(type)) return stored
        val v = number(stored) ?: return stored
        return HealthData.number(MeasureUnits.shown(type, v), maxOf(MeasureUnits.decimals(type) ?: 0, 1))
    }

    /** The lightest weight accepted for an adult person; children and animals have a floor of 10 g only. */
    const val ADULT_WEIGHT = 20.0

    /** A few minutes of slack: a measure taken now and saved a minute later, on a phone whose clock runs a little behind. */
    private const val AHEAD_MINUTES = 5L

    /** What is wrong with the time of a measure taken by hand: one later than now is refused (rule 48: said under the time). */
    fun checkWhen(at: java.time.LocalDateTime, now: java.time.LocalDateTime): String? =
        if (at.isAfter(now.plusMinutes(AHEAD_MINUTES))) "Cette heure n'est pas encore passée : indiquez l'heure de la mesure." else null

    /** What is wrong with the values typed, in words that say the limits; null when they can be saved. */
    fun check(type: String, value: String, second: String, adult: Boolean = false, animal: Boolean = false): String? {
        val m = measures.firstOrNull { it.type == type } ?: return null
        if (value.isBlank()) return if (type == "BloodPressure") "Indiquez les deux valeurs de la tension." else "Indiquez une valeur."
        val (a, b) = normalized(type, value, second)
        val v = number(a) ?: return "Valeur numérique attendue (par exemple ${example(type)})."
        val low = if (type == "Height" && animal) ANIMAL_HEIGHT else lowest[type]
        if (type == "BloodPressure") {
            val d = number(b) ?: return if (b.isBlank()) "Il manque le second chiffre, par exemple 80." else "Le second chiffre doit être un nombre, par exemple 80."
            if (v < low!! || v > m.max || d < LOWEST_DIASTOLIC || d > m.max) return "Tension attendue en ${MeasureUnits.pressure.label}, par exemple ${MeasureUnits.pressure.example}."
            if (d >= v) return "La systolique (le premier chiffre) doit être plus grande que la diastolique."
            return null
        }
        if (type in setOf("SleepSession", "ExerciseSession")) return if (v <= 0 || v > m.max) "Indiquez une durée entre 1 minute et 24 heures." else null
        if (type == "Weight" && adult && v < ADULT_WEIGHT) return "Poids d'un adulte : au moins ${HealthData.number(ADULT_WEIGHT)} kg. Vérifiez la valeur saisie."
        if (low != null && (v < low || v > m.max)) return "${m.label} : valeur attendue entre ${HealthData.number(MeasureUnits.shown(type, low))} et ${HealthData.number(MeasureUnits.shown(type, m.max))} ${MeasureUnits.unit(type, m.unit)}."
        return null
    }

    /**
     * Which of the two blood pressure fields an error of [check] concerns (rule 48: the error sits under its field and
     * that field is outlined): the first one when it is empty or not a number, else the second one when it is, else both.
     */
    fun wrongFields(type: String, value: String, second: String): Pair<Boolean, Boolean> {
        if (type != "BloodPressure") return true to false
        val (a, b) = normalized(type, value, second)
        return when {
            number(a) == null -> true to false
            number(b) == null -> false to true
            else -> true to true
        }
    }

    /** A hint under the value field of the types whose unit is often mistaken. */
    fun hint(type: String): String? = when (type) {
        "BloodGlucose" -> "En ${MeasureUnits.glucose.label}, par exemple ${MeasureUnits.glucose.example}. L'unité se choisit dans les Réglages."
        "BloodPressure" -> "En ${MeasureUnits.pressure.label}, par exemple ${MeasureUnits.pressure.example}."
        else -> null
    }

    private fun example(type: String) = when (type) { "BloodPressure" -> "125"; "BodyTemperature" -> "37,2"; "BloodGlucose" -> MeasureUnits.glucose.example; "OxygenSaturation" -> "98"; "HeartRate" -> "64"; else -> "12" }

    /** Minutes of « [hours] h [minutes] » as the stored text; "" when both are empty. */
    fun minutes(hours: String, minutes: String): String {
        val h = hours.filter(Char::isDigit).take(2); val m = minutes.filter(Char::isDigit).take(3)
        if (h.isEmpty() && m.isEmpty()) return ""
        return ((h.toIntOrNull() ?: 0) * 60 + (m.toIntOrNull() ?: 0)).toString()
    }
}
