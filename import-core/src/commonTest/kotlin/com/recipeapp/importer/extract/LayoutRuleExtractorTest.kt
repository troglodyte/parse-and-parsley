package com.recipeapp.importer.extract

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Page
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Word
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class LayoutRuleExtractorTest {
    /** One line of words starting at [x] on baseline [y]; each word is 6pt per character plus a 4pt gap. */
    private fun line(x: Double, y: Double, text: String): List<Word> {
        var cx = x
        return text.split(" ").map { t ->
            Word(t, x = cx, x2 = cx + 6 * t.length, y = y, y2 = y - 10).also { cx += 6 * t.length + 4 }
        }
    }

    /** [head] lines above an `Ingredients | Instructions` header; [ingredients] left, [steps] right, 20pt apart. */
    private fun run(head: List<String>, ingredients: List<String>, steps: List<String>): Pair<RecipeDraft, List<String>> {
        val words = head.flatMapIndexed { i, t -> line(72.0, 60.0 + 20 * i, t) } +
            line(72.0, 300.0, "Ingredients") + line(320.0, 300.0, "Instructions") +
            ingredients.flatMapIndexed { i, t -> line(72.0, 330.0 + 30 * i, t) } +
            steps.flatMapIndexed { i, t -> line(320.0, 330.0 + 30 * i, t) }
        val doc = ImportDocument(
            SourceKind.PDF, null, null, listOf(Page(0, 612.0, 792.0, words)), null, emptyList(), emptyList(), false,
        )
        return assertNotNull(LayoutRuleExtractor().extractWithLeftovers(doc))
    }

    private val head = listOf("Soup", "Serves 4", "Time - 30 minutes", "Why This Recipe Works")

    @Test fun timeLineAboveHeaderIsTotalTime() {
        val (d, _) = run(listOf("Soup", "Serves 4", "Time: 30 minutes"), listOf("1 cup rice"), listOf("1 Boil."))
        assertEquals("30 minutes", d.totalTime)
    }

    @Test fun descriptionLineStartingWithTimeStaysInDescription() {
        val (d, leftovers) = run(head + "Time spent here pays off.", listOf("1 cup rice"), listOf("1 Boil."))
        assertEquals("30 minutes", d.totalTime)
        assertEquals("Time spent here pays off.", d.description)
        assertEquals(emptyList(), leftovers)
    }

    @Test fun descriptionTimeColonLineIsNotTotalTime() {
        val (d, _) = run(head + "Time: well spent.", listOf("1 cup rice"), listOf("1 Boil."))
        assertEquals("30 minutes", d.totalTime)
        assertEquals("Time: well spent.", d.description)
    }

    @Test fun sequentialStepsHaveNoGapMarker() {
        val (d, leftovers) = run(head, listOf("1 cup rice"), listOf("1 Boil water.", "2 Add rice.", "3 Serve."))
        assertEquals(listOf("Boil water.", "Add rice.", "Serve."), d.steps)
        assertEquals(emptyList(), leftovers)
    }

    @Test fun skippedStepNumberIsFlaggedAndTextKept() {
        val (d, leftovers) = run(head, listOf("1 cup rice"), listOf("1 Boil water.", "3 Add rice."))
        assertEquals(listOf("Boil water. 3 Add rice."), d.steps)
        assertEquals(listOf(Validator.STEP_GAP_MARKER), leftovers)
    }

    @Test fun gapOfTwoIsFlagged() {
        val (_, leftovers) = run(head, listOf("1 cup rice"), listOf("1 Boil water.", "2 Add rice.", "5 Serve hot."))
        assertEquals(listOf(Validator.STEP_GAP_MARKER), leftovers)
    }

    @Test fun numberFarAheadOrBareIsNotAGap() {
        val (d, leftovers) = run(head, listOf("1 cup rice"), listOf("1 Boil water.", "10 minutes more.", "3"))
        assertEquals(listOf("Boil water. 10 minutes more. 3"), d.steps)
        assertEquals(emptyList(), leftovers)
    }

    @Test fun gapBeforeFirstStepIsFlaggedAndTextKeptAsLeftover() {
        val (d, leftovers) = run(head, listOf("1 cup rice"), listOf("2 Boil water.", "3 Add rice."))
        assertEquals(emptyList(), d.steps)
        assertEquals(listOf(Validator.STEP_GAP_MARKER, "2 Boil water.", Validator.STEP_GAP_MARKER, "3 Add rice."), leftovers)
    }
}
