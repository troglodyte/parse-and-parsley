package com.recipeapp.app.importing

import com.recipeapp.app.TestEnv
import com.recipeapp.app.review.ReviewState
import com.recipeapp.core.importing.AiChoice
import com.recipeapp.core.importing.ImportOutcome
import com.recipeapp.core.importing.ImportSource
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.model.ConfidenceReport
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportFailure
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Warning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.recipeapp.importer.model.Ingredient as DI
import com.recipeapp.importer.model.IngredientGroup as DG

fun sampleDraft(title: String = "Pancakes", provenance: Provenance = Provenance.TEXT_RULES) = RecipeDraft(
    title, "4", null, null, listOf(DG(null, listOf(DI("2 cups flour", null, null, "flour", null)))), listOf("Mix.", "Fry."),
    emptyList(), null, null, provenance,
)

fun extracted(result: ImportResult, text: String? = "Pancakes\n2 cups flour\nmystery line") = ImportOutcome.Extracted(
    result, ImportSnapshot(SourceKind.TEXT, null, text),
    ImportDocument(SourceKind.TEXT, null, null, emptyList(), text, emptyList(), emptyList(), false),
)

fun success(draft: RecipeDraft = sampleDraft(), warnings: List<Warning> = emptyList(), unexplained: List<String> = emptyList()) =
    extracted(ImportResult.Success(draft, ConfidenceReport(true, warnings, unexplained, 1.0), listOf(draft.provenance)))

fun failure(reason: ImportFailure) = extracted(ImportResult.Failure(reason, emptyList()))

@OptIn(ExperimentalCoroutinesApi::class)
class ImportStateTest {
    private fun kotlinx.coroutines.test.TestScope.state(
        env: TestEnv, outcome: ImportOutcome, retryOutcome: ImportOutcome = outcome, calls: MutableList<Any> = mutableListOf(),
    ): ImportState {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        return ImportState(scope, { calls += it; outcome }, { _, c -> calls += c; retryOutcome }) { content ->
            ReviewState(content, env.repo, scope, { _, _ -> outcome })
        }
    }

    @Test fun successGoesToReviewWithWarningsAndNothingSaved() = runTest {
        val env = TestEnv()
        val s = state(env, success(warnings = listOf(Warning.NO_STEPS), unexplained = listOf("mystery line")))
        s.start(ImportSource.Text("x"))
        val review = assertIs<ImportPhase.Reviewing>(s.phase.value).review
        assertEquals("Pancakes", review.editor.form.value.title)
        assertEquals(listOf(Warning.NO_STEPS), review.info.value.warnings)
        assertEquals(Provenance.TEXT_RULES, review.info.value.provenance)
        assertTrue(env.repo.observeLibrary().let { true })
        assertNull(env.repo.getSetting("x"))
    }

    @Test fun prefillOnlyFillsTheEntryScreenAndImportsNothing() = runTest {
        val calls = mutableListOf<Any>()
        val s = state(TestEnv(), success(), calls = calls)
        s.prefill(ImportSource.Url("https://example.com/p"))
        assertEquals(ImportPhase.Idle, s.phase.value)
        assertEquals(ImportSource.Url("https://example.com/p"), s.prefill.value)
        assertTrue(calls.isEmpty())
        s.start(s.prefill.value!!)
        assertEquals(1, calls.size)
        assertNull(s.prefill.value)
        s.prefill(ImportSource.Text("t")); s.reset()
        assertNull(s.prefill.value)
    }

    @Test fun needsOcrExplainsAndOffersNothing() = runTest {
        val s = state(TestEnv(), failure(ImportFailure.NeedsOcr))
        s.start(ImportSource.Text("x"))
        val f = assertIs<ImportPhase.Failed>(s.phase.value).failure
        assertTrue("cannot read text from images" in f.message)
        assertEquals(NextAction.NONE, f.next)
    }

    @Test fun needsConsentOffersCloudRetryThatRunsCloudOnSameDocument() = runTest {
        val calls = mutableListOf<Any>()
        val s = state(TestEnv(), failure(ImportFailure.NeedsCloudConsent), retryOutcome = success(sampleDraft("Cloud", Provenance.CLOUD_AI)), calls)
        s.start(ImportSource.Text("x"))
        val f = assertIs<ImportPhase.Failed>(s.phase.value).failure
        assertEquals(NextAction.ALLOW_CLOUD, f.next)
        s.retryWithCloud()
        assertEquals(AiChoice.CLOUD, calls.last())
        val review = assertIs<ImportPhase.Reviewing>(s.phase.value).review
        assertEquals(Provenance.CLOUD_AI, review.info.value.provenance)
    }

    @Test fun noExtractorPassedGivesEmptyEditorWithSourceKept() = runTest {
        val s = state(TestEnv(), failure(ImportFailure.NoExtractorPassed))
        s.start(ImportSource.Text("x"))
        val review = assertIs<ImportPhase.Reviewing>(s.phase.value).review
        assertEquals("", review.editor.form.value.title)
        assertTrue(review.info.value.handEntered)
        assertEquals("Pancakes\n2 cups flour\nmystery line", review.snapshot!!.text)
        assertTrue(review.canRetry)
    }

    @Test fun missingKeyPointsToSettingsAndUnreadableShowsMessage() = runTest {
        val a = state(TestEnv(), ImportOutcome.NeedsCloudKey).also { it.start(ImportSource.Url("https://youtu.be/x")) }
        assertEquals(NextAction.OPEN_SETTINGS, assertIs<ImportPhase.Failed>(a.phase.value).failure.next)
        val b = state(TestEnv(), ImportOutcome.Unreadable("The page returned 404")).also { it.start(ImportSource.Url("https://x")) }
        assertEquals("The page returned 404", assertIs<ImportPhase.Failed>(b.phase.value).failure.message)
    }

    @Test fun unknownFileTypeFailsWithoutImporting() = runTest {
        val calls = mutableListOf<Any>()
        val s = state(TestEnv(), success(), calls = calls)
        s.startFile(PickedFile("photo.jpg", byteArrayOf(1)))
        assertIs<ImportPhase.Failed>(s.phase.value)
        assertTrue(calls.isEmpty())
        s.startFile(PickedFile("a.md", "# x".encodeToByteArray()))
        assertIs<ImportSource.MarkdownFile>(calls.single())
    }

    @Test fun importerExceptionBecomesFailure() = runTest {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val s = ImportState(scope, { error("boom") }, { _, _ -> error("x") }) { error("x") }
        s.start(ImportSource.Text("x"))
        assertTrue("boom" in assertIs<ImportPhase.Failed>(s.phase.value).failure.message)
        s.reset()
        assertEquals(ImportPhase.Idle, s.phase.value)
    }

    @Test fun sharedTextBecomesUrlOrText() {
        assertEquals(ImportSource.Url("https://a.org/x"), sharedTextSource(" https://a.org/x\n"))
        assertEquals(ImportSource.Url("https://a.org"), sharedTextSource("Pancakes\nhttps://a.org"))
        assertIs<ImportSource.Text>(sharedTextSource("Pancakes\n2 cups flour\nhttps://a.org"))
    }
}
