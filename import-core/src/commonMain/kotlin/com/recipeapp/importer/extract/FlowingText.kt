package com.recipeapp.importer.extract

import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Page
import com.recipeapp.importer.model.Word
import kotlin.math.abs
import kotlin.math.round

/**
 * The positioned words of a PDF as the text a web page would give: one line per paragraph or list item, with
 * `# ` before headings, for [RuleTextExtractor].
 *
 * Words are taken in the order the PDF draws them, not by position: a browser draws a sidebar apart from the
 * article beside it, so their lines do not mix. Printed page headers and footers are dropped, and lines that the
 * page width broke are joined again. The title heading comes first, because a sidebar may be drawn before it.
 */
internal fun ImportDocument.flowingText(): String {
    val lines = withoutPageFurniture(pages.sortedBy { it.index }.flatMap(::drawnLines))
    if (lines.isEmpty()) return ""
    // The height that most of the text has.
    val body = lines.groupBy { it.height }.maxBy { (_, sameSize) -> sameSize.sumOf { it.text.length } }.key
    val paragraphs = joinWrapped(lines)

    val sectionHeight = paragraphs.firstOrNull { RuleTextExtractor.Headings.isSection(it.text) }?.height ?: 0.0
    // A heading smaller than "Ingredients" is inside a section ("Dough"), and must not end it.
    val headingHeight = maxOf(body * HEADING_FACTOR, sectionHeight - HEIGHT_TOLERANCE)
    val heading = titleLine(paragraphs, body, title)
    return buildList {
        heading?.let { add("# ${it.text}") }
        for (p in paragraphs) {
            if (p === heading) continue
            add(if (p.height >= headingHeight && !RuleTextExtractor.Headings.isSection(p.text)) "# ${p.text}" else p.text)
        }
    }.joinToString("\n")
}

private class TextLine(val page: Page, val words: List<Word>) {
    val text = words.joinToString(" ") { it.text }.replace(LIST_MARK, "• ")
    val x = words.first().x
    val x2 = words.last().x2
    val y = words.first().y
    val height = words.maxOf { round((it.y - it.y2) * 10) / 10 }
}

private class Paragraph(var text: String, val first: TextLine) {
    var last = first
    val height get() = first.height
}

/** A new line starts where the baseline changes or the next word is drawn further left. */
private fun drawnLines(page: Page): List<TextLine> {
    val lines = mutableListOf<MutableList<Word>>()
    for (w in page.words) {
        val previous = lines.lastOrNull()?.last()
        if (previous != null && abs(w.y - previous.y) < SAME_LINE && w.x >= previous.x) lines.last() += w
        else lines += mutableListOf(w)
    }
    return lines.map { TextLine(page, it) }
}

/** Without the date, address and page number a browser prints in the margins, and lines repeated there on every page. */
private fun withoutPageFurniture(lines: List<TextLine>): List<TextLine> {
    fun inMargin(l: TextLine) = l.y < l.page.height * MARGIN || l.y > l.page.height * (1 - MARGIN)
    val repeated = lines.filter(::inMargin).groupBy { it.text }
        .filterValues { same -> same.map { it.page.index }.distinct().size > 1 }.keys
    return lines.filterNot { l -> inMargin(l) && (l.text in repeated || PAGE_FURNITURE.any { it.matches(l.text) }) }
}

private fun joinWrapped(lines: List<TextLine>): List<Paragraph> {
    // The usual distance between two lines of one paragraph, per text size.
    val lineStep = lines.zipWithNext()
        .filter { (a, b) -> a.page === b.page && a.height == b.height && b.y > a.y }
        .groupBy({ (a, _) -> a.height }, { (a, b) -> b.y - a.y })
        .mapValues { (_, steps) -> steps.min() }

    val result = mutableListOf<Paragraph>()
    for (line in lines) {
        val current = result.lastOrNull()
        if (current != null && continues(current, line, lines, lineStep[line.height])) {
            current.text += " " + line.text
            current.last = line
        } else {
            result += Paragraph(line.text, line)
        }
    }
    return result
}

/** Whether [next] is the rest of a line that the page width broke. */
private fun continues(current: Paragraph, next: TextLine, all: List<TextLine>, lineStep: Double?): Boolean {
    val last = current.last
    if (last.height != next.height || STARTS_ITEM.containsMatchIn(next.text)) return false
    if (RuleTextExtractor.Headings.isSection(current.text) || RuleTextExtractor.Headings.isSection(next.text)) return false
    val startsLower = next.text.first().isLowerCase()
    if (last.page !== next.page) return startsLower && next.page.index == last.page.index + 1

    val step = next.y - last.y
    if (lineStep == null || step <= 0 || step > minOf(lineStep * STEP_FACTOR, last.height * MAX_LINE_HEIGHT)) return false
    // The right edge of the text column: the longest line of this size that shares the column.
    val edge = all.filter { it.page === last.page && it.height == last.height && it.x < last.x2 && it.x2 > last.x }.maxOf { it.x2 }
    if (startsLower && last.x2 - last.x > (edge - last.x) * MOSTLY_FULL) return true
    // Printed lists often have no bullets, so a new ingredient looks like any other line: only a lower-case start joins.
    if (IngredientLineParser.looksLikeIngredient(current.text)) return false
    val firstWord = next.words.first()
    return last.x2 + WORD_SPACE + (firstWord.x2 - firstWord.x) > edge
}

/** The largest heading on the first page, or the one the document's own title names first ("Plum Pie - The Tin Kettle"). */
private fun titleLine(paragraphs: List<Paragraph>, body: Double, title: String?): Paragraph? {
    val firstPage = paragraphs.first().first.page
    val large = paragraphs.filter {
        it.first.page === firstPage && it.height >= body * HEADING_FACTOR && !RuleTextExtractor.Headings.isSection(it.text)
    }
    fun position(p: Paragraph) = title?.indexOf(p.text, ignoreCase = true)?.takeIf { it >= 0 } ?: Int.MAX_VALUE
    return large.minWithOrNull(compareBy<Paragraph> { position(it) }.thenByDescending { it.height })
}

private const val SAME_LINE = 3.0
private const val WORD_SPACE = 2.0
private const val MARGIN = 0.08
private const val HEADING_FACTOR = 1.15
private const val HEIGHT_TOLERANCE = 0.2
private const val STEP_FACTOR = 1.3
private const val MAX_LINE_HEIGHT = 2.9
private const val MOSTLY_FULL = 0.6

/** Bullets and tick boxes, which recipe pages draw in many ways. */
private val LIST_MARK = Regex("^[•·●○◦▪■□▢☐✓-]\\s+")
private val STARTS_ITEM = Regex("^(?:•\\s|step\\s*\\d+\\b|\\d+[.)](?:\\s|$))", RegexOption.IGNORE_CASE)
private val PAGE_FURNITURE = listOf(
    Regex("^(?:https?|file)://\\S+(?:\\s+\\d+\\s*/\\s*\\d+)?$"),
    Regex("^\\d{1,4}[./-]\\d{1,2}[./-]\\d{1,4},?\\s+\\d{1,2}[:.]\\d{2}\\b.*$"),
    Regex("^(?:page\\s+)?\\d+(?:\\s*(?:/|of)\\s*\\d+)?$", RegexOption.IGNORE_CASE),
)
