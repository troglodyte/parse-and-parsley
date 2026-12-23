package com.recipeapp.importer.ai

import com.recipeapp.importer.model.Provenance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecipeJsonContractTest {
    @Test fun mapsFullDocument() {
        val d = RecipeJsonContract.toDraft(
            """{"title":"Soup","yield":"4","totalTime":"30 min",
              "ingredientGroups":[{"name":"Base","items":["2 cups flour","salt"]}],
              "steps":["Mix","Cook"],"notes":["Nice"]}""",
            Provenance.CLOUD_AI, "u",
        )
        assertNotNull(d)
        assertEquals("Soup", d.title)
        assertEquals("4", d.yield)
        assertEquals("30 min", d.totalTime)
        assertEquals("Base", d.ingredientGroups[0].name)
        assertEquals(listOf("2 cups flour", "salt"), d.ingredientGroups[0].items.map { it.raw })
        assertEquals(2.0, d.ingredientGroups[0].items[0].quantity?.min)
        assertEquals(listOf("Mix", "Cook"), d.steps)
        assertEquals(listOf("Nice"), d.notes)
        assertEquals("u", d.sourceUrl)
        assertEquals(Provenance.CLOUD_AI, d.provenance)
    }

    @Test fun promptForbidsSplittingOrMergingSteps() {
        val p = RecipeJsonContract.prompt
        assertTrue("exactly one `steps` entry per source step" in p)
        assertTrue("never split a step into sentences or merge steps" in p)
        assertTrue("one entry per source ingredient line" in p)
    }

    @Test fun missingStepsIsEmpty() {
        val d = RecipeJsonContract.toDraft(
            """{"title":"T","ingredientGroups":[{"name":null,"items":["egg"]}]}""", Provenance.CLOUD_AI, null,
        )
        assertEquals(emptyList(), d?.steps)
        assertEquals(emptyList(), d?.notes)
    }

    @Test fun invalidInputIsNull() {
        assertNull(RecipeJsonContract.toDraft("not json", Provenance.CLOUD_AI, null))
        assertNull(RecipeJsonContract.toDraft("[1]", Provenance.CLOUD_AI, null))
        assertNull(RecipeJsonContract.toDraft("""{"steps":["a"]}""", Provenance.CLOUD_AI, null))
    }

    @Test
    fun stripsLeadingStepNumbersButNotQuantities() {
        val json = """{"title":"T","ingredientGroups":[],"steps":["1 Heat oil.","2. Stir.","Step 3: Serve.","2 eggs, beaten, go in last."]}"""
        val draft = RecipeJsonContract.toDraft(json, com.recipeapp.importer.model.Provenance.ON_DEVICE_AI, null)!!
        kotlin.test.assertEquals(listOf("Heat oil.", "Stir.", "Serve.", "2 eggs, beaten, go in last."), draft.steps)
    }
}
