package com.recipeapp.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ThemeTest {
    @Test
    fun textPairsMeetContrast() = with(AppColors) {
        mapOf(
            "onBackground" to (onBackground to background),
            "onSurface" to (onSurface to surface),
            "onSurfaceVariant" to (onSurfaceVariant to background),
            "onPrimary" to (onPrimary to primary),
            "primary" to (primary to background),
            "error" to (error to background),
            "onSecondaryContainer" to (onSecondaryContainer to secondaryContainer),
            "onTertiaryContainer" to (onTertiaryContainer to tertiaryContainer),
            "onErrorContainer" to (onErrorContainer to errorContainer),
        ).forEach { (name, pair) ->
            val (light, dark) = listOf(pair.first.luminance(), pair.second.luminance()).sortedDescending()
            val ratio = (light + 0.05f) / (dark + 0.05f)
            assertTrue(ratio >= 4.5f, "$name contrast is $ratio")
        }
    }

    /** Every role, so one added by a Material upgrade is caught too: the baseline's purples have red and blue over green. */
    @Test
    fun noRoleIsLeftPurple() {
        val roles = ColorScheme::class.java.methods.filter { it.name.startsWith("get") && it.returnType == Long::class.javaPrimitiveType }
        assertTrue(roles.size >= 36, "only ${roles.size} roles found")
        val purple = roles.filter { role ->
            val c = Color((role.invoke(AppColors) as Long).toULong())
            c.red > c.green && c.blue > c.green
        }
        assertEquals(emptyList(), purple.map { it.name.substringBefore('-') })
    }

    @Test
    fun themeUsesOneBundledFontWithoutLetterSpacing() = runComposeUiTest {
        var fonts = emptyList<FontFamily?>()
        var spacing = emptyList<Float>()
        setContent {
            AppTheme {
                val t = MaterialTheme.typography
                val styles = listOf(t.headlineMedium, t.titleLarge, t.titleMedium, t.bodyLarge, t.bodyMedium, t.bodySmall, t.labelLarge, t.titleSmall, t.labelSmall)
                fonts = styles.map { it.fontFamily }
                spacing = styles.map { it.letterSpacing.value }
                Text("Soup", style = t.headlineMedium)
            }
        }
        onNodeWithText("Soup").assertHeightIsAtLeast(35.dp) // drawn on the first frame, at the theme's line height
        assertEquals(1, fonts.distinct().size)
        // The bundled files, one per weight the type scale uses: no system fallback and no weight left to be faked.
        val bundled = fonts.first() as FontListFontFamily
        assertEquals(listOf(400, 500, 600), bundled.fonts.map { it.weight.weight }.sorted())
        assertTrue(spacing.all { it == 0f })
    }

    @Test
    fun headerIsAHeadingWithALabelledBackArrow() = runComposeUiTest {
        var backs = 0
        setContent { AppTheme { ScreenHeader("Soup", onBack = { backs++ }) } }
        onNodeWithText("Soup").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onNodeWithContentDescription("Back").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, backs)
    }

    /** The text of the node is on one line, so no word of it can have been broken. */
    private fun SemanticsNodeInteraction.assertOneLine() {
        val layouts = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
    }

    private fun ComposeUiTest.header(fontScale: Float) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
            AppTheme {
                Box(Modifier.requiredWidth(328.dp)) {
                    ScreenHeader("Shopping", onBack = {}) {
                        TextButton(onClick = {}) { Text("Send") }
                        IconAction(AppIcons.More, "More options", {})
                    }
                }
            }
        }
    }

    @Test
    fun aTitleThatFitsBesideItsActionsStaysBesideThem() = runComposeUiTest {
        header(fontScale = 1f)
        val title = onNodeWithText("Shopping").getBoundsInRoot()
        assertTrue(title.left >= onNodeWithContentDescription("Back").getBoundsInRoot().right)
        assertTrue(title.right <= onNodeWithText("Send").getBoundsInRoot().left)
    }

    @Test
    fun aTitleTooWideToSitBesideItsActionsGoesBelowThemWhole() = runComposeUiTest {
        header(fontScale = 1.8f)
        val title = onNodeWithText("Shopping")
        title.assertOneLine()
        assertTrue(title.getBoundsInRoot().top >= onNodeWithContentDescription("Back").getBoundsInRoot().bottom)
        assertTrue(title.getBoundsInRoot().top >= onNodeWithText("Send").getBoundsInRoot().bottom)
    }

    @Test
    fun rateableStarsAreFullSizeTargets() = runComposeUiTest {
        var rated = 0
        setContent { AppTheme { Stars(2, onRate = { rated = it }) } }
        onNodeWithContentDescription("Rating 2 of 5").assertExists()
        onNodeWithContentDescription("Rate 4").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(4, rated)
    }
}
