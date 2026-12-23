package com.recipeapp.importer.extract

import com.recipeapp.importer.corpusFile
import com.recipeapp.importer.extract.CorpusExpectations.groups
import com.recipeapp.importer.extract.CorpusExpectations.normalise
import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.web.JsoupHtmlReader
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RuleTextExtractorCorpusTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("webEntries")
    fun matchesHandTranscription(entry: ManifestEntry) {
        val html = corpusFile(entry.source.removePrefix("sources/")).decodeToString()
        val doc = JsoupHtmlReader().read(html, "https://example.test/${entry.id}")
        val (actual, leftovers) = assertNotNull(RuleTextExtractor().extractWithLeftovers(doc), "extractor returned null")
        val truth = CorpusExpectations.expectedDraft(entry)

        // A known rule gap is measured: the expectation is adjusted by exactly the gap, and the
        // test fails once the gap closes so the manifest marker gets removed.
        val expected = entry.knownRuleGap?.let { gap ->
            val adjust = assertNotNull(knownGaps[gap], "unknown knownRuleGap '$gap'")
            assertNotEquals(groups(truth), groups(actual), "rule gap '$gap' is closed: remove it from the manifest")
            adjust(truth)
        } ?: truth

        assertEquals(expected.title, actual.title, "title")
        assertEquals(expected.yield, actual.yield, "yield")
        assertEquals(expected.totalTime, actual.totalTime, "totalTime")
        assertEquals(groups(expected), groups(actual), "ingredients")
        assertEquals(expected.steps.map(::normalise), actual.steps.map(::normalise), "steps")
        assertEquals(expected.notes.map(::normalise), actual.notes.map(::normalise), "notes")
        val recipeText = (truth.ingredientGroups.flatMap { g -> g.items.map { it.raw } } + truth.steps + truth.notes)
            .map(::normalise).toSet()
        assertTrue(leftovers.map(::normalise).none { it in recipeText }, "recipe text left over: $leftovers")
    }

    companion object {
        @JvmStatic
        fun webEntries(): List<ManifestEntry> = CorpusExpectations.entries(SourceKind.WEB)

        /** How each known gap changes the truth into what the rules produce. */
        private val knownGaps: Map<String, (RecipeDraft) -> RecipeDraft> = mapOf(
            // "Bouquet garni" reads as a quantity-less ingredient, so its items stay in the group above.
            "bouquet-garni-heading" to { d ->
                val i = d.ingredientGroups.indexOfFirst { it.name == "Bouquet garni" }
                val above = d.ingredientGroups[i - 1]
                val heading = IngredientLineParser.parse("Bouquet garni")
                val merged = IngredientGroup(above.name, above.items + heading + d.ingredientGroups[i].items)
                d.copy(ingredientGroups = d.ingredientGroups.take(i - 1) + merged + d.ingredientGroups.drop(i + 1))
            },
        )
    }
}
