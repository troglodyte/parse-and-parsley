package com.recipeapp.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

@OptIn(ExperimentalTestApi::class)
class LibraryToDetailUiTest {
    // Navigation checks lifecycle changes happen on "Main"; point it at an unconfined test dispatcher.
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    @Test fun openRecipeAndMarkCooked() = runComposeUiTest {
        val env = TestEnv()
        val recipe = env.save("Pancakes", "2 cups flour")
        val graph = env.graph()
        setContent { App(graph) }

        onNodeWithText("Pancakes").assertExists().performClick()
        onNodeWithText("2 cups flour", substring = true).assertExists()
        onNodeWithText("Not cooked yet.").assertExists()
        onNodeWithText("Mark cooked").performClick()
        onNodeWithText("Mark as cooked").assertExists()
        onNodeWithText("Save").performClick()
        waitForIdle()

        assertEquals(1, env.repo.get(recipe.id)!!.cooked.size)
        onNodeWithText("Mark as cooked").assertDoesNotExist()
        onNodeWithText("Not cooked yet.").assertDoesNotExist()
    }

    @Test fun markCookedOffersARatingAndANoteAndCancelStoresNothing() = runComposeUiTest {
        val recipe = env.save("Pancakes", "2 cups flour")
        env.repo.setRating(recipe.id, 3)
        openPancakes(height = 3000)
        fun inDialog(label: String) = onNode(hasContentDescription(label) and hasAnyAncestor(isDialog()))

        onNodeWithText("Mark cooked").performClick()
        inDialog("Rating 3 of 5").assertExists()
        inDialog("Rate 5").performClick()
        onNodeWithText("Note (optional)").performTextInput("too salty")
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        assertEquals(3, env.repo.get(recipe.id)!!.rating)
        assertTrue(env.repo.get(recipe.id)!!.cooked.isEmpty())

        onNodeWithText("Mark cooked").performClick()
        onNodeWithText("too salty").assertDoesNotExist()
        inDialog("Rate 5").performClick()
        onNodeWithText("Note (optional)").performTextInput("less salt")
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals(5, env.repo.get(recipe.id)!!.rating)
        assertEquals(listOf<String?>("less salt"), env.repo.get(recipe.id)!!.cooked.map { it.note })
        onNodeWithText("less salt", substring = true).assertExists()
    }

    private val env = TestEnv()

    private fun ComposeUiTest.openPancakes(height: Int = 700) {
        val graph = env.graph()
        // Held to the top, so that a page taller than the window can still be clicked from its top down.
        setContent { Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(360.dp, height.dp)) { App(graph) } }
        onNodeWithText("Pancakes").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.fromMenu(item: String) {
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText(item).performClick()
        waitForIdle()
    }

    @Test fun ingredientsComeAboveStepsAndNothingIsTicked() = runComposeUiTest {
        env.save("Pancakes", "2 cups flour", "1 cup milk")
        openPancakes(height = 3000) // tall enough for the whole page

        val ingredients = onNode(hasText("Ingredients") and isHeading()).getBoundsInRoot()
        val steps = onNode(hasText("Steps") and isHeading()).getBoundsInRoot()
        assertTrue(ingredients.bottom <= onNodeWithText("1 cup milk").getBoundsInRoot().top)
        assertTrue(onNodeWithText("1 cup milk").getBoundsInRoot().bottom <= steps.top)
        assertTrue(steps.bottom <= onNodeWithText("Mix.").getBoundsInRoot().top)
        onNodeWithText("Add to shopping list").assertExists()
        onNodeWithText("Instructions").assertDoesNotExist()
        onAllNodes(isToggleable()).assertCountEquals(0)
    }

    @Test fun moreOptionsHoldsTheRecipeActionsAndDeleteStillAsks() = runComposeUiTest {
        val recipe = env.save("Pancakes", "2 cups flour")
        openPancakes()

        onNodeWithText("Edit").assertDoesNotExist()
        onNodeWithContentDescription("More options").performClick()
        for (item in listOf("Edit", "Share text", "Share file", "Archive", "Delete")) onNodeWithText(item).assertExists()
        onNodeWithText("Archive").performClick()
        waitForIdle()
        assertTrue(env.repo.get(recipe.id)!!.archived)
        onNodeWithText("Archived").assertExists()
        fromMenu("Unarchive")
        onNodeWithText("Archived").assertDoesNotExist()

        fromMenu("Share text")
        assertEquals("Pancakes", env.sharer.texts.single().first)
        onNodeWithText("text").assertIsDisplayed() // what the sharer answered
        fromMenu("Share file")
        assertEquals(1, env.sharer.bundles.size)

        fromMenu("Delete")
        onNodeWithText("Delete this recipe?").assertExists()
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        assertTrue(env.repo.get(recipe.id) != null)
        fromMenu("Delete")
        onNodeWithText("Delete").performClick()
        waitForIdle()
        assertNull(env.repo.get(recipe.id))
    }

    /** On desktop the message is the only record of where a shared file was saved. */
    @Test fun theShareResultStaysUntilDismissed() = runComposeUiTest {
        env.save("Pancakes", "2 cups flour")
        openPancakes()
        fromMenu("Share file")

        mainClock.advanceTimeBy(60_000)
        waitForIdle()
        onNodeWithText("bundle").assertIsDisplayed()
        onNodeWithContentDescription("Dismiss").performClick()
        waitForIdle()
        onNodeWithText("bundle").assertDoesNotExist()
    }

    /** Android: the share sheet is the feedback, so nothing is left lying over the recipe. */
    @Test fun aShareWithNoResultShowsNoMessage() = runComposeUiTest {
        env.save("Pancakes", "2 cups flour")
        env.sharer.silent = true
        openPancakes()

        fromMenu("Share text")
        fromMenu("Share file")

        assertEquals(1, env.sharer.bundles.size)
        onNodeWithContentDescription("Dismiss").assertDoesNotExist()
    }

    @Test fun withoutAPhotoTheTitleSitsBetweenBackAndMoreOptions() = runComposeUiTest {
        env.save("Pancakes", "2 cups flour")
        openPancakes()

        val title = onNode(hasText("Pancakes") and isHeading()).getBoundsInRoot()
        val back = onNodeWithContentDescription("Back").assertHeightIsAtLeast(48.dp).getBoundsInRoot()
        val more = onNodeWithContentDescription("More options").assertHeightIsAtLeast(48.dp).getBoundsInRoot()
        assertTrue(back.right <= title.left && title.right <= more.left)
        assertTrue(title.top < back.bottom)
        assertBackAndMoreStay()

        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNode(hasText("Recipes") and isHeading()).assertExists()
    }

    @Test fun withAPhotoTheTitleIsBelowItAndBackAndMoreOptionsStay() = runComposeUiTest {
        val recipe = env.save("Pancakes", "2 cups flour")
        val jpeg = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", it) }
        env.repo.setHeroImage(recipe.id, jpeg.toByteArray(), "image/jpeg")
        openPancakes()

        // 4:3 across the 360 dp page.
        assertTrue(onNode(hasText("Pancakes") and isHeading()).getBoundsInRoot().top >= 270.dp)
        assertTrue(onNodeWithContentDescription("Back").getBoundsInRoot().bottom < 270.dp)
        assertBackAndMoreStay()
    }

    @Test fun aTitleWordTooWideToSitBetweenTheButtonsGoesBelowThem() = runComposeUiTest {
        val word = "Pneumonoultramicroscopicsilicovolcanoconiosis"
        env.save(word, "2 cups flour")
        val graph = env.graph()
        setContent { Box(Modifier.requiredSize(360.dp, 700.dp)) { App(graph) } }
        onNodeWithText(word).performClick()
        waitForIdle()

        val title = onNode(hasText(word) and isHeading()).getBoundsInRoot()
        assertTrue(title.top >= onNodeWithContentDescription("Back").getBoundsInRoot().bottom)
    }

    private fun ComposeUiTest.assertBackAndMoreStay() {
        val before = onNodeWithContentDescription("Back").getBoundsInRoot()
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add a tag"))
        onNodeWithContentDescription("Back").assertIsDisplayed()
        onNodeWithContentDescription("More options").assertIsDisplayed()
        assertEquals(before, onNodeWithContentDescription("Back").getBoundsInRoot())
    }
}
