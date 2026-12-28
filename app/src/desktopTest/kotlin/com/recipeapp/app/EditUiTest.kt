package com.recipeapp.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.recipeapp.app.editor.RecipeEditor
import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.app.editor.parseIngredient
import com.recipeapp.app.review.EditorPane
import com.recipeapp.core.model.IngredientGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class EditUiTest {
    @BeforeTest fun mainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun resetMain() = Dispatchers.resetMain()

    @Test fun detailEditChangeTitleSaveShowsNewTitle() = runComposeUiTest {
        val env = TestEnv()
        val r = env.save("Pancakes", "2 cups flour")
        val graph = env.graph()
        setContent { App(graph) }
        onNodeWithText("Pancakes").performClick()
        waitForIdle()
        onNodeWithContentDescription("More options").performClick()
        onNodeWithText("Edit").performClick()
        waitForIdle()
        onNodeWithText("Edit recipe").assertExists()
        onNode(hasSetTextAction() and hasText("Pancakes")).performTextReplacement("Fluffy Pancakes")
        assertEquals("Pancakes", env.repo.get(r.id)!!.title) // nothing saved yet
        onNodeWithText("Save").performClick()
        waitForIdle()
        onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Fluffy Pancakes")) // the list is still scrolled down
        onNodeWithText("Fluffy Pancakes").assertExists()
        assertEquals("Fluffy Pancakes", env.repo.get(r.id)!!.title)
    }

    @Test fun laterStepsKeepTheirRemoveButtonOnAPhone() = runComposeUiTest {
        val editor = RecipeEditor(RecipeForm(title = "Pancakes", steps = listOf("Mix.", "Bake.")))
        setContent { Box(Modifier.requiredSize(360.dp, 760.dp)) { EditorPane(editor, knownTags = emptyList()) } }

        onNodeWithContentDescription("Remove step 2").performScrollTo().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()

        assertEquals(listOf("Mix."), editor.form.value.steps)
    }

    @Test fun yieldAndTimesFitOnAPhone() = runComposeUiTest {
        val editor = RecipeEditor(RecipeForm(title = "Pancakes", yield = "Serves 4 to 6", totalTime = "1 hour 30 minutes"))
        setContent { Box(Modifier.requiredSize(360.dp, 760.dp)) { EditorPane(editor, knownTags = emptyList()) } }

        for (label in listOf("Yield", "Prep time", "Cook time", "Total time"))
            onNode(hasSetTextAction() and hasText(label)).assertWidthIsAtLeast(170.dp)
    }

    @Test fun longIngredientLinesWrapOnAPhone() = runComposeUiTest {
        val line = "2 (15-ounce) cans cannellini beans, drained but not rinsed, plus extra for serving"
        val editor = RecipeEditor(RecipeForm(title = "Beans", groups = listOf(IngredientGroup(null, listOf(parseIngredient("1 egg"), parseIngredient(line))))))
        // Inside the 16 dp page margins that the Edit and Review screens give the editor.
        setContent { Box(Modifier.requiredSize(360.dp, 760.dp).padding(horizontal = 16.dp)) { EditorPane(editor, knownTags = emptyList()) } }

        onNodeWithContentDescription("Ingredient 0.1").performScrollTo().assertWidthIsAtLeast(180.dp).assertHeightIsAtLeast(90.dp)
        // Enter does not put a line break inside an ingredient.
        onNodeWithContentDescription("Ingredient 0.0").performTextReplacement("2\neggs")
        assertEquals("2 eggs", editor.form.value.groups[0].ingredients[0].raw)
        onAllNodesWithContentDescription("Remove ingredient")[1].performScrollTo().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, editor.form.value.groups[0].ingredients.size)
    }

    @Test fun settingsShowsReadOnlyKeyStateOnDesktop() = runComposeUiTest {
        val graph = TestEnv().graph()
        setContent { App(graph) }
        tab("Settings").performClick()
        waitForIdle()
        onNodeWithText("Use cloud AI without asking").assertExists()
        onNodeWithText("Not used yet.").assertExists()
        onNodeWithText("Parse and Parsley").assertExists()
    }
}
