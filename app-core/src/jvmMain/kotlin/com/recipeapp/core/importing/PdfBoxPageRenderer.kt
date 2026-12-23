package com.recipeapp.core.importing

import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** Desktop [PdfPageRenderer] using PDFBox [PDFRenderer]. */
class PdfBoxPageRenderer : PdfPageRenderer {
    override fun render(bytes: ByteArray): List<ByteArray> =
        Loader.loadPDF(bytes).use { pdf ->
            val renderer = PDFRenderer(pdf)
            (0 until minOf(pdf.numberOfPages, PdfPageRenderer.MAX_PAGES)).mapNotNull { i ->
                val box = pdf.getPage(i).cropBox
                val scale = PdfPageRenderer.scaleFor(box.width, box.height) ?: return@mapNotNull null
                val out = ByteArrayOutputStream()
                ImageIO.write(renderer.renderImage(i, scale), "png", out)
                out.toByteArray()
            }
        }
}
