package com.recipeapp.core.importing

import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.readingOrderText

/**
 * A source that looks like it holds more than one recipe. [sections] are in reading order; each has the title found
 * above it and its ingredient lines, one per line of text, which [MultiRecipeDetector.combine] uses to
 * sort the draft's ingredients.
 */
class MultiRecipe(val sections: List<Section>) {
    class Section(val name: String, val ingredientText: String)
}

/**
 * Post-pass over any source (design call 1): the chain is not changed. Two signals:
 *  1. two or more `Ingredients` headings, each with at least [MIN_ITEMS] ingredient lines under it;
 *  2. with no such headings, separate runs of ingredient lines, each (after the first) under a title-sized line and
 *     separated from the previous run by method text. Not used for PDFs, whose two-column rows interleave. A single recipe's `For the sauce` groups don't count: those
 *     headings are not titles.
 * A detection only asks the user; it never changes the draft by itself.
 */
object MultiRecipeDetector {
    private const val MIN_ITEMS = 2
    private const val MIN_RUN = 3
    private const val MAX_WRAP = 4
    private const val MAX_TITLE_WORDS = 12
    private const val TITLE_LOOKBACK = 6

    private val INGREDIENTS = Regex("^ingredients(?:\\s+for\\s+(.+?))?(?:\\s+(?:instructions|directions|method|preparation))?:?$", RegexOption.IGNORE_CASE)
    private val METHOD = Regex("^(?:instructions|directions|method|preparation|notes?|tips?):?$", RegexOption.IGNORE_CASE)
    private val NUMBERED = Regex("^(?:step\\s*\\d+|\\d+[.)])\\s", RegexOption.IGNORE_CASE)
    private val YIELD_OR_TIME = Regex("^(?:serves|makes|yields?|time|prep|cook|total)\\b", RegexOption.IGNORE_CASE)
    private val BULLET = Regex("^[·•-][\\s\\u00A0]+")
    private val SPACES = Regex("\\s+")

    fun detect(doc: ImportDocument, draft: RecipeDraft): MultiRecipe? {
        val lines = (doc.plainText ?: doc.readingOrderText()).lines()
            .map { it.trim().trimStart('#').trim() }.filter { it.isNotEmpty() }
        // PDF text is read row by row across columns, so ingredient runs of a two-column page interleave with its steps.
        val sections = byHeadings(lines, draft) ?: (if (doc.kind == SourceKind.PDF) null else byRuns(lines, draft)) ?: return null
        return MultiRecipe(sections)
    }

    /** [draft] with one ingredient group per detected section, named after it. Already grouped drafts are left alone. */
    fun combine(draft: RecipeDraft, hit: MultiRecipe): RecipeDraft {
        val names = draft.ingredientGroups.mapNotNull { it.name?.trim()?.lowercase() }
        if (hit.sections.all { it.name.trim().lowercase() in names }) return draft
        val candidates = hit.sections.map { lineCandidates(it.ingredientText) }
        val buckets = hit.sections.map { mutableListOf<com.recipeapp.importer.model.Ingredient>() }
        var at = 0
        for (item in draft.ingredientGroups.flatMap { it.items }) {
            val raw = norm(item.raw)
            // An item that matches no section line (the user edited it) stays with the item before it.
            at = candidates.indexOfFirst { raw in it }.takeIf { it >= 0 } ?: at
            buckets[at] += item
        }
        val groups = hit.sections.indices.filter { buckets[it].isNotEmpty() }.map { IngredientGroup(hit.sections[it].name, buckets[it]) }
        return if (groups.size < 2) draft else draft.copy(ingredientGroups = groups)
    }

    /** Whole normalized lines of a section, plus runs of up to [MAX_WRAP] consecutive lines joined by a space (a wrapped ingredient). */
    private fun lineCandidates(text: String): Set<String> {
        val lines = text.lines().map(::norm).filter { it.isNotEmpty() }
        return buildSet {
            for (i in lines.indices) for (n in 1..MAX_WRAP) if (i + n <= lines.size) add(lines.subList(i, i + n).joinToString(" "))
        }
    }

    private fun norm(s: String) = BULLET.replaceFirst(s, "").replace(SPACES, " ").trim().lowercase()

    private fun isIngredient(line: String) = !NUMBERED.containsMatchIn(line) && IngredientLineParser.looksLikeIngredient(BULLET.replaceFirst(line, ""))

    private fun isHeadingLike(line: String): Boolean {
        val letters = line.filter { it.isLetter() }
        val allCaps = letters.isNotEmpty() && letters.all { it.isUpperCase() }
        return INGREDIENTS.matches(line) || METHOD.matches(line) || line.startsWith("for the ", ignoreCase = true) || allCaps
    }

    private fun isTitleSized(line: String) =
        line.length in 3..80 && !line.endsWith(".") && !line.endsWith(":") && line.split(SPACES).size <= MAX_TITLE_WORDS &&
            !isHeadingLike(line) && !isIngredient(line) && !NUMBERED.containsMatchIn(line) && !YIELD_OR_TIME.containsMatchIn(line)

    /** The nearest title-sized line above [index], not reaching back past [floor]. */
    private fun titleAbove(lines: List<String>, index: Int, floor: Int): String? =
        (index - 1 downTo maxOf(floor, index - TITLE_LOOKBACK)).firstNotNullOfOrNull { i -> lines[i].takeIf(::isTitleSized) }

    private fun byHeadings(lines: List<String>, draft: RecipeDraft): List<MultiRecipe.Section>? {
        val heads = lines.indices.filter { INGREDIENTS.matches(lines[it]) }
        if (heads.size < 2) return null
        var floor = 0
        val out = mutableListOf<MultiRecipe.Section>()
        for ((k, h) in heads.withIndex()) {
            val end = (h + 1 until (heads.getOrNull(k + 1) ?: lines.size)).firstOrNull { METHOD.matches(lines[it]) || NUMBERED.containsMatchIn(lines[it]) }
                ?: (heads.getOrNull(k + 1) ?: lines.size)
            val items = lines.subList(h + 1, end).filter(::isIngredient)
            if (items.size < MIN_ITEMS) continue
            val named = INGREDIENTS.matchEntire(lines[h])?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            val name = named ?: titleAbove(lines, h, floor) ?: if (out.isEmpty()) draft.title.ifBlank { null } else null
            out += MultiRecipe.Section(name ?: "Recipe ${out.size + 1}", lines.subList(h + 1, end).joinToString("\n"))
            floor = end
        }
        return out.takeIf { it.size >= 2 }
    }

    private class Run(val start: Int, val end: Int)

    private fun byRuns(lines: List<String>, draft: RecipeDraft): List<MultiRecipe.Section>? {
        val runs = mutableListOf<Run>()
        var i = 0
        while (i < lines.size) {
            if (!isIngredient(lines[i])) { i++; continue }
            var j = i
            var count = 0
            while (j < lines.size) {
                val l = lines[j]
                if (isIngredient(l)) count++
                else if (!(l.first().isLowerCase() && j > i)) break // a wrapped ingredient continues in lower case
                j++
            }
            if (count >= MIN_RUN) runs += Run(i, j)
            i = j
        }
        if (runs.size < 2) return null
        val accepted = mutableListOf(runs.first())
        for (run in runs.drop(1)) {
            val between = lines.subList(accepted.last().end, run.start)
            val method = between.any { NUMBERED.containsMatchIn(it) || (it.endsWith(".") && it.split(SPACES).size >= 6) }
            val titled = run.start > 0 && isTitleSized(lines[run.start - 1])
            if (method && titled) accepted += run
        }
        if (accepted.size < 2) return null
        return accepted.mapIndexed { k, run ->
            val floor = if (k == 0) 0 else accepted[k - 1].end
            val name = titleAbove(lines, run.start, floor) ?: if (k == 0) draft.title.ifBlank { null } else null
            MultiRecipe.Section(name ?: "Recipe ${k + 1}", lines.subList(run.start, run.end).joinToString("\n"))
        }
    }
}
