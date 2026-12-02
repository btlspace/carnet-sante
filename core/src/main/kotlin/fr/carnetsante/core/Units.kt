package fr.carnetsante.core

/**
 * Conversions between lab concentration units that need nothing about the analyte: a mass per volume (g/L, mg/dL,
 * µg/mL…) to another mass per volume, an amount of substance per volume (mmol/L, µmol/L…) to another. Mass to substance
 * (mg/dL to mmol/L) needs the molar mass and is never done. Prefixes are case-sensitive: "G/L" is giga per litre (cells),
 * not grams.
 */
object Units {
    private val prefixes = mapOf("" to 1.0, "m" to 1e-3, "µ" to 1e-6, "μ" to 1e-6, "u" to 1e-6, "mc" to 1e-6, "n" to 1e-9, "p" to 1e-12)
    private val volumes = mapOf("L" to 1.0, "l" to 1.0, "dL" to 0.1, "dl" to 0.1, "cL" to 0.01, "mL" to 1e-3, "ml" to 1e-3)

    /** A concentration: its kind ("g" or "mol") and its factor to grams or moles per litre. */
    private data class Concentration(val base: String, val factor: Double)

    private fun parse(unit: String): Concentration? {
        val parts = unit.filterNot { it.isWhitespace() }.split("/")
        if (parts.size != 2) return null
        val volume = volumes[parts[1]] ?: return null
        val top = parts[0]
        val base = listOf("mol", "g").firstOrNull { top.endsWith(it) } ?: return null
        val prefix = prefixes[top.removeSuffix(base)] ?: return null
        return Concentration(base, prefix / volume)
    }

    /**
     * [value] in [from] written in [to]: itself when the units are written alike (spaces and the litre's case aside: "UI/l"
     * is "UI / L", while "G/L" stays apart from "g/L"), null when they do not convert or the result is not a finite number.
     */
    fun convert(value: Double, from: String, to: String): Double? {
        if (!value.isFinite()) return null
        if (written(from) == written(to)) return value
        val a = parse(from) ?: return null; val b = parse(to) ?: return null
        return if (a.base == b.base) (value * a.factor / b.factor).takeIf { it.isFinite() } else null
    }

    /** Whether two units are written alike: spaces and the litre's case aside, never "G/L" for "g/L" nor "MU/L" for "mU/L". */
    fun sameWritten(a: String, b: String): Boolean = written(a) == written(b)

    /** A unit without spaces and with a litre denominator (L, dL, cL, mL, µL) in upper case: only the litre's case is loose. */
    fun written(unit: String): String {
        val compact = unit.filterNot { it.isWhitespace() }
        val slash = compact.lastIndexOf('/')
        val per = compact.substring(slash + 1)
        return if (slash >= 0 && per.matches(Regex("[dcmµμu]?[lL]"))) compact.dropLast(1) + "L" else compact
    }
}
