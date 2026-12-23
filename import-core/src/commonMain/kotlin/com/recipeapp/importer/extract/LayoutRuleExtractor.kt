package com.recipeapp.importer.extract

import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.Word
import kotlin.math.abs
import kotlin.math.round

/**
 * Two-column PDF layout (America's Test Kitchen print-to-PDF): an `Ingredients` header beside an
 * `Instructions`-like header splits the body into an ingredient column and a numbered-step column;
 * everything above the header row is title, yield, time and description.
 * Rules are ported from the spike `docs/superpowers/spike/parse_atk.py`.
 */
class LayoutRuleExtractor : Extractor {

    override fun extract(doc: ImportDocument): RecipeDraft? = extractWithLeftovers(doc)?.first

    override fun extractWithLeftovers(doc: ImportDocument): Pair<RecipeDraft, List<String>>? {
        val words = doc.pages.flatMap { page -> page.words.map { PageWord(page.index, it) } }
        val header = findHeader(words) ?: return null
        val split = header.instructions.word.x - COLUMN_MARGIN
        val leftovers = mutableListOf<String>()

        val head = readHead(lines(words.filter { it.isAbove(header.ingredients) }), leftovers)

        val body = words.filter { it.isBelow(header.ingredients) }
        val left = lines(body.filter { it.word.x2 <= split + 2 })
        val right = lines(body.filter { it.word.x >= split })
        leftovers += lines(body.filter { it.word.x2 > split + 2 && it.word.x < split }).map { it.text }

        val draft = RecipeDraft(
            title = head.title,
            yield = head.yield,
            totalTime = head.totalTime,
            description = head.description,
            ingredientGroups = readIngredients(left),
            steps = readSteps(right, leftovers),
            notes = emptyList(),
            sourceUrl = doc.sourceUrl,
            heroImage = doc.images.firstOrNull(),
            provenance = Provenance.LAYOUT_RULES,
        )
        return draft to leftovers
    }

    private class PageWord(val page: Int, val word: Word) {
        /** Baseline above the header's glyph top. */
        fun isAbove(header: PageWord) =
            page < header.page || page == header.page && word.y < header.word.y2

        /** Baseline below the header's baseline row. */
        fun isBelow(header: PageWord) =
            page > header.page || page == header.page && word.y > header.word.y + SAME_LINE
    }

    private class Header(val ingredients: PageWord, val instructions: PageWord)

    private class Line(val page: Int, val y: Double, val words: List<Word>) {
        val text get() = words.joinToString(" ") { it.text }
    }

    private class Head(val title: String, val yield: String?, val totalTime: String?, val description: String?)

    private fun findHeader(words: List<PageWord>): Header? {
        for (ing in words.filter { it.word.text == "Ingredients" }) {
            val ins = words.firstOrNull {
                it.page == ing.page && it.word.text in INSTRUCTION_HEADERS &&
                    abs(it.word.y - ing.word.y) < SAME_LINE
            }
            if (ins != null) return Header(ing, ins)
        }
        return null
    }

    /** Words sharing a baseline (within [SAME_LINE]) on one page, each line sorted by x. */
    private fun lines(words: List<PageWord>): List<Line> {
        val sorted = words.sortedWith(compareBy({ it.page }, { round(it.word.y) }, { it.word.x }))
        val result = mutableListOf<Pair<PageWord, MutableList<Word>>>()
        for (w in sorted) {
            val last = result.lastOrNull()
            if (last != null && last.first.page == w.page && abs(last.first.word.y - w.word.y) < SAME_LINE) {
                last.second += w.word
            } else {
                result += w to mutableListOf(w.word)
            }
        }
        return result.map { (first, ws) -> Line(first.page, first.word.y, ws.sortedBy { it.x }) }
    }

    /** Title until the yield line, then `Time - X`, then the description after [WHY_HEADER]. */
    private fun readHead(lines: List<Line>, leftovers: MutableList<String>): Head {
        val title = mutableListOf<String>()
        val description = mutableListOf<String>()
        var yield: String? = null
        var totalTime: String? = null
        var inDescription = false
        for (line in lines.map { it.text }) {
            val time = TIME.matchEntire(line)
            when {
                yield == null && YIELD.containsMatchIn(line) -> yield = line
                yield == null -> title += line
                // Only the `Time - X` / `Time: X` line; a description sentence starting with "Time" stays text.
                !inDescription && totalTime == null && time != null -> totalTime = time.groupValues[1].trim()
                line == WHY_HEADER -> inDescription = true
                inDescription -> description += line
                else -> leftovers += line
            }
        }
        return Head(
            title = title.joinToString(" "),
            yield = yield,
            totalTime = totalTime,
            description = description.joinToString(" ").ifEmpty { null },
        )
    }

    /** A new item starts after a baseline step wider than a wrapped line's, after a heading, or on a new page. */
    private fun readIngredients(lines: List<Line>): List<IngredientGroup> {
        val lineSteps = lines.zipWithNext { a, b -> if (a.page == b.page) b.y - a.y else null }
            .filterNotNull()
            .filter { it > 0 && it < MAX_LINE_STEP }
        val wrap = lineSteps.minOrNull()?.let { it * WRAP_FACTOR } ?: DEFAULT_WRAP

        val groups = mutableListOf<Pair<String?, MutableList<String>>>()
        var prev: Line? = null
        for (line in lines) {
            val text = line.text
            if (isGroupHeading(text)) {
                groups += groupName(text) to mutableListOf()
                prev = line
                continue
            }
            if (groups.isEmpty()) groups += null to mutableListOf()
            val items = groups.last().second
            val p = prev
            if (items.isEmpty() || p == null || p.page != line.page || line.y - p.y > wrap) {
                items += text
            } else {
                items[items.lastIndex] = items.last() + " " + text
            }
            prev = line
        }
        return groups.map { (name, raws) -> IngredientGroup(name, raws.map(IngredientLineParser::parse)) }
    }

    private fun isGroupHeading(text: String) =
        (text.any { it.isLetter() } && text.none { it.isLowerCase() }) || text.lowercase().startsWith("for the")

    /** Heading text title-cased without a trailing colon ("FOR THE SAUCE:" -> "For The Sauce"). */
    private fun groupName(text: String) = text.trimEnd(':').split(" ").joinToString(" ") { w ->
        w.lowercase().replaceFirstChar { it.uppercaseChar() }
    }

    /**
     * A step starts on a line led by the next sequential number; lines before step 1 are leftovers.
     * A line led by a number that skips one or two step numbers looks like a missed step: it is kept as
     * continuation text, and flagged with [Validator.STEP_GAP_MARKER].
     */
    private fun readSteps(lines: List<Line>, leftovers: MutableList<String>): List<String> {
        val steps = mutableListOf<String>()
        for (line in lines) {
            val number = line.words.first().text.takeIf(STEP_NUMBER::matches)?.toInt()
            if (number == steps.size + 1 && line.words.size > 1) {
                steps += line.words.drop(1).joinToString(" ") { it.text }
                continue
            }
            if (number != null && number in steps.size + 2..steps.size + 3 && line.words.size > 1) {
                leftovers += Validator.STEP_GAP_MARKER
            }
            if (steps.isNotEmpty()) {
                steps[steps.lastIndex] = steps.last() + " " + line.text
            } else {
                leftovers += line.text
            }
        }
        return steps
    }

    private companion object {
        val INSTRUCTION_HEADERS = setOf("Instructions", "Directions", "Method", "Preparation")
        val STEP_NUMBER = Regex("\\d{1,2}")
        val YIELD = Regex("^(Serves|Makes)\\b")
        val TIME = Regex("^Time\\s*[-–—:]\\s*(.+)$")
        const val WHY_HEADER = "Why This Recipe Works"
        const val SAME_LINE = 3.0
        const val COLUMN_MARGIN = 5.0
        const val MAX_LINE_STEP = 60.0
        const val WRAP_FACTOR = 1.3
        const val DEFAULT_WRAP = 18.0
    }
}
