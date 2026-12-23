package com.recipeapp.app.shopping

import com.recipeapp.app.TestEnv
import com.recipeapp.core.shopping.ListEntry
import com.recipeapp.core.shopping.ShoppingView
import com.recipeapp.core.shopping.StoreCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShoppingStateTest {
    private val env = TestEnv()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val state = state()

    @AfterTest fun stop() = scope.cancel()

    private fun state() = ShoppingState(env.shopping, env.repo, env.sharer, scope)

    /** The view updates asynchronously after each change, so wait until it looks as expected. */
    private fun viewWhere(predicate: (ShoppingView) -> Boolean): ShoppingView =
        runBlocking { withTimeout(5_000) { state.view.first { it != null && predicate(it) }!! } }

    private fun ShoppingView.open() = sections.flatMap { it.entries }
    private fun List<ListEntry>.shown() = map { "${it.name}: ${it.amount}" }

    private fun addTwoGarlicRecipes() {
        env.shopping.addRecipe(env.save("Soup", "3 garlic cloves, minced"))
        env.shopping.addRecipe(env.save("Stew", "4 cloves garlic, crushed"))
    }

    @Test fun theModeSurvivesANewStateObject() {
        assertEquals(ShoppingMode.COMBINED, state.mode.value)
        state.setMode(ShoppingMode.BY_RECIPE)
        assertEquals(ShoppingMode.BY_RECIPE, state().mode.value)
    }

    @Test fun anUnknownSavedModeMeansCombined() {
        env.repo.putSetting("shopping.view", "SIDEWAYS")
        assertEquals(ShoppingMode.COMBINED, state().mode.value)
    }

    @Test fun togglingAMergedEntryTicksAndUnticksEveryLine() {
        addTwoGarlicRecipes()
        val garlic = viewWhere { it.open().singleOrNull()?.lines?.size == 2 }.open().single()
        state.toggle(garlic)
        val done = viewWhere { it.open().isEmpty() && it.done.singleOrNull()?.lines?.size == 2 }.done.single()
        state.toggle(done)
        viewWhere { it.done.isEmpty() && it.open().singleOrNull()?.lines?.size == 2 }
    }

    @Test fun tickingOneRecipeLineLowersTheCombinedAmount() {
        addTwoGarlicRecipes()
        state.setMode(ShoppingMode.BY_RECIPE)
        val byRecipe = viewWhere { it.sections.size == 2 }
        state.toggle(byRecipe.sections.first().entries.single())
        state.setMode(ShoppingMode.COMBINED)
        val view = viewWhere { v -> v.sections.singleOrNull()?.title == "Produce" && v.done.size == 1 }
        assertEquals(listOf("Garlic: 4 cloves"), view.open().shown())
    }

    @Test fun aCategoryChangeAppliesToALaterItemOfTheSameName() {
        state.add("2 onions")
        state.setCategory(viewWhere { it.open().size == 1 }.open().single(), StoreCategory.FROZEN)
        state.add("1 large onion, chopped")
        // The new line and the category change reach the view by separate flows, in either order, so wait for both.
        viewWhere { it.open().singleOrNull()?.lines?.size == 2 && it.sections.single().title == "Frozen" }
    }

    @Test fun blankInputIsNotAdded() {
        assertEquals(false, state.add("   "))
        assertEquals(true, state.add("milk"))
        assertEquals(listOf("Milk: null"), viewWhere { it.open().isNotEmpty() }.open().shown())
    }

    @Test fun detailsFollowTheItemAndCloseWhenItGoes() {
        addTwoGarlicRecipes()
        state.openDetails(viewWhere { it.open().singleOrNull()?.lines?.size == 2 }.open().single())
        val opened = runBlocking { withTimeout(5_000) { state.details.first { it?.lines?.size == 2 }!! } }
        state.setCategory(opened, StoreCategory.OTHER)
        runBlocking { withTimeout(5_000) { state.details.first { it?.category == StoreCategory.OTHER } } }
        state.remove(opened)
        runBlocking { withTimeout(5_000) { state.details.first { it == null } } }
        viewWhere { it.open().isEmpty() && it.done.isEmpty() }
    }

    @Test fun removeRecipeClearDoneAndClearAll() {
        addTwoGarlicRecipes()
        state.add("milk")
        state.setMode(ShoppingMode.BY_RECIPE)
        val view = viewWhere { it.sections.size == 3 }
        state.removeRecipe(view.sections.first().additionId!!)
        val left = viewWhere { it.sections.size == 2 }
        state.toggle(left.sections.first().entries.single())
        viewWhere { it.done.size == 1 }
        state.clearDone()
        viewWhere { it.done.isEmpty() && it.open().size == 1 }
        state.clearAll()
        viewWhere { it.sections.isEmpty() && it.done.isEmpty() }
    }

    @Test fun sendSharesTheCurrentViewAndNothingWhenAllIsTicked() {
        addTwoGarlicRecipes()
        viewWhere { it.open().singleOrNull()?.lines?.size == 2 }
        assertEquals("text", state.send())
        assertEquals("Shopping list" to "Produce\n- Garlic: 7 cloves", env.sharer.texts.single())
        assertEquals("text", state.message.value)

        state.toggle(state.view.value!!.open().single())
        viewWhere { it.open().isEmpty() }
        assertNull(state.send())
        assertEquals(1, env.sharer.texts.size)
    }

    @Test fun sendLeavesNoMessageWhenTheSharerHasNone() {
        addTwoGarlicRecipes()
        viewWhere { it.open().singleOrNull()?.lines?.size == 2 }
        env.sharer.silent = true
        state.send()
        assertEquals(1, env.sharer.texts.size)
        assertNull(state.message.value)
    }
}
