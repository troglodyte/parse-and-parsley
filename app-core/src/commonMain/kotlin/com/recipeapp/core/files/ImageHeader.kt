package com.recipeapp.core.files

import com.recipeapp.importer.pdf.PdfImageLimits

/**
 * Reads the declared pixel size from an image's header without decoding it, so a small file that declares a huge
 * bitmap (a decompression bomb) can be refused before anything allocates. Supports PNG, JPEG, GIF and WebP;
 * anything else, or a truncated header, yields null. Pure Kotlin, no platform APIs.
 */
object ImageHeader {
    data class Size(val width: Int, val height: Int)

    /** Same pixel budget as images taken from PDFs. */
    const val MAX_PIXELS: Long = PdfImageLimits.MAX_PIXELS

    /**
     * Higher budget for the camera/gallery import path only (50 MP phone photos). Every decoder on that path must
     * subsample before allocating: the scalers do; everything after them works on the already-scaled pages.
     */
    const val MAX_IMAGE_PIXELS: Long = 120_000_000L

    /** True when the format is known, the header is complete and width * height is within [maxPixels] (default [MAX_PIXELS]). */
    fun isSafe(bytes: ByteArray, maxPixels: Long = MAX_PIXELS): Boolean {
        val s = size(bytes) ?: return false
        return s.width > 0 && s.height > 0 && s.width.toLong() * s.height <= maxPixels
    }

    /** The MIME type from the file's magic bytes (PNG, JPEG, GIF or WebP), or null. Never trust a declared type. */
    fun mimeType(b: ByteArray): String? = when {
        isPng(b) -> "image/png"
        b.ascii(0, "GIF8") -> "image/gif"
        b.size >= 3 && b.u(0) == 0xFF && b.u(1) == 0xD8 && b.u(2) == 0xFF -> "image/jpeg"
        b.ascii(0, "RIFF") && b.ascii(8, "WEBP") -> "image/webp"
        else -> null
    }

    fun size(b: ByteArray): Size? = when {
        isPng(b) -> if (b.size >= 24 && b.ascii(12, "IHDR")) Size(b.be32(16), b.be32(20)) else null
        b.ascii(0, "GIF8") -> gif(b)
        b.size >= 2 && b.u(0) == 0xFF && b.u(1) == 0xD8 -> jpeg(b)
        b.ascii(0, "RIFF") && b.ascii(8, "WEBP") -> webp(b)
        else -> null
    }

    private fun isPng(b: ByteArray) = b.size >= 8 && b.u(0) == 0x89 && b.ascii(1, "PNG") && b.u(4) == 0x0D && b.u(5) == 0x0A && b.u(6) == 0x1A && b.u(7) == 0x0A

    private fun jpeg(b: ByteArray): Size? {
        var i = 2
        while (i + 3 < b.size) {
            if (b.u(i) != 0xFF) return null
            val marker = b.u(i + 1)
            if (marker == 0xFF) { i++; continue }                       // fill byte
            if (marker == 0x01 || marker in 0xD0..0xD9) { i += 2; continue } // standalone, no length
            val length = b.be(i + 2, 2)
            val isSof = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
            if (isSof) return if (i + 9 <= b.size && length >= 8) Size(b.be(i + 7, 2), b.be(i + 5, 2)) else null
            if (marker == 0xDA) return null                             // scan data starts, no frame header seen
            i += 2 + length
        }
        return null
    }

    /**
     * The logical screen size, grown to cover every frame descriptor found. A frame may be larger than the screen,
     * so the screen alone would let a 1x1 GIF hide a 65535x65535 frame. Stops at the trailer or the end of the bytes
     * (decoders render truncated GIFs too, so frames seen before truncation still count).
     */
    private fun gif(b: ByteArray): Size? {
        if (b.size < 13) return null
        var w = b.le(6, 2)
        var h = b.le(8, 2)
        var i = 13 + colorTable(b.u(10))
        fun skipSubBlocks() { while (i < b.size) { val n = b.u(i); i += 1 + n; if (n == 0) return } }
        while (i < b.size) {
            when (b.u(i)) {
                0x21 -> { i += 2; skipSubBlocks() }                            // extension: introducer, label, sub-blocks
                0x2C -> {                                                      // image descriptor
                    if (i + 10 > b.size) break
                    w = maxOf(w, b.le(i + 1, 2) + b.le(i + 5, 2))
                    h = maxOf(h, b.le(i + 3, 2) + b.le(i + 7, 2))
                    i += 10 + colorTable(b.u(i + 9)) + 1                       // + LZW minimum code size
                    skipSubBlocks()
                }
                else -> break                                                  // 0x3B trailer, or garbage
            }
        }
        return Size(w, h)
    }

    /** Bytes in a GIF colour table given the packed field: present if bit 7 is set, 3 * 2^(n+1) bytes. */
    private fun colorTable(packed: Int) = if (packed and 0x80 != 0) 3 * (1 shl ((packed and 0x07) + 1)) else 0

    private fun webp(b: ByteArray): Size? {
        return when {
            b.ascii(12, "VP8 ") -> if (b.size >= 30 && b.u(23) == 0x9D && b.u(24) == 0x01 && b.u(25) == 0x2A) Size(b.le(26, 2) and 0x3FFF, b.le(28, 2) and 0x3FFF) else null
            b.ascii(12, "VP8L") -> if (b.size >= 25 && b.u(20) == 0x2F) {
                val bits = b.le(21, 4)
                Size((bits and 0x3FFF) + 1, ((bits ushr 14) and 0x3FFF) + 1)
            } else null
            b.ascii(12, "VP8X") -> if (b.size >= 30) Size(b.le(24, 3) + 1, b.le(27, 3) + 1) else null
            else -> null
        }
    }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF
    private fun ByteArray.be(i: Int, n: Int) = (0 until n).fold(0) { acc, k -> (acc shl 8) or u(i + k) }
    private fun ByteArray.be32(i: Int) = be(i, 4)
    private fun ByteArray.le(i: Int, n: Int) = (n - 1 downTo 0).fold(0) { acc, k -> (acc shl 8) or u(i + k) }
    private fun ByteArray.ascii(i: Int, s: String) = size >= i + s.length && s.indices.all { this[i + it].toInt() == s[it].code }
}
