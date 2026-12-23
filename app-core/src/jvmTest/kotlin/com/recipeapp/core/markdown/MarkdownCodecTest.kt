package com.recipeapp.core.markdown

import com.recipeapp.core.model.CookedEvent
import com.recipeapp.core.model.Ingredient
import com.recipeapp.core.model.IngredientGroup
import com.recipeapp.core.model.Recipe
import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownCodecTest {
    private fun ing(raw: String): Ingredient {
        val p = IngredientLineParser.parse(raw)
        return Ingredient(p.raw, p.quantity?.min, p.quantity?.max, p.unit, p.name, p.preparation)
    }

    private fun fixture() = Recipe(
        id = "r1", title = "Lemon: Garlic Chicken [easy]", sourceUrl = "https://example.com/chicken?a=1&b=2",
        sourceKind = SourceKind.WEB, provenance = Provenance.CLOUD_AI, attribution = "Grandma, \"Bea\"",
        yield = "Serves 4", prepTime = "15 min", cookTime = "1 hr", totalTime = "1 hr 15 min",
        description = "Bright and simple.\n\n# not a heading\nSecond paragraph.", heroImage = "r1/hero.png", rating = 4,
        notes = "Use thighs.\n## careful\nKeeps 3 days.", archived = true, tags = listOf("dinner", "quick, easy", " odd [tag]"),
        ingredientGroups = listOf(
            IngredientGroup(null, listOf(ing("3-4 chicken thighs"), ing("1 cup rice"))),
            IngredientGroup("For the sauce", listOf(ing("2 tbsp butter"), ing("1/2 cup lemon juice, fresh"))),
        ),
        steps = listOf("Season the chicken.", "Sear.\n\n    Then bake: 20 min.", "Rest."),
        cooked = listOf(CookedEvent("a", 1_735_000_000_000, null), CookedEvent("b", 1_735_000_123_456, "Added chili | nice")),
        createdAt = 5, updatedAt = 6,
    )

    @Test fun `fixture has a range quantity`() {
        assertEquals(4.0, ing("3-4 chicken thighs").quantityMax)
    }

    @Test fun `fixture round trips exactly`() {
        val r = fixture()
        val back = reimport(r)
        assertEquals(canonical(r), canonical(back))
        // all non-ingredient fields are untouched by any canonicalisation
        assertEquals(r.copy(ingredientGroups = emptyList()).let(::canonical), back.copy(ingredientGroups = emptyList()).let(::canonical))
    }

    @Test fun `ingredients with parser-made fields come back identical without canonicalising`() {
        val r = fixture()
        assertEquals(r.ingredientGroups, reimport(r).ingredientGroups)
    }

    @Test fun `export is idempotent`() {
        val once = MarkdownCodec.export(fixture(), false)
        assertEquals(once, MarkdownCodec.export(reimport(fixture()), false))
    }

    @Test fun `import marks provenance markdown and re-parses raw`() {
        val imported = MarkdownCodec.import(MarkdownCodec.export(fixture(), false))
        assertEquals(Provenance.MARKDOWN, imported.draft.provenance)
        val first = imported.draft.ingredientGroups[0].items[0]
        assertEquals(3.0, first.quantity?.min)
        assertEquals(4.0, first.quantity?.max)
    }

    @Test fun `corpus expected recipes round trip`() {
        val dir = File(requireNotNull(System.getProperty("corpus.dir")), "expected")
        val files = dir.listFiles { f -> f.extension == "json" }!!.sorted()
        assertTrue(files.size >= 11, "found ${files.size}")
        val json = Json { ignoreUnknownKeys = true }
        for (f in files) {
            val draft = json.decodeFromString(RecipeDraft.serializer(), f.readText())
            val r = recipeOf(draft)
            val back = reimport(r)
            assertEquals(canonical(r), canonical(back), f.name)
            assertEquals(MarkdownCodec.export(r, false), MarkdownCodec.export(back, false), f.name)
        }
    }

    @Test fun `escapes ingredient lines that look like markdown`() {
        val lines = listOf("1. salt", "# pinch", "- dash", "> quote", "\\ back", "2) pepper", "[ ] box", "---", "* star")
        val r = fixture().copy(
            ingredientGroups = listOf(IngredientGroup(null, lines.map { Ingredient(it) })),
            steps = listOf("1. first", "# second"),
        )
        val md = MarkdownCodec.export(r, false)
        assertTrue("- \\1. salt" in md && "- \\# pinch" in md, md)
        val back = reimport(r)
        assertEquals(lines, back.ingredientGroups.single().ingredients.map { it.raw })
        assertEquals(r.steps, back.steps)
    }

    @Test fun `escapes title and values with colons quotes and brackets`() {
        val r = fixture().copy(
            title = "Soup: \"the best\"", yield = " 4 [bowls] ", tags = listOf("a,b", "x\"y", "plain"),
            attribution = "back\\slash", description = "## Ingredients\n![x](images/y.png)\n\\# kept",
            notes = "# Notes\n\\literal",
        )
        val back = reimport(r)
        assertEquals(r.title, back.title)
        assertEquals("4 [bowls]".let { it }, back.yield?.trim()) // surrounding spaces are trimmed by design
        assertEquals(r.tags, back.tags)
        assertEquals(r.attribution, back.attribution)
        assertEquals(r.description, back.description)
        assertEquals(r.notes, back.notes)
    }

    @Test fun `omitted fields stay absent`() {
        val r = fixture().copy(
            sourceUrl = null, attribution = null, yield = null, prepTime = null, cookTime = null, totalTime = null, description = null,
            rating = 0, archived = false, tags = emptyList(), cooked = emptyList(), notes = "", steps = emptyList(), ingredientGroups = emptyList(),
        )
        val md = MarkdownCodec.export(r, false)
        assertTrue("rating" !in md && "archived" !in md && "## Notes" !in md)
        assertEquals(canonical(r), canonical(reimport(r)))
    }

    @Test fun `image link only when withImage`() {
        val r = fixture()
        assertEquals("images/r1.png", MarkdownCodec.imagePath(r))
        assertTrue("![](images/r1.png)" in MarkdownCodec.export(r, true))
        assertTrue("images/" !in MarkdownCodec.export(r, false))
        val imported = MarkdownCodec.import(MarkdownCodec.export(r, true), mapOf("images/r1.png" to pngHeader(2, 2)))
        assertNotNull(imported.draft.heroImage).also { assertEquals("image/png", it.mimeType) }
        assertNull(MarkdownCodec.import(MarkdownCodec.export(r, true)).draft.heroImage)
    }

    @Test fun `tolerant reader accepts star bullets and missing sections`() {
        val text = """
            # Quick Eggs

            * 2 eggs
            * 1 tbsp butter

            ## Ingredients
            * 2 eggs
            + 1 tbsp butter
            ### Garnish
            - chives

            ## Directions
            1) Melt the butter.
            2. Cook the eggs.
            Serve.
        """.trimIndent()
        val d = MarkdownCodec.import(text).draft
        assertEquals("Quick Eggs", d.title)
        assertEquals(listOf(null, "Garnish"), d.ingredientGroups.map { it.name })
        assertEquals(listOf("2 eggs", "1 tbsp butter"), d.ingredientGroups[0].items.map { it.raw })
        assertEquals(listOf("Melt the butter.", "Cook the eggs.", "Serve."), d.steps)
        assertTrue(d.notes.isEmpty())
        assertEquals("* 2 eggs\n* 1 tbsp butter", d.description)
    }

    @Test fun `tolerant reader handles file with no front matter or sections`() {
        val d = MarkdownCodec.import("Just some text").draft
        assertEquals("Untitled", d.title)
        assertTrue(d.ingredientGroups.isEmpty() && d.steps.isEmpty())
        val unclosed = MarkdownCodec.import("---\ntitle: X\n# Y").draft
        assertEquals("Untitled", unclosed.title) // no closing `---`: it is all body, never an error
    }

    @Test fun `iso dates round trip including before 1970`() {
        for (ms in listOf(0L, 1_735_000_123_456, -1L, -86_400_000L * 400, 951_782_400_000)) {
            assertEquals(ms, Iso8601.parse(Iso8601.format(ms)), Iso8601.format(ms))
        }
        assertEquals("2026-12-21T00:00:00Z", Iso8601.format(Iso8601.parse("2026-12-21")!!))
    }

    @Test fun `hero bytes declaring too many pixels or unknown format are dropped`() {
        val text = "# T\n\n![](images/r1.png)\n"
        assertNull(MarkdownCodec.import(text, mapOf("images/r1.png" to pngHeader(100_000, 100_000))).draft.heroImage)
        assertNull(MarkdownCodec.import(text, mapOf("images/r1.png" to byteArrayOf(1, 2))).draft.heroImage)
        assertNotNull(MarkdownCodec.import(text, mapOf("images/r1.png" to pngHeader(100, 100))).draft.heroImage)
    }
}
