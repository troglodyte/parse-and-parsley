package com.recipeapp.importer.pdf

import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Page
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Word
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * Reads a PDF into an [ImportDocument] with positioned words and embedded raster images.
 *
 * Coordinate convention for [Word]: PDF points, origin at the top-left of the page,
 * y growing downward, and `y` values are per page (never cumulative across pages).
 * - `x` / `x2`: left / right edge of the word.
 * - `y`: text baseline.
 * - `y2`: top of the glyphs (`y - glyph height`), so `y2 <= y`.
 *
 * Page width/height come from the crop box (the frame text coordinates are relative to);
 * `/Rotate` is not handled.
 *
 * Images are returned in page order with ids `p{page}-img{n}`. DCT (JPEG) images keep their
 * original bytes as `image/jpeg` (only when DCT is the sole filter); all others are re-encoded as `image/png`.
 */
class PdfBoxReader {
    fun read(bytes: ByteArray): ImportDocument =
        Loader.loadPDF(bytes).use { pdf ->
            val stripper = WordCollector()
            stripper.getText(pdf)
            val pages = pdf.pages.mapIndexed { i, page ->
                Page(i, page.cropBox.width.toDouble(), page.cropBox.height.toDouble(), stripper.wordsByPage[i].orEmpty())
            }
            ImportDocument(
                kind = SourceKind.PDF,
                sourceUrl = null,
                title = pdf.documentInformation?.title?.takeIf { it.isNotBlank() },
                pages = pages,
                plainText = null,
                images = extractImages(pdf),
                structuredData = emptyList(),
                needsOcr = pages.all { it.words.isEmpty() },
            )
        }

    private fun extractImages(pdf: PDDocument): List<ImageRef> =
        pdf.pages.asSequence().flatMapIndexed { pageIndex, page ->
            val resources = page.resources ?: return@flatMapIndexed emptySequence()
            resources.xObjectNames.asSequence()
                .mapNotNull { resources.getXObject(it) as? PDImageXObject }
                .mapIndexedNotNull { n, image ->
                    if (!PdfImageLimits.allows(image.width, image.height, image.cosObject.length)) return@mapIndexedNotNull null
                    // Images are optional extras: one that cannot be decoded (JPX, JBIG2, corrupt) is skipped
                    // rather than failing a PDF whose text is fine.
                    try {
                        toImageRef("p$pageIndex-img$n", image)
                    } catch (e: Exception) {
                        null
                    }
                }
        }.take(PdfImageLimits.MAX_IMAGES).toList()

    private fun toImageRef(id: String, image: PDImageXObject): ImageRef {
        val isJpeg = image.stream.filters == listOf(COSName.DCT_DECODE)
        if (isJpeg) {
            image.cosObject.createRawInputStream().use { raw ->
                return ImageRef(id, "image/jpeg", raw.readBytes(), null)
            }
        }
        val out = ByteArrayOutputStream()
        ImageIO.write(image.image, "png", out)
        return ImageRef(id, "image/png", out.toByteArray(), null)
    }

    private class WordCollector : PDFTextStripper() {
        val wordsByPage = mutableMapOf<Int, MutableList<Word>>()

        override fun writeString(text: String, positions: List<TextPosition>) {
            // Split on the positions' own unicode (a ligature is one position but several chars,
            // so `text` and `positions` can differ in length).
            val out = wordsByPage.getOrPut(currentPageNo - 1) { mutableListOf() }
            var run = mutableListOf<TextPosition>()
            fun flush() {
                if (run.isNotEmpty()) out += wordOf(run.joinToString("") { it.unicode }, run)
                run = mutableListOf()
            }
            for (p in positions) {
                if (p.unicode.isNullOrBlank()) flush() else run += p
            }
            flush()
        }

        private fun wordOf(text: String, p: List<TextPosition>): Word {
            val last = p.last()
            val baseline = p.first().yDirAdj.toDouble()
            return Word(
                text = text,
                x = p.first().xDirAdj.toDouble(),
                x2 = (last.xDirAdj + last.widthDirAdj).toDouble(),
                y = baseline,
                y2 = baseline - p.maxOf { it.heightDir }.toDouble(),
            )
        }
    }
}
