package com.recipeapp.app.importing

import com.recipeapp.core.importing.ImportSource
import com.recipeapp.core.markdown.MarkdownBundle

class PickedFile(val name: String, val bytes: ByteArray)

/** Lets the user choose one file. Android uses the system document picker, desktop a file dialog. Null = cancelled. */
interface FilePicker {
    suspend fun pick(): PickedFile?
}

/**
 * Chooses the import path from the file name: `.pdf`, `.md`/`.markdown`/`.txt` (text) and `.zip` (our Markdown bundle).
 * Null for anything else. A zip that is not a readable bundle throws; the caller reports it.
 */
fun PickedFile.toImportSource(): ImportSource? = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> ImportSource.PdfBytes(bytes)
    "md", "markdown" -> ImportSource.MarkdownFile(bytes.decodeToString())
    "txt" -> ImportSource.Text(bytes.decodeToString())
    "zip" -> MarkdownBundle.fromZip(bytes).let { ImportSource.MarkdownFile(it.markdown, it.images) }
    else -> null
}

/**
 * A shared link goes to the web path; so does a two-line "page title + link" share (browsers send that).
 * Any other shared text is pasted text.
 */
fun sharedTextSource(text: String): ImportSource {
    val t = text.trim()
    fun isLink(s: String) = (s.startsWith("http://", true) || s.startsWith("https://", true)) && s.none { it.isWhitespace() }
    val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
    return when {
        isLink(t) -> ImportSource.Url(t)
        lines.size == 2 && isLink(lines[1]) -> ImportSource.Url(lines[1])
        else -> ImportSource.Text(t)
    }
}
