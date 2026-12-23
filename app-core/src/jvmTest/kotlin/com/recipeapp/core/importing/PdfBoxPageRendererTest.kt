package com.recipeapp.core.importing

import java.io.File
import javax.imageio.ImageIO
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PdfBoxPageRendererTest {
    private fun atk(name: String): ByteArray {
        val f = File(System.getProperty("corpus.dir"), "sources/atk/$name")
        assumeTrue(f.isFile, "corpus sources missing: see corpus/README.md")
        return f.readBytes()
    }

    @Test
    fun twoPagePdfGivesTwoPngsAboutTheTargetWidth() {
        val pngs = PdfBoxPageRenderer().render(atk("French_Onion_White_Bean_Bake.pdf"))
        assertEquals(2, pngs.size)
        for (png in pngs) {
            val img = ImageIO.read(png.inputStream())
            assertTrue(kotlin.math.abs(img.width - PdfPageRenderer.WIDTH_PX) <= 2, "width ${img.width}")
            assertTrue(img.height > img.width / 2)
        }
    }

    @Test
    fun pageCountIsCapped() {
        val bytes = org.apache.pdfbox.pdmodel.PDDocument().use { d ->
            repeat(PdfPageRenderer.MAX_PAGES + 3) { d.addPage(org.apache.pdfbox.pdmodel.PDPage()) }
            java.io.ByteArrayOutputStream().also { d.save(it) }.toByteArray()
        }
        assertEquals(PdfPageRenderer.MAX_PAGES, PdfBoxPageRenderer().render(bytes).size)
    }
}
