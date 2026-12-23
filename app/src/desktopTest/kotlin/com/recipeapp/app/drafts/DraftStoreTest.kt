package com.recipeapp.app.drafts

import com.recipeapp.app.TestEnv
import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.app.editor.parseIngredient
import com.recipeapp.app.importing.ReviewContent
import com.recipeapp.app.importing.createImportState
import com.recipeapp.app.review.ReviewMemo
import com.recipeapp.core.importing.ImportOutcome
import com.recipeapp.core.importing.MultiRecipe
import com.recipeapp.core.markdown.CookedEntry
import com.recipeapp.core.markdown.RecipeDetails
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.core.model.IngredientGroup
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportFailure
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.Page
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Warning
import com.recipeapp.importer.model.Word
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DraftStoreTest {
    private val folder = Files.createTempDirectory("drafts").toFile()
    private fun store() = DraftStore(folder.absolutePath)

    private fun files() = folder.list().orEmpty().sorted()
    private fun binaries() = files().filter { it.endsWith(".bin") }

    private val form = RecipeForm(
        title = "Soup", sourceUrl = "https://example.com", attribution = "Gran", yield = "4", prepTime = "5 min",
        cookTime = "1 h", totalTime = "65 min", description = "Warm.",
        groups = listOf(IngredientGroup("Base", listOf(parseIngredient("2 to 3 cups water"), parseIngredient("1 onion, chopped")))),
        steps = listOf("Chop.", "Boil."), notes = "Salt late.", tags = listOf("winter"), rating = 4, heroPath = "r1/hero.jpg",
    )

    private val pageOne = byteArrayOf(1, 2, 3)
    private val pageTwo = byteArrayOf(4, 5)
    private val hero = byteArrayOf(9, 9, 9)

    private fun imageMemo(first: ByteArray = pageOne, confirmed: Boolean = false): ReviewMemo {
        val snapshot = ImportSnapshot(SourceKind.IMAGE, null, "Soup\nwater", mapOf("page-1.jpg" to first, "page-2.jpg" to pageTwo))
        val document = ImportDocument(
            SourceKind.IMAGE, null, "Soup", listOf(Page(0, 10.0, 20.0, listOf(Word("Soup", 1.0, 2.0, 3.0, 4.0)))), "Soup\nwater",
            listOf(ImageRef("page-1", "image/jpeg", first, null), ImageRef("page-2", "image/jpeg", pageTwo, null)), emptyList(), false,
        )
        val extracted = ImportOutcome.Extracted(
            ImportResult.Failure(ImportFailure.NoExtractorPassed, emptyList()), snapshot, document,
            MultiRecipe(listOf(MultiRecipe.Section("A", "water"), MultiRecipe.Section("B", "onion"))), listOf("watr"),
        )
        val content = ReviewContent(
            form.copy(title = "Read"), Provenance.TEXT_RULES, false, listOf(Warning.NO_STEPS), listOf("??"), snapshot, extracted,
            "A notice", RecipeDetails("Gran", "5 min", null, listOf("a"), 3, true, listOf(CookedEntry(7, "good"))),
        )
        val current = form.copy(heroImage = ImageRef("hero", "image/jpeg", hero, "https://example.com/h.jpg"), heroPath = null)
        return ReviewMemo(content, content.form, current, confirmed)
    }

    private fun reload() = assertIs<Draft.Review>(store().read()).memo

    @Test fun anEditComesBackAsItWas() {
        store().apply { write(Draft.Edit("r1", form, 2)); await() }

        val back = assertIs<Draft.Edit>(store().read())
        assertEquals("r1", back.recipeId)
        assertEquals(2, back.baseRating)
        assertEquals(form, back.form)
    }

    @Test fun aReviewComesBackWithItsSourceItsExtractionAndItsPictures() {
        val memo = imageMemo()
        store().apply { write(Draft.Review(memo)); await() }

        val back = reload()
        assertEquals(memo.form, back.form) // ImageRef equality compares the bytes
        assertEquals(memo.original, back.original)
        val c = back.content
        assertEquals(memo.content.warnings, c.warnings)
        assertEquals(memo.content.unexplained, c.unexplained)
        assertEquals("A notice", c.notice)
        assertEquals(memo.content.details, c.details)
        assertEquals(SourceKind.IMAGE, c.snapshot!!.kind)
        assertEquals(listOf("page-1.jpg", "page-2.jpg"), c.snapshot!!.files.keys.toList())
        assertContentEquals(pageOne, c.snapshot!!.files["page-1.jpg"])
        val extracted = c.extracted!!
        assertEquals(memo.content.extracted!!.document, extracted.document)
        assertEquals(listOf("watr"), extracted.lowConfidenceLines)
        assertEquals(listOf("A" to "water", "B" to "onion"), extracted.multiRecipe!!.sections.map { it.name to it.ingredientText })
        // Each picture is one file, however many places use it, and none of the bytes is in the JSON.
        assertEquals(3, binaries().size)
        assertTrue(File(folder, "draft.json").length() < 4000)
    }

    @Test fun theMultiRecipeQuestionStaysAnsweredOrOpen() {
        val env = TestEnv()
        fun restored(memo: ReviewMemo): Int {
            store().apply { write(Draft.Review(memo)); await() }
            val imports = createImportState(env.graph(), CoroutineScope(Dispatchers.Unconfined))
            return imports.resume(reload()).info.value.multiRecipeCount
        }
        assertEquals(2, restored(imageMemo(confirmed = false)))
        assertEquals(0, restored(imageMemo(confirmed = true)))
    }

    @Test fun unchangedPicturesAreNotWrittenAgainAndReplacedOnesLeaveNothingBehind() {
        val store = store()
        store.write(Draft.Review(imageMemo())); store.await()
        val first = binaries()
        store.write(Draft.Review(imageMemo(confirmed = true))); store.await()
        assertEquals(first, binaries())

        val cropped = byteArrayOf(7, 7)
        store.write(Draft.Review(imageMemo(first = cropped))); store.await()
        assertEquals(3, binaries().size)
        assertEquals(1, (binaries() - first.toSet()).size)
        assertContentEquals(cropped, reload().content.snapshot!!.files["page-1.jpg"])
        assertEquals(listOf("draft.json"), files() - binaries().toSet())
    }

    @Test fun aRestoredDraftKeepsItsFiles() {
        store().apply { write(Draft.Review(imageMemo())); await() }
        val first = binaries()
        val again = store()
        again.write(again.read()!!); again.await()
        assertEquals(first, binaries())
    }

    @Test fun aDeleteAskedForAfterAWriteWins() {
        val store = store()
        repeat(20) { store.write(Draft.Review(imageMemo(first = ByteArray(200_000) { _ -> 1 }))) }
        store.clear()
        store.await()
        assertEquals(emptyList(), files())
        assertNull(store().read())
    }

    private fun damaged(damage: () -> Unit) {
        store().apply { write(Draft.Review(imageMemo())); await() }
        damage()
        assertNull(store().read())
        assertEquals(emptyList(), files())
    }

    private fun rewriteJson(change: (String) -> String) = File(folder, "draft.json").let { it.writeText(change(it.readText())) }

    @Test fun aCorruptDraftIsRemoved() = damaged { rewriteJson { it.dropLast(10) } }

    @Test fun aDraftOfAnUnknownVersionIsRemoved() = damaged { rewriteJson { it.replaceFirst("\"version\":1", "\"version\":99") } }

    @Test fun aDraftWithAMissingFileIsRemoved() = damaged { File(folder, binaries().first()).delete() }

    @Test fun aFileNameCannotLeaveTheFolder() {
        val outside = File(folder.parentFile, "${folder.name}-outside.bin").apply { writeText("secret") }
        val name = binaries().let { store().apply { write(Draft.Review(imageMemo())); await() }; binaries().first() }
        rewriteJson { it.replace(name, "../${outside.name}") }
        assertNull(store().read())
        assertEquals("secret", outside.readText())
        outside.delete()
    }

    @Test fun aSnapshotFileNameCannotLeaveTheRecipeFolder() = damaged { rewriteJson { it.replace("page-2.jpg", "../../page-2.jpg") } }

    @Test fun filesOfAWriteThatNeverFinishedAreSweptAway() {
        File(folder, "0123.bin").writeText("half")
        File(folder, "draft.json.tmp").writeText("{")
        assertNull(store().read())
        assertEquals(emptyList(), files())
    }

    @Test fun aFailedWriteKeepsTheEarlierDraftAndDoesNotThrow() {
        val store = store()
        store.write(Draft.Edit("r1", form, 0)); store.await()
        assertTrue(folder.setWritable(false))
        try {
            store.write(Draft.Edit("r1", form.copy(title = "Later"), 0)); store.await()
        } finally { folder.setWritable(true) }
        assertEquals("Soup", assertNotNull(store().read()).title)
    }

    @Test fun anUnwritableFolderDoesNotThrow() {
        val file = File(folder, "not-a-folder").apply { writeText("x") }
        DraftStore(File(file, "drafts").absolutePath).apply { write(Draft.Edit("r1", form, 0)); await(); clear(); await() }
    }

    @Test fun theRecipeIdIsKeptAndADraftOfVersion01WithoutOneStillOpens() {
        val memo = imageMemo()
        store().apply { write(Draft.Review(memo)); await() }
        assertEquals(memo.recipeId, assertIs<Draft.Review>(store().read()).memo.recipeId)
        val json = File(folder, "draft.json")
        val old = json.readText().replace(",\"recipeId\":\"${memo.recipeId}\"", "")
        assertTrue(memo.recipeId !in old)
        json.writeText(old)
        assertEquals("Soup", assertIs<Draft.Review>(store().read()).title)
    }
}
