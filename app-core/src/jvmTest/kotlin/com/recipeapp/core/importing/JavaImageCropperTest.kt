package com.recipeapp.core.importing

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JavaImageCropperTest {
    /** 100x50: left half red, right half blue. */
    private fun png(): ByteArray {
        val img = BufferedImage(100, 50, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 100) for (y in 0 until 50) img.setRGB(x, y, if (x < 50) Color.RED.rgb else Color.BLUE.rgb)
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test fun cropsTheRequestedAreaToJpeg() {
        val out = JavaImageCropper().crop(png(), CropRect(0.5f, 0f, 1f, 0.5f))!!
        assertEquals(0xFF.toByte(), out[0]); assertEquals(0xD8.toByte(), out[1])
        val img = ImageIO.read(ByteArrayInputStream(out))
        assertEquals(50, img.width); assertEquals(25, img.height)
        val c = Color(img.getRGB(25, 12))
        assertTrue(c.blue > 200 && c.red < 60, "right half is blue: $c")
    }

    @Test fun fullRectKeepsTheSize() {
        val img = ImageIO.read(ByteArrayInputStream(JavaImageCropper().crop(png(), CropRect.FULL)!!))
        assertEquals(100, img.width); assertEquals(50, img.height)
    }

    @Test fun undecodableBytesGiveNull() = assertNull(JavaImageCropper().crop(byteArrayOf(1, 2, 3), CropRect.FULL))

    @Test fun badRectsAreRejected() {
        assertFailsWith<IllegalArgumentException> { CropRect(0.5f, 0f, 0.5f, 1f) }
        assertFailsWith<IllegalArgumentException> { CropRect(-0.1f, 0f, 1f, 1f) }
    }
}
