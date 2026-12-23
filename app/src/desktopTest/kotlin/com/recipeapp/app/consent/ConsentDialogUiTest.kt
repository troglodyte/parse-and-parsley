package com.recipeapp.app.consent

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import com.recipeapp.app.TestEnv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ConsentDialogUiTest {
    /** At a large font the question is taller than a short window; all of it must be reachable before answering. */
    @Test fun theQuestionScrollsInAShortWindowAtALargeFont() = runSkikoComposeUiTest(size = Size(360f, 480f)) {
        val broker = TestEnv().graph().consentBroker
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.8f)) { ConsentDialog(broker) }
        }
        val asking = CoroutineScope(Dispatchers.Default).launch { broker.ask() }
        waitUntil { broker.pending.value != null }
        waitForIdle()

        val message = onNode(hasText("sent to Google's Gemini", substring = true)).fetchSemanticsNode()
        assertTrue(message.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0f, "the message should scroll")
        onNodeWithText("Allow this time").assertIsDisplayed()
        onNodeWithText("Don't send").assertIsDisplayed()
        asking.cancel()
    }
}
