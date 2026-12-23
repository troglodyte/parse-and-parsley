package com.recipeapp.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.recipeapp.app.drafts.Draft
import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.app.importing.ReviewContent
import com.recipeapp.app.review.ReviewMemo
import com.recipeapp.core.importing.ImportSource
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TWO_RECIPES = "Green Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil.\n\n" +
    "Flat Bread\nIngredients\n3 cups flour\n1 egg\nMethod\n1. Bake."

/**
 * Unsaved work after the process was killed: the app is started again, with the saved back stack or fresh, and
 * each start builds its own graph on the same files.
 */
@OptIn(ExperimentalTestApi::class)
class DraftRestoreUiTest {
    private val env = TestEnv()

    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    private fun savedTitles() = runBlocking { env.repo.observeLibrary().first().map { it.title }.sorted() }
    private fun draftFiles() = env.draftFolder.list().orEmpty().toList()
    private fun storedTitle() = env.graph().drafts.read()?.title

    /**
     * `StateRestorationTester` is not implemented for desktop, so this does its job: [kill] keeps what the system
     * would keep (the back stack and other saved state) and forgets everything else.
     */
    private inner class Restartable(private val test: ComposeUiTest) {
        private var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        private var running by mutableStateOf(true)

        init {
            test.setContent {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    if (running) App(remember { env.graph() })
                }
            }
        }

        fun kill() {
            val saved = test.runOnIdle { registry.performSave() }
            running = false
            test.waitForIdle()
            registry = SaveableStateRegistry(saved) { true }
            running = true
            test.waitForIdle()
        }
    }

    private fun ComposeUiTest.restartable() = Restartable(this)

    private fun ComposeUiTest.settle() { mainClock.advanceTimeBy(700); waitForIdle() }

    private fun ComposeUiTest.openEdit(title: String = "Pancakes") {
        onNodeWithText(title).performClick()
        waitForIdle()
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Edit").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.retitle(from: String, to: String) {
        onNode(hasSetTextAction() and hasText(from)).performTextReplacement(to)
        settle()
    }

    private fun ComposeUiTest.pasteAndImport(text: String) {
        onNodeWithContentDescription("Add a recipe").performClick()
        onNodeWithText("Paste text").performClick()
        onNodeWithText("Paste the recipe text").performTextInput(text)
        onNodeWithText("Import text").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Review").fetchSemanticsNodes().isNotEmpty() }
        settle()
    }

    /** An earlier run of the app that was killed with an unfinished edit of Pancakes. */
    private fun leaveEditUnfinished() {
        env.save("Pancakes", "2 cups flour")
        runComposeUiTest {
            val graph = env.graph()
            setContent { App(graph) }
            openEdit()
            retitle("Pancakes", "Fluffy Pancakes")
            graph.drafts.await()
        }
    }

    @Test fun anUnsavedEditIsBackOnItsScreen() = runComposeUiTest {
        env.save("Pancakes", "2 cups flour")
        val app = restartable()
        openEdit()
        retitle("Pancakes", "Fluffy Pancakes")

        app.kill()

        onNodeWithText("Edit recipe").assertExists()
        onNode(hasSetTextAction() and hasText("Fluffy Pancakes")).assertExists()
        onNodeWithContentDescription("Back").performClick()
        onNodeWithText("Discard your changes?").assertExists()
        onNodeWithText("Keep editing").performClick()
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals(listOf("Fluffy Pancakes"), savedTitles())
        assertEquals(emptyList(), draftFiles())
    }

    @Test fun anOpenReviewIsBackWithItsQuestionAndItsSource() = runComposeUiTest {
        val app = restartable()
        pasteAndImport(TWO_RECIPES)
        onNodeWithText("This page looks like it has 2 recipes.").assertExists()
        retitle("Green Soup", "Soup and bread")

        app.kill()

        onNodeWithText("Review").assertExists()
        onNode(hasSetTextAction() and hasText("Soup and bread")).assertExists()
        onNodeWithText("This page looks like it has 2 recipes.").assertExists()
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithText("Original").assertExists()
        onNode(hasText("Flat Bread") and !hasSetTextAction()).assertExists()
        onNodeWithContentDescription("Back").performClick()
        onNodeWithText("Discard this recipe?").assertExists()
        onNodeWithText("Keep editing").performClick()
        onNodeWithText("It's one recipe").performClick()
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals(listOf("Soup and bread"), savedTitles())
        assertEquals(emptyList(), draftFiles())
    }

    @Test fun anUntouchedReviewIsKeptAndDiscardingItRemovesIt() = runComposeUiTest {
        val app = restartable()
        pasteAndImport("Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil.")

        app.kill()
        onNode(hasSetTextAction() and hasText("Soup")).assertExists()
        onNodeWithContentDescription("Back").performClick() // untouched: leaves without asking
        waitForIdle()

        onNodeWithText("You have an unfinished recipe").assertDoesNotExist()
        assertEquals(emptyList(), draftFiles())
    }

    @Test fun aFreshStartOffersTheEditAndContinueOpensIt() {
        leaveEditUnfinished()
        runComposeUiTest {
            val graph = env.graph()
            setContent { App(graph) }
            onNodeWithText("You have an unfinished recipe").assertExists()
            onNodeWithText("Fluffy Pancakes").assertExists()

            onNodeWithText("Continue").performClick()
            waitForIdle()

            onNodeWithText("Edit recipe").assertExists()
            onNode(hasSetTextAction() and hasText("Fluffy Pancakes")).assertExists()
            onNodeWithContentDescription("Back").performClick()
            onNodeWithText("Discard").performClick()
            waitForIdle()
            onNodeWithText("2 cups flour", substring = true).assertExists() // the recipe's page is underneath
            assertEquals(emptyList(), draftFiles())
            assertEquals(listOf("Pancakes"), savedTitles())
        }
    }

    @Test fun aFreshStartOffersTheReviewAndContinueOpensIt() {
        runComposeUiTest {
            val graph = env.graph()
            setContent { App(graph) }
            pasteAndImport("Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil.")
            retitle("Soup", "Nice soup")
            graph.drafts.await()
        }
        runComposeUiTest {
            val graph = env.graph()
            setContent { App(graph) }
            onNodeWithText("Nice soup").assertExists()
            onNodeWithText("Continue").performClick()
            waitForIdle()
            onNode(hasSetTextAction() and hasText("Nice soup")).assertExists()
            onNodeWithText("Save").performClick()
            waitForIdle()
            onNodeWithContentDescription("Back").performClick()
            waitForIdle()
            onNodeWithText("You have an unfinished recipe").assertDoesNotExist()
            assertEquals(listOf("Nice soup"), savedTitles())
            assertEquals(emptyList(), draftFiles())
        }
    }

    @Test fun discardOnTheCardRemovesTheDraft() {
        leaveEditUnfinished()
        runComposeUiTest {
            setContent { App(remember { env.graph() }) }
            onNodeWithText("Discard").performClick()
            waitForIdle()
            onNodeWithText("You have an unfinished recipe").assertDoesNotExist()
            assertEquals(emptyList(), draftFiles())
        }
    }

    @Test fun deletingTheRecipeOfAWaitingDraftRemovesTheOffer() {
        leaveEditUnfinished()
        runComposeUiTest {
            setContent { App(remember { env.graph() }) }
            onNodeWithText("Pancakes").performClick()
            waitForIdle()
            onNodeWithContentDescription("More options").performClick()
            onNodeWithText("Delete").performClick()
            onAllNodesWithText("Delete").onLast().performClick()
            waitForIdle()
            onNodeWithText("Back").performClick()
            waitForIdle()
            onNodeWithText("No recipes yet.").assertExists()
            onNodeWithText("You have an unfinished recipe").assertDoesNotExist()
            assertEquals(emptyList(), draftFiles())
        }
    }

    @Test fun aReviewOfImagesComesBackWithItsPagesAndCanStillBeCropped() {
        val page = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(40, 60, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val snapshot = ImportSnapshot(SourceKind.IMAGE, null, "Soup", mapOf("page-1.jpg" to page))
        val content = ReviewContent(RecipeForm(title = "Photo soup"), Provenance.TEXT_RULES, snapshot = snapshot)
        env.graph().drafts.apply { write(Draft.Review(ReviewMemo(content, content.form, content.form, false))); await() }

        runComposeUiTest {
            setContent { App(remember { env.graph() }) }
            onNodeWithText("Continue").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription("Original page").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("Set as recipe main image").performScrollTo().performClick()
            waitForIdle()
            onNodeWithText("Choose the recipe main image").assertExists()
        }
    }

    @Test fun openingImportOrAnotherRecipeLeavesTheWaitingDraft() {
        env.save("Waffles", "1 egg")
        leaveEditUnfinished()
        runComposeUiTest {
            val graph = env.graph()
            setContent { App(graph) }
            onNodeWithContentDescription("Add a recipe").performClick()
            onNodeWithContentDescription("Back").performClick()
            waitForIdle()
            openEdit("Waffles")
            settle()
            onNodeWithContentDescription("Back").performClick()
            waitForIdle()
            onNodeWithContentDescription("Back").performClick()
            waitForIdle()
            onNodeWithText("Fluffy Pancakes").assertExists()
            assertEquals("Fluffy Pancakes", storedTitle())

            // Stored work of its own is what takes its place.
            pasteAndImport("Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil.")
            graph.drafts.await()
            assertEquals("Soup", storedTitle())
        }
    }

    @Test fun leavingTheAppStoresWhatWasJustTyped() = runComposeUiTest {
        env.save("Pancakes", "2 cups flour")
        val phone = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = registry
        }
        val graph = env.graph()
        setContent { CompositionLocalProvider(LocalLifecycleOwner provides phone) { App(graph) } }
        openEdit()
        mainClock.autoAdvance = false // the pause before an autosave never passes
        onNode(hasSetTextAction() and hasText("Pancakes")).performTextReplacement("Fluffy Pancakes")
        assertTrue(draftFiles().isEmpty())

        runOnUiThread { phone.registry.currentState = Lifecycle.State.CREATED }

        assertTrue(File(env.draftFolder, "draft.json").readText().contains("Fluffy Pancakes"))
    }

    @Test fun discardingForAShareRemovesTheDraft() = runComposeUiTest {
        env.save("Pancakes", "2 cups flour")
        val shares = Channel<ImportSource>(Channel.UNLIMITED)
        val graph = env.graph()
        setContent { App(graph, incoming = remember { shares.receiveAsFlow() }) }
        openEdit()
        retitle("Pancakes", "Fluffy Pancakes")
        shares.trySend(ImportSource.Url("https://example.com/soup"))
        waitForIdle()
        onNodeWithText("Discard and open").performClick()
        settle()
        graph.drafts.await()
        assertEquals(emptyList(), draftFiles())
    }

    @Test fun aShareThatReplacesAReviewRemovesItsDraft() = runComposeUiTest {
        val shares = Channel<ImportSource>(Channel.UNLIMITED)
        val graph = env.graph()
        setContent { App(graph, incoming = remember { shares.receiveAsFlow() }) }
        pasteAndImport("Soup\nIngredients\n2 cups water\n1 onion\nMethod\n1. Boil.")
        shares.trySend(ImportSource.Url("https://example.com/soup"))
        waitForIdle()
        onNodeWithText("Discard and open").performClick()
        settle()
        graph.drafts.await()
        assertEquals(emptyList(), draftFiles())
    }
}
