package com.recipeapp.app

import com.recipeapp.app.ui.decodeImage
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ImageDecodeTest {
    private fun encode(w: Int, h: Int, format: String): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), format, it) }.toByteArray()

    private fun pngHeader(w: Int, h: Int) =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52) +
            java.nio.ByteBuffer.allocate(8).putInt(w).putInt(h).array() + byteArrayOf(8, 6, 0, 0, 0)

    @Test fun decodesNormalPngAndJpeg() {
        assertEquals(12, assertNotNull(decodeImage(encode(12, 7, "png"))).width)
        assertEquals(12, assertNotNull(decodeImage(encode(12, 7, "jpg"))).width)
    }

    @Test fun refusesDeclaredHugeImageWithoutDecoding() = assertNull(decodeImage(pngHeader(100_000, 100_000)))

    @Test fun refusesGarbageAndTruncated() {
        assertNull(decodeImage(ByteArray(64) { 3 }))
        assertNull(decodeImage(encode(12, 7, "png").copyOf(10)))
    }
}
