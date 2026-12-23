package com.recipeapp.app

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.recipeapp.app.importing.FilePicker
import com.recipeapp.app.importing.PickedFile
import com.recipeapp.app.importing.ShareIntake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** System document picker, through [ActivityResults] (the hosting activity must have called `install`). */
class AndroidFilePicker(private val context: Context) : FilePicker {
    override suspend fun pick(): PickedFile? {
        val uri = ActivityResults.openDocument(
            arrayOf("application/pdf", "text/markdown", "text/plain", "application/zip", "application/octet-stream"),
        ) ?: return null
        return withContext(Dispatchers.IO) { readPicked(context, uri) }
    }
}

/**
 * Reads the bytes and display name behind a content [uri] (picker result or share-sheet stream). Returns null for
 * anything but a foreign `content://` URI (see [ShareIntake.isAcceptableUri]) and for files over [ShareIntake.MAX_BYTES];
 * the read is bounded, never `readBytes` on the whole stream. Also null when the other app's provider fails: it may deny
 * access, have lost the file or throw anything else, and none of that may crash this app.
 */
fun readPicked(context: Context, uri: Uri, fallbackName: String = "shared"): PickedFile? {
    if (!isForeignContent(context, uri)) return null
    return try {
        readFrom(context.contentResolver, uri, fallbackName)
    } catch (_: Exception) {
        null
    }
}

/** True only for a `content://` URI served by another app. */
internal fun isForeignContent(context: Context, uri: Uri): Boolean {
    if (!ShareIntake.isAcceptableUri(uri.scheme, uri.authority, context.packageName)) return false
    // Belt and braces: ask the system which app actually serves this authority, rather than trusting the string.
    val owner = uri.authority?.let { context.packageManager.resolveContentProvider(it, 0)?.packageName }
    return owner != null && owner != context.packageName
}

private fun readFrom(resolver: ContentResolver, uri: Uri, fallbackName: String): PickedFile? {
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment ?: fallbackName
    val bytes = resolver.openInputStream(uri)?.use { input -> ShareIntake.readBounded { input.read(it) } } ?: return null
    return PickedFile(name, bytes)
}
