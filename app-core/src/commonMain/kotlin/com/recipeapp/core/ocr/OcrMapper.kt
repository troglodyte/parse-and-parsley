package com.recipeapp.core.ocr

import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Page
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Word

/**
 * Turns OCR output into the [ImportDocument] the extractor chain reads.
 *
 * Coordinates are scaled so a page is [PAGE_WIDTH_UNITS] wide, the width of a PDF page, because the layout rules'
 * tolerances (same-line, column margin) are in PDF points. Every word takes its line's top and bottom, so small
 * per-word jitter in the OCR boxes can't split a line. As with PDF words, `y` is the bottom edge and `y2` the top.
 *
 * Reading order is by column: a gutter is a vertical gap between two groups of narrow lines. Lines that cross the
 * gutter (titles, captions) split the page into bands; within a band the left column is read before the right.
 * Only one gutter (two columns) is detected; a page with three columns reads as two.
 */
object OcrMapper {
    /**
     * Lines below this OCR confidence are reported for review. A first guess, to be tuned on recorded
     * phone fixtures of real photos (see the phone checklist).
     */
    const val LOW_CONFIDENCE_THRESHOLD = 0.6f

    /** Page width after scaling; 612 pt is a US Letter PDF page. */
    const val PAGE_WIDTH_UNITS = 612.0

    /** The gutter must be at least this fraction of the page width, and lie inside the middle of the page. */
    private const val MIN_GUTTER = 0.03
    private const val GUTTER_ZONE_START = 0.15
    private const val GUTTER_ZONE_END = 0.85

    /** A line wider than this fraction of the page is never counted as a column line. */
    private const val NARROW_LINE = 0.6

    /** A gutter needs at least this many lines on each side. */
    private const val MIN_LINES_PER_COLUMN = 2

    /** "teasp00n": digits after a lower-case letter and before another letter. "H2O", "B12" and "500g" are not. */
    private val DIGIT_IN_WORD = Regex("\\p{L}*\\p{Ll}\\d+\\p{L}+")
    private val SPACES = Regex("\\s+")

    /** [lowConfidenceLines] are the texts of lines under [LOW_CONFIDENCE_THRESHOLD] or with a garbled word, in reading order. */
    class Result(val document: ImportDocument, val lowConfidenceLines: List<String>)

    fun map(pages: List<OcrPage>): Result {
        val low = mutableListOf<String>()
        val plain = mutableListOf<String>()
        val outPages = pages.mapIndexed { index, p ->
            val placed = readingOrder(p)
            val ordered = placed.map { it.line }
            ordered.filter { it.confidence < LOW_CONFIDENCE_THRESHOLD || hasGarbledWord(it.text) }.mapTo(low) { it.text.trim() }
            plain += paragraphs(p, placed)
            val scale = if (p.width > 0) PAGE_WIDTH_UNITS / p.width else 1.0
            Page(index, p.width * scale, p.height * scale, ordered.flatMap { words(it, scale) })
        }
        val doc = ImportDocument(
            kind = SourceKind.IMAGE, sourceUrl = null, title = null, pages = outPages,
            plainText = plain.joinToString("\n"), images = emptyList(), structuredData = emptyList(), needsOcr = false,
        )
        return Result(doc, low)
    }

    /** The reader can be sure of a word that can't be right. Whole words only, so web addresses don't count. */
    private fun hasGarbledWord(text: String): Boolean =
        text.split(SPACES).any { word -> DIGIT_IN_WORD.matches(word.trim { !it.isLetterOrDigit() }) }

    private fun words(line: OcrLine, scale: Double): List<Word> {
        val top = line.box.top * scale
        val bottom = line.box.bottom * scale
        val elements = line.elements.filter { it.text.isNotBlank() }.ifEmpty { splitEvenly(line) }
        return elements.map { Word(it.text.trim(), it.box.left * scale, it.box.right * scale, bottom, top) }
    }

    /** Words for a line the reader gave no elements for: the text split on spaces, widths in proportion to length. */
    private fun splitEvenly(line: OcrLine): List<OcrElement> {
        val parts = line.text.trim().split(Regex("\\s+"))
        val total = parts.sumOf { it.length + 1 }
        val width = line.box.right - line.box.left
        var used = 0
        return parts.map { w ->
            val left = line.box.left + width * used / total
            used += w.length + 1
            val right = line.box.left + width * (used - 1) / total
            OcrElement(w, OcrBox(left, line.box.top, right, line.box.bottom))
        }
    }

    /** A line in reading order, with the column it was read in (0 = full width or single column). */
    private class Placed(val line: OcrLine, val column: Int)

    private fun readingOrder(page: OcrPage): List<Placed> {
        val lines = page.lines.filter { it.text.isNotBlank() }.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val gutter = findGutter(page.width, lines) ?: return lines.map { Placed(it, 0) }
        val middle = (gutter.first + gutter.last) / 2
        val result = mutableListOf<Placed>()
        var left = mutableListOf<Placed>()
        var right = mutableListOf<Placed>()
        fun flush() {
            result += left; result += right
            left = mutableListOf(); right = mutableListOf()
        }
        for (line in lines) {
            when {
                line.box.left < gutter.first && line.box.right > gutter.last -> { flush(); result += Placed(line, 0) }
                (line.box.left + line.box.right) / 2 < middle -> left += Placed(line, 1)
                else -> right += Placed(line, 2)
            }
        }
        flush()
        return result
    }

    /** The widest uncovered x range between two groups of narrow lines, or null for a single column. */
    private fun findGutter(pageWidth: Int, lines: List<OcrLine>): IntRange? {
        if (pageWidth <= 0) return null
        val narrow = lines.filter { (it.box.right - it.box.left) < NARROW_LINE * pageWidth }
        if (narrow.size < 2 * MIN_LINES_PER_COLUMN) return null
        val zoneStart = GUTTER_ZONE_START * pageWidth
        val zoneEnd = GUTTER_ZONE_END * pageWidth
        var best: IntRange? = null
        var coveredTo = Int.MIN_VALUE
        for (line in narrow.sortedBy { it.box.left }) {
            if (coveredTo != Int.MIN_VALUE && line.box.left > coveredTo) {
                val gap = (coveredTo + 1)..(line.box.left - 1)
                val wide = gap.last - gap.first + 1 >= MIN_GUTTER * pageWidth
                val inZone = gap.first >= zoneStart && gap.last <= zoneEnd
                val bigger = best == null || gap.last - gap.first > best.last - best.first
                val sides = narrow.count { it.box.right <= gap.first } >= MIN_LINES_PER_COLUMN &&
                    narrow.count { it.box.left >= gap.last } >= MIN_LINES_PER_COLUMN
                if (wide && inZone && bigger && sides) best = gap
            }
            coveredTo = maxOf(coveredTo, line.box.right)
        }
        return best
    }

    // --- Wrapped lines ---------------------------------------------------------------------------------------

    /** A wrapped line sits within this many typical line steps of the one above (the ATK layout rule uses the same 1.3). */
    private const val WRAP_FACTOR = 1.3

    /** A line wraps only if the one above reaches this fraction of the column's usual right edge. */
    private const val FULL_LINE = 0.8

    /** A line that wrapped is a long one; a stack of one-word lines is not a paragraph. */
    private const val MIN_WRAPPED_WORDS = 4

    /** A continuation may start this far (fraction of page width) from the line above's left edge: a hanging indent. */
    private const val CONTINUATION_INDENT = 0.08

    private val STEP_START = Regex("^(?:step\\s*\\d+|\\d+[.)])\\s", RegexOption.IGNORE_CASE)
    private val BULLET_START = Regex("^[·•-][\\s\\u00A0]+")
    private val SECTION_WORD = Regex("^(?:ingredients|instructions|directions|method|preparation|notes?|tips?|serves|makes|yields?)\\b", RegexOption.IGNORE_CASE)

    /**
     * One string per paragraph, for the text rules, which treat every line as an item. A line joins the one above when
     * both are in the same column, the one above runs to the column's edge (it wrapped), the vertical step is small
     * against the page's tightest line step, and the line doesn't start an item of its own: a step number, bullet,
     * quantity-led ingredient, heading or short capitalised label. Lines never join across pages.
     */
    private fun paragraphs(page: OcrPage, placed: List<Placed>): List<String> {
        if (placed.isEmpty()) return emptyList()
        val rights = placed.groupBy { it.column }.mapValues { (_, ps) ->
            val sorted = ps.filter { it.line.text.trim().split(' ').size >= 3 }.ifEmpty { ps }.map { it.line.box.right }.sorted()
            sorted[(sorted.size * 4 / 5).coerceAtMost(sorted.size - 1)]
        }
        val heights = placed.map { it.line.box.bottom - it.line.box.top }.sorted()
        val minStep = heights[heights.size / 2] / 2.0
        val steps = placed.zipWithNext { a, b -> if (a.column == b.column) (b.line.box.top - a.line.box.top).toDouble() else 0.0 }
            .filter { it > minStep }
        val wrap = steps.minOrNull()?.times(WRAP_FACTOR)
        val out = mutableListOf<String>()
        placed.forEachIndexed { i, cur ->
            val text = cur.line.text.trim()
            val prev = placed.getOrNull(i - 1)
            val joins = wrap != null && prev != null && prev.column == cur.column &&
                cur.line.box.top - prev.line.box.top <= wrap &&
                prev.line.text.trim().split(' ').size >= MIN_WRAPPED_WORDS &&
                prev.line.box.right >= FULL_LINE * rights.getValue(cur.column) &&
                kotlin.math.abs(cur.line.box.left - prev.line.box.left) <= CONTINUATION_INDENT * page.width &&
                !startsItem(text)
            if (joins) out[out.lastIndex] = out.last() + " " + text else out += text
        }
        return out
    }

    private fun startsItem(text: String): Boolean {
        if (STEP_START.containsMatchIn(text) || BULLET_START.containsMatchIn(text) || SECTION_WORD.containsMatchIn(text)) return true
        if (IngredientLineParser.looksLikeIngredient(text)) return true
        val letters = text.filter { it.isLetter() }
        if (letters.isNotEmpty() && letters.all { it.isUpperCase() }) return true
        // A short capitalised line with no closing punctuation is a label; a lower-case fragment is a wrapped tail.
        return text.first().isUpperCase() && text.split(' ').size <= 4 && !text.last().let { it == '.' || it == '!' || it == '?' }
    }
}
