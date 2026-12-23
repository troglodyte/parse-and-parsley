package com.recipeapp.app.drafts

import com.recipeapp.app.TestEnv
import com.recipeapp.app.importing.ImportPhase
import com.recipeapp.app.importing.createImportState
import com.recipeapp.core.importing.ImportSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DraftKeeperTest {
    private val env = TestEnv()
    private val soup = env.save("Soup", "water")
    private val bread = env.save("Bread", "flour")

    private fun keeper(): DraftKeeper = env.graph().let { DraftKeeper(it.drafts, it.repository) }
    private fun stored() = env.graph().drafts.read()

    /** Leaves an unfinished edit of Soup behind, as a killed app would. */
    private fun leaveSoupUnfinished() {
        val keeper = keeper()
        val edit = keeper.openEdit(soup.id)!!
        edit.editor.setTitle("Better soup")
        keeper.keep(edit)
        keeper.flush()
    }

    @Test fun aLateAutosaveAfterTheWorkWasGivenUpStoresNothing() {
        val keeper = keeper()
        val edit = keeper.openEdit(soup.id)!!
        edit.editor.setTitle("Better soup")
        keeper.keep(edit)
        keeper.end(edit)
        keeper.keep(edit)
        keeper.flush()
        assertNull(stored())
    }

    @Test fun editingBackToTheOriginalDropsTheDraft() {
        val keeper = keeper()
        val edit = keeper.openEdit(soup.id)!!
        edit.editor.setTitle("Better soup")
        keeper.keep(edit)
        edit.editor.setTitle("Soup")
        keeper.keep(edit)
        keeper.flush()
        assertNull(stored())
    }

    @Test fun onlyTheWorkThatFilledTheSlotCanEmptyIt() {
        leaveSoupUnfinished()
        val keeper = keeper()
        val other = keeper.openEdit(bread.id)!!
        keeper.keep(other)
        keeper.end(other)
        val imports = createImportState(env.graph(), CoroutineScope(Dispatchers.Unconfined), onReviewGone = keeper::end)
        imports.reset()
        imports.fail("No.")
        imports.reset()
        keeper.flush()
        assertEquals("Better soup", stored()?.title)
    }

    @Test fun openingTheSameRecipeTakesUpItsDraft() {
        leaveSoupUnfinished()
        val keeper = keeper()
        val edit = keeper.openEdit(soup.id)!!
        assertEquals("Better soup", edit.editor.form.value.title)
        assertTrue(edit.editor.isDirty)
        keeper.end(edit)
        assertNull(stored())
    }

    @Test fun aRatingAndAPictureSetSinceAreNotUndone() {
        leaveSoupUnfinished()
        env.repo.setRating(soup.id, 5)
        val picture = env.repo.setHeroImage(soup.id, byteArrayOf(1))
        val edit = keeper().openEdit(soup.id)!!
        assertEquals(5, edit.editor.form.value.rating)
        assertEquals(picture, edit.editor.form.value.heroPath)
        assertEquals("Better soup", edit.editor.form.value.title)
    }

    @Test fun aDraftThatMatchesTheSavedRecipeIsDropped() {
        leaveSoupUnfinished()
        env.repo.saveEdits(env.repo.get(soup.id)!!.copy(title = "Better soup"))
        val keeper = keeper()
        assertFalse(keeper.openEdit(soup.id)!!.editor.isDirty)
        assertNull(keeper.draft)
        assertNull(stored())
    }

    @Test fun theDraftOfADeletedRecipeIsDropped() {
        leaveSoupUnfinished()
        env.repo.delete(soup.id)
        val keeper = keeper()
        assertNull(keeper.draft)
        keeper.flush() // the files go in the background
        assertTrue(env.draftFolder.list().orEmpty().isEmpty())
    }

    /** In the background nothing is drawn, so the screen can't be the one to store it. */
    @Test fun anImportThatEndsWithNoScreenShowingIsStored() {
        val keeper = keeper()
        val imports = createImportState(env.graph(), CoroutineScope(Dispatchers.Unconfined), onReviewReady = keeper::keep, onReviewGone = keeper::end)
        imports.start(ImportSource.Text("Pancakes\n\nIngredients\n2 cups flour\n1 cup milk\n\nMethod\n1. Mix.\n2. Fry."))
        runBlocking { withTimeout(5_000) { imports.phase.first { it is ImportPhase.Reviewing } } }
        keeper.flush()
        assertIs<Draft.Review>(stored())
        imports.reset()
        assertNull(stored())
    }
}
