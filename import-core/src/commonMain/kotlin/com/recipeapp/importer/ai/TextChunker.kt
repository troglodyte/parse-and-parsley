package com.recipeapp.importer.ai

/**
 * Splits text into the fewest consecutive chunks that each satisfy [fits]. Cuts fall at paragraph (blank line)
 * boundaries where possible, then at line boundaries, then between words. Every non-blank line of the input ends up
 * in exactly one chunk, in order.
 */
object TextChunker {
    suspend fun chunk(text: String, fits: suspend (String) -> Boolean): List<String> {
        val paragraphs = text.trim().split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        return pack(paragraphs, "\n\n", fits) { para -> pack(para.lines().filter { it.isNotBlank() }, "\n", fits) { line -> pack(line.split(' '), " ", fits) { word -> listOf(word) } } }
    }

    /** Greedily joins [pieces] with [sep]; a piece that does not fit alone is broken down with [split]. */
    private suspend fun pack(
        pieces: List<String>,
        sep: String,
        fits: suspend (String) -> Boolean,
        split: suspend (String) -> List<String>,
    ): List<String> {
        val out = mutableListOf<String>()
        var current: String? = null
        for (piece in pieces) {
            val candidate = current?.let { it + sep + piece } ?: piece
            when {
                fits(candidate) -> current = candidate
                current != null && fits(piece) -> { out += current; current = piece }
                else -> {
                    current?.let { out += it }
                    current = null
                    out += split(piece)
                }
            }
        }
        current?.let { out += it }
        return out
    }
}
