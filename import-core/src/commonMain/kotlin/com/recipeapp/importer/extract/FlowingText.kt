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

    // The largest one, because a small "Ingredients" can also be a link at the top of the page.
    val sectionHeight = paragraphs.filter { RuleTextExtractor.Headings.isSection(it.text) }.maxOfOrNull { it.height } ?: 0.0
    // Section words above the first real section heading are such links; they must not open a section.
    val firstSection = paragraphs.indexOfFirst { RuleTextExtractor.Headings.isSection(it.text) && it.height >= sectionHeight - HEIGHT_TOLERANCE }
    // A heading smaller than "Ingredients" is inside a section ("Dough"), and must not end it.
    val headingHeight = maxOf(body * HEADING_FACTOR, sectionHeight - HEIGHT_TOLERANCE)
    val heading = titleLine(paragraphs, body, title)
    return buildList {
        heading?.let { add("# ${it.text}") }
        for ((i, p) in paragraphs.withIndex()) {
            if (p === heading || i < firstSection && RuleTextExtractor.Headings.isSection(p.text)) continue
            add(if (p.height > 0 && p.height >= headingHeight && !RuleTextExtractor.Headings.isSection(p.text)) "# ${p.text}" else p.text)
        }
    }.joinToString("\n")
}

private class TextLine(val page: Page, val words: List<Word>) {
    val text = words.joinToString(" ") { it.text }.replace(LIST_MARK, "• ").replace(SCALE_BUTTONS, "")
    val x = words.first().x
    val x2 = words.last().x2
    // Of the tallest word: a raised or lowered fraction digit is smaller than the text around it.
    val y = words.maxBy { it.height }.y
    val height = round(words.maxOf { it.height } * 10) / 10

    /** Bold and regular text of one size differ a little in height. */
    fun sameSize(height: Double) = abs(this.height - height) <= height * SIZE_TOLERANCE
    fun besides(x: Double, x2: Double) = this.x >= x2 || this.x2 <= x
}

private val Word.height get() = y - y2

private class Paragraph(var text: String, val first: TextLine) {
    var last = first
    val height get() = first.height
}

/** A new line starts where the baseline changes or the next word is drawn further left. Fraction digits may be raised or lowered. */
private fun drawnLines(page: Page): List<TextLine> {
    val lines = mutableListOf<MutableList<Word>>()
    for (w in page.words) {
        if (w.text.isEmpty()) continue
        val previous = lines.lastOrNull()?.last()
        val height = maxOf(w.height, previous?.height ?: 0.0)
        val shift = if (previous != null && w.x - previous.x2 < height) maxOf(SAME_LINE, height * MAX_SHIFT) else SAME_LINE
        if (previous != null && abs(w.y - previous.y) < shift && w.x >= previous.x) lines.last() += w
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
    val layout = TextLayout(lines)
    val result = mutableListOf<Paragraph>()
    for (line in lines) {
        val current = result.lastOrNull()
        if (current != null && continues(current, line, layout)) {
            current.text += " " + line.text
            current.last = line
        } else {
            result += Paragraph(line.text, line)
        }
    }
    return result
}

/** Line distances and column edges, collected once because a PDF can have hundreds of pages. */
private class TextLayout(lines: List<TextLine>) {
    /** Lines with the same left edge and size, as the longest of them. */
    private class Column(val longest: TextLine)

    private fun columns(lines: List<TextLine>) =
        lines.groupBy { round(it.x) to it.height }.values.map { same -> Column(same.maxBy { it.x2 }) }

    private val everywhere = columns(lines)
    private val byPage = lines.groupBy { it.page.index }.mapValues { (_, onPage) -> columns(onPage) }

    /** The usual distance between two lines of one paragraph, per text size. */
    private val lineSteps: Map<Double, Double?>

    init {
        val steps = lines.zipWithNext()
            .filter { (a, b) -> a.page === b.page && b.y > a.y && a.sameSize(b.height) && !b.besides(a.x, a.x2) }
            .map { (a, b) -> a to b.y - a.y }
        lineSteps = lines.map { it.height }.distinct()
            .associateWith { h -> steps.filter { (a, _) -> a.sameSize(h) }.minOfOrNull { it.second } }
    }

    fun lineStep(line: TextLine) = lineSteps[line.height]

    /** The right edge of the text column [line] is in: the longest line of its size that shares the column. */
    fun edge(line: TextLine, allPages: Boolean): Double =
        (if (allPages) everywhere else byPage.getValue(line.page.index))
            .map { it.longest }.filter { it.sameSize(line.height) && !it.besides(line.x, line.x2) }
            .maxOfOrNull { it.x2 } ?: line.x2
}

/** Whether [next] is the rest of a line that the page width broke. */
private fun continues(current: Paragraph, next: TextLine, layout: TextLayout): Boolean {
    val last = current.last
    if (!next.sameSize(last.height) || STARTS_ITEM.containsMatchIn(next.text)) return false
    if (RuleTextExtractor.Headings.isSection(current.text) || RuleTextExtractor.Headings.isSection(next.text)) return false
    val startsInside = next.text.first().let { it.isLowerCase() || it == '(' }
    val newPage = last.page !== next.page
    if (newPage) {
        if (!startsInside || next.page.index != last.page.index + 1) return false
    } else {
        val step = next.y - last.y
        val lineStep = layout.lineStep(next) ?: return false
        if (step <= 0 || step > minOf(lineStep * STEP_FACTOR, last.height * MAX_LINE_HEIGHT) || next.besides(last.x, last.x2)) return false
    }

    // Printed lists often have no bullets, so a new ingredient looks like any other line. It is only joined when it
    // starts in lower case and the line before it is about full, compared with the whole document: a page can hold just the list.
    val ingredient = IngredientLineParser.looksLikeIngredient(current.text)
    if (ingredient && !startsInside) return false
    val edge = layout.edge(last, allPages = ingredient || newPage)
    if (startsInside && !ingredient) return last.x2 - last.x > (edge - last.x) * MOSTLY_FULL
    val firstWord = next.words.first()
    val slack = if (ingredient) (edge - last.x) * LIST_SLACK else 0.0
    return last.x2 + WORD_SPACE + (firstWord.x2 - firstWord.x) > edge - slack
}

/** The largest heading on the first page, or the one the document's own title names first ("Plum Pie - The Tin Kettle"). */
private fun titleLine(paragraphs: List<Paragraph>, body: Double, title: String?): Paragraph? {
    val firstPage = paragraphs.first().first.page
    val large = paragraphs.filter {
        it.first.page === firstPage && it.height > 0 && it.height >= body * HEADING_FACTOR && !RuleTextExtractor.Headings.isSection(it.text)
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
private const val SIZE_TOLERANCE = 0.12
private const val MAX_SHIFT = 0.7

/** How much narrower a list in a recipe card can be than the article around it. */
private const val LIST_SLACK = 0.15

/** Bullets and tick boxes, which recipe pages draw in many ways. */
private val LIST_MARK = Regex("^[•·●○◦▪■□▢☐✓-]\\s+")
private val STARTS_ITEM = Regex("^(?:•\\s|step\\s*\\d+\\b|\\d+[.)](?:\\s|$))", RegexOption.IGNORE_CASE)

/** The 1x 2x 3x buttons of a recipe card, on the same line as its heading. */
private val SCALE_BUTTONS = Regex("(?<=^ingredients)(?:\\s+(?:\\d+|½)x)+$", RegexOption.IGNORE_CASE)

/** What Chrome, Firefox and Safari print in the margins: address, date and time, page number, in several orders. */
private const val DATE_TIME = "\\d{1,4}[./-]\\d{1,2}[./-]\\d{1,4},?\\s+\\d{1,2}[:.]\\d{2}\\b.*"
private val PAGE_FURNITURE = listOf(
    Regex("^(?:https?|file)://\\S+(?:\\s+(?:page\\s+)?\\d+\\s*(?:/|of)\\s*\\d+)?$", RegexOption.IGNORE_CASE),
    Regex("^$DATE_TIME$"),
    Regex("^(?:page\\s+)?\\d+(?:\\s*(?:/|of)\\s*\\d+)?(?:\\s+$DATE_TIME)?$", RegexOption.IGNORE_CASE),
)
