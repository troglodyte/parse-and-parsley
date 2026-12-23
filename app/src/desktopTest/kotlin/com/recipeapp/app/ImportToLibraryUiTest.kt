package com.recipeapp.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import com.recipeapp.app.importing.ImportScreen
import com.recipeapp.app.importing.createImportState
import kotlinx.coroutines.CoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.channels.Channel
import com.recipeapp.core.importing.ImportSource
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ImportToLibraryUiTest {
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    @Test fun pasteTextReviewFixTitleSaveShowsInLibrary() = runComposeUiTest {
        val env = TestEnv()
        val graph = env.graph()
        setContent { App(graph) }

        onNodeWithContentDescription("Add a recipe").performClick()
        onNodeWithText("Paste text").performClick()
        onNodeWithText("Paste the recipe text").performTextInput("Pancakes\n\nIngredients\n2 cups flour\n1 egg\n\nInstructions\n1. Mix.\n2. Fry.")
        onNodeWithText("Import text").performClick()
        waitForIdle()

        // Review: nothing saved yet, extractor shown, draft filled in.
        onNodeWithText("Review").assertExists()
        onNodeWithText("Read with", substring = true).assertExists()
        assertEquals(0, runBlocking { env.repo.observeLibrary().first().size })
        onNode(hasSetTextAction() and hasText("Pancakes")).performTextReplacement("Fluffy Pancakes")
        onNodeWithText("Save").performClick()
        waitForIdle()

        // Lands on the detail page; the library has the fixed title.
        onNodeWithText("2 cups flour", substring = true).assertExists()
        assertEquals(listOf("Fluffy Pancakes"), runBlocking { env.repo.observeLibrary().first().map { it.title } })
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNodeWithText("Fluffy Pancakes").assertExists()
    }

    @Test fun aShareDuringReviewOpensTheImportScreenWithIt() = runComposeUiTest {
        val shares = Channel<ImportSource>(Channel.UNLIMITED)
        val graph = TestEnv().graph()
        setContent { App(graph, incoming = remember { shares.receiveAsFlow() }) }
        shares.trySend(ImportSource.Text("Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil."))
        waitForIdle()
        onNodeWithText("Import text").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Review").fetchSemanticsNodes().isNotEmpty() }

        shares.trySend(ImportSource.Url("https://example.com/soup"))
        waitForIdle()
        onNodeWithText("Discard and open").performClick()
        waitForIdle()

        onNodeWithText("Add a recipe").assertExists()
        onNodeWithText("https://example.com/soup").assertExists()
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNodeWithText("Import link").assertDoesNotExist() // one Import screen, not two
        onNode(hasText("Recipes") and isHeading()).assertExists()
    }

    @Test fun pasteTextOpensInPlaceAndStaysOpenWhileItHasText() = runComposeUiTest {
        setContent { App(TestEnv().graph()) }
        onNodeWithContentDescription("Add a recipe").performClick()
        onNodeWithText("Paste the recipe text").assertDoesNotExist()

        onNodeWithText("Paste text").performClick()
        onNodeWithText("Paste the recipe text").assertExists()
        onNodeWithText("Import text").assertIsNotEnabled()
        onNodeWithText("Paste text").performClick() // empty, so it closes again
        onNodeWithText("Paste the recipe text").assertDoesNotExist()

        onNodeWithText("Paste text").performClick()
        onNodeWithText("Paste the recipe text").performTextInput("Soup")
        onNodeWithText("Paste text").performScrollTo().performClick()
        onNode(hasSetTextAction() and hasText("Soup")).assertExists()
        onNodeWithText("Import text").assertIsEnabled()

        // Emptied, it stays until the row is tapped, so it doesn't vanish under the user's fingers.
        onNode(hasSetTextAction() and hasText("Soup")).performTextReplacement("")
        onNodeWithText("Paste the recipe text").assertExists()
    }

    /** Small enough that the field would be below the fold. */
    @Test fun aSharedTextArrivesOpenAndInSightOnTheScreenAlreadyShown() = runDesktopComposeUiTest(width = 360, height = 420) {
        val shares = Channel<ImportSource>(Channel.UNLIMITED)
        val graph = TestEnv().graph()
        setContent { App(graph, incoming = remember { shares.receiveAsFlow() }) }
        onNodeWithContentDescription("Add a recipe").performClick()
        onNodeWithText("Paste the recipe text").assertDoesNotExist()

        shares.trySend(ImportSource.Text("Shared soup"))
        waitForIdle()

        onNode(hasSetTextAction() and hasText("Shared soup")).assertIsDisplayed()
    }

    private fun open(state: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state)

    @Test fun thePasteTextRowSaysWhetherItIsOpenAndHidesItsChevronWhileThereIsText() = runComposeUiTest {
        setContent { App(TestEnv().graph()) }
        onNodeWithContentDescription("Add a recipe").performClick()
        fun row() = onNode(hasText("Paste text") and hasClickAction())
        fun chevron() = onNodeWithTag("chevron", useUnmergedTree = true)

        row().assert(open("Closed"))
        chevron().assertExists()
        row().performClick()
        row().assert(open("Open"))
        chevron().assertExists()
        onNodeWithText("Paste the recipe text").performTextInput("Soup")
        row().assert(open("Open"))
        chevron().assertDoesNotExist()
    }

    /** Leaving for Settings and coming back keeps the place on the screen, not the place the field opened at. */
    @Test fun aRestoredScreenDoesNotScrollToTheSharedTextAgain() = runDesktopComposeUiTest(width = 360, height = 420) {
        val env = TestEnv()
        val state = createImportState(env.graph(), CoroutineScope(Dispatchers.Unconfined))
        state.prefill(ImportSource.Text("Shared soup"))
        var shown by mutableStateOf(true)
        setContent {
            val saved = rememberSaveableStateHolder()
            if (shown) saved.SaveableStateProvider("import") {
                ImportScreen(state, env.picker, onBack = {}, onReview = {}, onSettings = {})
            }
        }
        waitForIdle()
        onNode(hasSetTextAction() and hasText("Shared soup")).assertIsDisplayed()
        onNodeWithText("Web page or YouTube link").performScrollTo()
        waitForIdle()

        shown = false
        waitForIdle()
        shown = true
        waitForIdle()

        onNodeWithText("Web page or YouTube link").assertIsDisplayed()
    }

    @Test fun backWithoutSavingWritesNothing() = runComposeUiTest {
        val env = TestEnv()
        val graph = env.graph()
        setContent { App(graph) }
        onNodeWithContentDescription("Add a recipe").performClick()
        onNodeWithText("Paste text").performClick()
        onNodeWithText("Paste the recipe text").performTextInput("Pancakes\n\nIngredients\n2 cups flour\n1 egg\n\nInstructions\n1. Mix.\n2. Fry.")
        onNodeWithText("Import text").performClick()
        waitForIdle()
        onNode(hasSetTextAction() and hasText("Pancakes")).performTextReplacement("Changed")
        onNodeWithContentDescription("Back").performClick()
        onNodeWithText("Discard this recipe?").assertExists()
        onNodeWithText("Discard").performClick()
        waitForIdle()
        assertEquals(0, runBlocking { env.repo.observeLibrary().first().size })
    }
}
