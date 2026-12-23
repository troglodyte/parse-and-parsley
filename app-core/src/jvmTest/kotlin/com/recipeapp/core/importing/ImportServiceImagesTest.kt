package com.recipeapp.core.importing

import com.recipeapp.core.ocr.ImageTextReader
import com.recipeapp.core.ocr.OcrPage
import com.recipeapp.importer.ai.AiCapabilities
import com.recipeapp.importer.ai.AiResult
import com.recipeapp.importer.ai.RecipeAiProvider
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportFailure
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.Ingredient
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Warning
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImportServiceImagesTest {
    @Serializable
    private class Fixture(val pages: List<OcrPage>)

    private fun fixture(name: String): List<OcrPage> =
        Json.decodeFromString<Fixture>(File(checkNotNull(System.getProperty("corpus.dir")), "ocr/$name").readText()).pages

    private fun image(format: String, w: Int = 40, h: Int = 30): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), format, out)
        return out.toByteArray()
    }

    /** Hands out the fixture's pages in order, one per call. */
    private class Pages(private val pages: List<OcrPage>) : ImageTextReader {
        var calls = 0
        override suspend fun read(image: ByteArray) = pages.getOrNull(calls++)
    }

    private fun vault(key: String?) = object : KeyVault {
        override fun apiKey() = key
        override fun save(key: String) = error("unused")
        override fun clear() = error("unused")
    }

    private class FakeCloud(val draft: RecipeDraft) : RecipeAiProvider {
        var images: List<ImageRef>? = null
        override fun capabilities() = AiCapabilities(isCloud = true, text = true, images = true, video = false)
        override suspend fun fromText(text: String, sourceUrl: String?) = AiResult.Failure(com.recipeapp.importer.ai.AiFailureKind.UNSUPPORTED, "text")
        override suspend fun fromImages(images: List<ImageRef>, sourceUrl: String?): AiResult { this.images = images; return AiResult.Ok(draft) }
        override suspend fun fromVideoUrl(url: String) = error("unused")
    }

    private fun service(
        reader: ImageTextReader? = null, pdf: PdfReader = PdfReader { error("no pdf") }, renderer: PdfPageRenderer? = null,
        key: String? = null, cloud: RecipeAiProvider? = null, scaler: ImageScaler? = JavaImageScaler(),
    ) = ImportService(
        HttpClient(MockEngine { respond("") }), vault(key), null, pdf, { true },
        cloudProvider = { cloud!! }, reader = reader, scaler = scaler, renderer = renderer,
    )

    @Test
    fun twoPageCookbookImagesBecomeOneImageSnapshotAndOneRecipe() = runTest {
        val out = service(Pages(fixture("cookbook-two-page.json"))).import(ImportSource.Images(listOf(image("jpg"), image("png"))))
        val e = assertIs<ImportOutcome.Extracted>(out)
        assertEquals("Baked Lemon Orzo Pot", assertIs<ImportResult.Success>(e.result).draft.title)
        assertEquals(SourceKind.IMAGE, e.snapshot.kind)
        assertEquals(listOf("page-1.jpg", "page-2.jpg"), e.snapshot.files.keys.toList())
        assertEquals("image/jpeg", ImageIOMime.of(e.snapshot.files.getValue("page-2.jpg")))
        assertNull(e.multiRecipe)
        assertNull(assertIs<ImportResult.Success>(e.result).draft.heroImage, "a whole page is not the hero image")
        assertTrue(e.snapshot.text.orEmpty().contains("Orzo"), "OCR text is kept so the review can highlight lines in it")
    }

    @Test
    fun aFiftyMegapixelPhotoIsAcceptedOnTheImagePath() = runTest {
        val big = BufferedImage(10000, 5000, BufferedImage.TYPE_BYTE_GRAY).let { img ->
            ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        }
        val e = assertIs<ImportOutcome.Extracted>(service(Pages(fixture("screenshot.json"))).import(ImportSource.Images(listOf(big))))
        assertEquals(SourceKind.IMAGE, e.snapshot.kind)
        val stored = ImageIO.read(ByteArrayInputStream(e.snapshot.files.getValue("page-1.jpg")))
        assertTrue(stored.width <= PdfPageRenderer.WIDTH_PX)
    }

    /** Only the header: enough to declare a size without allocating it. */
    private fun pngHeader(w: Int, h: Int): ByteArray {
        fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        return byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + be32(13) + "IHDR".toByteArray() + be32(w) + be32(h) + byteArrayOf(8, 6, 0, 0, 0)
    }

    @Test
    fun aHugeDeclaredImageIsStillRefused() = runTest {
        val out = service(Pages(fixture("screenshot.json"))).import(ImportSource.Images(listOf(pngHeader(20000, 10000))))
        assertTrue(assertIs<ImportOutcome.Unreadable>(out).message.contains("too large"))
    }

    @Test
    fun pagesAreFittedInsideThePdfBounds() = runTest {
        val big = image("png", 3000, 5000)
        val scaled = JavaImageScaler().scale(big, PdfPageRenderer.WIDTH_PX, PdfPageRenderer.MAX_HEIGHT_PX)!!
        val img = ImageIO.read(ByteArrayInputStream(scaled))
        assertTrue(img.width <= PdfPageRenderer.WIDTH_PX && img.height <= PdfPageRenderer.MAX_HEIGHT_PX)
        assertEquals(3000.0 / 5000.0, img.width.toDouble() / img.height, 0.01)
        assertEquals(40, ImageIO.read(ByteArrayInputStream(JavaImageScaler().scale(image("png"), 1200, 4000)!!)).width, "never enlarged")
    }

    @Test
    fun onlyJpegPngAndWebpWithinTheCapsAreAccepted() = runTest {
        val s = service(Pages(emptyList()))
        assertIs<ImportOutcome.Unreadable>(s.import(ImportSource.Images(emptyList())))
        assertTrue(assertIs<ImportOutcome.Unreadable>(s.import(ImportSource.Images(listOf(image("gif"))))).message.contains("Page 1"))
        assertTrue(assertIs<ImportOutcome.Unreadable>(s.import(ImportSource.Images(List(11) { image("png") }))).message.contains("10"))
        val bomb = com.recipeapp.core.markdown.pngHeader(60000, 60000)
        assertTrue(assertIs<ImportOutcome.Unreadable>(s.import(ImportSource.Images(listOf(bomb)))).message.contains("too large"))
    }

    @Test
    fun noReaderMeansUnreadableWithAClearMessage() = runTest {
        val unavailable = ImageTextReader { null }
        for (s in listOf(service(unavailable), service(null))) {
            val u = assertIs<ImportOutcome.Unreadable>(s.import(ImportSource.Images(listOf(image("png")))))
            assertTrue("not available on this device" in u.message, u.message)
        }
    }

    @Test
    fun aPageWithAlmostNoTextIsHandEntryWithTheImagesAlongside() = runTest {
        val blank = OcrPage(100, 100, emptyList())
        val e = assertIs<ImportOutcome.Extracted>(service(Pages(listOf(blank))).import(ImportSource.Images(listOf(image("png")))))
        assertEquals(ImportFailure.NotARecipe, assertIs<ImportResult.Failure>(e.result).reason)
        assertEquals(setOf("page-1.jpg"), e.snapshot.files.keys)
    }

    @Test
    fun lowConfidenceLinesAndMultipleRecipesAreExposed() = runTest {
        val low = assertIs<ImportOutcome.Extracted>(
            service(Pages(fixture("magazine-two-column.json"))).import(ImportSource.Images(listOf(image("png")))),
        )
        assertEquals(listOf("2 celery ribs, chopped fine"), low.lowConfidenceLines)
        assertTrue(Warning.LOW_OCR_CONFIDENCE in assertIs<ImportResult.Success>(low.result).report.warnings)

        val two = assertIs<ImportOutcome.Extracted>(
            service(Pages(fixture("two-recipes.json"))).import(ImportSource.Images(listOf(image("png")))),
        )
        assertEquals(2, assertNotNull(two.multiRecipe).sections.size)
        assertEquals(emptyList(), two.lowConfidenceLines)
    }

    @Test
    fun cloudRetryOfAnImageImportSendsTheStoredDownscaledPages() = runTest {
        val cloud = FakeCloud(RecipeDraft("Cloud", null, null, null,
            listOf(IngredientGroup(null, listOf(Ingredient("1 cup flour", null, null, "flour", null)))), listOf("Mix."), emptyList(), null, null, Provenance.CLOUD_AI))
        val s = service(Pages(fixture("screenshot.json")), key = "k", cloud = cloud)
        val first = assertIs<ImportOutcome.Extracted>(s.import(ImportSource.Images(listOf(image("png", 2400, 1000)))))
        assertNull(cloud.images, "the rules passed, so the cloud wasn't asked")
        val retried = assertIs<ImportOutcome.Extracted>(s.retry(first, AiChoice.CLOUD))
        assertEquals("Cloud", assertIs<ImportResult.Success>(retried.result).draft.title)
        val sent = assertNotNull(cloud.images)
        assertEquals("image/jpeg", sent.single().mimeType)
        assertContentEquals(first.snapshot.files.getValue("page-1.jpg"), sent.single().bytes)
        assertEquals(PdfPageRenderer.WIDTH_PX, ImageIO.read(ByteArrayInputStream(sent.single().bytes)).width)
    }

    private val scan = ImportDocument(SourceKind.PDF, null, null, emptyList(), null, emptyList(), emptyList(), needsOcr = true)

    @Test
    fun scannedPdfIsRenderedAndOcrdButStaysAPdfSnapshot() = runTest {
        val s = service(Pages(fixture("screenshot.json")), pdf = { scan }, renderer = { listOf(image("png")) })
        val e = assertIs<ImportOutcome.Extracted>(s.import(ImportSource.PdfBytes(byteArrayOf(1, 2, 3))))
        assertEquals("Chickpea and Tomato Curry", assertIs<ImportResult.Success>(e.result).draft.title)
        assertEquals(SourceKind.PDF, e.snapshot.kind)
        assertEquals(setOf("original.pdf"), e.snapshot.files.keys)
        assertTrue(e.snapshot.text.orEmpty().contains("Chickpea"), "OCR text is kept for highlighting")
    }

    @Test
    fun scannedPdfWithoutAReaderKeepsTheNeedsOcrFailure() = runTest {
        for (s in listOf(service(null, pdf = { scan }, renderer = { listOf(image("png")) }), service(ImageTextReader { null }, pdf = { scan }, renderer = { listOf(image("png")) }))) {
            val e = assertIs<ImportOutcome.Extracted>(s.import(ImportSource.PdfBytes(byteArrayOf(1))))
            assertEquals(ImportFailure.NeedsOcr, assertIs<ImportResult.Failure>(e.result).reason)
        }
    }

    private object ImageIOMime {
        fun of(b: ByteArray) = com.recipeapp.core.files.ImageHeader.mimeType(b)
    }
}
