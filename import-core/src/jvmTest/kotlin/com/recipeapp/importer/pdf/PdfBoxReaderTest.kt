package com.recipeapp.importer.pdf

import com.recipeapp.importer.corpusFile
import com.recipeapp.importer.model.SourceKind
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PdfBoxReaderTest {
    private val reader = PdfBoxReader()

    @Test
    fun readsAtkWordsWithPositions() {
        val doc = reader.read(corpusFile("atk/Sausage_and_White_Bean_Soup_1.pdf"))
        assertEquals(SourceKind.PDF, doc.kind)
        assertEquals(1, doc.pages.size)
        val words = doc.pages[0].words
        val ingredients = words.first { it.text == "Ingredients" }
        val instructions = words.first { it.text == "Instructions" }
        assertTrue(abs(ingredients.y - instructions.y) <= 3, "y ${ingredients.y} vs ${instructions.y}")
        assertTrue(instructions.x > ingredients.x + 150, "x ${ingredients.x} vs ${instructions.x}")
        assertTrue(ingredients.x2 > ingredients.x)
    }

    @Test
    fun extractsEmbeddedPhoto() {
        val doc = reader.read(corpusFile("atk/Sausage_and_White_Bean_Soup_1.pdf"))
        assertEquals(1, doc.images.size)
        val image = doc.images[0]
        assertTrue(image.mimeType == "image/png" || image.mimeType == "image/jpeg")
        val decoded = ImageIO.read(image.bytes!!.inputStream())
        assertEquals(488, decoded.width)
    }

    @Test
    fun twoPagePdfKeepsPageIndex() {
        val doc = reader.read(corpusFile("atk/French_Onion_White_Bean_Bake.pdf"))
        assertEquals(2, doc.pages.size)
        assertEquals(listOf(0, 1), doc.pages.map { it.index })
        assertTrue(doc.pages.all { it.words.isNotEmpty() })
    }

    @Test
    fun wordsAreWellFormedAndPerPage() {
        val doc = reader.read(corpusFile("atk/French_Onion_White_Bean_Bake.pdf"))
        for (page in doc.pages) {
            for (w in page.words) {
                assertTrue(w.text.isNotEmpty() && w.text.none { it.isWhitespace() }, "bad word '${w.text}'")
                assertTrue(w.x2 > w.x, "x2<=x for ${w.text}")
                assertTrue(w.y2 <= w.y, "y2>y for ${w.text}")
                assertTrue(w.y in 0.0..page.height, "y ${w.y} outside page ${page.index} height ${page.height}")
            }
        }
    }

    @Test
    fun scannedPdfNeedsOcr() {
        val doc = reader.read(blankScanPdf())
        assertTrue(doc.needsOcr)
        assertTrue(doc.pages.all { it.words.isEmpty() })
        assertEquals(1, doc.images.size)
    }

    @Test
    fun undecodableImageIsSkippedAndTextStillRead() {
        val doc = reader.read(pdfWithBrokenImage())
        assertEquals(listOf("Ingredients"), doc.pages[0].words.map { it.text })
        assertEquals(listOf("p0-img1"), doc.images.map { it.id })
    }

    /** One JPX image whose stream is garbage, then one good image, then a line of text. */
    private fun pdfWithBrokenImage(): ByteArray {
        val bytes = ByteArrayOutputStream()
        PDDocument().use { pdf ->
            val page = PDPage()
            pdf.addPage(page)
            val broken = PDImageXObject(pdf, ByteArrayInputStream(ByteArray(64) { 7 }), COSName.JPX_DECODE, 10, 10, 8, PDDeviceRGB.INSTANCE)
            val good = LosslessFactory.createFromImage(pdf, BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB))
            PDPageContentStream(pdf, page).use {
                it.drawImage(broken, 0f, 0f, 20f, 20f)
                it.drawImage(good, 30f, 0f, 20f, 20f)
                it.beginText()
                it.setFont(PDType1Font(Standard14Fonts.FontName.HELVETICA), 12f)
                it.newLineAtOffset(72f, 700f)
                it.showText("Ingredients")
                it.endText()
            }
            pdf.save(bytes)
        }
        return bytes.toByteArray()
    }

    private fun blankScanPdf(): ByteArray {
        val bytes = ByteArrayOutputStream()
        PDDocument().use { pdf ->
            val page = PDPage()
            pdf.addPage(page)
            val img = BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB)
            PDPageContentStream(pdf, page).use {
                it.drawImage(LosslessFactory.createFromImage(pdf, img), 0f, 0f, 200f, 200f)
            }
            pdf.save(bytes)
        }
        return bytes.toByteArray()
    }
}
