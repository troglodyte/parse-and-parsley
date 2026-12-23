package com.recipeapp.core.shopping

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

data class Amount(val min: Double, val max: Double?, val unit: String?)

/** One total per unit, in the order the units first appear. A range adds at both ends. */
fun addAmounts(amounts: List<Amount>): List<Amount> = amounts.groupBy { it.unit }.map { (unit, same) ->
    val max = if (same.any { it.max != null }) same.sumOf { it.max ?: it.min } else null
    Amount(same.sumOf { it.min }, max, unit)
}

/** "1½ pounds + 1"; [plusSome] says that some line gave no amount. Null when there is no amount at all. */
fun formatAmounts(amounts: List<Amount>, plusSome: Boolean): String? {
    if (amounts.isEmpty()) return null
    val parts = amounts.map(::format)
    return (if (plusSome) parts + "some" else parts).joinToString(" + ")
}

private fun format(amount: Amount): String {
    val number = formatNumber(amount.min) + amount.max?.let { "–" + formatNumber(it) }.orEmpty()
    val unit = amount.unit ?: return number
    val plural = (amount.max ?: amount.min) > 1.0 + TOLERANCE
    val suffix = if (!plural) "" else if (unit.endsWith("ch")) "es" else "s"
    return "$number $unit$suffix"
}

private const val TOLERANCE = 0.005

private val fractions = listOf(
    1.0 / 2 to "½", 1.0 / 3 to "⅓", 2.0 / 3 to "⅔", 1.0 / 4 to "¼", 3.0 / 4 to "¾",
    1.0 / 5 to "⅕", 2.0 / 5 to "⅖", 3.0 / 5 to "⅗", 4.0 / 5 to "⅘", 1.0 / 6 to "⅙", 5.0 / 6 to "⅚",
    1.0 / 8 to "⅛", 3.0 / 8 to "⅜", 5.0 / 8 to "⅝", 7.0 / 8 to "⅞",
)

private fun formatNumber(value: Double): String {
    val nearest = value.roundToLong()
    if (abs(value - nearest) < TOLERANCE) return nearest.toString()
    val whole = floor(value).toLong()
    fractions.firstOrNull { abs(value - whole - it.first) < TOLERANCE }?.let { (_, glyph) ->
        return if (whole == 0L) glyph else "$whole$glyph"
    }
    val hundredths = (value * 100).roundToLong()
    return "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}".trimEnd('0').trimEnd('.')
}
