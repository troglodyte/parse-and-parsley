package com.recipeapp.core.importing

import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.markdown.ImportedMarkdown
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportResult

sealed interface ImportSource {
    data class Url(val url: String) : ImportSource
    data class Text(val text: String) : ImportSource
    class PdfBytes(val bytes: ByteArray) : ImportSource
    /** Photos, screenshots or scanner pages, in reading order. JPEG, PNG or WebP; at most [PdfPageRenderer.MAX_PAGES]. */
    class Images(val pages: List<ByteArray>) : ImportSource
    /** A share that was turned away before reading (too many pages, unreadable pages); [message] says why. Importing it just reports that. */
    data class Rejected(val message: String) : ImportSource
    class MarkdownFile(val text: String, val images: Map<String, ByteArray> = emptyMap()) : ImportSource
}

enum class AiChoice { ON_DEVICE, CLOUD }

/** What an import produced. [snapshot] is ready for [RecipeRepository.saveNew] once the user accepts the draft. */
sealed interface ImportOutcome {
    /** [document] is kept so [ImportService.retry] can rerun one provider on it. */
    class Extracted(
        val result: ImportResult,
        val snapshot: ImportSnapshot,
        val document: ImportDocument,
        /**
         * Set when the source looks like it holds several recipes; the review screen must ask before saving.
         * [MultiRecipeDetector.combine] turns "it's one recipe" into one named ingredient group per section.
         */
        val multiRecipe: MultiRecipe? = null,
        /** OCR lines that were hard to read (see [com.recipeapp.core.ocr.OcrMapper.Result]), to highlight like `unexplained`. Empty off-OCR. */
        val lowConfidenceLines: List<String> = emptyList(),
    ) : ImportOutcome
    class Markdown(val imported: ImportedMarkdown, val snapshot: ImportSnapshot) : ImportOutcome

    /** The source could not be fetched or read at all. */
    data class Unreadable(val message: String) : ImportOutcome

    /** A YouTube link, or a cloud retry, with no Gemini key available. */
    data object NeedsCloudKey : ImportOutcome

    /** A retry with an on-device provider that this device doesn't have. */
    data object NoOnDeviceAi : ImportOutcome
}

/** Reads PDF bytes into positioned words. JVM wraps `PdfBoxReader`, Android wraps `AndroidPdfBoxReader`. */
fun interface PdfReader {
    fun read(bytes: ByteArray): ImportDocument
}

/** Renders PDF pages to PNGs for the Original view: about [WIDTH_PX] px wide, at most [MAX_PAGES] pages. */
fun interface PdfPageRenderer {
    fun render(bytes: ByteArray): List<ByteArray>

    companion object {
        const val WIDTH_PX = 1200
        const val MAX_PAGES = 10
        /** A very tall page box would otherwise scale to a huge bitmap; pages are fitted inside both bounds. */
        const val MAX_HEIGHT_PX = 4000

        /** Scale from page units to pixels, or null for a degenerate page (skipped). PDF input is untrusted. */
        fun scaleFor(pageWidth: Float, pageHeight: Float): Float? =
            if (pageWidth >= 1f && pageHeight >= 1f && pageWidth.isFinite() && pageHeight.isFinite())
                minOf(WIDTH_PX / pageWidth, MAX_HEIGHT_PX / pageHeight) else null
    }
}

/** Shrinks a photo before it is OCR'd and stored. JVM: `JavaImageScaler`. Android: C4. */
fun interface ImageScaler {
    /** JPEG bytes of [image] fitted inside [maxWidth] x [maxHeight] (never enlarged), or null if it can't be decoded. */
    fun scale(image: ByteArray, maxWidth: Int, maxHeight: Int): ByteArray?
}

/**
 * Holds the user's Gemini API key. Implementations never log the key, put it in a message, or print it in `toString`.
 * Android: Keystore-encrypted. Desktop: read-only from the `GEMINI_API_KEY` environment variable.
 */
interface KeyVault {
    fun apiKey(): String?

    fun hasKey(): Boolean = apiKey() != null

    /** False where [save] and [clear] always throw (desktop environment variable); Settings shows the state instead of a field. */
    val canEdit: Boolean get() = true

    /** Stores [key] (trimmed; blank is rejected). Throws [UnsupportedOperationException] where the vault is read-only. */
    fun save(key: String)

    fun clear()
}
