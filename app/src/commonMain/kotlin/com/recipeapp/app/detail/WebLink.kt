package com.recipeapp.app.detail

/**
 * Returns [url] (trimmed) only if it is safe to hand to the platform URI opener:
 * an http(s) URL with a host and no whitespace or control characters.
 * Source URLs come from imported files, so anything else (file:, intent:, content:,
 * javascript:) is shown as plain text instead of being opened.
 */
fun openableWebUrl(url: String): String? {
    val u = url.trim()
    if (u.any { it.isWhitespace() || it.isISOControl() }) return null
    val rest = when {
        u.startsWith("https://", ignoreCase = true) -> u.substring(8)
        u.startsWith("http://", ignoreCase = true) -> u.substring(7)
        else -> return null
    }
    val host = rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
    return if (host.isEmpty()) null else u
}
