package com.recipeapp.importer.model

private const val LINE_Y_TOLERANCE = 3.0

/** PDF words joined into text lines: same page and |Δy| < 3 share a line, left to right, pages and lines top to bottom. */
fun ImportDocument.readingOrderText(): String =
    pages.sortedBy { it.index }.flatMap { page ->
        val lines = mutableListOf<MutableList<Word>>()
        for (w in page.words.sortedBy { it.y }) {
            val line = lines.lastOrNull()
            if (line != null && w.y - line.first().y < LINE_Y_TOLERANCE) line += w else lines += mutableListOf(w)
        }
        lines.map { l -> l.sortedBy { it.x }.joinToString(" ") { it.text } }
    }.joinToString("\n")
