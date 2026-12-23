package com.recipeapp.core.importing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.File

/** Android [PdfPageRenderer] using the platform [PdfRenderer] (needs a file, so the bytes go to a temp file). */
class AndroidPdfPageRenderer(private val context: Context) : PdfPageRenderer {
    override fun render(bytes: ByteArray): List<ByteArray> {
        val file = File.createTempFile("render", ".pdf", context.cacheDir)
        try {
            file.writeBytes(bytes)
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    return (0 until minOf(renderer.pageCount, PdfPageRenderer.MAX_PAGES)).mapNotNull { i ->
                        renderer.openPage(i).use { page ->
                            val scale = PdfPageRenderer.scaleFor(page.width.toFloat(), page.height.toFloat()) ?: return@mapNotNull null
                            val width = (page.width * scale).toInt().coerceIn(1, PdfPageRenderer.WIDTH_PX)
                            val height = (page.height * scale).toInt().coerceIn(1, PdfPageRenderer.MAX_HEIGHT_PX)
                            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(Color.WHITE) // PdfRenderer leaves unpainted areas transparent
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); bitmap.recycle() }.toByteArray()
                        }
                    }
                }
            }
        } finally {
            file.delete()
        }
    }
}
