package com.recipeapp.importer.extract

import com.recipeapp.importer.ai.AiCapabilities
import com.recipeapp.importer.ai.AiFailureKind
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
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ExtractorChainTest {
    private fun draft(p: Provenance, good: Boolean = true) = RecipeDraft(
        "T", null, null, null,
        listOf(IngredientGroup(null, if (good) listOf(Ingredient("1 cup flour", null, null, "flour", null)) else emptyList())),
        listOf("Mix."), emptyList(), null, null, p,
    )

    private fun doc(kind: SourceKind = SourceKind.TEXT, ocr: Boolean = false, url: String? = null) =
        ImportDocument(kind, url, null, emptyList(), "some text", emptyList(), emptyList(), ocr)

    private class Fake(val result: RecipeDraft?, val leftovers: List<String> = emptyList()) : Extractor {
        var calls = 0
        override fun extract(doc: ImportDocument) = result
        override fun extractWithLeftovers(doc: ImportDocument): Pair<RecipeDraft, List<String>>? {
            calls++
            return result?.let { it to leftovers }
        }
    }

    private class FakeAi(val cloud: Boolean, val result: AiResult, val video: Boolean = false) : RecipeAiProvider {
        val calls = mutableListOf<String>()
        override fun capabilities() = AiCapabilities(cloud, true, false, video)
        override suspend fun fromText(text: String, sourceUrl: String?) = result.also { calls += "text:$text" }
        override suspend fun fromImages(images: List<ImageRef>, sourceUrl: String?) = result.also { calls += "images" }
        override suspend fun fromVideoUrl(url: String) = result.also { calls += "video:$url" }
    }

    @Test fun stopsAtFirstPassingExtractorAndListsAttempts() = runTest {
        val a = Fake(draft(Provenance.STRUCTURED_DATA, good = false))
        val b = Fake(draft(Provenance.TEXT_RULES))
        val c = Fake(draft(Provenance.LAYOUT_RULES))
        val r = ExtractorChain(listOf(a, b, c), emptyList()) { false }.run(doc())
        assertIs<ImportResult.Success>(r)
        assertEquals(Provenance.TEXT_RULES, r.draft.provenance)
        assertEquals(listOf(Provenance.STRUCTURED_DATA, Provenance.TEXT_RULES), r.attempts)
        assertEquals(0, c.calls)
    }

    @Test fun nonPassingResultReturnedAsSuccessWhenNothingElsePasses() = runTest {
        val r = ExtractorChain(listOf(Fake(draft(Provenance.TEXT_RULES, good = false)), Fake(null)), emptyList()) { false }.run(doc())
        assertIs<ImportResult.Success>(r)
        assertTrue(!r.report.passed)
        assertEquals(listOf(Provenance.TEXT_RULES), r.attempts)
    }

    @Test fun stepGapLeftoverSurfacesAsWarning() = runTest {
        val r = ExtractorChain(listOf(Fake(draft(Provenance.LAYOUT_RULES), listOf("<<step-gap>>"))), emptyList()) { false }.run(doc())
        assertIs<ImportResult.Success>(r)
        assertEquals(listOf(Warning.STEP_NUMBER_GAP), r.report.warnings)
    }

    @Test fun needsOcrShortCircuits() = runTest {
        val a = Fake(draft(Provenance.TEXT_RULES))
        val r = ExtractorChain(listOf(a), emptyList()) { true }.run(doc(ocr = true))
        assertEquals(ImportResult.Failure(ImportFailure.NeedsOcr, emptyList()), r)
        assertEquals(0, a.calls)
    }

    @Test fun nothingProducedIsNotARecipe() = runTest {
        assertEquals(ImportResult.Failure(ImportFailure.NotARecipe, emptyList()), ExtractorChain(listOf(Fake(null)), emptyList()) { false }.run(doc()))
    }

    @Test fun cloudProviderSkippedWithoutConsent() = runTest {
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val r = ExtractorChain(listOf(Fake(null)), listOf(cloud)) { false }.run(doc())
        assertEquals(ImportResult.Failure(ImportFailure.NeedsCloudConsent, emptyList()), r)
        assertEquals(emptyList(), cloud.calls)
    }

    @Test fun nonPassingDraftBeatsNeedsCloudConsent() = runTest {
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val r = ExtractorChain(listOf(Fake(draft(Provenance.TEXT_RULES, good = false))), listOf(cloud)) { false }.run(doc())
        assertIs<ImportResult.Success>(r)
        assertEquals(Provenance.TEXT_RULES, r.draft.provenance)
    }

    @Test fun youtubeWithoutConsentNeedsCloudConsent() = runTest {
        val r = ExtractorChain(listOf(Fake(null)), listOf(FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)), video = true))) { false }
            .run(doc(SourceKind.YOUTUBE, url = "https://youtu.be/x"))
        assertEquals(ImportFailure.NeedsCloudConsent, assertIs<ImportResult.Failure>(r).reason)
    }

    @Test fun youtubeUsesVideoProviderWithConsent() = runTest {
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)), video = true)
        val r = ExtractorChain(emptyList(), listOf(cloud)) { true }.run(doc(SourceKind.YOUTUBE, url = "https://youtu.be/x"))
        assertIs<ImportResult.Success>(r)
        assertEquals(listOf("video:https://youtu.be/x"), cloud.calls)
        assertEquals(listOf(Provenance.CLOUD_AI), r.attempts)
    }

    @Test fun aiFailureIsSkippedAndNextProviderUsed() = runTest {
        val bad = FakeAi(false, AiResult.Failure(AiFailureKind.NETWORK, "down"))
        val good = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val r = ExtractorChain(emptyList(), listOf(bad, good)) { true }.run(doc())
        assertIs<ImportResult.Success>(r)
        assertEquals(listOf(Provenance.ON_DEVICE_AI, Provenance.CLOUD_AI), r.attempts)
        assertEquals(listOf("text:some text"), good.calls)
    }

    @Test fun allAiFailingIsNoExtractorPassed() = runTest {
        val bad = FakeAi(false, AiResult.Failure(AiFailureKind.QUOTA, "q"))
        val r = ExtractorChain(emptyList(), listOf(bad)) { true }.run(doc())
        assertEquals(ImportResult.Failure(ImportFailure.NoExtractorPassed, listOf(Provenance.ON_DEVICE_AI), listOf(AiFailureKind.QUOTA)), r)
    }

    private class Throwing(val error: Exception) : Extractor {
        override fun extract(doc: ImportDocument): RecipeDraft? = throw error
        override fun extractWithLeftovers(doc: ImportDocument): Pair<RecipeDraft, List<String>>? = throw error
    }

    @Test fun throwingExtractorFallsThroughToNext() = runTest {
        val r = ExtractorChain(listOf(Throwing(NoSuchElementException("x")), Fake(draft(Provenance.TEXT_RULES))), emptyList()) { false }
            .run(doc())
        assertIs<ImportResult.Success>(r)
        assertEquals(listOf(Provenance.TEXT_RULES), r.attempts)
    }

    @Test fun throwingExtractorFallsThroughToAi() = runTest {
        val ai = FakeAi(false, AiResult.Ok(draft(Provenance.ON_DEVICE_AI)))
        val r = ExtractorChain(listOf(Throwing(IllegalStateException("x"))), listOf(ai)) { false }.run(doc())
        assertIs<ImportResult.Success>(r)
        assertEquals(listOf(Provenance.ON_DEVICE_AI), r.attempts)
    }

    @Test fun cancellationFromExtractorPropagates() = runTest {
        assertFailsWith<CancellationException> {
            ExtractorChain(listOf(Throwing(CancellationException("stop"))), emptyList()) { false }.run(doc())
        }
    }

    @Test fun aiFailureKindsCarriedOnFailure() = runTest {
        val auth = FakeAi(true, AiResult.Failure(AiFailureKind.AUTH, "401"))
        val r = ExtractorChain(emptyList(), listOf(auth)) { true }.run(doc())
        assertEquals(ImportResult.Failure(ImportFailure.NoExtractorPassed, listOf(Provenance.CLOUD_AI), listOf(AiFailureKind.AUTH)), r)
    }

    @Test fun aiFailureKindsCarriedOnFallbackSuccess() = runTest {
        val quota = FakeAi(true, AiResult.Failure(AiFailureKind.QUOTA, "429"))
        val r = ExtractorChain(listOf(Fake(draft(Provenance.TEXT_RULES, good = false))), listOf(quota)) { true }.run(doc())
        assertIs<ImportResult.Success>(r)
        assertEquals(Provenance.TEXT_RULES, r.draft.provenance)
        assertEquals(listOf(AiFailureKind.QUOTA), r.aiFailures)
    }

    @Test fun aiFailureKindsCarriedOnLaterAiSuccess() = runTest {
        val bad = FakeAi(false, AiResult.Failure(AiFailureKind.NETWORK, "down"))
        val good = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val r = ExtractorChain(emptyList(), listOf(bad, good)) { true }.run(doc())
        assertEquals(listOf(AiFailureKind.NETWORK), assertIs<ImportResult.Success>(r).aiFailures)
    }

    @Test fun consentNotAskedWhenExtractorPasses() = runTest {
        var asked = 0
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        ExtractorChain(listOf(Fake(draft(Provenance.TEXT_RULES))), listOf(cloud)) { asked++; true }.run(doc())
        assertEquals(0, asked)
    }

    @Test fun consentNotAskedWhenOnDeviceProviderPasses() = runTest {
        var asked = 0
        val local = FakeAi(false, AiResult.Ok(draft(Provenance.ON_DEVICE_AI)))
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val r = ExtractorChain(emptyList(), listOf(local, cloud)) { asked++; true }.run(doc())
        assertIs<ImportResult.Success>(r)
        assertEquals(0, asked)
    }

    @Test fun consentAskedAtMostOncePerRun() = runTest {
        var asked = 0
        val a = FakeAi(true, AiResult.Failure(AiFailureKind.NETWORK, "down"))
        val b = FakeAi(true, AiResult.Failure(AiFailureKind.NETWORK, "down"))
        ExtractorChain(emptyList(), listOf(a, b)) { asked++; true }.run(doc())
        assertEquals(1, asked)
        assertEquals(1, a.calls.size)
        assertEquals(1, b.calls.size)
    }

    @Test fun inapplicableCloudProviderNeitherAsksConsentNorReportsIt() = runTest {
        var asked = 0
        // Text-only doc with blank text: a text-only cloud provider does not apply.
        val blank = ImportDocument(SourceKind.TEXT, null, null, emptyList(), " ", emptyList(), emptyList(), false)
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val r = ExtractorChain(listOf(Fake(null)), listOf(cloud)) { asked++; false }.run(blank)
        assertEquals(0, asked)
        assertEquals(ImportFailure.NotARecipe, assertIs<ImportResult.Failure>(r).reason)
    }

    @Test fun youtubeWithTextOnlyCloudProviderAndNoTextIsNotConsentFailure() = runTest {
        var asked = 0
        val ytDoc = ImportDocument(SourceKind.YOUTUBE, "https://youtu.be/x", null, emptyList(), null, emptyList(), emptyList(), false)
        val textOnly = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)), video = false)
        val r = ExtractorChain(emptyList(), listOf(textOnly)) { asked++; false }.run(ytDoc)
        assertEquals(0, asked)
        assertEquals(ImportFailure.NotARecipe, assertIs<ImportResult.Failure>(r).reason)
    }

    @Test fun consentMaySuspend() = runTest {
        val cloud = FakeAi(true, AiResult.Ok(draft(Provenance.CLOUD_AI)))
        val r = ExtractorChain(emptyList(), listOf(cloud)) { kotlinx.coroutines.yield(); true }.run(doc())
        assertIs<ImportResult.Success>(r)
    }
}
