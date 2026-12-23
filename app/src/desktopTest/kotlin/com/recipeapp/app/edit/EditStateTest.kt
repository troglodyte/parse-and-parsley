package com.recipeapp.app.edit

import com.recipeapp.app.TestEnv
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.model.SourceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditStateTest {
    private val env = TestEnv()

    @Test fun loadsTheRecipeIntoTheForm() {
        val r = env.save("Pancakes", "2 cups flour")
        env.repo.setTags(r.id, listOf("breakfast")); env.repo.setRating(r.id, 3)
        val state = EditState(r.id, env.repo)
        val form = state.editor.form.value
        assertEquals("Pancakes", form.title)
        assertEquals(listOf("breakfast"), form.tags)
        assertEquals(3, form.rating)
        assertEquals("2 cups flour", form.groups.single().ingredients.single().raw)
        assertFalse(state.editor.isDirty)
        assertNull(state.original)
    }

    @Test fun missingRecipeGivesNullState() = assertNull(EditState.open("nope", env.repo))

    @Test fun editsAreNotSavedUntilSave() {
        val r = env.save("Pancakes", "flour")
        val state = EditState(r.id, env.repo)
        state.editor.setTitle("Better pancakes"); state.editor.setTagsText("a, b"); state.editor.setRating(5)
        assertTrue(state.editor.isDirty)
        assertEquals("Pancakes", env.repo.get(r.id)!!.title)
        assertEquals(emptyList(), env.repo.get(r.id)!!.tags)
    }

    @Test fun saveWritesOnceAndKeepsCookedAndCreatedAt() {
        val r = env.save("Pancakes", "flour")
        env.repo.addCooked(r.id, 99, "yum")
        val state = EditState(r.id, env.repo)
        state.editor.setTitle("Better pancakes"); state.editor.setTagsText("a, b"); state.editor.setRating(5)
        env.clock.now += 1000
        state.save()
        val updatedAt = env.repo.get(r.id)!!.updatedAt
        env.clock.now += 1000
        state.save() // second call does nothing
        val read = env.repo.get(r.id)!!
        assertEquals(updatedAt, read.updatedAt)
        assertEquals("Better pancakes", read.title)
        assertEquals(listOf("a", "b"), read.tags)
        assertEquals(5, read.rating)
        assertEquals(listOf(99L), read.cooked.map { it.cookedAt })
        assertEquals(r.createdAt, read.createdAt)
        assertTrue(state.saved.value)
    }

    @Test fun backWithoutSaveWritesNothing() {
        val r = env.save("Pancakes", "flour")
        val before = env.repo.get(r.id)
        val state = EditState(r.id, env.repo)
        state.editor.setTitle("Changed")
        // leaving = just dropping the state
        assertEquals(before, env.repo.get(r.id))
    }

    @Test fun sourceIsKnownOnlyWhenAnImportRecordExists() {
        val r = env.repo.saveNew(
            com.recipeapp.app.importing.sampleDraft(), SourceKind.WEB, ImportSnapshot(SourceKind.WEB, "https://x.example/p", "Page text"),
        )
        val original = assertNotNull(EditState(r.id, env.repo).original)
        assertEquals("Page text", original.snapshotText)
    }
}
