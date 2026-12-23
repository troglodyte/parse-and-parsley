package com.recipeapp.importer.extract

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the printed pages in `corpus/pdf` must give, shared by the desktop and Android reader tests. */
object SingleColumnExpectations {
    private fun draft(doc: ImportDocument): RecipeDraft {
        assertNull(LayoutRuleExtractor().extract(doc), "not a two-column page")
        val (draft, leftovers) = assertNotNull(RuleTextExtractor().extractWithLeftovers(doc), "extractor returned null")
        assertTrue(Validator.check(draft, leftovers).passed)
        assertEquals(Provenance.TEXT_RULES, draft.provenance)
        return draft
    }

    private fun groups(d: RecipeDraft) = d.ingredientGroups.map { g -> g.name to g.items.map { it.raw } }

    fun lemonBarleySoup(doc: ImportDocument) {
        val d = draft(doc)
        assertEquals("Lemon Barley Soup", d.title)
        assertEquals("Serves 4", d.yield)
        assertEquals(
            listOf(
                null to listOf(
                    "2 tablespoons olive oil", "1 large onion, finely chopped",
                    "3 cloves garlic, minced, or two teaspoons of the ready-chopped kind from a jar if that is what is in the fridge today",
                    "1 cup pearl barley", "6 cups vegetable broth", "1 lemon, zest and juice", "Salt and pepper to taste",
                ),
            ),
            groups(d),
        )
        assertEquals(
            listOf(
                "Warm the oil in a heavy pot over medium heat. Add the onion and cook until it is soft and just starting to colour, about 8 minutes.",
                "Stir in the garlic and barley and cook for 1 minute.",
                "Pour in the broth, bring it to a boil, then lower the heat and simmer, partly covered, until the barley is tender, 35 to 40 minutes.",
                "Stir in the lemon zest and juice. Season and serve.",
            ),
            d.steps,
        )
        assertEquals(listOf("Farro works too, and cooks in about 25 minutes."), d.notes)
    }

    fun appleOatBars(doc: ImportDocument) {
        val d = draft(doc)
        assertEquals("Apple Oat Bars", d.title)
        assertEquals("Yield: 12 bars", d.yield)
        assertEquals(
            listOf(
                "For the base" to listOf(
                    "2 cups rolled oats", "1 cup all-purpose flour",
                    "1/2 cup packed brown sugar, light or dark, whichever is open and has not yet turned to stone",
                    "3/4 cup butter, melted",
                ),
                "For the filling" to listOf("3 apples, peeled and diced", "2 teaspoons cinnamon", "Pinch of salt"),
            ),
            groups(d),
        )
        assertEquals(
            listOf(
                "Heat the oven to 350°F and line an 8-inch square pan with paper, leaving some hanging over the sides so that the bars can be lifted out.",
                "Mix the oats, flour, sugar and butter. Press two thirds of it into the pan.",
                "Toss the apples with the cinnamon and salt, and spread them over the base.",
                "Crumble the rest of the oat mix on top and bake for 35 minutes, until golden brown.",
                "Cool completely in the pan before cutting, at least 2 hours.",
            ),
            d.steps,
        )
        assertEquals(listOf("Firm, sharp apples hold their shape best."), d.notes)
    }

    fun skilletGreens(doc: ImportDocument) {
        val d = draft(doc)
        assertEquals("Skillet Greens", d.title)
        assertEquals("Makes 2 servings", d.yield)
        assertEquals(
            listOf(null to listOf("1 bunch kale, stems removed", "1 tablespoon butter", "2 cloves garlic, sliced", "1/4 cup water", "Flaky salt")),
            groups(d),
        )
        assertEquals(
            listOf(
                "Melt the butter in a wide skillet over medium heat and add the garlic, stirring it now and then until it smells sweet and the edges are barely golden.",
                "Add the kale and the water, cover, and cook until the leaves are tender, about 6 minutes, turning them over once or twice with tongs so that they cook evenly.",
                "Uncover, let the water cook away, and finish with salt.",
            ),
            d.steps,
        )
    }
}
