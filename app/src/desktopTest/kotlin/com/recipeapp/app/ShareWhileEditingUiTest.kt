package com.recipeapp.app

import androidx.compose.runtime.remember
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.recipeapp.core.importing.ImportSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A share that arrives while a recipe has unsaved work must not throw that work away without asking. */
@OptIn(ExperimentalTestApi::class)
class ShareWhileEditingUiTest {
    private val shares = Channel<ImportSource>(Channel.UNLIMITED)
    private val env = TestEnv()
    private val link = ImportSource.Url("https://example.com/soup")

    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    private fun ComposeUiTest.openEdit() {
        env.save("Pancakes", "2 cups flour")
        val graph = env.graph()
        setContent { App(graph, incoming = remember { shares.receiveAsFlow() }) }
        onNodeWithText("Pancakes").performClick()
        waitForIdle()
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Edit").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.changeTitle() =
        onNode(hasSetTextAction() and hasText("Pancakes")).performTextReplacement("Fluffy Pancakes")

    private fun ComposeUiTest.openReview() {
        val graph = env.graph()
        setContent { App(graph, incoming = remember { shares.receiveAsFlow() }) }
        share(ImportSource.Text("Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil."))
        onNodeWithText("Import text").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Review").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.share(source: ImportSource) { shares.trySend(source); waitForIdle() }

    private fun savedTitle() = runBlocking { env.repo.observeLibrary().first().single().title }

    @Test fun keepEditingKeepsTheEdits() = runComposeUiTest {
        openEdit()
        changeTitle()
        share(link)
        onNodeWithText("Keep editing").performClick()
        waitForIdle()
        onNodeWithText("Edit recipe").assertExists()
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals("Fluffy Pancakes", savedTitle())
    }

    @Test fun discardOpensTheShareAndBackDoesNotReturnToTheEditor() = runComposeUiTest {
        openEdit()
        changeTitle()
        share(link)
        onNodeWithText("Add a recipe").assertDoesNotExist()
        onNodeWithText("Discard and open").performClick()
        waitForIdle()
        onNodeWithText("https://example.com/soup").assertExists()
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNodeWithText("Edit recipe").assertDoesNotExist()
        onNodeWithText("2 cups flour", substring = true).assertExists() // the recipe's page
        assertEquals("Pancakes", savedTitle())
    }

    @Test fun withNoChangesTheShareOpensStraightAway() = runComposeUiTest {
        openEdit()
        share(link)
        onNodeWithText("Add a recipe").assertExists()
        onNodeWithText("Keep editing").assertDoesNotExist()
    }

    @Test fun afterSavingTheShareOpensStraightAway() = runComposeUiTest {
        openEdit()
        changeTitle()
        onNodeWithText("Save").performClick()
        waitForIdle()
        share(link)
        onNodeWithText("Add a recipe").assertExists()
    }

    @Test fun aRefusedShareShowsItsReasonAndLeavesTheEditsAlone() = runComposeUiTest {
        openEdit()
        changeTitle()
        share(ImportSource.Rejected("That file is too large."))
        onNodeWithText("That file is too large.").assertExists()
        onNodeWithText("OK").performClick()
        waitForIdle()
        onNode(hasSetTextAction() and hasText("Fluffy Pancakes")).assertExists()
    }

    @Test fun reviewKeepsTheUnsavedRecipe() = runComposeUiTest {
        openReview()
        share(link)
        onNodeWithText("Keep editing").performClick()
        waitForIdle()
        onNodeWithText("Review").assertExists()
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals("Soup", savedTitle())
        share(link) // saved now, so nothing to ask
        onNodeWithText("Add a recipe").assertExists()
    }

    @Test fun theNewestOfTwoSharesIsTheOneOpened() = runComposeUiTest {
        openReview()
        share(ImportSource.Url("https://example.com/first"))
        share(link)
        onNodeWithText("Discard and open").performClick()
        waitForIdle()
        onNodeWithText("https://example.com/soup").assertExists()
    }
}
