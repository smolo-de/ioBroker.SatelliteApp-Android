package com.example.ava.display

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Text formatting as the firmware does it with `printf` (C locale, newlib): the same digits, the same rounding
 * (exact binary value of the float, ties to even), the same "-0".
 */
internal object Format {
    /** The placeholder of a value that is not there yet (U+2013, as tiles.cpp). */
    const val NONE = "–"

    /** `printf("%.*f", decimals, (double) value)`. */
    fun fixed(value: Float, decimals: Int): String {
        val d = value.toDouble()
        if (d.isNaN()) return "nan"
        if (d.isInfinite()) return if (d > 0) "inf" else "-inf"
        val text = BigDecimal(d).setScale(decimals.coerceAtLeast(0), RoundingMode.HALF_EVEN).toPlainString()
        // C keeps the sign of a negative number that rounds to zero ("-0.0")
        val negative = d < 0 || (d == 0.0 && 1.0 / d < 0)
        return if (negative && !text.startsWith("-")) "-$text" else text
    }

    /** `printf("%.*f%s%s", decimals, value, unit.empty() ? "" : " ", unit)`: a number with its unit. */
    fun withUnit(value: Float, decimals: Int, unit: String): String =
        fixed(value, decimals) + (if (unit.isEmpty()) "" else " $unit")

    /** `printf("%g", (double) value)`: how the firmware writes the value of `esphome.tile_input` (`str_sprintf`). */
    fun g(value: Float): String {
        val d = value.toDouble()
        if (d.isNaN()) return "nan"
        if (d.isInfinite()) return if (d > 0) "inf" else "-inf"
        if (d == 0.0) return if (1.0 / d < 0) "-0" else "0"
        val precision = 6
        val rounded = BigDecimal(d).round(MathContext(precision, RoundingMode.HALF_EVEN))
        val exponent = rounded.precision() - rounded.scale() - 1
        val sign = if (d < 0) "-" else ""
        return if (exponent < precision && exponent >= -4) {
            val plain = rounded.abs().setScale(precision - 1 - exponent, RoundingMode.HALF_EVEN).toPlainString()
            sign + stripZeros(plain)
        } else {
            val mantissa = rounded.abs().movePointLeft(exponent).setScale(precision - 1, RoundingMode.HALF_EVEN)
            val exp = kotlin.math.abs(exponent).toString().padStart(2, '0')
            sign + stripZeros(mantissa.toPlainString()) + "e" + (if (exponent < 0) "-" else "+") + exp
        }
    }

    private fun stripZeros(s: String): String =
        if (!s.contains('.')) s else s.trimEnd('0').trimEnd('.')

    /** At most [max] characters (code points) of [s], never half of one (`utf8_prefix` of tiles.cpp). */
    fun cut(s: String, max: Int): String {
        if (s.codePointCount(0, s.length) <= max) return s
        return s.substring(0, s.offsetByCodePoints(0, max))
    }
}
