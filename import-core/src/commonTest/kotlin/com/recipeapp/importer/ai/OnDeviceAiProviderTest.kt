package com.recipeapp.importer.ai

import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Counts one token per 4 characters; replies with the scripted outputs in order. */
private class FakeModel(
    private val limit: Int,
    private val replies: MutableList<String>,
    private val failWith: LocalModelException? = null,
) : LocalTextModel {
    val prompts = mutableListOf<String>()
    val maxOutputs = mutableListOf<Int>()
    override suspend fun tokenLimit() = limit
    override suspend fun countTokens(prompt: String) = (prompt.length + 3) / 4
    override suspend fun generate(prompt: String, maxOutputTokens: Int): String {
        failWith?.let { throw it }
        prompts += prompt
        maxOutputs += maxOutputTokens
        return replies.removeFirst()
    }
}

class OnDeviceAiProviderTest {
    private val recipe = """{"title":"Soup","yield":"4","ingredientGroups":[{"name":null,"items":["1 onion"]}],"steps":["Cook"]}"""

    @Test
    fun shortSourceIsOneRequestAndFencedJsonIsAccepted() = runTest {
        val model = FakeModel(4000, mutableListOf("```json\n$recipe\n```"))
        val result = OnDeviceAiProvider(model).fromText("Soup\n1 onion\nCook", null)
        val draft = assertIs<AiResult.Ok>(result).draft
        assertEquals("Soup", draft.title)
        assertEquals(Provenance.ON_DEVICE_AI, draft.provenance)
        assertEquals(1, model.prompts.size)
        assertTrue(model.prompts.single().endsWith("Source:\nSoup\n1 onion\nCook"))
    }

    @Test
    fun longSourceIsChunkedWithinBudgetAndMerged() = runTest {
        val paragraphs = (1..12).map { n -> "Paragraph $n " + "word ".repeat(120) }
        val replies = mutableListOf<String>()
        replies += recipe
        repeat(20) { replies += """{"title":"","ingredientGroups":[{"name":null,"items":["${'$'}{it} salt"]}],"steps":["Stir $it"]}""" }
        val model = FakeModel(1500, replies)
        val draft = assertIs<AiResult.Ok>(OnDeviceAiProvider(model).fromText(paragraphs.joinToString("\n\n"), null)).draft

        assertTrue(model.prompts.size > 1, "expected several chunks, got ${model.prompts.size}")
        model.prompts.zip(model.maxOutputs).forEach { (p, out) -> assertTrue((p.length + 3) / 4 + out <= 1500) }
        model.prompts.forEachIndexed { i, p -> assertTrue("this is part ${i + 1}" in p) }
        // Every paragraph reached the model exactly once.
        paragraphs.forEach { para -> assertEquals(1, model.prompts.count { para.trim() in it }) }
        assertEquals("Soup", draft.title)
        assertEquals("Cook", draft.steps.first())
        assertEquals(model.prompts.size, draft.steps.size)
    }

    @Test
    fun outputWithoutJsonIsBadResponse() = runTest {
        val result = OnDeviceAiProvider(FakeModel(4000, mutableListOf("Sorry, I can't help."))).fromText("x", null)
        assertEquals(AiFailureKind.BAD_RESPONSE, assertIs<AiResult.Failure>(result).kind)
    }

    @Test
    fun singleChunkWithoutTitleIsBadResponse() = runTest {
        val reply = """{"title":"","ingredientGroups":[]}"""
        val result = OnDeviceAiProvider(FakeModel(4000, mutableListOf(reply))).fromText("x", null)
        assertEquals(AiFailureKind.BAD_RESPONSE, assertIs<AiResult.Failure>(result).kind)
    }

    @Test
    fun modelFailureKeepsItsKind() = runTest {
        val model = FakeModel(4000, mutableListOf(), LocalModelException(AiFailureKind.QUOTA, "busy"))
        val failure = assertIs<AiResult.Failure>(OnDeviceAiProvider(model).fromText("x", null))
        assertEquals(AiFailureKind.QUOTA, failure.kind)
        assertEquals("busy", failure.detail)
    }

    @Test
    fun tinyTokenLimitIsUnsupported() = runTest {
        val result = OnDeviceAiProvider(FakeModel(300, mutableListOf())).fromText("x", null)
        assertEquals(AiFailureKind.UNSUPPORTED, assertIs<AiResult.Failure>(result).kind)
    }

    @Test
    fun imagesAndVideoAreUnsupported() = runTest {
        val p = OnDeviceAiProvider(FakeModel(4000, mutableListOf()))
        assertEquals(AiFailureKind.UNSUPPORTED, assertIs<AiResult.Failure>(p.fromVideoUrl("https://youtu.be/x")).kind)
        assertEquals(AiFailureKind.UNSUPPORTED, assertIs<AiResult.Failure>(p.fromImages(emptyList(), null)).kind)
    }
}

class TextChunkerTest {
    private val fitsIn = { max: Int -> { s: String -> s.length <= max } }

    @Test
    fun keepsParagraphsTogetherWhenTheyFit() = runTest {
        assertEquals(listOf("aa bb\n\ncc"), TextChunker.chunk("aa bb\n\ncc", fitsIn(20)))
        assertEquals(listOf("aaaa", "bbbb"), TextChunker.chunk("aaaa\n\nbbbb", fitsIn(6)))
    }

    @Test
    fun splitsOversizedParagraphByLinesThenWords() = runTest {
        assertEquals(listOf("l1 xx", "l2 yy"), TextChunker.chunk("l1 xx\nl2 yy", fitsIn(6)))
        assertEquals(listOf("one two", "three"), TextChunker.chunk("one two three", fitsIn(8)))
    }

    @Test
    fun blankInputGivesNoChunks() = runTest {
        assertEquals(emptyList(), TextChunker.chunk(" \n\n ", fitsIn(10)))
    }
}

class DraftMergerTest {
    private fun draft(title: String, groups: List<IngredientGroup>, steps: List<String>, yield: String? = null) =
        RecipeDraft(title, yield, null, null, groups, steps, emptyList(), null, null, Provenance.ON_DEVICE_AI)

    private fun group(name: String?, vararg items: String) = IngredientGroup(name, items.map { IngredientLineParser.parse(it) })

    @Test
    fun continuesGroupsAcrossChunksAndDropsRepeats() {
        val merged = DraftMerger.merge(listOf(
            draft("Pie", listOf(group("Crust", "flour", "butter")), listOf("Mix")),
            draft("", listOf(group(null, "butter", "water"), group("Filling", "pork")), listOf("Mix", "Bake"), yield = "8"),
        ))!!
        assertEquals("Pie", merged.title)
        assertEquals("8", merged.yield)
        assertEquals(listOf("Crust", "Filling"), merged.ingredientGroups.map { it.name })
        assertEquals(listOf("flour", "butter", "water"), merged.ingredientGroups[0].items.map { it.raw })
        assertEquals(listOf("Mix", "Bake"), merged.steps)
    }

    @Test
    fun noTitleAnywhereIsNull() {
        assertNull(DraftMerger.merge(listOf(draft("", emptyList(), listOf("x")))))
    }
}
