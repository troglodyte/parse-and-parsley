package com.recipeapp.core.ocr

import com.recipeapp.importer.extract.ExtractorChain
import com.recipeapp.importer.extract.LayoutRuleExtractor
import com.recipeapp.importer.extract.RuleTextExtractor
import com.recipeapp.importer.extract.StructuredDataExtractor
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Hand-made OCR fixtures in `corpus/ocr/` (committed) through [OcrMapper] and the same chain the app builds. */
class OcrFixtureChainTest {
    @Serializable
    private class Fixture(val pages: List<OcrPage>)

    private fun fixture(name: String): List<OcrPage> {
        val dir = checkNotNull(System.getProperty("corpus.dir")) { "corpus.dir not set" }
        return Json.decodeFromString<Fixture>(File(dir, "ocr/$name").readText()).pages
    }

    private suspend fun run(name: String): Pair<OcrMapper.Result, ImportResult.Success> {
        val mapped = OcrMapper.map(fixture(name))
        val chain = ExtractorChain(listOf(StructuredDataExtractor(), LayoutRuleExtractor(), RuleTextExtractor()), emptyList()) { false }
        return mapped to assertIs<ImportResult.Success>(chain.run(mapped.document))
    }

    private fun RecipeDraft.ingredients() = ingredientGroups.flatMap { g -> g.items.map { it.raw } }

    @Test
    fun twoColumnMagazinePage() = runTest {
        val (mapped, r) = run("magazine-two-column.json")
        val d = r.draft
        assertEquals(Provenance.LAYOUT_RULES, d.provenance)
        assertEquals("Mushroom and Barley Stew with Kale", d.title)
        assertEquals("Serves 4", d.yield)
        assertEquals(
            listOf(
                "2 tablespoons unsalted butter",
                "1 pound brown mushrooms, stems trimmed",
                "1 leek, sliced thin",
                "2 celery ribs, chopped fine",
                "1/2 teaspoon smoked sweet paprika",
                "5 cups vegetable broth",
                "1 (14-ounce) can chopped tomatoes, drained",
            ),
            d.ingredients(),
        )
        assertEquals(4, d.steps.size)
        assertEquals("Melt butter in a wide pot on a low flame until it foams up.", d.steps.first())
        assertEquals(listOf("2 celery ribs, chopped fine"), mapped.lowConfidenceLines)
        assertTrue(r.report.passed)
    }

    @Test
    fun twoPageCookbookRecipeIsOneRecipe() = runTest {
        val (_, r) = run("cookbook-two-page.json")
        val d = r.draft
        assertEquals("Baked Lemon Orzo Pot", d.title)
        assertEquals(6, d.ingredients().size)
        assertEquals(4, d.steps.size, "steps 1-2 are on page 1 and 3-4 on page 2")
        assertTrue(d.steps[2].startsWith("Add orzo"))
        assertTrue(d.steps[3].endsWith("Serve."))
        assertTrue(r.report.passed)
    }

    @Test
    fun screenshot() = runTest {
        val (mapped, r) = run("screenshot.json")
        val d = r.draft
        assertEquals("Chickpea and Tomato Curry", d.title)
        assertEquals(4, d.ingredients().size)
        assertEquals(3, d.steps.size)
        assertEquals(emptyList(), mapped.lowConfidenceLines)
        assertTrue(r.report.passed)
    }

    @Test
    fun twoRecipePageGivesWhateverTheChainMakesOfIt() = runTest {
        // The chain itself is unchanged by detection (a post-pass: see MultiRecipeDetectorTest); this pins its output.
        val (_, r) = run("two-recipes.json")
        val d = r.draft
        assertEquals(Provenance.TEXT_RULES, d.provenance)
        assertEquals("Baked Lemon Orzo Pot", d.title)
        // Both recipes' ingredients land in the first recipe, and the second title and yield become steps.
        assertEquals(8, d.ingredients().size)
        assertEquals(
            listOf(
                "Stir stock and juice together.",
                "Toast orzo, add stock. Serve.",
                "Chickpea and Tomato Curry",
                "Serves 4",
                "Cook tomatoes in sunflower oil until soft.",
                "Add milk and chickpeas and simmer. Serve.",
            ),
            d.steps,
        )
    }

    @Test
    fun wrappedStepsAndIngredientInASingleColumnStayOneItemEach() = runTest {
        val (_, r) = run("single-column-wrapped.json")
        val d = r.draft
        assertEquals("Skillet Chicken with Lemon and Capers", d.title)
        assertEquals(5, d.ingredients().size, d.ingredients().toString())
        assertEquals(
            "4 bone-in, skin-on chicken thighs, about 2 pounds total, trimmed of excess fat and any loose skin",
            d.ingredients().first(),
        )
        assertEquals(3, d.steps.size, d.steps.toString())
        assertTrue(d.steps[0].endsWith("begins to smoke."), d.steps[0])
        assertTrue(d.steps[1].endsWith("5 minutes more."), d.steps[1])
        assertTrue(d.steps[2].endsWith("cooked through. Serve."), d.steps[2])
    }

    @Test
    fun ingredientLinesAreNeverJoinedIntoEachOther() {
        // Same box geometry as a wrapped paragraph (tight step, full-width lines), but each line is its own ingredient.
        val lines = listOf("1 cup flour, sifted twice and then measured out into a bowl with a wide rim",
            "2 cups sugar, white granulated and packed lightly into the cup for measuring it out",
            "3 eggs, large, at room temperature and cracked into a small bowl one at a time")
            .mapIndexed { i, t -> OcrLine(t, OcrBox(100, 100 + i * 40, 1100, 130 + i * 40), 0.9f, emptyList()) }
        val text = OcrMapper.map(listOf(OcrPage(1600, 800, lines))).document.plainText!!.lines()
        assertEquals(3, text.size, text.toString())
    }
}
