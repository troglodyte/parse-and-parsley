package com.recipeapp.app.importing

import com.recipeapp.core.importing.PdfPageRenderer

/** What a page source (scanner, gallery, share sheet) gave: the pages, or a plain-words reason none were taken. Never a quiet subset. */
sealed interface PickResult {
    class Pages(val pages: List<ByteArray>) : PickResult
    class Refused(val message: String) : PickResult
}

/** Shared intake rules for image pages: a page count cap, a total byte budget checked while reading, and no silent drops. */
object PageIntake {
    /** Across all pages of one import; checked as each page is read so a big share never sits fully in memory. */
    const val MAX_TOTAL_BYTES: Long = 60L * 1024 * 1024

    /**
     * Reads every item of [items] with [read] (null = unreadable). Refuses, rather than truncating or skipping, when there
     * are more than [maxPages] items, when any item can't be read, or when the pages together pass [maxBytes].
     * [verb] is how the user got them ("shared", "selected", "scanned").
     */
    fun <T> collect(
        items: List<T>, verb: String = "selected", maxPages: Int = PdfPageRenderer.MAX_PAGES,
        maxBytes: Long = MAX_TOTAL_BYTES, read: (T) -> ByteArray?,
    ): PickResult {
        if (items.isEmpty()) return PickResult.Refused("There were no images to read.")
        if (items.size > maxPages) return PickResult.Refused("You $verb ${items.size} images; at most $maxPages can go into one recipe.")
        val pages = ArrayList<ByteArray>(items.size)
        var total = 0L
        var failed = 0
        for (item in items) {
            val bytes = read(item)
            if (bytes == null) { failed++; continue }
            total += bytes.size
            if (total > maxBytes) return PickResult.Refused("Those images are too large to import together (limit ${maxBytes / (1024 * 1024)} MB). Choose fewer or smaller ones.")
            pages += bytes
        }
        if (failed > 0) return PickResult.Refused("$failed of the ${items.size} images couldn't be read, so nothing was imported.")
        return PickResult.Pages(pages)
    }
}
