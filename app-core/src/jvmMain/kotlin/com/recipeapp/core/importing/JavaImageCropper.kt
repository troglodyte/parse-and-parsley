package com.recipeapp.core.importing

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Desktop and test [ImageCropper] using `javax.imageio`; output is JPEG on a white background (no alpha). */
class JavaImageCropper(private val quality: Float = 0.9f) : ImageCropper {
    override fun crop(image: ByteArray, rect: CropRect): ByteArray? {
        val src = try { ImageIO.read(ByteArrayInputStream(image)) } catch (e: Exception) { null } ?: return null
        val x = (rect.left * src.width).toInt().coerceIn(0, src.width - 1)
        val y = (rect.top * src.height).toInt().coerceIn(0, src.height - 1)
        val w = ((rect.right * src.width).toInt() - x).coerceIn(1, src.width - x)
        val h = ((rect.bottom * src.height).toInt() - y).coerceIn(1, src.height - y)
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            color = java.awt.Color.WHITE
            fillRect(0, 0, w, h)
            drawImage(src, 0, 0, w, h, x, y, x + w, y + h, null)
            dispose()
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val param = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
        val bytes = ByteArrayOutputStream()
        try {
            ImageIO.createImageOutputStream(bytes).use { stream -> writer.output = stream; writer.write(null, IIOImage(out, null, null), param) }
        } finally { writer.dispose() }
        return bytes.toByteArray()
    }
}
