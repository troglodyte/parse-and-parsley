package com.recipeapp.app.share

import com.recipeapp.core.markdown.MarkdownBundle

/**
 * Hands a recipe to something outside the app. Android opens the share sheet; the desktop harness copies text to
 * the clipboard and writes the bundle into a folder the user picks. Returns a one-line result for the UI, or null when
 * the platform's own window is feedback enough (Android's share sheet).
 */
interface Sharer {
    fun shareText(title: String, text: String): String?
    fun shareBundle(bundle: MarkdownBundle): String?
}
