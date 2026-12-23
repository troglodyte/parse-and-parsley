package com.recipeapp.importer.pdf

import android.content.Context
import android.graphics.Bitmap
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Page
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Word
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.ByteArrayOutputStream

/**
 * Android twin of the JVM `PdfBoxReader`: same [ImportDocument] contract and word coordinate convention
 * (PDF points, top-left origin, per-page y), built on pdfbox-android (a PDFBox 2.x port, hence the
 * separate class: package names and a few APIs differ from PDFBox 3).
 * Initialises pdfbox-android's resource loader from [context] before first use.
 */
class AndroidPdfBoxReader(context: Context) {
    private val appContext = context.applicationContext ?: context

    fun read(bytes: ByteArray): ImportDocument {
        PDFBoxResourceLoader.init(appContext)
        return PDDocument.load(bytes).use { pdf ->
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
    }

    private fun extractImages(pdf: PDDocument): List<ImageRef> =
        pdf.pages.asSequence().flatMapIndexed { pageIndex, page ->
            val resources = page.resources ?: return@flatMapIndexed emptySequence()
            resources.xObjectNames.asSequence()
                .mapNotNull { resources.getXObject(it) as? PDImageXObject }
                .mapIndexedNotNull { n, image ->
                    if (!PdfImageLimits.allows(image.width, image.height, image.cosObject.length)) return@mapIndexedNotNull null
                    // Optional extras: skip an image that cannot be decoded rather than fail the PDF.
                    try {
                        toImageRef("p$pageIndex-img$n", image)
                    } catch (e: Exception) {
                        null
                    }
                }
        }.take(PdfImageLimits.MAX_IMAGES).toList()

    private fun toImageRef(id: String, image: PDImageXObject): ImageRef {
        if (image.cosObject.filters.let { it is COSName && it == COSName.DCT_DECODE }) {
            image.cosObject.createRawInputStream().use { raw ->
                return ImageRef(id, "image/jpeg", raw.readBytes(), null)
            }
        }
        val out = ByteArrayOutputStream()
        val bitmap = image.image
        try { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) } finally { bitmap.recycle() }
        return ImageRef(id, "image/png", out.toByteArray(), null)
    }

    private companion object {
        /** PDFBox 2 leaves Latin ligature glyphs (U+FB00..FB06) as one character; PDFBox 3 gives the plain letters. */
        val LIGATURES = mapOf('\uFB00' to "ff", '\uFB01' to "fi", '\uFB02' to "fl", '\uFB03' to "ffi", '\uFB04' to "ffl", '\uFB05' to "st", '\uFB06' to "st")

        /** PDFBox 2 keeps the superscript numerator of ATK fractions ("¹⁄2"); PDFBox 3 gives "1⁄2". */
        val SUPERSCRIPT_NUMERATOR = Regex("[\u00B9\u00B2\u00B3\u2070\u2074-\u2079](?=\u2044)")
        const val SUPERSCRIPTS = "\u2070\u00B9\u00B2\u00B3\u2074\u2075\u2076\u2077\u2078\u2079"

        fun normalise(s: String): String {
            val expanded = if (s.none { it in LIGATURES }) s else buildString { for (c in s) append(LIGATURES[c] ?: c.toString()) }
            return SUPERSCRIPT_NUMERATOR.replace(expanded) { SUPERSCRIPTS.indexOf(it.value).toString() }
        }
    }

    private class WordCollector : PDFTextStripper() {
        val wordsByPage = mutableMapOf<Int, MutableList<Word>>()

        override fun writeString(text: String, textPositions: List<TextPosition>) {
            val out = wordsByPage.getOrPut(currentPageNo - 1) { mutableListOf() }
            var run = mutableListOf<TextPosition>()
            fun flush() {
                if (run.isNotEmpty()) out += wordOf(normalise(run.joinToString("") { it.unicode }), run)
                run = mutableListOf()
            }
            for (p in textPositions) {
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
