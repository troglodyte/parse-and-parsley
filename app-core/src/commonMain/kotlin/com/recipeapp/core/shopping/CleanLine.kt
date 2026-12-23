package com.recipeapp.core.shopping

import com.recipeapp.importer.ingredient.IngredientLineParser

/**
 * What one raw line asks you to buy. Lines with the same [nameKey] and [size] are the same thing.
 * When [understood] is false the line is shown as written ([name] is the raw text) and never merges.
 */
data class CleanLine(
    val name: String,
    val nameKey: String,
    val size: String?,
    val unit: String?,
    val min: Double?,
    val max: Double?,
    val understood: Boolean,
)

private val sourceMarks = Regex("(?<=^|\\s)[*†‡]+")
private val spaces = Regex("\\s+")
private val brackets = Regex("\\([^()]*\\)")
private val bracketAfterCan = Regex("\\bcans?\\.?\\s*\\(([^)]*)\\)", RegexOption.IGNORE_CASE)
private const val DIGIT = "[0-9½⅓⅔¼¾⅕⅖⅗⅘⅙⅚⅛⅜⅝⅞]"
private const val NUMBER_WORD = "(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\\b"
private const val FILLER = "(?:(?:about|another|up\\s+to|at\\s+least|an?\\s+extra|an?\\s+additional|extra|additional)\\s+)*"

/** "plus 2 tablespoons", "+ ¼ cup", "and 2 tablespoons", but not "1- and 2-inch pieces". */
private val secondAmount = Regex(
    "\\bplus\\s+$FILLER(?:$DIGIT|an?\\b|$NUMBER_WORD)|" +
        "(?:\\band\\s|[+&])\\s*$FILLER(?!$DIGIT[0-9½⅓⅔¼¾⅛⅜⅝⅞/. ]*-?\\s*inch)(?:$DIGIT|$NUMBER_WORD)",
    RegexOption.IGNORE_CASE,
)
private val numberCharacters = Regex("[0-9½⅓⅔¼¾⅕⅖⅗⅘⅙⅚⅛⅜⅝⅞]")

private val sizeWords = setOf("small", "medium", "large")
private val preparationWords = setOf("minced", "chopped", "diced", "sliced", "grated", "crushed")
private val mincedMeats = setOf("beef", "pork", "lamb", "veal", "turkey", "chicken", "meat")
private val preparationAdverbs = setOf("finely", "coarsely", "thinly", "freshly")
private val productWords =
    setOf("unsalted", "salted", "dried", "ground", "canned", "smoked", "red", "extra-virgin", "kosher")
private val joiningWords = setOf("plus", "or", "and", "&", "+")

/** Words that are not units to the parser but still mean the amount was only half read. */
private val amountWords = setOf("heaping", "heaped", "scant", "rounded", "level", "generous", "fl", "fluid", "x", "dl", "cl")

/** A name made only of these lost its noun to a comma: "boneless, skinless chicken thighs". */
private val describingWords = setOf(
    "boneless", "skinless", "bone-in", "skin-on", "lean", "ripe", "firm", "fresh", "frozen", "thick", "thin", "whole",
    "raw", "cooked", "peeled", "seeded", "seedless", "trimmed", "center-cut", "low-sodium", "reduced-sodium",
    "full-fat", "low-fat", "nonfat", "unsweetened", "sweetened", "plain", "unbleached", "bleached", "dry", "split",
    "thin-cut", "thick-cut", "organic", "extra-large", "extra-lean", "plump", "sweet", "hot", "cold", "warm", "red", "green", "yellow", "white", "black", "good",
) + productWords

/** A comma part starting with one of these is about the ingredient, not another one. */
private val instructionStarts = setOf("for", "to", "plus", "such", "like", "preferably", "or", "about")

private val herbs = listOf(
    "thyme", "parsley", "flat-leaf parsley", "italian parsley", "basil", "rosemary", "sage", "mint", "cilantro",
    "dill", "oregano", "chive", "chives", "tarragon", "marjoram", "chervil", "bay",
)
private val herbParts = setOf("leaf", "leaves", "sprig", "sprigs")

fun cleanLine(raw: String): CleanLine {
    val text = raw.replace('\u00a0', ' ').replace('‐', '-').replace(sourceMarks, "").trim()
    val parsed = IngredientLineParser.parse(text)
    var unit = parsed.unit
    var min = parsed.quantity?.min
    val max = parsed.quantity?.max
    var name = parsed.name.orEmpty()
    if (unit == "pinch" && min == null) min = 1.0

    var size: String? = null
    if (name.startsWith("(")) {
        val close = name.indexOf(')')
        if (close > 0) {
            // A bracket ahead of every letter stood before the unit; one after a unit is an equivalent, except on cans.
            val beforeUnit = text.indexOf('(') < text.indexOfFirst { it.isLetter() }
            val inside = name.substring(1, close)
            val isSize = inside.any { it.isDigit() } && (beforeUnit || unit == null || unit == "can")
            if (isSize) size = normalizeSize(inside)
            if (isSize || (unit != null && inside.any { it.isDigit() })) name = name.substring(close + 1)
        }
    }
    if (size == null && unit == "can") {
        size = bracketAfterCan.find(text)?.groupValues?.get(1)?.takeIf { inside -> inside.any { it.isDigit() } }
            ?.let(::normalizeSize)
    }

    var words = name.split(spaces).filter { it.isNotEmpty() }

    // "3 cloves" is the spice; "2 garlic cloves" is two cloves of garlic.
    if (words.isEmpty() && unit == "clove") {
        words = listOf("cloves")
        unit = null
    }
    if (unit == null && min != null && words.size >= 2 && words.last().lowercase() in setOf("clove", "cloves") &&
        words[words.size - 2].lowercase() == "garlic"
    ) {
        unit = "clove"
        words = words.dropLast(1)
    }

    // "1 large head cauliflower": the size word kept the parser from seeing the unit.
    if (unit == null && min != null && words.size >= 3 && words[0].lowercase() in sizeWords &&
        IngredientLineParser.canonicalUnit(words[1]) == "head"
    ) {
        unit = "head"
        words = words.drop(if (words[2].lowercase() == "of") 3 else 2)
    }

    val preparation = parsed.preparation.orEmpty()
    val parts = commaParts(preparation)
    val canned = unit == "can" || "canned" in parts || words.any { it.lowercase() == "canned" }
    words = dropWords(words, unit, canned)
    words = dropFresh(words)
    words = moveProductWords(words, parts, canned)

    val hidesAnAmount = secondAmount.containsMatchIn(preparation) ||
        brackets.findAll(text).any { secondAmount.containsMatchIn(it.value) }
    if (!isUnderstood(words) || hidesAnAmount || hidesAnIngredient(words, parts, hasAmount = min != null)) {
        return unclear(raw)
    }

    var key = nameKey(words)
    if (key == "black pepper") key = "pepper"
    if (unit == "can" && "canned" !in key.split(' ')) key = "canned $key"
    val display = words.joinToString(" ").replaceFirstChar { it.uppercaseChar() }
    return CleanLine(display, key, size, unit, min, max, understood = true)
}

private fun unclear(raw: String): CleanLine {
    val text = raw.trim()
    return CleanLine(text, text.lowercase(), null, null, null, null, understood = false)
}

private fun commaParts(preparation: String): List<String> = preparation.split(',', ';')
    .map { it.replace(brackets, "").trim().lowercase().removePrefix("preferably ").trim() }
    .filter { it.isNotEmpty() }

/** "milk, eggs, bread" lists several things to buy; "plain, full-fat Greek yogurt" has its noun after the comma. */
private fun hidesAnIngredient(words: List<String>, parts: List<String>, hasAmount: Boolean): Boolean {
    val nameIsFood = mentionsFood(words.joinToString(" "))
    return parts.any { part ->
        val another = part.removePrefix("and ").trim()
        when {
            another.substringBefore(' ') in instructionStarts -> false
            another.split(" and ").all(::isFood) -> true
            else -> (!nameIsFood || !hasAmount) && mentionsFood(another)
        }
    }
}

private fun dropWords(words: List<String>, unit: String?, canned: Boolean): List<String> {
    val drop = BooleanArray(words.size)
    // Backwards, so an adverb knows whether the word after it is going.
    for (i in words.indices.reversed()) {
        val word = words[i].lowercase()
        val next = words.getOrNull(i + 1)?.lowercase()
        val nextDropped = i + 1 < words.size && drop[i + 1]
        drop[i] = word in sizeWords ||
            (word == "freshly" && next == "ground") ||
            (word == "ground" && i > 0 && words[i - 1].lowercase() == "freshly") ||
            (!canned && word in preparationWords && !namesProduct(words, i, unit)) ||
            (word in preparationAdverbs && nextDropped)
    }
    return words.filterIndexed { i, _ -> !drop[i] }
}

/**
 * "Crushed red pepper" is the spice, not a pepper; "minced beef" is ground, not a piece of beef; a measured amount of
 * crushed tomatoes comes in a can.
 */
private fun namesProduct(words: List<String>, i: Int, unit: String?): Boolean {
    val rest = words.drop(i + 1).map { it.lowercase() }
    val noun = rest.lastOrNull()?.let(::singular)
    return when (words[i].lowercase()) {
        "crushed" -> rest == listOf("red", "pepper") || (unit != null && noun in cannedCuts)
        "diced" -> unit == "ounce" && noun == "tomato"
        "sliced" -> noun == "almond"
        "minced" -> rest.firstOrNull() in mincedMeats
        else -> false
    }
}

/** Sold in cans already cut, so the cut says which can to buy. */
private val cannedCuts = setOf("tomato", "pineapple")

private fun dropFresh(words: List<String>): List<String> {
    if (words.firstOrNull()?.lowercase() != "fresh") return words
    val rest = words.drop(1)
    val herb = if (rest.lastOrNull()?.lowercase() in herbParts) rest.dropLast(1) else rest
    return if (herb.joinToString(" ").lowercase() in herbs) rest else words
}

/** "butter, unsalted" and "beef, minced" name products; "spinach, washed and dried" is an instruction. */
private fun moveProductWords(words: List<String>, parts: List<String>, canned: Boolean): List<String> {
    if (words.isEmpty()) return words
    val present = words.map { it.lowercase() }
    val isCannedCut = canned && singular(present.last()) in cannedCuts
    val moved = parts.mapNotNull { part ->
        val cut = part.split(spaces).dropWhile { it in preparationAdverbs }.joinToString(" ")
        when {
            part in productWords -> part
            cut == "minced" && present.first() in mincedMeats -> cut
            cut in preparationWords && isCannedCut -> cut
            else -> null
        }
    }
    return moved.filter { it !in present }.distinct().sortedBy { it != "canned" } + words
}

private fun isUnderstood(words: List<String>): Boolean {
    val lower = words.map { it.lowercase() }
    val first = lower.firstOrNull() ?: return false
    if (!first.first().isLetter()) return false
    if (lower.any { numberCharacters.containsMatchIn(it) }) return false
    if (lower.any { word -> word.split('/').any { it in joiningWords } }) return false
    if (lower.all { it in describingWords }) return false
    val spice = lower.size == 1 && first in setOf("clove", "cloves")
    return spice || (first !in amountWords && IngredientLineParser.canonicalUnit(first.trimEnd('.')) == null)
}

private fun nameKey(words: List<String>): String {
    val parts = words.joinToString(" ").lowercase().replace('-', ' ').split(spaces).filter { it.isNotEmpty() }
    return (parts.dropLast(1) + singular(parts.last())).joinToString(" ")
}

private val irregular = mapOf(
    "leaves" to "leaf", "halves" to "half", "loaves" to "loaf", "cookies" to "cookie", "pies" to "pie",
    "brownies" to "brownie", "veggies" to "veggie", "chilies" to "chili", "molasses" to "molasses",
)

/** The singular of one lower-case word; punctuation after it is left alone. */
internal fun singular(word: String): String {
    val end = word.indexOfLast { it.isLetter() } + 1
    val stem = word.substring(0, end)
    val one = irregular[stem] ?: when {
        stem.length < 4 -> stem
        stem.endsWith("ies") -> stem.dropLast(3) + "y"
        stem.endsWith("oes") || stem.endsWith("ches") || stem.endsWith("shes") || stem.endsWith("sses") ||
            stem.endsWith("xes") -> stem.dropLast(2)
        stem.endsWith("ss") || stem.endsWith("us") || stem.endsWith("is") -> stem
        stem.endsWith("s") -> stem.dropLast(1)
        else -> stem
    }
    return one + word.substring(end)
}

/** "15 ounces", "15 oz." and "15-ounce" are all "15-ounce". */
private fun normalizeSize(inside: String): String {
    val words = inside.lowercase().replace('-', ' ').replace(Regex("(?<=[0-9])(?=[a-z])"), " ")
        .split(spaces).filter { it.isNotEmpty() }
    val out = StringBuilder()
    words.forEachIndexed { i, word ->
        val bare = word.trimEnd('.')
        // Inches measure packages too ("6-inch"), but are not an amount the parser knows.
        val unit = IngredientLineParser.canonicalUnit(bare) ?: "inch".takeIf { bare == "inch" || bare == "inches" }
        val afterNumber = unit != null && i > 0 && words[i - 1].last().isDigit()
        if (i > 0) out.append(if (afterNumber) '-' else ' ')
        out.append(unit ?: bare)
    }
    return out.toString()
}
