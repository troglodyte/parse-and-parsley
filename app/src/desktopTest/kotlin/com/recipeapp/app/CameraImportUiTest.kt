package com.recipeapp.app

import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.navigationevent.DirectNavigationEventInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.onAllNodesWithText
import com.recipeapp.app.crop.CropScreen
import com.recipeapp.app.crop.CropState
import com.recipeapp.app.detail.DetailScreen
import com.recipeapp.app.importing.ImportScreen
import com.recipeapp.app.importing.ImportState
import com.recipeapp.app.importing.ImagePicker
import com.recipeapp.app.importing.ImportStep
import com.recipeapp.app.importing.toStep
import com.recipeapp.app.review.ReviewScreen
import com.recipeapp.app.review.ReviewState
import com.recipeapp.core.importing.ImageCropper
import com.recipeapp.core.importing.ImportOutcome
import com.recipeapp.core.importing.JavaImageCropper
import com.recipeapp.core.importing.MultiRecipe
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.model.ConfidenceReport
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.Ingredient
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Warning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.test.assertTrue

/** A cookbook-looking page: two recipes' worth of lines on cream paper. */
private fun fakePage(vararg lines: String): ByteArray {
    val img = BufferedImage(600, 800, BufferedImage.TYPE_INT_RGB)
    img.createGraphics().apply {
        color = Color(250, 244, 230); fillRect(0, 0, 600, 800)
        color = Color(60, 40, 30)
        font = java.awt.Font("SansSerif", java.awt.Font.BOLD, 26)
        lines.forEachIndexed { i, l ->
            if (l.startsWith("#")) { font = java.awt.Font("SansSerif", java.awt.Font.BOLD, 32); drawString(l.drop(1), 40, 70 + i * 44) }
            else { font = java.awt.Font("SansSerif", java.awt.Font.PLAIN, 22); drawString(l, 40, 70 + i * 44) }
        }
        dispose()
    }
    return ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
}

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class CameraImportUiTest {
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    /** Screenshots go to `$SCREENSHOT_DIR/c3-<name>.png` when that variable is set (manual look-over, not asserted). */
    private fun SemanticsNodeInteractionsProvider.shot(name: String) {
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "c3-$name.png"))
    }

    private val page1 = fakePage("#Vanilla Cake", "Ingredients", "2 cups flour", "1 cup sugar", "3 eggs", "Method", "1. Mix.", "2. Bake 30 minutes.")
    private val page2 = fakePage("#Buttercream Frosting", "Ingredients", "1 cup butter", "3 cups powdered sugar", "Method", "1. Beat until fluffy.")

    private fun draft() = RecipeDraft(
        "Vanilla Cake", "8", null, null,
        listOf(IngredientGroup(null, listOf("2 cups flour", "1 cup sugar", "3 eggs", "1 cup butter", "3 cups powdered sugar").map { Ingredient(it, null, null, it, null) })),
        listOf("Mix.", "Bake 30 minutes.", "Beat until fluffy."), emptyList(), null, null, Provenance.TEXT_RULES,
    )

    private fun outcome() = ImportOutcome.Extracted(
        ImportResult.Success(draft(), ConfidenceReport(true, listOf(Warning.LOW_OCR_CONFIDENCE), emptyList(), 1.0), listOf(Provenance.TEXT_RULES)),
        ImportSnapshot(SourceKind.IMAGE, null, "Vanilla Cake\nIngredients\n2 cups flour\n1 cup sugr\n3 eggs", mapOf("page-1.jpg" to page1, "page-2.jpg" to page2)),
        ImportDocument(SourceKind.IMAGE, null, null, emptyList(), "x", emptyList(), emptyList(), false),
        MultiRecipe(listOf(MultiRecipe.Section("Vanilla Cake", "2 cups flour\n1 cup sugar\n3 eggs"), MultiRecipe.Section("Buttercream Frosting", "1 cup butter\n3 cups powdered sugar"))),
        listOf("1 cup sugr"),
    )

    @Test fun reviewShowsTheMultiRecipeWarningAndSaveWaits() = runComposeUiTest {
        val env = TestEnv()
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val state = ReviewState((outcome().toStep() as ImportStep.Review).content, env.repo, scope, { _, _ -> outcome() },
            reimport = { outcome() }, cropper = JavaImageCropper())
        setContent { ReviewScreen(state, JavaImageCropper(), onLeave = {}, onSaved = {}) }
        waitForIdle()
        onNodeWithText("This page looks like it has 2 recipes.").assertExists()
        onNodeWithText("Crop to one recipe").assertExists()
        onNodeWithText("Save").assertIsNotEnabled()
        shot("review-multi-recipe")
        onNodeWithText("It's one recipe").performClick()
        waitForIdle()
        onNodeWithText("Save").assertIsEnabled()
        assertTrue(onAllNodesWithText("This page looks like it has 2 recipes.").fetchSemanticsNodes().isEmpty())
    }

    /** The notices can be taller than the screen, at a large font or with the keyboard up; the editor must stay in reach. */
    @Test fun theEditorKeepsItsRoomUnderTheWarnings() = runSkikoComposeUiTest(size = Size(360f, 560f)) {
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val state = ReviewState((outcome().toStep() as ImportStep.Review).content, TestEnv().repo, scope, { _, _ -> outcome() },
            reimport = { outcome() }, cropper = JavaImageCropper())
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.8f)) {
                ReviewScreen(state, JavaImageCropper(), onLeave = {}, onSaved = {})
            }
        }
        waitForIdle()
        onNode(hasSetTextAction() and hasText("Title")).assertIsDisplayed()
        onNodeWithText("It's one recipe").performScrollTo().assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithText("Save").assertIsEnabled()
    }

    @Test fun systemBackOnTheCropScreenFromReviewKeepsTheImport() = runComposeUiTest {
        val state = ReviewState((outcome().toStep() as ImportStep.Review).content, TestEnv().repo, CoroutineScope(UnconfinedTestDispatcher()),
            { _, _ -> outcome() }, reimport = { outcome() }, cropper = JavaImageCropper())
        val systemBack = DirectNavigationEventInput()
        var left = 0
        setContent { WithSystemBack(systemBack) { ReviewScreen(state, JavaImageCropper(), onLeave = { left++ }, onSaved = {}) } }
        onAllNodesWithText("Set as recipe main image")[0].performScrollTo().performClick()
        // The pages are read off the main thread.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Choose the recipe main image").fetchSemanticsNodes().isNotEmpty() }

        runOnIdle { systemBack.backCompleted() }
        waitForIdle()

        assertEquals(0, left)
        onNodeWithText("Choose the recipe main image").assertDoesNotExist()
        onNodeWithText("Save").assertExists()
    }

    @Test fun cropButtonOpensTheCropScreen() = runComposeUiTest {
        val env = TestEnv()
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val state = ReviewState((outcome().toStep() as ImportStep.Review).content, env.repo, scope, { _, _ -> outcome() },
            reimport = { outcome() }, cropper = JavaImageCropper())
        setContent { ReviewScreen(state, JavaImageCropper(), onLeave = {}, onSaved = {}) }
        onNodeWithText("Crop to one recipe").performClick()
        waitForIdle()
        onNodeWithText("Which page has the recipe?").assertExists()
        onNodeWithText("Page 2").performClick()
        waitForIdle()
        onNodeWithText("Crop to one recipe").assertExists() // the crop screen's title
        onNodeWithText("Done").assertExists()
        shot("crop-screen")
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        onNodeWithText("Save").assertExists()
    }

    /** A fingertip lands about 20 dp off; on a dense screen that is far more pixels than on a desktop. */
    @Test fun cropCornerIsEasyToGrabOnADenseScreen() = runComposeUiTest {
        val state = CropState(page1, JavaImageCropper())
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(3f)) { CropScreen(state, "Crop", onDone = {}, onCancel = {}) }
        }
        waitForIdle()
        onNodeWithContentDescription("Page to crop").performTouchInput {
            val miss = 15 * 3f // 15 dp each way, 21 dp from the corner
            val from = Offset(width * 0.95f - miss, height * 0.95f - miss)
            // A first move well past the touch slop: the corner is chosen by where the finger landed, not where it is now.
            down(from); moveBy(Offset(-width * 0.2f, -height * 0.2f)); moveBy(Offset(-width * 0.1f, -height * 0.1f)); up()
        }
        val r = state.rect.value
        assertEquals(0.05f, r.left)
        assertEquals(0.05f, r.top)
        assertEquals(0.65f, r.right, 0.01f) // the corner follows the finger exactly
        assertEquals(0.65f, r.bottom, 0.01f)
    }

    @Test fun cropScreenAloneRendersTheImage() = runComposeUiTest {
        val state = CropState(page1, JavaImageCropper())
        var got: ByteArray? = null
        setContent { CropScreen(state, "Choose the recipe main image", onDone = { got = it }, onCancel = {}) }
        waitForIdle()
        onNodeWithText("Done").performClick()
        assertTrue(got!!.isNotEmpty())
    }

    @Test fun originalViewShowsImagePagesAndSetsTheMainImage() = runComposeUiTest {
        val env = TestEnv()
        val saved = env.repo.saveNew(draft(), SourceKind.IMAGE, ImportSnapshot(SourceKind.IMAGE, null, "Vanilla Cake", mapOf("page-1.jpg" to page1, "page-2.jpg" to page2)))
        val graph = env.graph()
        setContent { DetailScreen(graph, saved.id, onBack = {}, onEdit = {}, onViewList = {}) }
        onNode(hasScrollAction()).performScrollToNode(hasText("Original"))
        onNode(hasText("Original") and hasStateDescription("Closed")).assertExists()
        onNodeWithText("Original").performClick()
        waitForIdle()
        onNode(hasScrollAction()).performScrollToNode(hasText("Original") and hasStateDescription("Open"))
        shot("original-image-pages")
        onNode(hasScrollAction()).performTouchInput { swipeUp(startY = bottom - 50f, endY = top + 50f) }
        waitForIdle()
        onAllNodesWithText("Set as recipe main image")[1].performClick()
        waitForIdle()
        onNodeWithText("Choose the recipe main image").assertExists()
        onNodeWithText("Done").performClick()
        waitForIdle()
        assertTrue(env.repo.get(saved.id)!!.heroImage != null)
    }

    @Test fun importScreenShowsCameraAndImagesDisabledOnDesktop() = runComposeUiTest {
        val env = TestEnv()
        val state = ImportState(CoroutineScope(UnconfinedTestDispatcher()), { error("unused") }, { _, _ -> error("unused") }) { error("unused") }
        setContent { ImportScreen(state, env.picker, onBack = {}, onReview = {}, onSettings = {}) }
        onNodeWithText("Take a photo").assertIsNotEnabled()
        onNodeWithText("Choose images").assertIsNotEnabled()
        onAllNodesWithText("Not available on desktop").assertCountEquals(2) // one on each photo row
        onNodeWithText("Choose a file").assertIsEnabled()
    }

    @Test fun importScreenImagesEntryStartsAnImageImport() = runComposeUiTest {
        val env = TestEnv()
        val sent = mutableListOf<Any>()
        val state = ImportState(CoroutineScope(UnconfinedTestDispatcher()), { sent += it; ImportOutcome.Unreadable("stop") }, { _, _ -> error("unused") }) { error("unused") }
        setContent { ImportScreen(state, env.picker, images = ImagePicker { com.recipeapp.app.importing.PickResult.Pages(listOf(page1)) }, onBack = {}, onReview = {}, onSettings = {}) }
        onAllNodesWithText("Not available on desktop").assertCountEquals(1) // only the camera is missing
        onNodeWithText("Choose images").assertIsEnabled().performClick()
        waitForIdle()
        assertTrue(sent.single() is com.recipeapp.core.importing.ImportSource.Images)
    }
}
