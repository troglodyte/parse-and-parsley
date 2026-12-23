package com.recipeapp.app.importing

import com.recipeapp.core.files.ImageHeader
import com.recipeapp.core.importing.ImportSource
import com.recipeapp.core.markdown.MarkdownBundle

/**
 * Rules for files that arrive from outside the app (share sheet, picker). Pure, so they are tested on the JVM.
 * Everything here treats the sender as untrusted.
 */
object ShareIntake {
    /** Largest file we read into memory. */
    const val MAX_BYTES = 25 * 1024 * 1024

    /**
     * Longest text taken, shared or typed, in characters: many times a long recipe. Much more freezes the text field,
     * and Android crashes an app whose saved state, which holds the text, nears 1 MB.
     */
    const val MAX_TEXT_CHARS = 100_000
    const val TEXT_TOO_LONG = "That text is too long (more than 100,000 characters). Try again with just the recipe."

    /**
     * True only for a `content://` URI that belongs to another app. `file://` and every other scheme are refused,
     * and so is any authority that is ours ([ownPackage] or one of [ownAuthorities], e.g. our FileProvider) and any
     * authority with a `userinfo@` prefix. On Android, also check the resolved provider's package (see `readPicked`).
     */
    fun isAcceptableUri(scheme: String?, authority: String?, ownPackage: String, ownAuthorities: Set<String> = emptySet()): Boolean {
        if (scheme == null || !scheme.equals("content", ignoreCase = true)) return false
        val a = authority?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        // Android reads "userId@authority" as a user prefix, so "0@ours.fileprovider" would still reach our own provider.
        if ('@' in a) return false
        val own = ownPackage.lowercase()
        return a != own && !a.startsWith(own) && ownAuthorities.none { it.equals(a, ignoreCase = true) }
    }

    enum class Kind { PDF, ZIP, IMAGE, TEXT }

    /** Decided by the first bytes, never by the declared type or the name: `%PDF-` is a PDF, `PK\u0003\u0004` a zip, a JPEG/PNG/WebP header an image, the rest text. */
    fun sniff(head: ByteArray): Kind = when {
        head.startsWith("%PDF-".encodeToByteArray()) -> Kind.PDF
        head.startsWith(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) -> Kind.ZIP
        ImageHeader.mimeType(head) in IMAGE_TYPES -> Kind.IMAGE
        else -> Kind.TEXT
    }

    private val IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/webp")

    /**
     * Reads everything [read] gives (it fills the buffer and returns the count, -1 at the end), but stops and returns
     * null as soon as more than [max] bytes would be needed.
     */
    fun readBounded(max: Int = MAX_BYTES, read: (ByteArray) -> Int): ByteArray? {
        val buffer = ByteArray(64 * 1024)
        var out = ByteArray(minOf(max + 1, 64 * 1024))
        var size = 0
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            if (n == 0) continue
            if (size.toLong() + n > max) return null
            if (size + n > out.size) out = out.copyOf(maxOf(out.size * 2, size + n).coerceAtMost(max + 1))
            buffer.copyInto(out, size, 0, n)
            size += n
        }
        return out.copyOf(size)
    }

    private fun ByteArray.startsWith(prefix: ByteArray) =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}

/** A shared file's source, chosen by its bytes (see [ShareIntake.sniff]). A bad zip throws; the caller drops it. */
fun PickedFile.sniffedImportSource(): ImportSource = when (ShareIntake.sniff(bytes)) {
    ShareIntake.Kind.PDF -> ImportSource.PdfBytes(bytes)
    ShareIntake.Kind.ZIP -> MarkdownBundle.fromZip(bytes).let { ImportSource.MarkdownFile(it.markdown, it.images) }
    ShareIntake.Kind.IMAGE -> ImportSource.Images(listOf(bytes))
    ShareIntake.Kind.TEXT -> ImportSource.MarkdownFile(bytes.decodeToString())
}
