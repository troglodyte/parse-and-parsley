package com.recipeapp.app.editor

import com.recipeapp.importer.model.Provenance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecipeEditorTest {
    private fun editor(steps: List<String> = emptyList()) = RecipeEditor(RecipeForm(title = "T", steps = steps))
    private val RecipeEditor.f get() = form.value

    @Test fun fieldEditsMakeItDirtyAndReplaceResetsIt() {
        val e = editor()
        assertFalse(e.isDirty)
        e.setTitle("Soup")
        assertTrue(e.isDirty)
        assertEquals("Soup", e.f.title)
        e.replace(RecipeForm(title = "Other"))
        assertFalse(e.isDirty)
    }

    @Test fun ingredientEditReparsesAndKeepsRaw() {
        val e = editor()
        e.addIngredient(0, "1 egg")
        e.setIngredient(0, 0, "2 1/2 cups flour, sifted")
        val i = e.f.groups[0].ingredients[0]
        assertEquals("2 1/2 cups flour, sifted", i.raw)
        assertEquals(2.5, i.quantityMin)
        assertEquals("cup", i.unit)
        assertEquals("flour", i.name)
        assertEquals("sifted", i.preparation)
    }

    @Test fun groupsAddRenameMoveRemove() {
        val e = editor()
        e.addGroup("Sauce"); e.addGroup("Dough")
        e.renameGroup(1, "Gravy")
        e.moveGroup(2, -1)
        assertEquals(listOf(null, "Dough", "Gravy"), e.f.groups.map { it.name })
        e.moveGroup(0, -1) // out of range: ignored
        e.removeGroup(1)
        assertEquals(listOf(null, "Gravy"), e.f.groups.map { it.name })
        e.removeGroup(0); e.removeGroup(0)
        assertEquals(1, e.f.groups.size) // never zero groups
    }

    @Test fun ingredientsReorderAndRemove() {
        val e = editor()
        listOf("1 a", "2 b", "3 c").forEach { e.addIngredient(0, it) }
        e.moveIngredient(0, 2, -1)
        e.removeIngredient(0, 0)
        assertEquals(listOf("3 c", "2 b"), e.f.groups[0].ingredients.map { it.raw })
    }

    @Test fun splitAndMergeSteps() {
        val e = editor(listOf("Mix flour. Add water.", "Bake."))
        e.splitStep(0, 10)
        assertEquals(listOf("Mix flour.", "Add water.", "Bake."), e.f.steps)
        e.mergeStepUp(2)
        assertEquals(listOf("Mix flour.", "Add water. Bake."), e.f.steps)
        e.mergeStepUp(0) // first step: ignored
        e.splitStep(0, 0) // empty half: ignored
        assertEquals(2, e.f.steps.size)
    }

    @Test fun stepsReorderAddRemove() {
        val e = editor(listOf("a", "b", "c"))
        e.moveStep(0, 1); e.addStep("d"); e.removeStep(2)
        assertEquals(listOf("b", "a", "d"), e.f.steps)
        e.setStep(1, "z")
        assertEquals(listOf("b", "z", "d"), e.f.steps)
    }

    @Test fun ratingTagsAndText() {
        val e = editor()
        e.setRating(4); e.setRating(4)
        assertEquals(0, e.f.rating)
        e.setTagsText(" soup, , quick ")
        assertEquals(listOf("soup", "quick"), e.f.tags)
    }

    @Test fun draftDropsBlanksAndNonWebSourceUrl() {
        val e = RecipeEditor(RecipeForm(title = " Cake ", sourceUrl = "javascript:alert(1)", steps = listOf("Mix", "  ")))
        e.addIngredient(0, "1 egg"); e.addIngredient(0, "  "); e.addGroup("Empty")
        val d = e.f.toDraft(Provenance.TEXT_RULES)
        assertEquals("Cake", d.title)
        assertNull(d.sourceUrl)
        assertEquals(listOf("Mix"), d.steps)
        assertEquals(1, d.ingredientGroups.size)
        assertEquals(listOf("1 egg"), d.ingredientGroups[0].items.map { it.raw })
        assertEquals("https://x.org/a", RecipeForm(sourceUrl = " https://x.org/a ").toDraft(Provenance.TEXT_RULES).sourceUrl)
    }
}
