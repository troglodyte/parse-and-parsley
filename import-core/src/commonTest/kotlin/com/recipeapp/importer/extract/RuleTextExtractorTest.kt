package com.recipeapp.importer.extract

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuleTextExtractorTest {
    private fun doc(text: String, title: String? = null) =
        ImportDocument(SourceKind.TEXT, null, title, emptyList(), text.trimIndent(), emptyList(), emptyList(), false)

    private fun run(text: String, title: String? = null): Pair<RecipeDraft, List<String>> =
        assertNotNull(RuleTextExtractor().extractWithLeftovers(doc(text, title)), "extractor returned null")

    private fun RecipeDraft.raws() = ingredientGroups.flatMap { g -> g.items.map { it.raw } }

    private fun recipeWith(ingredientsHeading: String, stepsHeading: String, notesHeading: String) = """
        Pancakes
        $ingredientsHeading
        1 cup flour
        2 eggs
        $stepsHeading
        Whisk everything.
        $notesHeading
        Rest the batter.
    """

    @Test fun yieldLineBetweenTitleAndIngredientsIsTheYield() {
        for (line in listOf("Serves 4", "SERVES 4 to 6", "Makes about 2 dozen cookies", "Yield: 1 loaf", "Serves four")) {
            val (d, leftovers) = run("Tomato Soup\n$line\nIngredients\n2 pounds tomatoes\n1 onion\nInstructions\nSimmer.")
            assertEquals(line, d.yield)
            assertEquals("Tomato Soup", d.title)
            assertEquals(emptyList(), leftovers)
        }
        val (unheaded, _) = run("Tomato Soup\nServes 4\n2 pounds tomatoes\n1 onion\n1. Simmer.")
        assertEquals("Serves 4", unheaded.yield)
        assertEquals(listOf("2 pounds tomatoes", "1 onion"), unheaded.raws())
    }

    @Test fun proseThatStartsLikeAYieldStaysALeftover() {
        val prose = listOf("Makes a great weeknight dinner", "Makes me think of the 2 summers we spent by the sea with friends")
        val (d, leftovers) = run("Tomato Soup\n${prose.joinToString("\n")}\nIngredients\n2 pounds tomatoes\n1 onion\nInstructions\nSimmer.")
        assertNull(d.yield)
        assertEquals(prose, leftovers)
    }

    @Test fun sectionHeadingsAreCaseInsensitiveWithOptionalColonAndHash() {
        val variants = listOf(
            Triple("Ingredients", "Instructions", "Notes"),
            Triple("INGREDIENTS:", "DIRECTIONS:", "TIPS:"),
            Triple("# ingredients", "# method", "# tip"),
            Triple("Ingredients for 4 people:", "Preparation", "Mise en place"),
            Triple("# Ingredients", "Method:", "# MISE EN PLACE"),
        )
        for ((ing, steps, notes) in variants) {
            val (d, leftovers) = run(recipeWith(ing, steps, notes))
            assertEquals(listOf("1 cup flour", "2 eggs"), d.raws(), ing)
            assertEquals(listOf("Whisk everything."), d.steps, steps)
            assertEquals(listOf("Rest the batter."), d.notes, notes)
            assertEquals(emptyList(), leftovers, "$ing / $steps / $notes")
        }
    }

    @Test fun titleYieldAndProvenance() {
        val (d, _) = run(recipeWith("Ingredients for 4 people:", "Method", "Notes"))
        assertEquals("Pancakes", d.title)
        assertEquals("4 people", d.yield)
        assertEquals(Provenance.TEXT_RULES, d.provenance)
    }

    @Test fun headingTitleBeatsDocumentTitle() {
        val (d, _) = run("# Pancakes\nIngredients\n1 cup flour\n2 eggs", title = "Pancakes | Some Site")
        assertEquals("Pancakes", d.title)
    }

    @Test fun bareHashBeforeSectionsKeepsDocumentTitle() {
        val (d, leftovers) = run("#\nIngredients\n1 cup flour\n2 eggs", title = "Soup Title")
        assertEquals("Soup Title", d.title)
        assertEquals(emptyList(), leftovers)
    }

    @Test fun bareHashInsideIngredientsDoesNotThrow() {
        val (d, leftovers) = run("Soup\nIngredients\n1 cup flour\n#\n2 eggs\nMethod\nMix.")
        assertEquals(listOf("1 cup flour", "2 eggs"), d.raws())
        assertEquals(listOf("Mix."), d.steps)
        assertEquals(emptyList(), leftovers)
    }

    @Test fun documentTitleUsedWhenNoHeading() {
        val (d, leftovers) = run("A long intro paragraph about why these pancakes matter so much to me.\nIngredients\n1 cup flour\n2 eggs", title = " Pancakes ")
        assertEquals("Pancakes", d.title)
        assertEquals(listOf("A long intro paragraph about why these pancakes matter so much to me."), leftovers)
    }

    @Test fun servesLineInIngredientSectionIsYield() {
        val (d, _) = run("Soup\nIngredients\nServes 4\n1 cup rice\n2 carrots")
        assertEquals("Serves 4", d.yield)
        assertEquals(listOf("1 cup rice", "2 carrots"), d.raws())
    }

    @Test fun forTheAndShortAllCapsLinesStartGroups() {
        val (d, _) = run(
            """
            Pie
            Ingredients
            For the crust:
            1 cup flour
            1 stick butter
            FILLING
            2 apples
            1 tbsp sugar
            """,
        )
        assertEquals(
            listOf("For the crust" to listOf("1 cup flour", "1 stick butter"), "FILLING" to listOf("2 apples", "1 tbsp sugar")),
            d.ingredientGroups.map { g -> g.name to g.items.map { it.raw } },
        )
    }

    @Test fun longAllCapsLineIsNotAGroup() {
        val (d, _) = run("Pie\nIngredients\n1 cup flour\nTHIS IS A VERY LONG SHOUTED LINE\n2 apples")
        assertEquals(1, d.ingredientGroups.size)
    }

    @Test fun ingredientWithoutQuantityFollowingAnIngredientStaysAnIngredient() {
        val (d, _) = run("Soup\nIngredients\n1 cup rice\n2 carrots\nSalt and pepper to season\nFew peppercorns")
        assertEquals(listOf("1 cup rice", "2 carrots", "Salt and pepper to season", "Few peppercorns"), d.raws())
    }

    @Test fun footnoteIsANoteAndClosesTheGroup() {
        val (d, _) = run(
            """
            Pie
            Ingredients
            For the crust:
            7 tablespoons ice cold *water
            *use a spoonful more if the pastry is dry
            1 large potato
            1 pound ground pork
            Please note: Taste the cold filling before you fill the pie.
            - Bake at 375 F. for 1 hour
            """,
        )
        assertEquals(
            listOf("For the crust" to listOf("7 tablespoons ice cold *water"), null to listOf("1 large potato", "1 pound ground pork")),
            d.ingredientGroups.map { g -> g.name to g.items.map { it.raw } },
        )
        assertEquals(
            listOf(
                "*use a spoonful more if the pastry is dry",
                "Please note: Taste the cold filling before you fill the pie.",
                "Bake at 375 F. for 1 hour",
            ),
            d.notes,
        )
    }

    @Test fun numberedStepsAreStripped() {
        val (d, _) = run("Soup\nIngredients\n1 cup rice\n2 carrots\nInstructions\n1. Boil water.\n2) Add rice.\nStep 3: Add carrots.\nStep 4\nServe.")
        assertEquals(listOf("Boil water.", "Add rice.", "Add carrots.", "Serve."), d.steps)
    }

    @Test fun unnumberedParagraphsAreSteps() {
        val (d, _) = run("Soup\nIngredients\n1 cup rice\n2 carrots\nDirections\nBoil the water in a pot.\nAdd the rice and carrots and simmer.")
        assertEquals(listOf("Boil the water in a pot.", "Add the rice and carrots and simmer."), d.steps)
    }

    @Test fun bulletsAreStripped() {
        val (d, _) = run("Soup\nIngredients\n· 1 cup rice\n- 2 carrots\n• 1 onion\nMethod\n- Boil.\n• Serve.\nTips\n·      Use good stock.")
        assertEquals(listOf("1 cup rice", "2 carrots", "1 onion"), d.raws())
        assertEquals(listOf("Boil.", "Serve."), d.steps)
        assertEquals(listOf("Use good stock."), d.notes)
    }

    @Test fun bulletedSectionEndsWhenBulletsStop() {
        val (d, leftovers) = run("Soup\nIngredients\n1 cup rice\n2 carrots\nTip\n· Use good stock.\nBack to Recipes\nPrevious")
        assertEquals(listOf("Use good stock."), d.notes)
        assertEquals(listOf("Back to Recipes", "Previous"), leftovers)
    }

    @Test fun unknownHeadingEndsSection() {
        val (d, leftovers) = run("Soup\nIngredients\n1 cup rice\n2 carrots\nMethod\nBoil.\n# More recipes\nRatatouille")
        assertEquals(listOf("Boil."), d.steps)
        assertEquals(listOf("# More recipes", "Ratatouille"), leftovers)
    }

    @Test fun ingredientLinesWithoutHeadingFormImplicitSection() {
        val (d, leftovers) = run("Pancakes\n1 cup flour\n2 eggs\n1. Whisk.\n2. Fry.")
        assertEquals(listOf("1 cup flour", "2 eggs"), d.raws())
        assertEquals(listOf("Whisk.", "Fry."), d.steps)
        assertEquals(emptyList(), leftovers)
    }

    @Test fun unexplainedLinesAreLeftovers() {
        val (_, leftovers) = run("Soup\nWritten by someone\nIngredients\n1 cup rice\n2 carrots")
        assertEquals(listOf("Written by someone"), leftovers)
    }

    @Test fun ingredientsWithoutStepsStillReturnsDraft() {
        val (d, _) = run("Soup\nIngredients\n1 cup rice\n2 carrots")
        assertTrue(d.steps.isEmpty())
        assertEquals(2, d.raws().size)
    }

    @Test fun articleWithoutIngredientsIsNull() {
        val sentence = "The history of soup is long and varied and people have eaten it for many centuries in many lands. "
        val article = "Soup through the ages\n" + List(22) { sentence }.joinToString("\n")
        assertTrue(article.split(Regex("\\s+")).size >= 400)
        assertNull(RuleTextExtractor().extract(doc(article)))
    }

    @Test fun singleIngredientLineIsNull() {
        assertNull(RuleTextExtractor().extract(doc("Toast\nIngredients\n1 slice bread\nToast it.")))
    }

    @Test fun nullPlainTextIsNull() {
        assertNull(RuleTextExtractor().extract(ImportDocument(SourceKind.WEB, null, null, emptyList(), null, emptyList(), emptyList(), false)))
    }
}
