package com.recipeapp.app

import androidx.compose.runtime.remember
import androidx.navigationevent.NavigationEvent
import com.recipeapp.core.importing.ImportSource
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.backhandler.LocalCompatNavigationEventDispatcherOwner
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import com.recipeapp.core.keys.EnvKeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import javax.imageio.ImageIO
import java.io.ByteArrayOutputStream
import java.awt.image.BufferedImage
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.Provenance
import com.recipeapp.core.model.ImportSnapshot
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.runtime.Composable

/** [content] with its own back dispatcher, so that a test can press the system's Back through [input]. */
@OptIn(InternalComposeUiApi::class)
@Composable
fun WithSystemBack(input: DirectNavigationEventInput, content: @Composable () -> Unit) {
    val owner = remember {
        object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher().apply { addInput(input) }
        }
    }
    CompositionLocalProvider(LocalCompatNavigationEventDispatcherOwner provides owner, content = content)
}

/** A bottom bar item, told apart from a screen title with the same word by being selectable. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.tab(name: String): SemanticsNodeInteraction = onNode(hasText(name) and isSelectable())

@OptIn(ExperimentalTestApi::class)
class NavigationUiTest {
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    private val env = TestEnv()

    private val systemBack = DirectNavigationEventInput()

    private val shares = Channel<ImportSource>(Channel.UNLIMITED)

    /** The app with its own back dispatcher, so that a test can press the system's Back. */
    private fun ComposeUiTest.launch() {
        env.save("Pancakes", "2 cups flour")
        val graph = env.graph(EnvKeyVault { null })
        setContent { WithSystemBack(systemBack) { App(graph, incoming = remember { shares.receiveAsFlow() }) } }
    }

    private fun ComposeUiTest.click(text: String) {
        onNodeWithText(text).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.addRecipe() {
        onNodeWithContentDescription("Add a recipe").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.press(tab: String) {
        tab(tab).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.back() {
        runOnIdle { systemBack.backCompleted() }
        waitForIdle()
    }

    private fun ComposeUiTest.arrow() {
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.assertNoBar() {
        for (name in listOf("Recipes", "Shopping", "Settings")) tab(name).assertDoesNotExist()
    }

    private fun ComposeUiTest.assertOn(title: String) = onNode(hasText(title) and isHeading()).assertExists()

    private fun ComposeUiTest.assertOnLibrary() {
        assertOn("Recipes")
        tab("Recipes").assertIsSelected()
    }

    private fun ComposeUiTest.assertOnRecipe() {
        assertNoBar()
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add to shopping list"))
    }

    private fun ComposeUiTest.fromRecipe(button: String) {
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText(button))
        click(button)
    }

    private fun ComposeUiTest.editFromRecipe() {
        onNodeWithContentDescription("More options").performClick()
        click("Edit")
    }

    @Test fun barShowsOnTheThreeMainScreensOnly() = runComposeUiTest {
        launch()
        assertOnLibrary()
        for (name in listOf("Recipes", "Shopping", "Settings")) tab(name).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

        press("Shopping")
        assertOn("Shopping")
        tab("Shopping").assertIsSelected()
        onNodeWithContentDescription("Back").assertDoesNotExist()

        press("Settings")
        assertOn("Settings")
        tab("Settings").assertIsSelected()
        onNodeWithContentDescription("Back").assertDoesNotExist()

        press("Recipes")
        assertOnLibrary()

        click("Pancakes")
        assertNoBar()
        editFromRecipe()
        assertOn("Edit recipe")
        assertNoBar()
        arrow()
        back()

        addRecipe()
        assertOn("Add a recipe")
        assertNoBar()
        click("Paste text")
        onNodeWithText("Paste the recipe text").performTextInput("Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil.")
        click("Import text")
        assertOn("Review")
        assertNoBar()
    }

    @Test fun systemBackFromATabLandsOnTheLibraryHoweverOftenTheBarWasTapped() = runComposeUiTest {
        launch()
        repeat(2) {
            press("Shopping")
            press("Shopping")
            press("Settings")
            press("Settings")
        }
        back()
        assertOnLibrary()

        press("Settings")
        press("Shopping")
        back()
        assertOnLibrary()
    }

    @Test fun shoppingFromARecipeGoesBackToIt() = runComposeUiTest {
        launch()
        click("Pancakes")
        fromRecipe("Add to shopping list")
        click("View list")
        assertOn("Shopping")
        tab("Shopping").assertIsSelected()
        arrow()
        assertOnRecipe()

        // The page forgets its "View list" notice once left, so it is made again.
        fun viewListAgain() {
            fromRecipe("Add to shopping list")
            click("Add again")
            click("View list")
        }
        viewListAgain()
        back()
        assertOnRecipe()

        viewListAgain()
        press("Recipes")
        assertOnLibrary()
    }

    @Test fun settingsFromAddARecipeGoesBackToIt() = runComposeUiTest {
        launch()
        addRecipe()
        onNodeWithText("Web page or YouTube link").performTextInput("https://youtu.be/dQw4w9WgXcQ")
        click("Import link")

        click("Open Settings")
        assertOn("Settings")
        tab("Settings").assertIsSelected()
        press("Settings") // already selected: the way back stays
        arrow()
        assertOn("Add a recipe")
        assertNoBar()

        click("Open Settings")
        back()
        assertOn("Add a recipe")

        click("Open Settings")
        press("Shopping")
        back()
        assertOnLibrary()
    }

    private fun ComposeUiTest.share(url: String) {
        shares.trySend(ImportSource.Url(url))
        waitForIdle()
    }

    @Test fun aShareOnATabOpensAddARecipeAndBackReturnsThere() = runComposeUiTest {
        launch()
        for (name in listOf("Shopping", "Settings")) {
            press(name)
            share("https://example.com/$name")
            assertOn("Add a recipe")
            onNodeWithText("https://example.com/$name").assertExists()
            arrow()
            assertOn(name)
            tab(name).assertIsSelected()
            onNodeWithContentDescription("Back").assertDoesNotExist()
            press("Recipes")
        }
    }

    /** The back gesture composes the screen underneath while Add a recipe is still the top one. */
    @Test fun aPredictiveBackLeavesNoBackArrowOnATabThatSitsOnTheLibrary() = runComposeUiTest {
        launch()
        for (name in listOf("Shopping", "Settings")) {
            press(name)
            share("https://example.com/$name")
            runOnIdle { systemBack.backStarted(NavigationEvent()) }
            waitForIdle()
            runOnIdle { systemBack.backProgressed(NavigationEvent(progress = 0.5f)) }
            waitForIdle()
            assertOn(name) // already composed, under the finger
            back()
            assertOn(name)
            onNodeWithContentDescription("Back").assertDoesNotExist()
            press("Recipes")
        }
    }

    @Test fun backWithUnsavedEditsAsksFirst() = runComposeUiTest {
        launch()
        click("Pancakes")
        editFromRecipe()
        onNode(hasSetTextAction() and hasText("Pancakes")).performTextReplacement("Changed")

        for (leave in listOf<ComposeUiTest.() -> Unit>({ arrow() }, { back() })) {
            leave()
            onNodeWithText("Discard your changes?").assertExists()
            click("Keep editing")
            assertOn("Edit recipe")
        }
    }

    @Test fun systemBackOnAnUnsavedImportAsksFirst() = runComposeUiTest {
        launch()
        addRecipe()
        click("Paste text")
        onNodeWithText("Paste the recipe text").performTextInput("Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil.")
        click("Import text")
        onNode(hasSetTextAction() and hasText("Soup")).performTextReplacement("Changed")
        back()
        onNodeWithText("Discard this recipe?").assertExists()
    }

    /** A second tap that lands while the screen is still animating away. */
    private fun ComposeUiTest.doubleTap(node: ComposeUiTest.() -> SemanticsNodeInteraction) {
        mainClock.autoAdvance = false
        node().performClick()
        mainClock.advanceTimeByFrame()
        node().performClick()
        mainClock.autoAdvance = true
        waitForIdle()
    }

    private fun ComposeUiTest.doubleTapArrow() = doubleTap { onNodeWithContentDescription("Back") }

    @Test fun aDoubleTapOnBackLeavesOneScreenOnly() = runComposeUiTest {
        launch()
        click("Pancakes")
        doubleTapArrow()
        assertOnLibrary()

        addRecipe()
        doubleTapArrow()
        assertOnLibrary()

        click("Pancakes")
        editFromRecipe()
        doubleTapArrow()
        assertOnRecipe()
    }

    @Test fun aDoubleTapOnSaveReturnsToTheRecipe() = runComposeUiTest {
        launch()
        click("Pancakes")
        editFromRecipe()
        doubleTap { onNodeWithText("Save") }
        assertOnRecipe()
    }

    @Test fun aDoubleTapOnTheArrowOfAListOpenedFromARecipeReturnsToTheRecipe() = runComposeUiTest {
        launch()
        click("Pancakes")
        fromRecipe("Add to shopping list")
        click("View list")
        doubleTapArrow()
        assertOnRecipe()
    }

    /** Saved with a page image, so that the recipe can crop a main image from it. */
    private fun saveWithPage(title: String) {
        val draft = RecipeDraft(
            title = title, yield = null, totalTime = null, description = null, notes = emptyList(), sourceUrl = null, heroImage = null,
            ingredientGroups = emptyList(), steps = listOf("Mix."), provenance = Provenance.TEXT_RULES,
        )
        val page = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(60, 80, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        env.repo.saveNew(draft, SourceKind.IMAGE, ImportSnapshot(SourceKind.IMAGE, null, "Cake", mapOf("page-1.jpg" to page)))
    }

    @Test fun systemBackOnTheCropScreenOfARecipeClosesTheCropOnly() = runComposeUiTest {
        saveWithPage("Cake")
        launch()
        click("Cake")
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Original"))
        click("Original")
        fromRecipe("Set as recipe main image")
        assertOn("Choose the recipe main image")

        back()

        onNodeWithText("Choose the recipe main image").assertDoesNotExist()
        onNodeWithContentDescription("More options").assertExists()
        assertNoBar()
    }

    @Test fun theLibraryKeepsItsLayoutFiltersAndSearchAcrossARecipe() = runComposeUiTest {
        launch()
        onNodeWithContentDescription("More options").performClick()
        click("Show as list")
        click("Web")
        onNodeWithContentDescription("Search").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).performTextInput("pan")
        waitForIdle()

        click("Pancakes")
        arrow()

        onNode(hasSetTextAction() and hasText("pan")).assertIsNotFocused() // no keyboard on return
        onNodeWithText("Web").assertIsSelected()
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Show as grid").assertExists()
    }

    @Test fun anOpenEmptySearchIsStillThereAfterARecipeAndTheIconFocusesIt() = runComposeUiTest {
        launch()
        onNodeWithContentDescription("Search").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).assertIsFocused()

        click("Pancakes")
        arrow()

        onNode(hasSetTextAction()).assertIsNotFocused()
        onNodeWithContentDescription("Search").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).assertIsFocused()
    }
}
