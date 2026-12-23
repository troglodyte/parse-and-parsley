package com.recipeapp.core.importing

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.ImageReader

/** Desktop and test [ImageScaler] using `javax.imageio`. WebP has no JVM decoder here, so it yields null. */
class JavaImageScaler(private val quality: Float = 0.85f) : ImageScaler {
    override fun scale(image: ByteArray, maxWidth: Int, maxHeight: Int): ByteArray? {
        val src = readSubsampled(image, maxWidth, maxHeight) ?: return null
        val factor = minOf(1.0, maxWidth.toDouble() / src.width, maxHeight.toDouble() / src.height)
        val w = maxOf(1, (src.width * factor).toInt())
        val h = maxOf(1, (src.height * factor).toInt())
        // JPEG has no alpha: draw on white so transparent PNG screenshots don't turn black.
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            color = java.awt.Color.WHITE
            fillRect(0, 0, w, h)
            drawImage(src, 0, 0, w, h, null)
            dispose()
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val param = writer.defaultWriteParam.apply {
            compressionMode = ImageWriteParam.MODE_EXPLICIT
            compressionQuality = quality
        }
        val bytes = ByteArrayOutputStream()
        try {
            ImageIO.createImageOutputStream(bytes).use { stream ->
                writer.output = stream
                writer.write(null, IIOImage(out, null, null), param)
            }
        } finally { writer.dispose() }
        return bytes.toByteArray()
    }

    /**
     * Decodes with source subsampling so a very large photo (see `ImageHeader.MAX_IMAGE_PIXELS`) is never held at full
     * size: the step is the largest integer that keeps the result at least as big as the target box.
     */
    private fun readSubsampled(image: ByteArray, maxWidth: Int, maxHeight: Int): BufferedImage? = try {
        ImageIO.createImageInputStream(ByteArrayInputStream(image))?.use { stream ->
            val reader: ImageReader = ImageIO.getImageReaders(stream).asSequence().firstOrNull() ?: return null
            try {
                reader.setInput(stream, true, true)
                val step = minOf(reader.getWidth(0) / maxWidth, reader.getHeight(0) / maxHeight).coerceAtLeast(1)
                val param = reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) }
                reader.read(0, param)
            } finally { reader.dispose() }
        }
    } catch (e: Exception) { null }
}
