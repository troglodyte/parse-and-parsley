package com.recipeapp.app

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.recipeapp.app.importing.ImportScreen
import com.recipeapp.app.importing.ImportState
import com.recipeapp.app.importing.ShareIntake
import com.recipeapp.core.importing.ImportSource
import com.recipeapp.core.keys.EnvKeyVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import androidx.compose.runtime.remember
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** What is typed on "Add a recipe" stays until the screen is left. */
@OptIn(ExperimentalTestApi::class)
class TypedImportUiTest {
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    private val link = "https://youtu.be/dQw4w9WgXcQ"
    private val shares = Channel<ImportSource>(Channel.UNLIMITED)

    private fun ComposeUiTest.launch() {
        val graph = TestEnv().graph(EnvKeyVault { null })
        setContent { App(graph, incoming = remember { shares.receiveAsFlow() }) }
        onNodeWithContentDescription("Add a recipe").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.click(text: String) {
        onNodeWithText(text).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.type(link: String, text: String) {
        onNodeWithText("Web page or YouTube link").performTextInput(link)
        click("Paste text")
        onNodeWithText("Paste the recipe text").performTextInput(text)
    }

    private fun ComposeUiTest.assertTyped(vararg values: String) {
        for (value in values) onNode(hasSetTextAction() and hasText(value)).assertExists()
    }

    private fun ComposeUiTest.awaitText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun cancelShowsWhatWasTyped() = runComposeUiTest {
        val env = TestEnv()
        val state = ImportState(CoroutineScope(Dispatchers.Unconfined), { awaitCancellation() }, { _, _ -> awaitCancellation() }) {
            error("no review here")
        }
        setContent { ImportScreen(state, env.picker, onBack = {}, onReview = {}, onSettings = {}) }
        type(link, "Soup")
        click("Import text")
        click("Cancel")
        assertTyped(link, "Soup")
    }

    @Test fun aFailureKeepsWhatWasTypedThroughSettingsAndStartOver() = runComposeUiTest {
        launch()
        type(link, "Soup")
        click("Import link")
        awaitText("Start over")
        click("Open Settings")
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        click("Start over")
        assertTyped(link, "Soup")
    }

    @Test fun aSharedLinkThatFailedIsStillThere() = runComposeUiTest {
        launch()
        shares.trySend(ImportSource.Url(link))
        waitForIdle()
        click("Import link")
        awaitText("Start over")
        click("Start over")
        assertTyped(link)
    }

    @Test fun leavingOrFinishingStartsEmpty() = runComposeUiTest {
        launch()
        type(link, "Soup")
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNodeWithContentDescription("Add a recipe").performClick()
        waitForIdle()
        onNodeWithText(link).assertDoesNotExist()
        onNodeWithText("Paste the recipe text").assertDoesNotExist()

        type(link, "Pancakes\n\nIngredients\n2 cups flour\n1 egg\n\nInstructions\n1. Mix.\n2. Fry.")
        click("Import text")
        awaitText("Save")
        onNodeWithText("Save").performClick()
        waitForIdle()
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNodeWithContentDescription("Add a recipe").performClick()
        waitForIdle()
        onNodeWithText(link).assertDoesNotExist()
        onNodeWithText("Paste the recipe text").assertDoesNotExist()
    }

    /** A field as tall as all of them can't be laid out, so it has to scroll within itself. */
    @Test fun aTextOfManyThousandLinesCanBeShown() = runComposeUiTest {
        launch()
        shares.trySend(ImportSource.Text("flour\n".repeat(15_000)))
        waitForIdle()
        onNodeWithText("Import text").assertExists()
    }

    @Test fun aPasteOverTheLimitIsRefusedWholeAndSaysSo() = runComposeUiTest {
        launch()
        type(link, "Soup")
        val field = onNode(hasSetTextAction() and hasText("Soup"))
        field.performTextInput("a".repeat(ShareIntake.MAX_TEXT_CHARS))
        waitForIdle()
        assertTyped("Soup")
        onNodeWithText(ShareIntake.TEXT_TOO_LONG).assertExists()
        field.performTextReplacement("a".repeat(ShareIntake.MAX_TEXT_CHARS))
        waitForIdle()
        onNodeWithText(ShareIntake.TEXT_TOO_LONG).assertDoesNotExist()
        assertTyped("a".repeat(ShareIntake.MAX_TEXT_CHARS))
    }
}
