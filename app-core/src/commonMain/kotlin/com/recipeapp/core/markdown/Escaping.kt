package com.recipeapp.core.markdown

/*
 * Line-start escaping. A line is escaped by prefixing one backslash when its start would change the
 * Markdown meaning. Unescaping removes the backslash only when the rest needs escaping, so the two are
 * exact inverses and a hand-written `\*` is left alone.
 */

private val listItemTrigger =
    Regex("""^(\\|#|>|[-*+](\s|$)|\d+[.)](\s|$)|!\[|\[[ xX]]|---|===|```|~~~|\|)""")
private val textBlockTrigger = Regex("""^(\\|#|!\[)""")

/** [listItem] true for ingredient and step text; false for description and notes lines. */
internal fun escapeLine(line: String, listItem: Boolean): String =
    if ((if (listItem) listItemTrigger else textBlockTrigger).containsMatchIn(line)) "\\$line" else line

internal fun unescapeLine(line: String, listItem: Boolean): String =
    if (line.startsWith("\\") && (if (listItem) listItemTrigger else textBlockTrigger).containsMatchIn(line.substring(1))) {
        line.substring(1)
    } else {
        line
    }

internal fun escapeBlock(text: String): String = text.lines().joinToString("\n") { escapeLine(it, listItem = false) }

internal fun unescapeBlock(text: String): String = text.lines().joinToString("\n") { unescapeLine(it, listItem = false) }
