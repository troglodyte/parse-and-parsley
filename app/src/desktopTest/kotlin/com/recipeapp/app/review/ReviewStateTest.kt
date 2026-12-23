package com.recipeapp.app.review

import com.recipeapp.app.TestEnv
import com.recipeapp.app.importing.ReviewContent
import com.recipeapp.app.importing.ImportStep
import com.recipeapp.app.importing.extracted
import com.recipeapp.app.importing.failure
import com.recipeapp.app.importing.sampleDraft
import com.recipeapp.app.importing.success
import com.recipeapp.app.importing.toStep
import com.recipeapp.core.importing.AiChoice
import com.recipeapp.core.importing.ImportOutcome
import com.recipeapp.core.importing.PdfPageRenderer
import com.recipeapp.importer.model.ImportFailure
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Warning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewStateTest {
    private fun TestScope.review(
        env: TestEnv, outcome: ImportOutcome = success(), retry: ImportOutcome = outcome, renderer: PdfPageRenderer? = null,
    ): ReviewState {
        val content = (outcome.toStep() as ImportStep.Review).content
        return ReviewState(content, env.repo, CoroutineScope(UnconfinedTestDispatcher(testScheduler)), { _, _ -> retry }, renderer,
            cloudKeyPresent = { true })
    }
    private suspend fun TestEnv.count() = repo.observeLibrary().first().size

    @Test fun editingAndLeavingWritesNothing() = runTest {
        val env = TestEnv()
        val r = review(env)
        r.editor.setTitle("Changed"); r.editor.addStep("More")
        assertTrue(r.editor.isDirty)
        assertEquals(0, env.count())
    }

    @Test fun saveWritesOnceWithEditsTagsRatingAndSnapshot() = runTest {
        val env = TestEnv()
        val r = review(env)
        r.editor.setTitle("Better pancakes"); r.editor.setTagsText("breakfast, quick"); r.editor.setRating(5)
        r.editor.setPrepTime("10 min")
        r.editor.setSourceUrl("javascript:alert(1)")
        val id = r.save()
        assertEquals(id, r.save())
        assertEquals(1, env.count())
        val saved = env.repo.get(id)!!
        assertEquals("Better pancakes", saved.title)
        assertEquals(listOf("breakfast", "quick"), saved.tags.sorted())
        assertEquals(5, saved.rating)
        assertEquals("10 min", saved.prepTime)
        assertEquals(null, saved.sourceUrl)
        assertEquals(Provenance.TEXT_RULES, saved.provenance)
        assertEquals(SourceKind.TEXT, env.repo.getImportRecord(id)!!.kind)
        assertEquals(id, r.savedId.value)
    }

    @Test fun ingredientEditIsReparsedBeforeSave() = runTest {
        val env = TestEnv()
        val r = review(env)
        r.editor.setIngredient(0, 0, "3 cups milk")
        val saved = env.repo.get(r.save())!!
        val i = saved.ingredientGroups.single().ingredients.single()
        assertEquals("3 cups milk", i.raw); assertEquals(3.0, i.quantityMin); assertEquals("milk", i.name)
    }

    @Test fun retryReplacesFormAndProvenanceButFailureKeepsEdits() = runTest {
        val env = TestEnv()
        val ok = success(sampleDraft("From cloud", Provenance.CLOUD_AI))
        val r = review(env, success(warnings = listOf(Warning.NO_STEPS)), retry = ok)
        r.editor.setTitle("Mine")
        r.retry(AiChoice.CLOUD)
        assertEquals("From cloud", r.editor.form.value.title)
        assertEquals(Provenance.CLOUD_AI, r.info.value.provenance)
        assertTrue(r.info.value.warnings.isEmpty())
        assertFalse(r.editor.isDirty)

        val bad = review(env, success(), retry = failure(ImportFailure.NoExtractorPassed))
        bad.editor.setTitle("Mine")
        bad.retry(AiChoice.ON_DEVICE)
        assertEquals("Mine", bad.editor.form.value.title)
        assertTrue(bad.message.value!!.contains("unchanged"))
        val denied = review(env, success(), retry = failure(ImportFailure.NeedsCloudConsent))
        denied.retry(AiChoice.CLOUD)
        assertTrue(denied.message.value!!.contains("not allowed"))
        assertTrue(denied.cloudAvailable)
    }

    @Test fun pdfPagesAreRenderedOnceAndKeptWithTheRecipe() = runTest {
        val env = TestEnv()
        var renders = 0
        val base = success() as ImportOutcome.Extracted
        val pdf = ImportOutcome.Extracted(base.result, base.snapshot.copy(kind = SourceKind.PDF, files = mapOf("original.pdf" to byteArrayOf(1))), base.document)
        val r = review(env, pdf, renderer = { renders++; listOf(byteArrayOf(9), byteArrayOf(8)) })
        assertEquals(2, r.pdfPages().size); r.pdfPages()
        assertEquals(1, renders)
        val id = r.save()
        assertEquals(3, env.repo.getImportRecord(id)!!.snapshotFiles.size) // original.pdf + 2 pages
    }

    @Test fun warningsAreInPlainWordsAndUnexplainedLinesHighlight() {
        Warning.entries.forEach { assertTrue(it.plain().length > 20, it.name); assertFalse(it.plain().contains("_")) }
        val lines = highlightLines("Pancakes\n2 cups flour\nSERVES FOUR PEOPLE!\n\n", listOf("serves four people!"))
        assertEquals(listOf(false, false, true, false, false), lines.map { it.unexplained })
    }

    @Test fun markdownDetailsSaveWithTheRecipe() = runTest {
        val env = TestEnv()
        val md = com.recipeapp.core.importing.ImportSource.MarkdownFile("---\ntitle: Soup\ntags: [a, b]\nrating: 4\ncooked: [2026-01-02]\n---\n\n## Ingredients\n- 1 onion\n\n## Instructions\n1. Boil.\n")
        val imported = com.recipeapp.core.markdown.MarkdownCodec.import(md.text)
        val out = ImportOutcome.Markdown(imported, com.recipeapp.core.model.ImportSnapshot(SourceKind.MARKDOWN, null, md.text))
        val r = review(env, out)
        val saved = env.repo.get(r.save())!!
        assertEquals("Soup", saved.title)
        assertEquals(4, saved.rating)
        assertEquals(listOf("a", "b"), saved.tags.sorted())
        assertEquals(imported.details.cooked.size, saved.cooked.size)
    }
}
