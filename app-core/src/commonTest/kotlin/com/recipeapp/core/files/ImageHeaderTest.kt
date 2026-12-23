package com.recipeapp.core.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageHeaderTest {
    private fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun le16(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte())
    private fun le24(v: Int) = byteArrayOf(v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte())
    private fun ascii(s: String) = s.encodeToByteArray()

    @Test
    fun mimeTypeComesFromTheMagicBytes() {
        assertEquals("image/png", ImageHeader.mimeType(png(1, 1)))
        assertEquals("image/gif", ImageHeader.mimeType(gif(1, 1)))
        assertEquals("image/jpeg", ImageHeader.mimeType(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals("image/webp", ImageHeader.mimeType(ascii("RIFF") + be32(0) + ascii("WEBPVP8 ")))
        assertNull(ImageHeader.mimeType(ascii("%PDF-1.7")))
        assertNull(ImageHeader.mimeType(ByteArray(0)))
    }

    private fun png(w: Int, h: Int) =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + be32(13) + ascii("IHDR") + be32(w) + be32(h) + byteArrayOf(8, 6, 0, 0, 0)

    private fun gif(w: Int, h: Int) = ascii("GIF89a") + le16(w) + le16(h) + byteArrayOf(0, 0, 0)

    /** A GIF with a 2-colour global table, a graphic-control extension, then one frame at (left, top) sized fw x fh. */
    private fun gifWithFrame(w: Int, h: Int, left: Int, top: Int, fw: Int, fh: Int) =
        ascii("GIF89a") + le16(w) + le16(h) + byteArrayOf(0x80.toByte(), 0, 0) + ByteArray(6) +
            byteArrayOf(0x21, 0xF9.toByte(), 4, 0, 0, 0, 0, 0) +
            byteArrayOf(0x2C) + le16(left) + le16(top) + le16(fw) + le16(fh) + byteArrayOf(0) +
            byteArrayOf(2, 2, 0x4C, 0x01, 0) + byteArrayOf(0x3B)

    private fun jpeg(w: Int, h: Int) =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte()) +
            byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0, 4, 0, 0) + // APPn with 2 bytes payload
            byteArrayOf(0xFF.toByte(), 0xC2.toByte(), 0, 11, 8, (h ushr 8).toByte(), h.toByte(), (w ushr 8).toByte(), w.toByte(), 1, 1, 0x11, 0)

    private fun riff(chunk: ByteArray) = ascii("RIFF") + le24(chunk.size + 4) + byteArrayOf(0) + ascii("WEBP") + chunk
    private fun webpLossy(w: Int, h: Int) =
        riff(ascii("VP8 ") + le24(10) + byteArrayOf(0) + byteArrayOf(0x10, 0, 0) + byteArrayOf(0x9d.toByte(), 0x01, 0x2a) + le16(w) + le16(h))
    private fun webpLossless(w: Int, h: Int): ByteArray {
        val bits = (w - 1) or ((h - 1) shl 14)
        return riff(ascii("VP8L") + le24(5) + byteArrayOf(0) + byteArrayOf(0x2f) + be32(bits).reversedArray())
    }
    private fun webpExtended(w: Int, h: Int) =
        riff(ascii("VP8X") + le24(10) + byteArrayOf(0) + byteArrayOf(0, 0, 0, 0) + le24(w - 1) + le24(h - 1))

    @Test fun readsDimensionsOfEveryFormat() {
        assertEquals(ImageHeader.Size(640, 480), ImageHeader.size(png(640, 480)))
        assertEquals(ImageHeader.Size(321, 123), ImageHeader.size(gif(321, 123)))
        assertEquals(ImageHeader.Size(1024, 768), ImageHeader.size(jpeg(1024, 768)))
        assertEquals(ImageHeader.Size(300, 200), ImageHeader.size(webpLossy(300, 200)))
        assertEquals(ImageHeader.Size(301, 202), ImageHeader.size(webpLossless(301, 202)))
        assertEquals(ImageHeader.Size(5000, 4000), ImageHeader.size(webpExtended(5000, 4000)))
    }

    @Test fun acceptsNormalImages() {
        listOf(png(800, 600), jpeg(4000, 3000), gif(10, 10), webpLossy(100, 100)).forEach { assertTrue(ImageHeader.isSafe(it)) }
    }

    @Test fun rejectsHugeDeclaredDimensionsWithoutDecoding() {
        assertFalse(ImageHeader.isSafe(png(100_000, 100_000)))
        assertFalse(ImageHeader.isSafe(jpeg(60_000, 60_000)))
        assertFalse(ImageHeader.isSafe(webpExtended(16_000, 16_000)))
        assertFalse(ImageHeader.isSafe(png(Int.MAX_VALUE, Int.MAX_VALUE)), "Long math, no overflow")
        assertFalse(ImageHeader.isSafe(png(0, 10)))
    }

    @Test fun rejectsGarbageTruncatedAndUnknown() {
        assertNull(ImageHeader.size(ByteArray(0)))
        assertNull(ImageHeader.size(byteArrayOf(1, 2, 3)))
        assertNull(ImageHeader.size(png(10, 10).copyOf(20)))
        assertNull(ImageHeader.size(jpeg(10, 10).copyOf(12)))
        assertNull(ImageHeader.size(webpLossy(10, 10).copyOf(25)))
        assertNull(ImageHeader.size(ascii("BM") + ByteArray(40)))
        assertFalse(ImageHeader.isSafe(ByteArray(100) { 0x41 }))
    }

    @Test fun gifFrameLargerThanTheScreenCounts() {
        // A 1x1 logical screen hiding a 60000x60000 frame must not pass.
        assertEquals(ImageHeader.Size(60000, 60000), ImageHeader.size(gifWithFrame(1, 1, 0, 0, 60000, 60000)))
        assertFalse(ImageHeader.isSafe(gifWithFrame(1, 1, 0, 0, 60000, 60000)))
        // An offset frame extends the canvas too.
        assertEquals(ImageHeader.Size(110, 20), ImageHeader.size(gifWithFrame(10, 20, 100, 0, 10, 5)))
        // A normal frame inside the screen keeps the screen size.
        assertEquals(ImageHeader.Size(64, 48), ImageHeader.size(gifWithFrame(64, 48, 0, 0, 64, 48)))
    }

    @Test fun gifFrameSizeIsCheckedEvenWhenTruncated() {
        val bomb = gifWithFrame(1, 1, 0, 0, 60000, 60000)
        assertFalse(ImageHeader.isSafe(bomb.copyOf(bomb.size - 4)))
    }

    @Test
    fun theImagePathAllowsFiftyMegapixelPhotosButTheDefaultDoesNot() {
        val fifty = png(8000, 6250)
        assertFalse(ImageHeader.isSafe(fifty))
        assertTrue(ImageHeader.isSafe(fifty, ImageHeader.MAX_IMAGE_PIXELS))
        assertFalse(ImageHeader.isSafe(png(20000, 10000), ImageHeader.MAX_IMAGE_PIXELS))
    }
}
