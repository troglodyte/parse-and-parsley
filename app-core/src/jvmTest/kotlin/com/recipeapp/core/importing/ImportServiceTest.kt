package com.recipeapp.core.importing

import com.recipeapp.core.model.toRecipe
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
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class ImportServiceTest {
    private val png = com.recipeapp.core.markdown.pngHeader(4, 4)
    private val page = """
        <html><head><title>Pancakes</title>
        <script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Pancakes",
        "image":"https://img.example.com/p.png","recipeYield":"4",
        "recipeIngredient":["2 cups flour","1 egg","1 cup milk"],
        "recipeInstructions":[{"@type":"HowToStep","text":"Mix."},{"@type":"HowToStep","text":"Fry."}]}</script>
        </head><body><article><h1>Pancakes</h1></article></body></html>""".trimIndent()

    private val requests = mutableListOf<String>()
    private fun http(heroStatus: HttpStatusCode = HttpStatusCode.OK, heroType: String = "image/png") = HttpClient(MockEngine { req ->
        requests += req.url.toString()
        when (req.url.host) {
            "img.example.com" -> respond(png, heroStatus, headersOf(HttpHeaders.ContentType, heroType))
            "www.youtube.com" -> error("YouTube must not be fetched")
            "down.example.com" -> respond("", HttpStatusCode.InternalServerError)
            else -> respond(page, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
        }
    })

    private fun draft(p: Provenance) = RecipeDraft(
        "From AI", null, null, null,
        listOf(IngredientGroup(null, listOf(Ingredient("1 cup flour", null, null, "flour", null)))),
        listOf("Mix."), emptyList(), null, null, p,
    )

    private class FakeAi(val cloud: Boolean, val result: AiResult) : RecipeAiProvider {
        val calls = mutableListOf<String>()
        override fun capabilities() = AiCapabilities(cloud, true, true, cloud)
        override suspend fun fromText(text: String, sourceUrl: String?) = result.also { calls += "text" }
        override suspend fun fromImages(images: List<ImageRef>, sourceUrl: String?) = result.also { calls += "images" }
        override suspend fun fromVideoUrl(url: String) = result.also { calls += "video:$url" }
    }

    private fun vault(key: String?) = object : KeyVault {
        override fun apiKey() = key
        override fun save(key: String) = error("unused")
        override fun clear() = error("unused")
    }
    private val noPdf = PdfReader { error("no pdf") }
    private val asked = mutableListOf<Unit>()

    private fun service(
        http: HttpClient = http(),
        key: String? = null,
        onDevice: RecipeAiProvider? = null,
        cloud: RecipeAiProvider? = null,
        consent: Boolean = true,
        pdf: PdfReader = noPdf,
    ) = ImportService(http, vault(key), onDevice, pdf, { asked += Unit; consent }, cloudProvider = { cloud!! },
        resolveHost = { listOf(java.net.InetAddress.getByName("93.184.216.34")) })

    private val text = "Pancakes\n\nIngredients\n2 cups flour\n1 egg\n\nInstructions\n1. Mix.\n2. Fry."

    @Test fun webPageBecomesDraftWithDownloadedHero() = runTest {
        val out = service().import(ImportSource.Url("https://recipes.example.com/p"))
        assertIs<ImportOutcome.Extracted>(out)
        val ok = assertIs<ImportResult.Success>(out.result)
        assertEquals("Pancakes", ok.draft.title)
        val hero = ok.draft.heroImage!!
        assertContentEquals(png, hero.bytes)
        assertEquals("image/png", hero.mimeType)
        assertEquals(SourceKind.WEB, out.snapshot.kind)
        assertEquals("https://recipes.example.com/p", out.snapshot.sourceUrl)
        assertTrue(out.snapshot.text!!.contains("Pancakes"))
    }

    @Test fun heroDownloadFailureIsTolerated() = runTest {
        val out = service(http(heroStatus = HttpStatusCode.NotFound)).import(ImportSource.Url("https://recipes.example.com/p"))
        val ok = assertIs<ImportResult.Success>((out as ImportOutcome.Extracted).result)
        assertNull(ok.draft.heroImage)
        assertEquals("Pancakes", ok.draft.title)
    }

    @Test fun nonImageHeroResponseIsDropped() = runTest {
        val out = service(http(heroType = "text/html")).import(ImportSource.Url("https://recipes.example.com/p"))
        assertNull((assertIs<ImportResult.Success>((out as ImportOutcome.Extracted).result)).draft.heroImage)
    }

    @Test fun heroThatThrowsIsTolerated() = runTest {
        val throwing = HttpClient(MockEngine { req ->
            if (req.url.host == "img.example.com") throw java.io.IOException("boom") else respond(page, HttpStatusCode.OK)
        })
        val out = service(throwing).import(ImportSource.Url("https://recipes.example.com/p"))
        assertNull((assertIs<ImportResult.Success>((out as ImportOutcome.Extracted).result)).draft.heroImage)
    }

    @Test fun failedPageFetchIsUnreadable() = runTest {
        assertIs<ImportOutcome.Unreadable>(service().import(ImportSource.Url("https://down.example.com/x")))
    }

    @Test fun youtubeGoesToCloudVideoPathAfterConsent() = runTest {
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val out = service(key = "k", cloud = cloud).import(ImportSource.Url("https://youtu.be/dQw4w9WgXcQ"))
        out as ImportOutcome.Extracted
        assertIs<ImportResult.Success>(out.result)
        assertEquals(listOf("video:https://www.youtube.com/watch?v=dQw4w9WgXcQ"), cloud.calls)
        assertEquals(1, asked.size)
        assertEquals(SourceKind.YOUTUBE, out.snapshot.kind)
        assertTrue(requests.isEmpty())
    }

    @Test fun youtubeConsentDeniedNeedsCloudConsent() = runTest {
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val out = service(key = "k", cloud = cloud, consent = false).import(ImportSource.Url("https://youtu.be/dQw4w9WgXcQ"))
        val failure = assertIs<ImportResult.Failure>((out as ImportOutcome.Extracted).result)
        assertEquals(ImportFailure.NeedsCloudConsent, failure.reason)
        assertTrue(cloud.calls.isEmpty())
    }

    @Test fun youtubeWithoutKeyNeedsKey() = runTest {
        assertEquals(ImportOutcome.NeedsCloudKey, service().import(ImportSource.Url("https://youtu.be/dQw4w9WgXcQ")))
    }

    @Test fun textBecomesTextDocument() = runTest {
        val out = service().import(ImportSource.Text(text)) as ImportOutcome.Extracted
        assertEquals(SourceKind.TEXT, out.document.kind)
        assertEquals(SourceKind.TEXT, out.snapshot.kind)
        assertEquals(text, out.snapshot.text)
        assertIs<ImportResult.Success>(out.result)
    }

    @Test fun noKeyMeansNoCloudAndNoConsentQuestion() = runTest {
        val onDevice = FakeAi(false, AiResult.Ok(draft(Provenance.ON_DEVICE_AI)))
        val out = service(onDevice = onDevice).import(ImportSource.Text("just some words, not a recipe")) as ImportOutcome.Extracted
        assertTrue(asked.isEmpty())
        assertEquals(listOf("text"), onDevice.calls)
        assertTrue(out.result is ImportResult.Success || out.result is ImportResult.Failure)
    }

    @Test fun retryRunsOnlyTheChosenProviderOnTheSameDocument() = runTest {
        val onDevice = FakeAi(false, AiResult.Ok(draft(Provenance.ON_DEVICE_AI)))
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val svc = service(key = "k", onDevice = onDevice, cloud = cloud)
        val first = svc.import(ImportSource.Text(text)) as ImportOutcome.Extracted
        assertTrue(onDevice.calls.isEmpty() && cloud.calls.isEmpty())

        val a = svc.retry(first, AiChoice.ON_DEVICE) as ImportOutcome.Extracted
        assertEquals(Provenance.ON_DEVICE_AI, (a.result as ImportResult.Success).draft.provenance)
        assertEquals(listOf("text"), onDevice.calls)
        assertTrue(cloud.calls.isEmpty())
        assertEquals(first.document, a.document)

        val b = svc.retry(first, AiChoice.CLOUD) as ImportOutcome.Extracted
        assertEquals(Provenance.CLOUD_AI, (b.result as ImportResult.Success).draft.provenance)
        assertEquals(listOf("text"), onDevice.calls)
        assertEquals(1, cloud.calls.size)
        assertEquals(1, asked.size)
    }

    @Test fun retryCloudDeniedIsNeedsCloudConsent() = runTest {
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val svc = service(key = "k", cloud = cloud, consent = false)
        val first = svc.import(ImportSource.Text(text)) as ImportOutcome.Extracted
        val r = (svc.retry(first, AiChoice.CLOUD) as ImportOutcome.Extracted).result
        assertEquals(ImportFailure.NeedsCloudConsent, assertIs<ImportResult.Failure>(r).reason)
        assertTrue(cloud.calls.isEmpty())
    }

    @Test fun retryWithoutProviderSaysSo() = runTest {
        val svc = service()
        val first = svc.import(ImportSource.Text(text)) as ImportOutcome.Extracted
        assertEquals(ImportOutcome.NoOnDeviceAi, svc.retry(first, AiChoice.ON_DEVICE))
        assertEquals(ImportOutcome.NeedsCloudKey, svc.retry(first, AiChoice.CLOUD))
    }

    @Test fun blankKeyCountsAsNoKey() = runTest {
        assertEquals(ImportOutcome.NeedsCloudKey, service(key = " ").import(ImportSource.Url("https://youtu.be/dQw4w9WgXcQ")))
    }

    @Test fun markdownBypassesTheChain() = runTest {
        val md = "---\ntitle: Soup\n---\n\n## Ingredients\n\n- 1 onion\n\n## Instructions\n\n1. Boil.\n"
        val out = service(consent = false).import(ImportSource.MarkdownFile(md)) as ImportOutcome.Markdown
        assertEquals("Soup", out.imported.draft.title)
        assertEquals(Provenance.MARKDOWN, out.imported.draft.provenance)
        assertEquals(SourceKind.MARKDOWN, out.snapshot.kind)
        assertTrue(asked.isEmpty() && requests.isEmpty())
    }

    @Test fun pdfUsesTheInjectedReaderAndKeepsTheFile() = runTest {
        val doc = ImportDocument(SourceKind.PDF, null, null, emptyList(), text, emptyList(), emptyList(), false)
        val bytes = byteArrayOf(9, 9)
        val out = service(pdf = PdfReader { doc }).import(ImportSource.PdfBytes(bytes)) as ImportOutcome.Extracted
        assertEquals(doc, out.document)
        assertContentEquals(bytes, out.snapshot.files["original.pdf"])
        assertEquals(SourceKind.PDF, out.snapshot.kind)
    }

    /** Printed web pages: one column of text, read by the text rules without asking for AI, and offered as one recipe. */
    @Test fun printedWebPagesAreReadWithoutAi() = runTest {
        val titles = listOf("lemon-barley-soup", "apple-oat-bars", "skillet-greens").map { name ->
            val bytes = java.io.File(checkNotNull(System.getProperty("corpus.dir")), "pdf/$name.pdf").readBytes()
            val out = service(pdf = { com.recipeapp.importer.pdf.PdfBoxReader().read(it) }).import(ImportSource.PdfBytes(bytes))
            val extracted = assertIs<ImportOutcome.Extracted>(out)
            assertNull(extracted.multiRecipe, "$name is one recipe")
            assertIs<ImportResult.Success>(extracted.result).draft.title
        }
        assertEquals(listOf("Lemon Barley Soup", "Apple Oat Bars", "Skillet Greens"), titles)
        assertTrue(asked.isEmpty())
    }

    @Test fun unreadablePdfIsReported() = runTest {
        val out = service(pdf = PdfReader { error("bad") }).import(ImportSource.PdfBytes(byteArrayOf(1)))
        assertIs<ImportOutcome.Unreadable>(out)
    }
}
