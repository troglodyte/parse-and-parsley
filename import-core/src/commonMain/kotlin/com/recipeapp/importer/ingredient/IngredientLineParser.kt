package com.recipeapp.importer.ingredient

import com.recipeapp.importer.model.Ingredient
import com.recipeapp.importer.model.Quantity

/** Rule-based split of one ingredient line into quantity, unit, name and preparation. */
object IngredientLineParser {
    private val vulgar = mapOf(
        '½' to 0.5, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '¼' to 0.25, '¾' to 0.75,
        '⅕' to 0.2, '⅖' to 0.4, '⅗' to 0.6, '⅘' to 0.8, '⅙' to 1.0 / 6, '⅚' to 5.0 / 6,
        '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875,
    )

    private val unitAliases: Map<String, String> = buildMap {
        fun add(canonical: String, vararg aliases: String) {
            put(canonical, canonical)
            aliases.forEach { put(it, canonical) }
        }
        add("tablespoon", "tablespoons", "tbsp", "tbs", "tbsps")
        add("teaspoon", "teaspoons", "tsp", "tsps")
        add("cup", "cups")
        add("pound", "pounds", "lb", "lbs")
        add("ounce", "ounces", "oz")
        add("gram", "grams", "g")
        add("kilogram", "kilograms", "kg")
        add("milliliter", "milliliters", "ml")
        add("liter", "liters", "l")
        add("can", "cans")
        add("clove", "cloves")
        add("slice", "slices")
        add("bunch", "bunches")
        add("head", "heads")
        add("pinch", "pinches")
        add("handful", "handfuls")
        add("sprig", "sprigs")
        add("ear", "ears")
        add("stick", "sticks")
        add("quart", "quarts", "qt")
        add("pint", "pints", "pt")
    }

    private val timeWords = setOf(
        "minute", "minutes", "min", "hour", "hours", "second", "seconds", "degree", "degrees", "°f", "°c", "°",
    )

    /** The canonical unit a word stands for ("lbs" is "pound"), or null when it is not a unit. */
    fun canonicalUnit(word: String): String? = unitAliases[word.lowercase()]

    fun parse(raw: String): Ingredient {
        var rest = raw.trim()
        var quantity = readQuantity(rest)?.also { rest = it.rest.trimStart() }?.quantity

        // A parenthesised size before the unit ("2 (15-ounce) cans") stays with the name.
        var sizePrefix = ""
        if (quantity != null && rest.startsWith("(")) {
            val close = rest.indexOf(')')
            if (close > 0 && readUnit(rest.substring(close + 1).trimStart()) != null) {
                sizePrefix = rest.substring(0, close + 1)
                rest = rest.substring(close + 1).trimStart()
            }
        }

        var unit: String? = null
        readUnit(rest)?.let { (canonical, after) ->
            // Without a quantity only "pinch" reads as a unit ("pinch cayenne"); "Can of ..." does not.
            if (quantity != null || canonical == "pinch") {
                unit = canonical
                rest = after.trimStart()
            }
        }

        if (unit != null && quantity != null) {
            if (rest.startsWith("(") && rest.getOrNull(1)?.isDigit() == true) {
                val close = rest.indexOf(')')
                if (close > 0) rest = rest.substring(close + 1).trimStart()
            }
            val plus = Regex("^plus\\s+", RegexOption.IGNORE_CASE).find(rest)
            if (plus != null) {
                val second = readQuantity(rest.substring(plus.range.last + 1))
                val secondUnit = second?.let { readUnit(it.rest.trimStart()) }
                if (second != null && secondUnit != null && secondUnit.first == unit && quantity.max == null) {
                    quantity = Quantity(quantity.min + second.quantity.min, null)
                    rest = secondUnit.second.trimStart()
                }
            }
        }
        if (unit != null && rest.startsWith("of ", ignoreCase = true)) rest = rest.substring(3).trimStart()

        val comma = firstTopLevelComma(rest)
        val namePart = (if (comma >= 0) rest.substring(0, comma) else rest).trim()
        val prep = if (comma >= 0) rest.substring(comma + 1).trim().ifEmpty { null } else null
        val name = listOf(sizePrefix, namePart).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null }
        return Ingredient(raw = raw, quantity = quantity, unit = unit, name = name, preparation = prep)
    }

    /** True when the line starts like an ingredient (quantity, or "pinch") and not like a sentence or heading. */
    fun looksLikeIngredient(line: String): Boolean {
        val text = line.trim()
        if (text.isEmpty()) return false
        val parsed = parse(text)
        if (parsed.quantity == null && parsed.unit == null) return false
        if (parsed.unit != null) return !isSentence(text)
        // Bare number: "3-4 boiled potatoes", "2 Eggs" yes; "350 degrees", "1. Heat the oil" no.
        val firstWord = parsed.name?.substringBefore(' ')?.lowercase().orEmpty()
        if (firstWord in timeWords || parsed.name.isNullOrBlank()) return false
        if (parsed.name.first().isLetter().not()) return false
        if (numberedStep.containsMatchIn(text)) return false
        return !(text.endsWith(".") && text.split(Regex("\\s+")).size > 5)
    }

    private val numberedStep = Regex("^\\d+[.)]\\s")

    private fun isSentence(text: String): Boolean =
        text.endsWith(".") && text.split(Regex("\\s+")).size > 10

    private class QuantityRead(val quantity: Quantity, val rest: String)

    private fun readQuantity(s: String): QuantityRead? {
        val (first, afterFirst) = readNumber(s, 0) ?: return null
        var max: Double? = null
        var end = afterFirst
        val range = Regex("^\\s*(?:-|–|—|to)\\s*", RegexOption.IGNORE_CASE).find(s.substring(afterFirst))
        if (range != null) {
            val start = afterFirst + range.value.length
            readNumber(s, start)?.let { (second, e) -> max = second; end = e }
        }
        // "1-1/2" is a hyphenated mixed number, not a range ending below its start.
        val m = max
        if (m != null && m < first && m < 1.0) return QuantityRead(Quantity(first + m, null), s.substring(end))
        return QuantityRead(Quantity(first, max), s.substring(end))
    }

    /** Reads "1", "1.5", "1/2", "1 1/2", "1½", "½", "1⁄2" at [start]; returns value and end index. */
    private fun readNumber(s: String, start: Int): Pair<Double, Int>? {
        var i = start
        val whole = readDigits(s, i)
        if (whole != null) i = whole.second
        else {
            val v = s.getOrNull(i)?.let { vulgar[it] } ?: return null
            return v to i + 1
        }
        var value = whole.first.toDouble()
        if (s.getOrNull(i) == '.' && s.getOrNull(i + 1)?.isDigit() == true) {
            val frac = readDigits(s, i + 1)!!
            value = (s.substring(start, frac.second)).toDouble()
            return value to frac.second
        }
        val c = s.getOrNull(i)
        if (c == '/' || c == '⁄') {
            val den = readDigits(s, i + 1)
            if (den != null && den.first != 0L) return value / den.first to den.second
            return null
        }
        if (c != null && vulgar.containsKey(c)) return value + vulgar.getValue(c) to i + 1
        if (c == ' ') {
            var j = i
            while (s.getOrNull(j) == ' ') j++
            val n = readDigits(s, j)
            val sep = n?.let { s.getOrNull(it.second) }
            if (n != null && (sep == '/' || sep == '⁄')) {
                val den = readDigits(s, n.second + 1)
                if (den != null && den.first != 0L) return value + n.first.toDouble() / den.first to den.second
            } else if (s.getOrNull(j)?.let { vulgar.containsKey(it) } == true) {
                return value + vulgar.getValue(s[j]) to j + 1
            }
        }
        return value to i
    }

    private fun readDigits(s: String, start: Int): Pair<Long, Int>? {
        var i = start
        while (i < s.length && s[i] in '0'..'9') i++
        if (i == start || i - start > 15) return null
        return s.substring(start, i).toLong() to i
    }

    /** Returns canonical unit and the text after it when [s] starts with a known unit word. */
    private fun readUnit(s: String): Pair<String, String>? {
        val m = Regex("^([A-Za-z]+)\\.?(?=\\s|$|\\()").find(s) ?: return null
        val canonical = unitAliases[m.groupValues[1].lowercase()] ?: return null
        return canonical to s.substring(m.range.last + 1)
    }

    private fun firstTopLevelComma(s: String): Int {
        var depth = 0
        s.forEachIndexed { i, c ->
            when (c) {
                '(' -> depth++
                ')' -> if (depth > 0) depth--
                ',' -> if (depth == 0) return i
            }
        }
        return -1
    }
}
