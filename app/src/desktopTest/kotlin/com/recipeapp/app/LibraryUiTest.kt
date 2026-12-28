package com.recipeapp.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTextExactly
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class LibraryUiTest {
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    private val env = TestEnv()

    private fun ComposeUiTest.launch() {
        val graph = env.graph()
        setContent { Box(Modifier.requiredSize(360.dp, 700.dp)) { App(graph) } }
    }

    private fun ComposeUiTest.await(text: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.awaitGone(text: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    private fun ComposeUiTest.click(text: String) {
        onNodeWithText(text).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.icon(label: String) {
        onNodeWithContentDescription(label).performClick()
        waitForIdle()
    }

    private val field = hasSetTextAction()

    /** The chip [label], scrolled into view in the filter row. */
    private fun ComposeUiTest.chip(label: String) = run {
        onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).performScrollToNode(hasText(label))
        onNodeWithText(label)
    }

    private fun ComposeUiTest.choose(label: String) {
        chip(label).performClick()
        waitForIdle()
    }

    /** A 360dp phone at [fontScale] shows two cards side by side or one to a row. */
    private fun columnsAt(fontScale: Float, columns: Int) = runComposeUiTest {
        env.save("Stew", "beef")
        env.save("Toast", "bread")
        val graph = env.graph()
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                Box(Modifier.requiredSize(360.dp, 700.dp)) { App(graph) }
            }
        }
        await("Toast")
        val lefts = listOf("Stew", "Toast").map { onNodeWithText(it).getBoundsInRoot().left }
        assertEquals(columns, lefts.distinct().size)
    }

    @Test fun theGridHasTwoColumnsAtTheNormalFontSize() = columnsAt(1f, 2)

    @Test fun theGridKeepsTwoColumnsAtASlightlyLargerFont() = columnsAt(1.3f, 2)

    @Test fun theGridHasOneColumnAtALargeFont() = columnsAt(1.8f, 1)

    @Test fun cardsAndListRowsShowTheTotalTimeAndNothingWhenThereIsNone() = runComposeUiTest {
        env.save("Stew", "beef", totalTime = "50 minutes")
        env.save("Toast", "bread")
        env.save("Soup", "leek", totalTime = "  ")
        launch()
        await("Stew")

        fun check() {
            onNodeWithText("Stew").assert(hasTextExactly("S", "Stew", "50 minutes"))
            onNodeWithText("Toast").assert(hasTextExactly("T", "Toast"))
            onNodeWithText("Soup").assert(hasTextExactly("S", "Soup"))
        }
        check()
        icon("More options")
        click("Show as list")
        check()
        icon("More options")
        click("Show as grid")
        check()
    }

    @Test fun searchOpensFocusedStaysOpenWithTextAndClosingItClearsTheQuery() = runComposeUiTest {
        env.save("Pancakes", "flour"); env.save("Soup", "leek")
        launch()
        onNode(isHeading() and hasText("Recipes")).assertExists()
        await("Soup")
        onNode(field).assertDoesNotExist()

        icon("Search")
        onNode(field).assertIsFocused().performTextInput("pan")
        awaitGone("Soup")

        choose("Web")
        onNode(field and hasText("pan")).assertExists()

        icon("Close search")
        onNode(field).assertDoesNotExist()
        await("Soup")
    }

    @Test fun allClearsFiltersAndArchivedButNotTheSearch() = runComposeUiTest {
        env.save("Pancakes", "flour")
        launch()
        await("Pancakes")
        chip("All").assertIsSelected()

        icon("Search")
        onNode(field).performTextInput("pan")
        choose("PDF")
        choose("Archived")
        chip("All").assertIsNotSelected()

        choose("All")
        chip("All").assertIsSelected()
        chip("PDF").assertIsNotSelected()
        chip("Archived").assertIsNotSelected()
        onNode(field and hasText("pan")).assertExists()
        await("Pancakes")
    }

    @Test fun activeFiltersSitRightAfterAll() = runComposeUiTest {
        env.save("Pancakes", "flour", kind = SourceKind.WEB)
        launch()
        await("Pancakes")

        choose("YouTube")

        onNodeWithText("All").assertIsDisplayed()
        onNodeWithText("YouTube").assertIsDisplayed().assertIsSelected()
        val youTube = onNodeWithText("YouTube").getBoundsInRoot()
        check(youTube.left >= onNodeWithText("All").getBoundsInRoot().right)
        check(youTube.right <= onNodeWithText("Archived").getBoundsInRoot().left)
    }

    @Test fun ratingFiltersReadInWords() = runComposeUiTest {
        launch()
        for (label in listOf("3 stars and up", "4 stars and up", "5 stars")) chip(label).assertExists()
    }

    @Test fun aSearchWithNoResultsSaysSoAndClearsSearchAndFilters() = runComposeUiTest {
        env.save("Pancakes", "flour")
        launch()
        await("Pancakes")

        icon("Search")
        onNode(field).performTextInput("zzz")
        choose("PDF")
        await("No recipes match.")

        click("Clear search and filters")
        await("Pancakes")
        onNode(field).assertDoesNotExist()
        chip("All").assertIsSelected()
    }

    @Test fun anEmptyLibraryHasItsOwnMessageAndAWayToAdd() = runComposeUiTest {
        launch()
        await("No recipes yet.")
        onNodeWithText("Clear search and filters").assertDoesNotExist()

        onNodeWithText("photo", substring = true).assertExists()
        click("Add a recipe")
        onNode(isHeading() and hasText("Add a recipe")).assertExists()
    }

    @Test fun archivedWithNothingArchivedSaysSo() = runComposeUiTest {
        env.save("Pancakes", "flour")
        launch()
        await("Pancakes")

        choose("Archived")
        await("Nothing archived.")
        onNodeWithText("No recipes match.").assertDoesNotExist()
        click("Clear search and filters")
        await("Pancakes")
    }

    @Test fun whenEverythingIsArchivedTheLibrarySaysSoAndShowsThem() = runComposeUiTest {
        env.repo.setArchived(env.save("Pancakes", "flour").id, true)
        launch()

        await("All your recipes are archived.")
        onNodeWithText("No recipes yet.").assertDoesNotExist()
        click("Show archived recipes")
        await("Pancakes")
        chip("Archived").assertIsSelected()
    }

    @Test fun tagsHaveARowOfTheirOwnUnderTheFilters() = runComposeUiTest {
        env.repo.setTags(env.save("Stew", "beef").id, listOf("Winter", "Dinner"))
        env.repo.setTags(env.save("Toast", "bread").id, listOf("Breakfast"))
        launch()
        await("Stew")
        fun chipNode(tag: String) = onNode(hasTextExactly(tag) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        val all = onNodeWithText("All").getBoundsInRoot()
        for (tag in listOf("#Breakfast", "#Dinner", "#Winter")) check(chipNode(tag).assertIsDisplayed().getBoundsInRoot().top >= all.bottom)

        System.getenv("SCREENSHOT_DIR")?.let { // to look over by hand
            javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", java.io.File(it, "library-tags.png"))
        }
        chipNode("#Winter").performClick()
        awaitGone("Toast")
        chipNode("#Winter").assertIsSelected()
        check(chipNode("#Winter").getBoundsInRoot().right <= chipNode("#Dinner").getBoundsInRoot().left) // chosen ones first
        click("All")
        await("Toast")
    }

    @Test fun withoutTagsThereIsOnlyTheFilterRow() = runComposeUiTest {
        env.save("Stew", "beef")
        launch()
        await("Stew")
        val rows = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).fetchSemanticsNodes()
        assertEquals(1, rows.size)
    }

    @Test fun theGridAndTheListShowTheTags() = runComposeUiTest {
        env.repo.setTags(env.save("Stew", "beef", totalTime = "2 hours").id, listOf("Winter", "Dinner"))
        env.save("Toast", "bread")
        launch()
        await("Stew")
        onNode(hasText("Stew") and hasText("2 hours") and hasText("#Dinner #Winter")).assertIsDisplayed()
        icon("More options")
        click("Show as list")
        onNode(hasText("Stew") and hasText("2 hours") and hasText("#Dinner #Winter")).assertIsDisplayed()
    }
}
