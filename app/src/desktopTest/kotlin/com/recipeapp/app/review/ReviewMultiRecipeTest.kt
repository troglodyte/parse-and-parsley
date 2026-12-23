package com.recipeapp.app.review

import com.recipeapp.app.TestEnv
import com.recipeapp.app.importing.ImportStep
import com.recipeapp.app.importing.toStep
import com.recipeapp.app.importing.failure
import com.recipeapp.core.importing.ImageCropper
import com.recipeapp.core.importing.ImportOutcome
import com.recipeapp.core.importing.ImportSource
import com.recipeapp.core.importing.MultiRecipe
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.model.ConfidenceReport
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportFailure
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.Ingredient
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewMultiRecipeTest {
    private fun ing(raw: String) = Ingredient(raw, null, null, raw, null)
    private fun draft(title: String, vararg lines: String) = RecipeDraft(
        title, null, null, null, listOf(IngredientGroup(null, lines.map(::ing))), listOf("Mix.", "Bake."), emptyList(), null, null, Provenance.TEXT_RULES,
    )

    private val cake = arrayOf("2 cups flour", "1 cup sugar")
    private val frosting = arrayOf("1 cup butter", "3 cups powdered sugar")
    private val hit = MultiRecipe(listOf(MultiRecipe.Section("Cake", cake.joinToString("\n")), MultiRecipe.Section("Frosting", frosting.joinToString("\n"))))

    private fun outcome(
        title: String = "Cake and Frosting", kind: SourceKind = SourceKind.IMAGE, multi: MultiRecipe? = hit,
        pages: Map<String, ByteArray> = mapOf("page-1.jpg" to byteArrayOf(1)), low: List<String> = emptyList(),
    ): ImportOutcome.Extracted {
        val d = draft(title, *cake, *frosting)
        return ImportOutcome.Extracted(
            ImportResult.Success(d, ConfidenceReport(true, emptyList(), emptyList(), 1.0), listOf(Provenance.TEXT_RULES)),
            ImportSnapshot(kind, null, "text", pages),
            ImportDocument(kind, null, null, emptyList(), "text", emptyList(), emptyList(), false), multi, low,
        )
    }

    private val crops = mutableListOf<ByteArray>()
    private val cropper = ImageCropper { _, _ -> byteArrayOf(9) }

    private fun TestScope.review(
        env: TestEnv, first: ImportOutcome = outcome(), again: suspend (ImportSource) -> ImportOutcome = { error("no reimport") },
        withCrop: Boolean = true,
    ): ReviewState = ReviewState(
        (first.toStep() as ImportStep.Review).content, env.repo, CoroutineScope(UnconfinedTestDispatcher(testScheduler)), { _, _ -> first },
        reimport = if (withCrop) again else null, cropper = if (withCrop) cropper else null,
    )

    @Test fun aDetectionBlocksSaveUntilTheUserChooses() = runTest {
        val r = review(TestEnv())
        assertEquals(2, r.info.value.multiRecipeCount)
        assertFailsWith<IllegalStateException> { r.save() }
    }

    @Test fun itsOneRecipeGroupsTheIngredientsBySectionAndUnblocksSave() = runTest {
        val env = TestEnv()
        val r = review(env)
        r.acceptAsOneRecipe()
        assertEquals(0, r.info.value.multiRecipeCount)
        assertEquals(listOf("Cake", "Frosting"), r.editor.form.value.groups.map { it.name })
        assertEquals(listOf("2 cups flour", "1 cup sugar"), r.editor.form.value.groups[0].ingredients.map { it.raw })
        val saved = env.repo.get(r.save())!!
        assertEquals(listOf("Cake", "Frosting"), saved.ingredientGroups.map { it.name })
    }

    @Test fun itsOneRecipeKeepsOtherEdits() = runTest {
        val r = review(TestEnv())
        r.editor.setTitle("Layer cake")
        r.acceptAsOneRecipe()
        assertEquals("Layer cake", r.editor.form.value.title)
    }

    @Test fun itsOneRecipeKeepsIngredientEdits() = runTest {
        val r = review(TestEnv())
        r.editor.setIngredient(0, 1, "1 cup brown sugar")
        r.acceptAsOneRecipe()
        assertEquals(listOf("Cake", "Frosting"), r.editor.form.value.groups.map { it.name })
        assertEquals(listOf("2 cups flour", "1 cup brown sugar"), r.editor.form.value.groups[0].ingredients.map { it.raw })
        assertEquals(listOf("1 cup butter", "3 cups powdered sugar"), r.editor.form.value.groups[1].ingredients.map { it.raw })
    }

    @Test fun aRetriedMultiRecipeResultAsksAgain() = runTest {
        val r = review(TestEnv())
        r.acceptAsOneRecipe()
        assertEquals(0, r.info.value.multiRecipeCount)
        r.retry(com.recipeapp.core.importing.AiChoice.CLOUD)
        assertEquals(2, r.info.value.multiRecipeCount)
    }

    @Test fun sourceLinesHighlightUnreadableAndUnexplainedOcrText() = runTest {
        val r = review(TestEnv(), outcome(low = listOf("text")))
        assertTrue(r.sourceLines().any { it.unexplained })
    }

    @Test fun noDetectionMeansNothingBlocks() = runTest {
        val env = TestEnv()
        val r = review(env, outcome(multi = null))
        assertEquals(0, r.info.value.multiRecipeCount)
        r.save()
    }

    @Test fun cropIsOfferedOnlyForImageSourcesWithACropper() = runTest {
        val env = TestEnv()
        assertTrue(review(env).info.value.canCrop)
        assertFalse(review(env, outcome(kind = SourceKind.PDF, pages = emptyMap())).info.value.canCrop)
        assertFalse(review(env, outcome(kind = SourceKind.WEB, pages = emptyMap())).info.value.canCrop)
        assertFalse(review(env, withCrop = false).info.value.canCrop)
    }

    @Test fun croppingAPageReplacesItReimportsAndShowsTheNewRecipe() = runTest {
        val env = TestEnv()
        val sent = mutableListOf<ImportSource>()
        val pages = mapOf("page-1.jpg" to byteArrayOf(1), "page-2.jpg" to byteArrayOf(2))
        val cropped = outcome(title = "Just the cake", multi = null, pages = mapOf("page-1.jpg" to byteArrayOf(1), "page-2.jpg" to byteArrayOf(9)))
        val r = review(env, outcome(pages = pages), again = { sent += it; cropped })
        r.cropPage(1, byteArrayOf(9))
        val images = sent.single() as ImportSource.Images
        assertContentEquals(byteArrayOf(1), images.pages[0]); assertContentEquals(byteArrayOf(9), images.pages[1])
        assertEquals("Just the cake", r.editor.form.value.title)
        assertEquals(0, r.info.value.multiRecipeCount)
        assertContentEquals(byteArrayOf(9), r.imagePages()[1])
        assertFalse(r.busy.value)
        val id = r.save()
        assertEquals(2, env.repo.getImportRecord(id)!!.snapshotFiles.size)
    }

    @Test fun aCropWithNothingReadableLeavesTheReviewAlone() = runTest {
        val r = review(TestEnv(), again = { failure(ImportFailure.NotARecipe) })
        r.cropPage(0, byteArrayOf(9))
        assertEquals("Cake and Frosting", r.editor.form.value.title)
        assertEquals(2, r.info.value.multiRecipeCount)
        assertNotNull(r.message.value)
        assertContentEquals(byteArrayOf(1), r.imagePages().single())
    }

    @Test fun aFailedReimportShowsItsMessage() = runTest {
        val r = review(TestEnv(), again = { ImportOutcome.Unreadable("Could not read page 1") })
        r.cropPage(0, byteArrayOf(9))
        assertEquals("Could not read page 1", r.message.value)
        assertEquals(2, r.info.value.multiRecipeCount)
    }

    @Test fun imagePagesAreInNumericOrder() = runTest {
        val pages = (1..11).associate { "page-$it.jpg" to byteArrayOf(it.toByte()) }
        val r = review(TestEnv(), outcome(pages = pages))
        assertEquals((1..11).map { it.toByte() }, r.imagePages().map { it.single() })
    }

    @Test fun heroImageFromAPageIsSavedWithTheRecipe() = runTest {
        val env = TestEnv()
        val r = review(env, outcome(multi = null))
        r.setHeroImage(byteArrayOf(5, 5))
        assertTrue(r.editor.isDirty)
        val saved = env.repo.get(r.save())!!
        assertContentEquals(byteArrayOf(5, 5), env.images.read(saved.heroImage!!))
    }

    @Test fun heroSurvivesACropReimport() = runTest {
        val r = review(TestEnv(), again = { outcome(title = "Cake", multi = null) })
        r.setHeroImage(byteArrayOf(5))
        r.cropPage(0, byteArrayOf(9))
        assertContentEquals(byteArrayOf(5), r.editor.form.value.heroImage!!.bytes)
    }

    @Test fun lowConfidenceLinesTravelToTheInfoAndAreHighlighted() = runTest {
        val r = review(TestEnv(), outcome(multi = null, low = listOf("1 cup sugr")))
        assertEquals(listOf("1 cup sugr"), r.info.value.lowConfidence)
        val lines = highlightLines("2 cups flour\n1 cup sugr", r.info.value.unexplained + r.info.value.lowConfidence)
        assertEquals(listOf(false, true), lines.map { it.unexplained })
    }
}
