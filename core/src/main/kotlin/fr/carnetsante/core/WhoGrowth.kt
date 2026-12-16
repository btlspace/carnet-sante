package fr.carnetsante.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/** What a growth curve follows (rule 40): weight, length (lying down, before 2 years) or head circumference. */
enum class GrowthMeasure { WEIGHT, LENGTH, HEAD }

/** Where a value stands among the babies of the same age and sex, said in words, never as a centile. */
enum class GrowthZone { USUAL, WIDE_LOW, WIDE_HIGH, BELOW, ABOVE }

/**
 * The WHO child growth standards (2006), from birth to 24 months: the L, M and S parameters of each age (Box-Cox power,
 * median, coefficient of variation), as WHO publishes them, by week from birth to 13 weeks (the weekly tables), then by
 * month. Between two published ages the parameters are interpolated. The monthly tables come from pygrowup (BSD licence,
 * UNICEF); the weekly ones are the days 0, 7… 91 of WHO's own daily tables (R package anthro, data-raw/growthstandards),
 * and the monthly ones match those daily tables too (checked when the weekly tables were added).
 * The usual zone holds 7 babies out of 10 (z between -1.04 and 1.04, 15th to 85th centile), the wide one 94 out of 100
 * (z between -1.88 and 1.88, 3rd to 97th centile).
 */
object WhoGrowth {
    const val MAX_MONTHS = 24.0
    const val USUAL_Z = 1.036
    const val WIDE_Z = 1.881
    private const val DAYS_PER_MONTH = 30.4375
    /** The weekly tables go from week 0 to week 13. */
    private const val LAST_WEEK = 13

    /** Age in months, fractional, from the number of days since birth. */
    fun months(days: Long): Double = days / DAYS_PER_MONTH

    /** The L, M, S of [measure] at [months] for a girl or a boy, null outside birth to 24 months. */
    fun lms(measure: GrowthMeasure, female: Boolean, months: Double): Triple<Double, Double, Double>? {
        if (months < 0 || months > MAX_MONTHS) return null
        val days = months * DAYS_PER_MONTH
        val weeks = weeks(measure, female)
        val monthly = table(measure, female)
        // The published ages in days: each week up to 13 weeks (day 91), then each month from the third (day 91.3).
        fun age(i: Int): Double = if (i <= LAST_WEEK) i * 7.0 else (i - LAST_WEEK + 2) * DAYS_PER_MONTH
        fun at(i: Int, k: Int): Double = if (i <= LAST_WEEK) weeks[i * 3 + k] else monthly[(i - LAST_WEEK + 2) * 3 + k]
        val last = LAST_WEEK + 22
        var low = 0
        while (low < last - 1 && age(low + 1) <= days) low++
        val high = (low + 1).coerceAtMost(last)
        val f = if (high == low) 0.0 else ((days - age(low)) / (age(high) - age(low))).coerceIn(0.0, 1.0)
        fun mix(k: Int) = at(low, k) + (at(high, k) - at(low, k)) * f
        return Triple(mix(0), mix(1), mix(2))
    }

    /** The value at [z] (0: the median), in kg or cm. */
    fun value(measure: GrowthMeasure, female: Boolean, months: Double, z: Double): Double? {
        val (l, m, s) = lms(measure, female, months) ?: return null
        return if (abs(l) < 1e-9) m * exp(s * z) else m * (1 + l * s * z).pow(1 / l)
    }

    /** The z-score of [value] (kg or cm) at [months]; null outside the tables or for a value that is not positive. */
    fun z(measure: GrowthMeasure, female: Boolean, months: Double, value: Double): Double? {
        if (value <= 0) return null
        val (l, m, s) = lms(measure, female, months) ?: return null
        return if (abs(l) < 1e-9) ln(value / m) / s else ((value / m).pow(l) - 1) / (l * s)
    }

    fun zone(z: Double): GrowthZone = when {
        z < -WIDE_Z -> GrowthZone.BELOW
        z < -USUAL_Z -> GrowthZone.WIDE_LOW
        z <= USUAL_Z -> GrowthZone.USUAL
        z <= WIDE_Z -> GrowthZone.WIDE_HIGH
        else -> GrowthZone.ABOVE
    }

    /** The sentence under the curve: where [name] stands, in words (rule 40). */
    fun sentence(name: String, zone: GrowthZone): String = when (zone) {
        GrowthZone.USUAL -> "$name grandit dans la zone habituelle pour son âge."
        GrowthZone.WIDE_LOW -> "$name est dans la zone large, un peu sous la zone habituelle pour son âge."
        GrowthZone.WIDE_HIGH -> "$name est dans la zone large, un peu au-dessus de la zone habituelle pour son âge."
        GrowthZone.BELOW -> "$name est sous les repères pour son âge. Parlez-en à son médecin."
        GrowthZone.ABOVE -> "$name est au-dessus des repères pour son âge. Parlez-en à son médecin."
    }

    private fun table(measure: GrowthMeasure, female: Boolean): DoubleArray = when (measure) {
        GrowthMeasure.WEIGHT -> if (female) weightGirls else weightBoys
        GrowthMeasure.LENGTH -> if (female) lengthGirls else lengthBoys
        GrowthMeasure.HEAD -> if (female) headGirls else headBoys
    }

    private fun weeks(measure: GrowthMeasure, female: Boolean): DoubleArray = when (measure) {
        GrowthMeasure.WEIGHT -> if (female) weightGirlsWeeks else weightBoysWeeks
        GrowthMeasure.LENGTH -> if (female) lengthGirlsWeeks else lengthBoysWeeks
        GrowthMeasure.HEAD -> if (female) headGirlsWeeks else headBoysWeeks
    }

    // L, M, S for weeks 0 to 13 (WHO weekly tables, days 0 to 91).
    private val weightGirlsWeeks = doubleArrayOf(
            0.3809, 3.2322, 0.14171,
            0.2671, 3.3388, 0.146,
            0.2304, 3.5693, 0.14339,
            0.2024, 3.8352, 0.1406,
            0.1789, 4.0987, 0.13805,
            0.1582, 4.3476, 0.13583,
            0.1395, 4.5793, 0.13392,
            0.1224, 4.795, 0.13228,
            0.1065, 4.9959, 0.13087,
            0.0918, 5.1842, 0.12966,
            0.0779, 5.3618, 0.12861,
            0.0648, 5.5295, 0.1277,
            0.0525, 5.6883, 0.12691,
            0.0407, 5.8393, 0.12622,
        )
    private val weightBoysWeeks = doubleArrayOf(
            0.3487, 3.3464, 0.14602,
            0.2776, 3.4879, 0.14483,
            0.2581, 3.7529, 0.14142,
            0.2442, 4.0603, 0.13807,
            0.2331, 4.3671, 0.13497,
            0.2237, 4.659, 0.13215,
            0.2155, 4.9303, 0.1296,
            0.2081, 5.1817, 0.12729,
            0.2014, 5.4149, 0.1252,
            0.1952, 5.6319, 0.1233,
            0.1894, 5.8346, 0.12157,
            0.184, 6.0242, 0.12001,
            0.1789, 6.2019, 0.1186,
            0.174, 6.369, 0.11732,
        )
    private val lengthGirlsWeeks = doubleArrayOf(
            1.0, 49.1477, 0.0379,
            1.0, 50.3298, 0.03742,
            1.0, 51.512, 0.03694,
            1.0, 52.4695, 0.03669,
            1.0, 53.3809, 0.03647,
            1.0, 54.2454, 0.03627,
            1.0, 55.0642, 0.03609,
            1.0, 55.8406, 0.03593,
            1.0, 56.5767, 0.03578,
            1.0, 57.2761, 0.03564,
            1.0, 57.9436, 0.03552,
            1.0, 58.5816, 0.0354,
            1.0, 59.1922, 0.0353,
            1.0, 59.7773, 0.0352,
        )
    private val lengthBoysWeeks = doubleArrayOf(
            1.0, 49.8842, 0.03795,
            1.0, 51.1152, 0.03723,
            1.0, 52.3461, 0.03652,
            1.0, 53.3905, 0.03609,
            1.0, 54.3881, 0.0357,
            1.0, 55.3374, 0.03534,
            1.0, 56.2357, 0.03501,
            1.0, 57.0851, 0.0347,
            1.0, 57.8889, 0.03442,
            1.0, 58.6536, 0.03416,
            1.0, 59.3872, 0.03392,
            1.0, 60.0894, 0.03369,
            1.0, 60.7605, 0.03348,
            1.0, 61.4013, 0.03329,
        )
    private val headGirlsWeeks = doubleArrayOf(
            1.0, 33.8787, 0.03496,
            1.0, 34.5529, 0.03374,
            1.0, 35.2272, 0.03251,
            1.0, 35.843, 0.03231,
            1.0, 36.3761, 0.03215,
            1.0, 36.8472, 0.03202,
            1.0, 37.2711, 0.03191,
            1.0, 37.6584, 0.03182,
            1.0, 38.0167, 0.03173,
            1.0, 38.3516, 0.03166,
            1.0, 38.6673, 0.03158,
            1.0, 38.9661, 0.03152,
            1.0, 39.2501, 0.03146,
            1.0, 39.521, 0.0314,
        )
    private val headBoysWeeks = doubleArrayOf(
            1.0, 34.4618, 0.03686,
            1.0, 35.1634, 0.03472,
            1.0, 35.8649, 0.03258,
            1.0, 36.5216, 0.03197,
            1.0, 37.0926, 0.03148,
            1.0, 37.601, 0.03107,
            1.0, 38.0609, 0.03072,
            1.0, 38.4824, 0.03041,
            1.0, 38.8724, 0.03014,
            1.0, 39.2368, 0.0299,
            1.0, 39.5797, 0.02969,
            1.0, 39.9033, 0.0295,
            1.0, 40.2096, 0.02933,
            1.0, 40.5008, 0.02918,
        )

    // L, M, S for months 0 to 24.
    private val weightGirls = doubleArrayOf(
            0.3809, 3.2322, 0.14171,
            0.1714, 4.1873, 0.13724,
            0.0962, 5.1282, 0.13,
            0.0402, 5.8458, 0.12619,
            -0.005, 6.4237, 0.12402,
            -0.043, 6.8985, 0.12274,
            -0.0756, 7.297, 0.12204,
            -0.1039, 7.6422, 0.12178,
            -0.1288, 7.9487, 0.12181,
            -0.1507, 8.2254, 0.12199,
            -0.17, 8.48, 0.12223,
            -0.1872, 8.7192, 0.12247,
            -0.2024, 8.9481, 0.12268,
            -0.2158, 9.1699, 0.12283,
            -0.2278, 9.387, 0.12294,
            -0.2384, 9.6008, 0.12299,
            -0.2478, 9.8124, 0.12303,
            -0.2562, 10.0226, 0.12306,
            -0.2637, 10.2315, 0.12309,
            -0.2703, 10.4393, 0.12315,
            -0.2762, 10.6464, 0.12323,
            -0.2815, 10.8534, 0.12335,
            -0.2862, 11.0608, 0.1235,
            -0.2903, 11.2688, 0.12369,
            -0.2941, 11.4775, 0.1239,
        )
    private val weightBoys = doubleArrayOf(
            0.3487, 3.3464, 0.14602,
            0.2297, 4.4709, 0.13395,
            0.197, 5.5675, 0.12385,
            0.1738, 6.3762, 0.11727,
            0.1553, 7.0023, 0.11316,
            0.1395, 7.5105, 0.1108,
            0.1257, 7.934, 0.10958,
            0.1134, 8.297, 0.10902,
            0.1021, 8.6151, 0.10882,
            0.0917, 8.9014, 0.10881,
            0.082, 9.1649, 0.10891,
            0.073, 9.4122, 0.10906,
            0.0644, 9.6479, 0.10925,
            0.0563, 9.8749, 0.10949,
            0.0487, 10.0953, 0.10976,
            0.0413, 10.3108, 0.11007,
            0.0343, 10.5228, 0.11041,
            0.0275, 10.7319, 0.11079,
            0.0211, 10.9385, 0.11119,
            0.0148, 11.143, 0.11164,
            0.0087, 11.3462, 0.11211,
            0.0029, 11.5486, 0.11261,
            -0.0028, 11.7504, 0.11314,
            -0.0083, 11.9514, 0.11369,
            -0.0137, 12.1515, 0.11426,
        )
    private val lengthGirls = doubleArrayOf(
            1.0, 49.1477, 0.0379,
            1.0, 53.6872, 0.0364,
            1.0, 57.0673, 0.03568,
            1.0, 59.8029, 0.0352,
            1.0, 62.0899, 0.03486,
            1.0, 64.0301, 0.03463,
            1.0, 65.7311, 0.03448,
            1.0, 67.2873, 0.03441,
            1.0, 68.7498, 0.0344,
            1.0, 70.1435, 0.03444,
            1.0, 71.4818, 0.03452,
            1.0, 72.771, 0.03464,
            1.0, 74.015, 0.03479,
            1.0, 75.2176, 0.03496,
            1.0, 76.3817, 0.03514,
            1.0, 77.5099, 0.03534,
            1.0, 78.6055, 0.03555,
            1.0, 79.671, 0.03576,
            1.0, 80.7079, 0.03598,
            1.0, 81.7182, 0.0362,
            1.0, 82.7036, 0.03643,
            1.0, 83.6654, 0.03666,
            1.0, 84.604, 0.03688,
            1.0, 85.5202, 0.03711,
            1.0, 86.4153, 0.03734,
        )
    private val lengthBoys = doubleArrayOf(
            1.0, 49.8842, 0.03795,
            1.0, 54.7244, 0.03557,
            1.0, 58.4249, 0.03424,
            1.0, 61.4292, 0.03328,
            1.0, 63.886, 0.03257,
            1.0, 65.9026, 0.03204,
            1.0, 67.6236, 0.03165,
            1.0, 69.1645, 0.03139,
            1.0, 70.5994, 0.03124,
            1.0, 71.9687, 0.03117,
            1.0, 73.2812, 0.03118,
            1.0, 74.5388, 0.03125,
            1.0, 75.7488, 0.03137,
            1.0, 76.9186, 0.03154,
            1.0, 78.0497, 0.03174,
            1.0, 79.1458, 0.03197,
            1.0, 80.2113, 0.03222,
            1.0, 81.2487, 0.0325,
            1.0, 82.2587, 0.03279,
            1.0, 83.2418, 0.0331,
            1.0, 84.1996, 0.03342,
            1.0, 85.1348, 0.03376,
            1.0, 86.0477, 0.0341,
            1.0, 86.941, 0.03445,
            1.0, 87.8161, 0.03479,
        )
    private val headGirls = doubleArrayOf(
            1.0, 33.8787, 0.03496,
            1.0, 36.5463, 0.0321,
            1.0, 38.2521, 0.03168,
            1.0, 39.5328, 0.0314,
            1.0, 40.5817, 0.03119,
            1.0, 41.459, 0.03102,
            1.0, 42.1995, 0.03087,
            1.0, 42.829, 0.03075,
            1.0, 43.3671, 0.03063,
            1.0, 43.83, 0.03053,
            1.0, 44.2319, 0.03044,
            1.0, 44.5844, 0.03035,
            1.0, 44.8965, 0.03027,
            1.0, 45.1752, 0.03019,
            1.0, 45.4265, 0.03012,
            1.0, 45.6551, 0.03006,
            1.0, 45.865, 0.02999,
            1.0, 46.0598, 0.02993,
            1.0, 46.2424, 0.02987,
            1.0, 46.4152, 0.02982,
            1.0, 46.5801, 0.02977,
            1.0, 46.7384, 0.02972,
            1.0, 46.8913, 0.02967,
            1.0, 47.0391, 0.02962,
            1.0, 47.1822, 0.02957,
        )
    private val headBoys = doubleArrayOf(
            1.0, 34.4618, 0.03686,
            1.0, 37.2759, 0.03133,
            1.0, 39.1285, 0.02997,
            1.0, 40.5135, 0.02918,
            1.0, 41.6317, 0.02868,
            1.0, 42.5576, 0.02837,
            1.0, 43.3306, 0.02817,
            1.0, 43.9803, 0.02804,
            1.0, 44.53, 0.02796,
            1.0, 44.9998, 0.02792,
            1.0, 45.4051, 0.0279,
            1.0, 45.7573, 0.02789,
            1.0, 46.0661, 0.02789,
            1.0, 46.3395, 0.02789,
            1.0, 46.5844, 0.02791,
            1.0, 46.806, 0.02792,
            1.0, 47.0088, 0.02795,
            1.0, 47.1962, 0.02797,
            1.0, 47.3711, 0.028,
            1.0, 47.5357, 0.02803,
            1.0, 47.6919, 0.02806,
            1.0, 47.8408, 0.0281,
            1.0, 47.9833, 0.02813,
            1.0, 48.1201, 0.02817,
            1.0, 48.2515, 0.02821,
        )
}
