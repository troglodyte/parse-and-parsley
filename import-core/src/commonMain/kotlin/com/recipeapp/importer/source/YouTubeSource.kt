package com.recipeapp.importer.source

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.SourceKind

object YouTubeSource {
    private val idPattern = Regex("^[A-Za-z0-9_-]{11}$")
    private val urlPattern = Regex("^https?://([^/?#]+)([^?#]*)(?:\\?([^#]*))?", RegexOption.IGNORE_CASE)

    fun videoId(url: String): String? {
        val m = urlPattern.find(url.trim()) ?: return null
        val host = m.groupValues[1].lowercase().removePrefix("www.").removePrefix("m.")
        val segments = m.groupValues[2].split('/').filter { it.isNotEmpty() }
        val id = when (host) {
            "youtu.be" -> segments.firstOrNull()
            "youtube.com", "music.youtube.com" -> when (segments.firstOrNull()) {
                "watch" -> m.groupValues[3].split('&').firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
                "shorts", "embed", "live" -> segments.getOrNull(1)
                else -> null
            }
            else -> null
        }
        return id?.takeIf { idPattern.matches(it) }
    }

    /** [url] is canonicalised to `watch?v=<id>`; an unrecognised URL is kept as given. */
    fun fromMetadata(url: String, title: String, description: String): ImportDocument =
        ImportDocument(
            kind = SourceKind.YOUTUBE,
            sourceUrl = videoId(url)?.let { "https://www.youtube.com/watch?v=$it" } ?: url,
            title = title,
            pages = emptyList(),
            plainText = description,
            images = emptyList(),
            structuredData = emptyList(),
            needsOcr = false,
        )
}
