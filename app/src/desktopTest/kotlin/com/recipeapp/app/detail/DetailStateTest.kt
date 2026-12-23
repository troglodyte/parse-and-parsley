package com.recipeapp.app.detail

import com.recipeapp.app.TestEnv
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetailStateTest {
    private val env = TestEnv()
    private val id = env.save("Pancakes", "flour").id
    private val state = DetailState(id, env.repo, env.shopping, env.images, env.sharer, env.clock)

    @Test fun ratingTapSetsThenClears() {
        state.setRating(4); assertEquals(4, state.recipe.value!!.rating)
        state.setRating(4); assertEquals(0, state.recipe.value!!.rating)
    }

    @Test fun markCookedKeepsOrChangesTheRating() {
        state.setRating(4)
        state.markCooked(rating = 4, note = "")
        assertEquals(4, state.recipe.value!!.rating)
        state.markCooked(rating = 5, note = "")
        assertEquals(5, state.recipe.value!!.rating)
        state.markCooked(rating = 0, note = "")
        assertEquals(0, state.recipe.value!!.rating)
        assertEquals(3, state.recipe.value!!.cooked.size)
    }

    @Test fun cookedAddWithNoteAndRemove() {
        state.markCooked(rating = 0, note = " ")
        state.markCooked(rating = 0, note = "  less salt ")
        val cooked = state.recipe.value!!.cooked
        assertEquals(2, cooked.size)
        assertTrue(cooked.all { it.cookedAt == env.clock.now })
        assertEquals(listOf("less salt"), cooked.mapNotNull { it.note })
        state.removeCooked(cooked.first().id)
        assertEquals(1, state.recipe.value!!.cooked.size)
    }

    @Test fun notesAndTagsPersist() {
        state.saveNotes("**Rest** the batter")
        state.setTags(listOf(" dinner ", "Dinner", "quick", ""))
        val r = env.repo.get(id)!!
        assertEquals("**Rest** the batter", r.notes)
        assertEquals(listOf("dinner", "quick"), r.tags.sorted())
        assertEquals(r, state.recipe.value)
    }

    @Test fun archiveToggles() {
        state.toggleArchived(); assertTrue(state.recipe.value!!.archived)
        state.toggleArchived(); assertFalse(state.recipe.value!!.archived)
    }

    @Test fun deleteRemovesRecipe() {
        state.delete()
        assertNull(state.recipe.value)
        assertNull(env.repo.get(id))
    }

    @Test fun shareSendsMarkdownText() {
        state.shareText()
        assertEquals("Pancakes", env.sharer.texts.single().first)
        assertTrue("# Pancakes" in env.sharer.texts.single().second || "title: Pancakes" in env.sharer.texts.single().second)
        assertEquals("text", state.message.value)
    }

    @Test fun shareFileBuildsBundle() {
        state.shareFile()
        assertEquals("pancakes.md", env.sharer.bundles.single().markdownName)
    }

    @Test fun settingAHeroImageStoresItAndUpdatesTheRecipe() {
        assertNull(state.recipe.value!!.heroImage)
        state.setHeroImage(byteArrayOf(4, 2))
        assertTrue(state.recipe.value!!.heroImage != null)
        assertEquals(listOf<Byte>(4, 2), state.heroBytes()!!.toList())
        assertEquals(state.recipe.value, env.repo.get(id))
    }

    private fun lines() = runBlocking { env.shopping.observeLines().first() }

    @Test fun firstAddStoresTheLinesAndConfirms() {
        state.addToList()
        assertEquals(listOf("flour"), lines().map { it.raw })
        assertEquals(ListNotice("Added 1 ingredient to your shopping list.", canView = true), state.listNotice.value)
        assertFalse(state.askAgain.value)
    }

    @Test fun aSecondAddAsksInsteadOfAdding() {
        state.addToList()
        state.addToList()
        assertEquals(1, lines().size)
        assertTrue(state.askAgain.value)
        state.dismissAskAgain()
        assertFalse(state.askAgain.value)
        assertEquals(1, lines().size)
    }

    @Test fun addingAgainMakesASecondSetOnlyOncePerQuestion() {
        state.addToList()
        state.addToList()
        state.addToList(again = true)
        state.addToList(again = true) // a double tap on "Add again"
        assertEquals(2, lines().size)
        assertEquals(2, lines().map { it.additionId }.distinct().size)
        assertFalse(state.askAgain.value)
    }

    @Test fun aRecipeWithNoIngredientsSaysSo() {
        val empty = env.save("Water").id
        val s = DetailState(empty, env.repo, env.shopping, env.images, env.sharer, env.clock)
        s.addToList()
        assertEquals(ListNotice("This recipe has no ingredients.", canView = false), s.listNotice.value)
        assertTrue(lines().isEmpty())
    }
}
