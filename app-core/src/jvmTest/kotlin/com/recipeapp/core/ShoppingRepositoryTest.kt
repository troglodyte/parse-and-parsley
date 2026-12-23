package com.recipeapp.core

import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.model.Ingredient
import com.recipeapp.core.model.IngredientGroup
import com.recipeapp.core.model.Recipe
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShoppingRepositoryTest {
    private val env = Env()
    private val shopping = ShoppingRepository(env.db, env.clock, SeqIds())

    private fun pancakes(): Recipe = env.repo.saveNew(draft(), SourceKind.TEXT)

    private suspend fun lines() = shopping.observeLines().first()

    @Test
    fun `adding a recipe copies each line in group and line order`() = runTest {
        val recipe = pancakes()

        assertEquals(3, shopping.addRecipe(recipe))

        val lines = lines()
        assertEquals(listOf("2 cups flour", "1 egg", "maple syrup"), lines.map { it.raw })
        assertTrue(lines.all { it.recipeId == recipe.id && it.recipeTitle == "Pancakes" && !it.checked })
        assertEquals(1, lines.map { it.additionId }.distinct().size)
        assertEquals(3, lines.map { it.id }.distinct().size)
    }

    @Test
    fun `blank ingredient lines are not added or counted`() = runTest {
        val recipe = pancakes().copy(
            ingredientGroups = listOf(IngredientGroup(null, listOf(Ingredient("  "), Ingredient("1 egg"), Ingredient("")))),
        )

        assertEquals(1, shopping.addRecipe(recipe))
        assertEquals(listOf("1 egg"), lines().map { it.raw })
    }

    @Test
    fun `a double batch is two additions and removing one leaves the other`() = runTest {
        val recipe = pancakes()
        shopping.addRecipe(recipe)
        shopping.addRecipe(recipe)
        val (first, second) = lines().map { it.additionId!! }.distinct()
        assertNotEquals(first, second)
        shopping.setChecked(listOf(lines().first { it.additionId == first }.id), true)

        shopping.removeAddition(first)

        assertEquals(listOf(second, second, second), lines().map { it.additionId })
    }

    @Test
    fun `editing or deleting the recipe leaves the lines alone`() = runTest {
        val recipe = pancakes()
        shopping.addRecipe(recipe)
        val added = lines()

        env.repo.update(recipe.copy(title = "Waffles", ingredientGroups = emptyList()))
        assertEquals(added, lines())
        env.repo.delete(recipe.id)
        assertEquals(added, lines())
    }

    @Test
    fun `a recipe stays on the list while ticked and leaves it when removed`() = runTest {
        val recipe = pancakes()
        assertFalse(shopping.isOnList(recipe.id))
        shopping.addRecipe(recipe)

        shopping.setChecked(lines().map { it.id }, true)
        assertTrue(shopping.isOnList(recipe.id))

        shopping.removeAddition(lines().first().additionId!!)
        assertFalse(shopping.isOnList(recipe.id))
    }

    @Test
    fun `a line added by hand is trimmed and belongs to no recipe`() = runTest {
        assertTrue(shopping.addManual("  2 onions \n"))

        val line = lines().single()
        assertEquals("2 onions", line.raw)
        assertNull(line.additionId)
        assertNull(line.recipeId)
        assertNull(line.recipeTitle)
    }

    @Test
    fun `blank text added by hand is refused`() = runTest {
        assertFalse(shopping.addManual("  "))
        assertEquals(emptyList(), lines())
    }

    @Test
    fun `lines keep the order they were added even when the clock goes back`() = runTest {
        shopping.addManual("first")
        env.clock.now = 1
        shopping.addManual("second")
        shopping.addRecipe(pancakes())

        assertEquals(listOf("first", "second", "2 cups flour", "1 egg", "maple syrup"), lines().map { it.raw })
    }

    @Test
    fun `unticking restores a line in its original position`() = runTest {
        listOf("a", "b", "c").forEach { shopping.addManual(it) }
        val b = lines()[1].id

        shopping.setChecked(listOf(b), true)
        assertEquals(listOf(false, true, false), lines().map { it.checked })
        shopping.setChecked(listOf(b), false)

        assertEquals(listOf("a", "b", "c"), lines().map { it.raw })
        assertTrue(lines().none { it.checked })
    }

    @Test
    fun `clearing done deletes only ticked lines`() = runTest {
        listOf("a", "b", "c").forEach { shopping.addManual(it) }
        shopping.setChecked(listOf(lines()[0].id, lines()[2].id), true)

        shopping.clearDone()

        assertEquals(listOf("b"), lines().map { it.raw })
    }

    @Test
    fun `delete removes only the given lines`() = runTest {
        listOf("a", "b", "c").forEach { shopping.addManual(it) }

        shopping.delete(listOf(lines()[0].id, lines()[2].id))

        assertEquals(listOf("b"), lines().map { it.raw })
    }

    @Test
    fun `clearing the list deletes every line and keeps category corrections`() = runTest {
        shopping.addRecipe(pancakes())
        shopping.addManual("soap")
        shopping.setChecked(listOf(lines().first().id), true)
        shopping.setCategory("soap", "OTHER")

        shopping.clearAll()

        assertEquals(emptyList(), lines())
        assertEquals(mapOf("soap" to "OTHER"), shopping.observeCategories().first())
    }

    @Test
    fun `setting a category twice keeps the latest value`() = runTest {
        shopping.setCategory("garlic", "PRODUCE")
        shopping.setCategory("flour", "BAKING")
        env.clock.advance()

        shopping.setCategory("garlic", "SPICES")

        assertEquals(mapOf("garlic" to "SPICES", "flour" to "BAKING"), shopping.observeCategories().first())
    }
}
