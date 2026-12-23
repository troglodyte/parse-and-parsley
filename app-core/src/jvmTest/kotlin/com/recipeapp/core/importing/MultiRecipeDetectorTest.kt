package com.recipeapp.core.importing

import com.recipeapp.core.ocr.OcrMapper
import com.recipeapp.core.ocr.OcrPage
import com.recipeapp.importer.extract.ExtractorChain
import com.recipeapp.importer.extract.LayoutRuleExtractor
import com.recipeapp.importer.extract.RuleTextExtractor
import com.recipeapp.importer.extract.StructuredDataExtractor
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.web.JsoupHtmlReader
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MultiRecipeDetectorTest {
    @Serializable
    private class Fixture(val pages: List<OcrPage>)

    private val corpus = File(checkNotNull(System.getProperty("corpus.dir")) { "corpus.dir not set" })

    private suspend fun draftOf(doc: ImportDocument): RecipeDraft {
        val chain = ExtractorChain(listOf(StructuredDataExtractor(), LayoutRuleExtractor(), RuleTextExtractor()), emptyList()) { false }
        return assertIs<ImportResult.Success>(chain.run(doc)).draft
    }

    private suspend fun ocr(name: String): Pair<ImportDocument, RecipeDraft> {
        val pages = Json.decodeFromString<Fixture>(File(corpus, "ocr/$name").readText()).pages
        val doc = OcrMapper.map(pages).document
        return doc to draftOf(doc)
    }

    @Test
    fun twoRecipePageIsDetectedAndCombinedIntoNamedGroups() = runTest {
        val (doc, draft) = ocr("two-recipes.json")
        val hit = assertNotNull(MultiRecipeDetector.detect(doc, draft))
        assertEquals(listOf("Baked Lemon Orzo Pot", "Chickpea and Tomato Curry"), hit.sections.map { it.name })
        val groups = MultiRecipeDetector.combine(draft, hit).ingredientGroups
        assertEquals(listOf(4, 4), groups.map { it.items.size })
        assertTrue(groups[1].items.first().raw.startsWith("1 tablespoon sunflower oil"))
    }

    @Test
    fun cakeAndFrostingIsDetectedAndCombinesToTwoNamedGroups() = runTest {
        val (doc, draft) = ocr("cake-and-frosting.json")
        val hit = assertNotNull(MultiRecipeDetector.detect(doc, draft))
        val groups = MultiRecipeDetector.combine(draft, hit).ingredientGroups
        assertEquals(listOf("Chocolate Layer Cake", "Vanilla Buttercream Frosting"), groups.map { it.name })
        assertEquals(listOf(5, 4), groups.map { it.items.size })
    }

    @Test
    fun combineLeavesADraftThatIsAlreadyGroupedBySectionName() = runTest {
        val (doc, draft) = ocr("cake-and-frosting.json")
        val hit = assertNotNull(MultiRecipeDetector.detect(doc, draft))
        val combined = MultiRecipeDetector.combine(draft, hit)
        assertEquals(combined, MultiRecipeDetector.combine(combined, hit))
    }

    @Test
    fun headinglessRecipesAreFoundByTheirIngredientRuns() = runTest {
        val text = """
            Pancakes
            1 cup flour
            1 egg
            1 cup milk
            Whisk everything together and fry in a hot buttered pan until golden on both sides.
            Maple Syrup
            1 cup sugar
            1/2 cup water
            1 tablespoon maple extract
            Boil the sugar and water until clear, then stir in the extract and cool completely.
        """.trimIndent()
        val doc = ImportDocument(com.recipeapp.importer.model.SourceKind.TEXT, null, null, emptyList(), text, emptyList(), emptyList(), false)
        val hit = assertNotNull(MultiRecipeDetector.detect(doc, draftOf(doc)))
        assertEquals(listOf("Pancakes", "Maple Syrup"), hit.sections.map { it.name })
    }

    @Test
    fun forTheGroupsOfOneRecipeAreNotTwoRecipes() = runTest {
        val text = """
            Apple Pie
            Ingredients
            FILLING
            6 apples, sliced
            1/2 cup sugar
            1 teaspoon cinnamon
            CRUST
            2 cups flour
            1 cup butter
            1/4 cup cold water
            Instructions
            1. Mix the filling.
            2. Roll out the crust and bake until golden brown.
        """.trimIndent()
        val doc = ImportDocument(com.recipeapp.importer.model.SourceKind.TEXT, null, null, emptyList(), text, emptyList(), emptyList(), false)
        assertNull(MultiRecipeDetector.detect(doc, draftOf(doc)))
    }

    @Test
    fun singleRecipeOcrFixturesAreNotFlagged() = runTest {
        for (name in listOf("magazine-two-column.json", "cookbook-two-page.json", "screenshot.json", "single-column-wrapped.json")) {
            val (doc, draft) = ocr(name)
            assertNull(MultiRecipeDetector.detect(doc, draft), name)
        }
    }

    @Test
    fun noFalsePositivesOnTheExistingCorpus() = runTest {
        val pdfs = File(corpus, "sources/atk").listFiles { f -> f.extension == "pdf" }.orEmpty().sortedBy { it.name }
        val pages = File(corpus, "sources/web").listFiles { f -> f.extension == "html" }.orEmpty().sortedBy { it.name }
        assumeTrue(pdfs.size >= 5 && pages.size >= 2, "corpus sources missing: see corpus/README.md")
        val docs = pdfs.map { it.name to PdfBoxPdfReader().read(it.readBytes()) } +
            pages.map { it.name to JsoupHtmlReader().read(it.readText(), "https://example.com/${it.name}") }
        for ((name, doc) in docs) {
            // Each of these samples is a single recipe (hand-checked), so a detection is a false positive.
            val hit = MultiRecipeDetector.detect(doc, draftOf(doc))
            assertNull(hit, name + hit?.sections?.joinToString { it.name + " => " + it.ingredientText })
        }
    }

    private fun item(raw: String) = com.recipeapp.importer.model.Ingredient(raw, null, null, raw, null)

    @Test
    fun combineMatchesWholeLinesNotSubstrings() {
        val draft = RecipeDraft("t", null, null, null,
            listOf(com.recipeapp.importer.model.IngredientGroup(null, listOf(item("1 eggplant"), item("1 egg"), item("1 tsp salt")))),
            listOf("Cook."), emptyList(), null, null, com.recipeapp.importer.model.Provenance.TEXT_RULES)
        val hit = MultiRecipe(listOf(
            MultiRecipe.Section("Plant", "1 eggplant\n1 tsp salt"),
            MultiRecipe.Section("Egg", "1 egg"),
        ))
        val groups = MultiRecipeDetector.combine(draft, hit).ingredientGroups
        assertEquals(listOf("Plant", "Egg"), groups.map { it.name })
        assertEquals(listOf("1 eggplant", "1 tsp salt"), groups[0].items.map { it.raw })
        assertEquals(listOf("1 egg"), groups[1].items.map { it.raw })
    }

    @Test
    fun combineKeepsWrappedLinesTogether() {
        val draft = RecipeDraft("t", null, null, null,
            listOf(com.recipeapp.importer.model.IngredientGroup(null, listOf(item("2 cups flour"), item("1 cup butter, softened and cubed")))),
            listOf("Cook."), emptyList(), null, null, com.recipeapp.importer.model.Provenance.TEXT_RULES)
        val hit = MultiRecipe(listOf(MultiRecipe.Section("A", "2 cups flour"), MultiRecipe.Section("B", "1 cup butter,\nsoftened and cubed")))
        assertEquals(listOf("A", "B"), MultiRecipeDetector.combine(draft, hit).ingredientGroups.map { it.name })
    }
}
