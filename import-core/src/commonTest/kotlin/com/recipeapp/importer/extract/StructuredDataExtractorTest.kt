package com.recipeapp.importer.extract

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class StructuredDataExtractorTest {
    private fun run(json: String): RecipeDraft? =
        StructuredDataExtractor().extract(
            ImportDocument(SourceKind.WEB, "https://x.test/r", "Page", emptyList(), null, emptyList(), listOf(json), false),
        )

    private fun recipe(extra: String) = run("""{"@type":"Recipe","name":"Soup",$extra}""")!!

    @Test fun plainRecipe() {
        val d = recipe(""""recipeIngredient":["1 cup rice","salt"],"recipeInstructions":"Boil.","totalTime":"PT30M","description":"Good"""")
        assertEquals("Soup", d.title)
        assertEquals(Provenance.STRUCTURED_DATA, d.provenance)
        assertEquals("PT30M", d.totalTime)
        assertEquals("https://x.test/r", d.sourceUrl)
        assertEquals(1, d.ingredientGroups.size)
        assertNull(d.ingredientGroups[0].name)
        assertEquals(listOf("1 cup rice", "salt"), d.ingredientGroups[0].items.map { it.raw })
    }

    @Test fun graph() {
        val d = run("""{"@graph":[{"@type":"WebPage"},{"@type":"Recipe","name":"G","recipeInstructions":"a"}]}""")
        assertEquals("G", assertNotNull(d).title)
    }

    @Test fun typeArray() {
        val d = run("""{"@type":["Recipe","NewsArticle"],"name":"T"}""")
        assertEquals("T", assertNotNull(d).title)
    }

    @Test fun instructionsStringSplitsOnNewlines() {
        assertEquals(listOf("One", "Two"), recipe(""""recipeInstructions":"One\nTwo\n"""").steps)
    }

    @Test fun instructionsHowToSteps() {
        val d = recipe(""""recipeInstructions":[{"@type":"HowToStep","text":"A <b>x</b> &amp; y"},{"@type":"HowToStep","text":"B"}]""")
        assertEquals(listOf("A x & y", "B"), d.steps)
    }

    @Test fun instructionsHowToSections() {
        val d = recipe(
            """"recipeInstructions":[{"@type":"HowToSection","name":"S1","itemListElement":[{"@type":"HowToStep","text":"1"},{"@type":"HowToStep","text":"2"}]},{"@type":"HowToSection","name":"S2","itemListElement":[{"@type":"HowToStep","text":"3"}]}]""",
        )
        assertEquals(listOf("1", "2", "3"), d.steps)
    }

    @Test fun imageForms() {
        assertEquals("http://a/1.jpg", recipe(""""image":"http://a/1.jpg"""").heroImage?.url)
        assertEquals("http://a/2.jpg", recipe(""""image":{"@type":"ImageObject","url":"http://a/2.jpg"}""").heroImage?.url)
        assertEquals("http://a/3.jpg", recipe(""""image":["http://a/3.jpg","http://a/4.jpg"]""").heroImage?.url)
    }

    @Test fun yieldForms() {
        assertEquals("4", recipe(""""recipeYield":4""").yield)
        assertEquals("4 servings", recipe(""""recipeYield":"4 servings"""").yield)
        assertEquals("6", recipe(""""recipeYield":["6","6 servings"]""").yield)
    }

    @Test fun noRecipeReturnsNull() {
        assertNull(run("""{"@type":"WebPage"}"""))
        assertNull(run("not json"))
    }

    @Test fun stripsBlockTagsWithoutGluingAndDecodesNumericEntities() {
        val d = recipe(""""recipeInstructions":[{"@type":"HowToStep","text":"<p>Mix</p><p>well</p>a<br>b &#8217;x&#x27;y &amp; z"}]""")
        assertEquals(listOf("Mix well a b \u2019x'y & z"), d.steps)
    }

    @Test fun unsafeNumericEntitiesAreLeftAsIs() {
        val d = recipe(""""recipeInstructions":"a &#99999999999; b &#xFFFFFFFFFF; c &#xD800; d &#128512; e"""")
        assertEquals(listOf("a &#99999999999; b &#xFFFFFFFFFF; c &#xD800; d &#128512; e"), d.steps)
    }
}
