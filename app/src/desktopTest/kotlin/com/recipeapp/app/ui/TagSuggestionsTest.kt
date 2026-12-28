package com.recipeapp.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.recipeapp.app.TestEnv
import com.recipeapp.app.detail.DetailScreen
import com.recipeapp.app.editor.RecipeEditor
import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.app.review.EditorPane
import com.recipeapp.app.review.TagsField
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class TagSuggestionsTest {
    private val known = listOf("Bread", "Breakfast", "Dinner", "Quick bread")

    @Test fun startsComeBeforeLaterWordsIgnoringCaseAndTheHash() {
        val all = listOf("Bread", "Breakfast", "Quick bread")
        assertEquals(all, suggestTags("br", known.reversed().sorted(), taken = emptyList()))
        assertEquals(all, suggestTags(" #BR", known, taken = emptyList()))
        assertEquals(listOf("Quick bread", "A quick"), suggestTags("quick", listOf("A quick", "Quick bread"), emptyList()))
        assertEquals(emptyList(), suggestTags("read", known, emptyList()))
    }

    @Test fun nothingTypedOrNothingLeftSuggestsNothingAndFiveIsTheMost() {
        assertEquals(emptyList(), suggestTags(" ", known, emptyList()))
        assertEquals(emptyList(), suggestTags("#", known, emptyList()))
        assertEquals(emptyList(), suggestTags("din", known, taken = listOf("dinner")))
        assertEquals(5, suggestTags("t", List(9) { "t$it" }, emptyList()).size)
    }

    @Test fun completesTheTagAtTheCursor() {
        assertEquals("br", tagAt("soup, br", 8))
        assertEquals("so", tagAt("so, quick", 2))
        assertEquals("", tagAt("soup, ", 6))
        assertEquals("so", tagAt("so", 0))
        assertEquals("Bread, " to 7, completeTag("br", 2, "Bread"))
        assertEquals("soup, Bread, " to 13, completeTag("soup, br", 8, "Bread"))
        assertEquals("Soup, quick" to 4, completeTag("so, quick", 2, "Soup"))
    }

    private fun ComposeUiTest.shot(name: String) {
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "tags-$name.png"))
    }

    private fun recipePage(fontScale: Float) = runComposeUiTest {
        val env = TestEnv()
        env.repo.setTags(env.save("Loaf", "flour").id, known)
        val id = env.save("Pancakes", "flour").id
        env.repo.setTags(id, listOf("Dinner"))
        val graph = env.graph()
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                AppTheme { Box(Modifier.requiredSize(360.dp, 420.dp)) { DetailScreen(graph, id, onBack = {}, onEdit = {}, onViewList = {}) } }
            }
        }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add a tag"))
        val box = onNode(hasSetTextAction() and hasText("Add a tag"))
        box.performClick()
        onNodeWithText("#Breakfast").assertDoesNotExist()
        box.performTextInput("br")
        waitForIdle()
        shot("page-$fontScale")
        // Scrolled into view, underneath the box.
        onNodeWithText("#Quick bread").assertIsDisplayed()
        assertTrue(onNodeWithText("#Bread").getBoundsInRoot().top >= onNode(hasSetTextAction() and hasText("br")).getBoundsInRoot().bottom)

        onNodeWithText("#Breakfast").performClick()
        waitForIdle()
        assertEquals(listOf("Breakfast", "Dinner"), env.repo.get(id)!!.tags)
        onNodeWithText("Add a tag").assertExists()
        onNodeWithText("#Quick bread").assertDoesNotExist()
    }

    @Test fun onTheRecipePageATapAddsTheTag() = recipePage(1f)
    @Test fun theListShowsAtALargeFont() = recipePage(1.8f)

    @Test fun inTheEditorATapCompletesTheTagAndTypingGoesOn() = runComposeUiTest {
        val editor = RecipeEditor(RecipeForm(title = "Pancakes", tags = listOf("Dinner")))
        setContent { AppTheme { Box(Modifier.requiredSize(360.dp, 420.dp)) { EditorPane(editor, known) } } }
        val box = onNode(hasSetTextAction() and hasText("Tags (comma separated)"))
        box.performScrollTo().performClick()
        box.performTextInput(", bre")
        waitForIdle()
        shot("editor")
        onNodeWithText("#Quick bread").assertIsDisplayed()
        onNodeWithText("#Breakfast").performClick()
        waitForIdle()
        box.assertTextContains("Dinner, Breakfast, ")
        assertEquals(listOf("Dinner", "Breakfast"), editor.form.value.tags)

        box.performTextInput("new")
        waitForIdle()
        assertEquals(listOf("Dinner", "Breakfast", "new"), editor.form.value.tags)

        editor.replace(RecipeForm(title = "Other", tags = listOf("Soup")))
        waitForIdle()
        box.assertTextContains("Soup")
    }

    /** On a phone the drawn tags can be a letter behind fast typing; that must not undo the letter. */
    @Test fun tagsDrawnLateDoNotUndoWhatWasTyped() = runComposeUiTest {
        val editor = RecipeEditor(RecipeForm(title = "Pancakes"))
        var drawn by mutableStateOf(emptyList<String>())
        setContent { AppTheme { TagsField(drawn, known, editor) } }
        val box = onNode(hasSetTextAction())
        box.performTextInput("Bre")
        drawn = listOf("Br")
        waitForIdle()
        box.assertTextContains("Bre")
        assertEquals(listOf("Bre"), editor.form.value.tags)
    }
}
