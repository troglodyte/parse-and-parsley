package com.recipeapp.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.recipeapp.app.importing.ImagePicker
import com.recipeapp.app.importing.PickResult
import com.recipeapp.app.ui.AppTheme
import com.recipeapp.app.detail.DetailScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RecipePhotosUiTest {
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    private val env = TestEnv()
    private val id = env.save("Pancakes", "flour").id
    private var picked: PickResult? = null
    private fun recipe() = env.repo.get(id)!!

    private fun photo(color: Color, w: Int = 400, h: Int = 300): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply { paint = color; fillRect(0, 0, w, h); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    private fun ComposeUiTest.launch(fontScale: Float = 1f) {
        val graph = env.graph(imagePicker = ImagePicker { picked })
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                AppTheme { Box(Modifier.requiredSize(360.dp, 700.dp)) { DetailScreen(graph, id, onBack = {}, onEdit = {}, onViewList = {}) } }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.scrollTo(text: String) = onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))
    private fun ComposeUiTest.click(text: String) { onNodeWithText(text).performClick(); waitForIdle() }
    private fun ComposeUiTest.menu(entry: String) { onNodeWithContentDescription("More options").performClick(); click(entry) }

    /** Screenshots go to `$SCREENSHOT_DIR` when that variable is set, to look over by hand. */
    private fun ComposeUiTest.shot(name: String) {
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "photos-$name.png"))
    }

    @Test fun photosAddedToTheNotesAreSwipedToFromTheMainImage() = runComposeUiTest {
        env.repo.setHeroImage(id, photo(Color.ORANGE))
        picked = PickResult.Pages(listOf(photo(Color.BLUE), photo(Color.GREEN)))
        launch()
        scrollTo("Add photos")
        click("Add photos")
        waitUntil(timeoutMillis = 5_000) { recipe().photos.size == 2 }
        waitForIdle()
        onNodeWithContentDescription("Notes photo 2 of 2").assertExists()
        shot("notes")

        scrollTo("Pancakes")
        onNodeWithContentDescription("Picture 1 of 3").assertIsDisplayed().performTouchInput { swipeLeft() }
        waitForIdle()
        onNodeWithContentDescription("Picture 2 of 3").assertIsDisplayed()
        waitForIdle()
        shot("pager")
    }

    @Test fun theMainImageCanBeChangedAndTheOldOneIsKept() = runComposeUiTest {
        val old = env.repo.setHeroImage(id, photo(Color.ORANGE))
        picked = PickResult.Pages(listOf(photo(Color.BLUE)))
        launch()
        menu("Change main image")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Choose the recipe main image")).fetchSemanticsNodes().isNotEmpty() }
        click("Done")
        assertTrue(recipe().heroImage != old)
        assertEquals(listOf(old), recipe().photos)
        onNodeWithContentDescription("Picture 1 of 2").assertIsDisplayed()
    }

    @Test fun aNewMainImageIsTheOneOnShow() = runComposeUiTest {
        env.repo.addPhotos(id, listOf(photo(Color.BLUE), photo(Color.GREEN)))
        picked = PickResult.Pages(listOf(photo(Color.ORANGE)))
        launch()
        onNodeWithContentDescription("Picture 1 of 2").assertIsDisplayed()
        menu("Add main image")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Choose the recipe main image")).fetchSemanticsNodes().isNotEmpty() }
        click("Done")
        onNodeWithContentDescription("Picture 1 of 3").assertIsDisplayed()
    }

    @Test fun moreThanOnePhotoForTheMainImageIsRefusedWithAMessage() = runComposeUiTest {
        picked = PickResult.Pages(listOf(photo(Color.BLUE), photo(Color.GREEN)))
        launch()
        menu("Add main image")
        onNodeWithText("Choose just one photo for the main image.").assertExists()
        assertEquals(null, recipe().heroImage)
    }

    @Test fun anUnreadablePhotoAddsNoneAndSaysSo() = runComposeUiTest {
        picked = PickResult.Pages(listOf(photo(Color.BLUE), byteArrayOf(1, 2)))
        launch()
        scrollTo("Add photos")
        click("Add photos")
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("none were added", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(recipe().photos.isEmpty())
    }

    @Test fun aNotesPhotoOpensFullScreenAndCanBecomeTheMainImageOrBeRemoved() = runComposeUiTest {
        env.repo.addPhotos(id, listOf(photo(Color.BLUE), photo(Color.GREEN, 300, 500)))
        val (blue, green) = recipe().photos
        launch()
        onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasContentDescription("Notes photo 2 of 2"))
        onNode(hasSetTextAction() and hasText("Your notes (Markdown)")).performTextInput("unsaved")
        onNodeWithContentDescription("Notes photo 2 of 2").performClick()
        waitForIdle()
        onNodeWithText("Photo 2 of 2").assertIsDisplayed()
        onNodeWithText("Save notes").assertDoesNotExist() // the page underneath is out of reach
        shot("viewer")
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNode(hasSetTextAction() and hasText("unsaved")).assertIsDisplayed()

        onNodeWithContentDescription("Notes photo 2 of 2").performClick()
        waitForIdle()
        click("Set as recipe main image")
        assertEquals(green, assertNotNull(recipe().heroImage))
        assertEquals(listOf(blue), recipe().photos)

        onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasContentDescription("Notes photo 1 of 1"))
        onNodeWithContentDescription("Notes photo 1 of 1").performClick()
        waitForIdle()
        click("Remove")
        onNodeWithText("Remove this photo?").assertExists()
        onAllNodes(hasText("Remove"))[1].performClick()
        waitForIdle()
        assertTrue(recipe().photos.isEmpty())
    }

    @Test fun theViewerAndNotesFitAtALargeFont() = runComposeUiTest {
        env.repo.setHeroImage(id, photo(Color.ORANGE))
        env.repo.addPhotos(id, listOf(photo(Color.BLUE)))
        launch(fontScale = 1.8f)
        shot("top-large")
        scrollTo("Add photos")
        shot("notes-large")
        onNodeWithContentDescription("Notes photo 1 of 1").performClick()
        waitForIdle()
        onNodeWithText("Set as recipe main image").assertIsDisplayed()
        onNodeWithText("Remove").assertIsDisplayed()
        shot("viewer-large")
    }
}
