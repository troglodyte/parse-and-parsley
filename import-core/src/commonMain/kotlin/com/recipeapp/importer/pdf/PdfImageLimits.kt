package com.recipeapp.importer.pdf

/** Bounds on embedded images taken from a PDF, which is untrusted input: images beyond these are skipped. */
object PdfImageLimits {
    const val MAX_IMAGES = 20
    /** Checked before decoding: a 1 KB stream can declare a huge bitmap. 25 MP is ~100 MB as ARGB. */
    const val MAX_PIXELS = 25_000_000L
    const val MAX_ENCODED_BYTES = 10L * 1024 * 1024

    fun allows(width: Int, height: Int, encodedBytes: Long): Boolean =
        width > 0 && height > 0 && width.toLong() * height <= MAX_PIXELS && encodedBytes in 0..MAX_ENCODED_BYTES
}
