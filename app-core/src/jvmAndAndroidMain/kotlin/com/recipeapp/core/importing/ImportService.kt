package com.recipeapp.core.importing

import com.recipeapp.core.files.ImageHeader
import com.recipeapp.core.markdown.MarkdownCodec
import com.recipeapp.core.ocr.ImageTextReader
import com.recipeapp.core.ocr.OcrMapper
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.ai.GeminiCloudProvider
import com.recipeapp.importer.ai.RecipeAiProvider
import com.recipeapp.importer.extract.Extractor
import com.recipeapp.importer.extract.ExtractorChain
import com.recipeapp.importer.extract.LayoutRuleExtractor
import com.recipeapp.importer.extract.RuleTextExtractor
import com.recipeapp.importer.extract.StructuredDataExtractor
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Warning
import com.recipeapp.importer.source.YouTubeSource
import com.recipeapp.importer.web.JsoupHtmlReader
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException

/**
 * Turns a source into a draft for the review screen. Rule extractors are always on; [onDevice] is optional
 * (null on desktop); the cloud provider exists only while [keys] returns a key. [cloudConsent] is asked by the
 * chain right before any cloud call. Nothing is saved here.
 */
class ImportService(
    private val http: HttpClient,
    private val keys: KeyVault,
    private val onDevice: RecipeAiProvider?,
    private val pdf: PdfReader,
    private val cloudConsent: suspend () -> Boolean,
    private val cloudModel: String = DEFAULT_CLOUD_MODEL,
    private val extractors: List<Extractor> = listOf(StructuredDataExtractor(), LayoutRuleExtractor(), RuleTextExtractor()),
    private val cloudProvider: (key: String) -> RecipeAiProvider = { GeminiCloudProvider(it, cloudModel, http) },
    resolveHost: (suspend (String) -> List<java.net.InetAddress>)? = null,
    private val reader: ImageTextReader? = null,
    private val scaler: ImageScaler? = null,
    private val renderer: PdfPageRenderer? = null,
) {
    /** True when an on-device provider is wired (Android with Nano). */
    val hasOnDevice: Boolean get() = onDevice != null

    private val html = JsoupHtmlReader()
    private val guard = if (resolveHost == null) PublicHostGuard() else PublicHostGuard(resolveHost)
    private val heroes = HeroImageFetcher(http, guard)
    private val pages = http.config { followRedirects = false }

    suspend fun import(source: ImportSource): ImportOutcome = when (source) {
        is ImportSource.Text -> {
            val doc = ImportDocument(SourceKind.TEXT, null, null, emptyList(), source.text, emptyList(), emptyList(), false)
            extract(doc, ImportSnapshot(SourceKind.TEXT, null, source.text))
        }
        is ImportSource.PdfBytes -> {
            val doc = try { pdf.read(source.bytes) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                return ImportOutcome.Unreadable("Could not read the PDF: ${e.message}")
            } 
            val snapshot = ImportSnapshot(SourceKind.PDF, null, null, mapOf("original.pdf" to source.bytes))
            // A scan has no text layer (design call 3): render the pages and read them with OCR instead.
            if (doc.needsOcr) scannedPdf(source.bytes, snapshot) ?: extract(doc, snapshot) else extract(doc, snapshot)
        }
        is ImportSource.Images -> importImages(source.pages)
        is ImportSource.Rejected -> ImportOutcome.Unreadable(source.message)
        is ImportSource.MarkdownFile -> try {
            val imported = MarkdownCodec.import(source.text, source.images)
            val withHero = imported.copy(draft = withDownloadedHero(imported.draft))
            ImportOutcome.Markdown(withHero, ImportSnapshot(SourceKind.MARKDOWN, null, source.text))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            ImportOutcome.Unreadable("Could not read the Markdown file: ${e.message}")
        }
        is ImportSource.Url -> importUrl(source.url.trim())
    }

    /** Reruns only the chosen provider on the same document. The rule extractors are not run again. */
    suspend fun retry(previous: ImportOutcome.Extracted, with: AiChoice): ImportOutcome {
        val provider = when (with) {
            AiChoice.ON_DEVICE -> onDevice ?: return ImportOutcome.NoOnDeviceAi
            AiChoice.CLOUD -> cloud() ?: return ImportOutcome.NeedsCloudKey
        }
        return run(ExtractorChain(emptyList(), listOf(provider), cloudConsent), previous.document, previous.snapshot, previous.lowConfidenceLines)
    }

    private suspend fun importUrl(url: String): ImportOutcome {
        if (YouTubeSource.videoId(url) != null) {
            val provider = cloud() ?: return ImportOutcome.NeedsCloudKey
            val doc = YouTubeSource.fromMetadata(url, title = "", description = "")
            val snapshot = ImportSnapshot(SourceKind.YOUTUBE, doc.sourceUrl, null)
            return run(ExtractorChain(emptyList(), listOf(provider), cloudConsent), doc, snapshot)
        }
        val doc = try {
            // The link is untrusted (a share or a paste): same public-address rule as hero images, checked on every redirect.
            when (val got = guardedGet(pages, guard, url) { r -> if (r.status.isSuccess()) html.read(r.bodyAsText(), url) else r.status.value }) {
                is Guarded.Blocked -> return ImportOutcome.Unreadable("This link is not a public web page, so it was not opened.")
                is Guarded.TooManyRedirects -> return ImportOutcome.Unreadable("The page redirected too many times.")
                is Guarded.Done -> when (val v = got.value) {
                    is ImportDocument -> v
                    else -> return ImportOutcome.Unreadable("The page returned $v")
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return ImportOutcome.Unreadable("Could not load the page: ${e.message}")
        }
        return extract(doc, ImportSnapshot(SourceKind.WEB, url, doc.plainText))
    }

    /** Null when no reader or renderer is wired, or the PDF can't be rendered: the caller keeps the plain "needs OCR" failure. */
    private suspend fun scannedPdf(bytes: ByteArray, snapshot: ImportSnapshot): ImportOutcome? {
        val read = reader ?: return null
        val pages = try { renderer?.render(bytes) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        if (pages.isNullOrEmpty()) return null
        return ocr(pages, "image/png", read, snapshot)
    }

    private suspend fun importImages(pages: List<ByteArray>): ImportOutcome {
        if (pages.isEmpty()) return ImportOutcome.Unreadable("There were no images to read.")
        if (pages.size > PdfPageRenderer.MAX_PAGES) return ImportOutcome.Unreadable("At most ${PdfPageRenderer.MAX_PAGES} pages can be imported at once.")
        pages.forEachIndexed { i, bytes ->
            if (ImageHeader.mimeType(bytes) !in ACCEPTED_IMAGES) return ImportOutcome.Unreadable("Page ${i + 1} is not a JPEG, PNG or WebP image.")
            if (!ImageHeader.isSafe(bytes, ImageHeader.MAX_IMAGE_PIXELS)) return ImportOutcome.Unreadable("Page ${i + 1} is too large to open safely.")
        }
        val read = reader
        val shrink = scaler
        if (read == null || shrink == null) return NO_READER
        val scaled = pages.mapIndexed { i, bytes ->
            try { shrink.scale(bytes, PdfPageRenderer.WIDTH_PX, PdfPageRenderer.MAX_HEIGHT_PX) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                ?: return ImportOutcome.Unreadable("Page ${i + 1} could not be read as an image.")
        }
        val files = scaled.mapIndexed { i, b -> "page-${i + 1}.jpg" to b }.toMap()
        return ocr(scaled, "image/jpeg", read, ImportSnapshot(SourceKind.IMAGE, null, null, files)) ?: NO_READER
    }

    /**
     * OCRs [pages] and runs the chain on the result. The document keeps the pages as images so a cloud retry can send
     * them; the first run leaves them out so a rule extractor doesn't take a whole page as the hero image. Null when the
     * reader is unavailable. With almost no text the images go to the chain too (a cloud provider may read them);
     * if nothing passes, the review is hand entry with the pages alongside.
     */
    private suspend fun ocr(pages: List<ByteArray>, mime: String, read: ImageTextReader, snapshot: ImportSnapshot): ImportOutcome? {
        val ocrPages = try {
            pages.map { read.read(it) ?: return null }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return ImportOutcome.Unreadable("Could not read the text in the image: ${e.message}")
        }
        val mapped = OcrMapper.map(ocrPages)
        // Keep the OCR text so the review's source panel can highlight unexplained and hard-to-read lines in it.
        val withText = snapshot.copy(text = mapped.document.plainText)
        val images = pages.mapIndexed { i, b -> ImageRef("page-${i + 1}", mime, b, null) }
        val doc = mapped.document.copy(images = images)
        val almostNoText = doc.plainText.orEmpty().count { it.isLetterOrDigit() } < MIN_OCR_CHARS
        val ai = listOfNotNull(onDevice, cloud())
        return run(ExtractorChain(extractors, ai, cloudConsent), doc, withText, mapped.lowConfidenceLines, if (almostNoText) doc else doc.copy(images = emptyList()))
    }

    private suspend fun extract(doc: ImportDocument, snapshot: ImportSnapshot): ImportOutcome {
        val ai = listOfNotNull(onDevice, cloud())
        return run(ExtractorChain(extractors, ai, cloudConsent), doc, snapshot)
    }

    private suspend fun run(
        chain: ExtractorChain, doc: ImportDocument, snapshot: ImportSnapshot,
        lowConfidence: List<String> = emptyList(), chainDoc: ImportDocument = doc,
    ): ImportOutcome {
        val result = chain.run(chainDoc)
        if (result !is ImportResult.Success) return ImportOutcome.Extracted(result, snapshot, doc, null, lowConfidence)
        val draft = withDownloadedHero(result.draft)
        val report = if (lowConfidence.isEmpty()) result.report
            else result.report.copy(warnings = (result.report.warnings + Warning.LOW_OCR_CONFIDENCE).distinct())
        return ImportOutcome.Extracted(result.copy(draft = draft, report = report), snapshot, doc, MultiRecipeDetector.detect(doc, draft), lowConfidence)
    }

    private fun cloud(): RecipeAiProvider? = keys.apiKey()?.takeIf { it.isNotBlank() }?.let(cloudProvider)

    /** Best effort: the repository keeps only hero images with bytes, so fetch them here. A failure means no image. */
    private suspend fun withDownloadedHero(draft: com.recipeapp.importer.model.RecipeDraft): com.recipeapp.importer.model.RecipeDraft {
        val hero = draft.heroImage ?: return draft
        val url = hero.url
        if (hero.bytes != null || url == null) return draft
        val downloaded = heroes.fetch(url)?.let { ImageRef(hero.id, it.mimeType, it.bytes, url) }
        return draft.copy(heroImage = downloaded)
    }

    companion object {
        const val DEFAULT_CLOUD_MODEL = "gemini-3.1-flash-lite"
        private val ACCEPTED_IMAGES = setOf("image/jpeg", "image/png", "image/webp")

        /** Fewer letters and digits than this, in total, is a page with no recipe text on it. */
        private const val MIN_OCR_CHARS = 20
        private val NO_READER = ImportOutcome.Unreadable("Reading text from images is not available on this device.")
    }
}
