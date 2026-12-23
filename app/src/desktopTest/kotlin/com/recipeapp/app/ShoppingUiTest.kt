package com.recipeapp.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import com.recipeapp.app.ui.AppColors
import kotlin.test.assertTrue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ShoppingUiTest {
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    /** The list is read off the main thread, so wait for what each step should show. */
    private fun ComposeUiTest.await(text: String) = waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.createList() {
        onNode(hasScrollAction()).performScrollToNode(hasText("Add to shopping list"))
        onNodeWithText("Add to shopping list").performClick()
        waitForIdle()
    }

    /** How much of [text]'s button is painted in [color]: the fill is most of it, the label and corners the rest. */
    private fun ComposeUiTest.share(text: String, color: Color): Float {
        val pixels = onNodeWithText(text).captureToImage().toPixelMap()
        var hits = 0
        for (x in 0 until pixels.width) for (y in 0 until pixels.height) if (pixels[x, y] == color) hits++
        return hits.toFloat() / (pixels.width * pixels.height)
    }

    @Test fun theSelectedHalfOfTheSwitchIsFilledWithThePrimaryColor() = runComposeUiTest {
        val graph = TestEnv().graph()
        setContent { App(graph) }
        tab("Shopping").performClick()
        waitForIdle()

        assertTrue(share("Combined", AppColors.primary) > 0.5f)
        assertTrue(share("By recipe", AppColors.primary) < 0.1f)
        // Not a pointer click: its hover and ripple would tint the fill being measured.
        onNodeWithText("By recipe").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        assertTrue(share("By recipe", AppColors.primary) > 0.5f)
        assertTrue(share("Combined", AppColors.primary) < 0.1f)
    }

    @Test fun addTickUntickSwitchClearAndAddAgain() = runComposeUiTest {
        val env = TestEnv()
        env.save("Pancakes", "2 cups flour", "1 cup milk")
        val graph = env.graph()
        setContent { App(graph) }
        fun lines() = runBlocking { env.shopping.observeLines().first() }

        onNodeWithText("Pancakes").performClick()
        createList()
        onNodeWithText("View list").performClick()

        await("Flour")
        onNodeWithText("2 cups").assertExists()
        onNodeWithContentDescription("Tick Flour").performClick()
        await("Done (1)")
        onNodeWithContentDescription("Untick Flour").performClick()
        await("Baking")
        onNodeWithText("Done (1)").assertDoesNotExist()

        onNodeWithText("Combined").assertIsSelected().assertHeightIsAtLeast(48.dp)
        onNodeWithText("By recipe").assertIsNotSelected().assertHeightIsAtLeast(48.dp).performClick()
        await("2 cups flour")
        onNodeWithText("By recipe").assertIsSelected()
        onNodeWithText("Remove").assertExists()
        onNodeWithContentDescription("Tick 2 cups flour").performClick()
        await("Done (1)")
        onNodeWithText("Clear done").performClick()
        waitUntil(timeoutMillis = 5_000) { lines().size == 1 }

        onNodeWithContentDescription("Back").performClick()
        createList()
        onNodeWithText("Already on your list. Add it again?").assertExists()
        assertEquals(1, lines().size)
        onNodeWithText("Add again").performClick()
        waitForIdle()
        assertEquals(3, lines().size)
    }

    @Test fun typedItemsDetailsAndClearList() = runComposeUiTest {
        val env = TestEnv()
        val graph = env.graph()
        setContent { App(graph) }

        tab("Shopping").performClick()
        await("Your shopping list is empty. Open a recipe and choose “Add to shopping list”, or type an item above.")
        onNodeWithText("Clear").assertIsNotEnabled()
        onNodeWithText("Add item").performTextInput("2 onions")
        onNodeWithText("Add").performClick()

        await("Onions")
        onNodeWithText("Onions").performClick()
        await("Added by hand")
        onNode(hasText("Produce") and hasClickAction()).performClick()
        onNodeWithText("Frozen").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Frozen") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Close").performClick()
        onNode(hasText("Frozen") and isHeading()).assertExists()

        onNodeWithText("Send").performClick()
        assertEquals("Frozen\n- Onions: 2", env.sharer.texts.single().second)

        onNodeWithText("Clear").performClick()
        onNodeWithText("Clear the whole list?").assertExists()
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Clear the whole list?").assertDoesNotExist()
        onNodeWithText("Onions").assertExists()

        onNodeWithText("Clear").performClick()
        onNodeWithText("Clear list").performClick()
        await("Your shopping list is empty. Open a recipe and choose “Add to shopping list”, or type an item above.")
    }
}
