package com.recipeapp.app.edit

import com.recipeapp.app.editor.RecipeEditor
import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.model.ImportRecord
import com.recipeapp.core.model.Recipe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Edit mode for one saved recipe. Edits go to [editor] only; **nothing reaches the repository until [save]**, which
 * writes fields and tags in one transaction. Leaving without saving just drops this object.
 * [original] is the import record, if the recipe came from an import; the screen shows a source panel only then.
 */
class EditState(private val recipe: Recipe, private val repo: RecipeRepository) {
    constructor(id: String, repo: RecipeRepository) : this(repo.get(id) ?: error("No recipe $id"), repo)

    val recipeId: String get() = recipe.id
    val baseRating: Int get() = recipe.rating
    /** Set once this editor's work was saved or given up, so that a late autosave can't store it again. */
    internal var draftEnded = false

    val editor = RecipeEditor(RecipeForm.fromRecipe(recipe))
    /** The tags to suggest while one is typed. */
    val knownTags: List<String> = repo.tagsInUse()
    val original: ImportRecord? = repo.getImportRecord(recipe.id)

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved

    /**
     * Puts back unsaved work on this recipe. What the recipe's own page can change (the main image, and the rating
     * unless [draft] changed it) is taken from the recipe as it is now.
     */
    fun restore(draft: RecipeForm, ratingWhenDrafted: Int) {
        val now = editor.baseline
        val rating = if (draft.rating == ratingWhenDrafted) now.rating else draft.rating
        editor.restore(now, draft.copy(heroPath = now.heroPath, rating = rating))
    }

    /** Writes the edits; a second call does nothing. */
    fun save() {
        if (_saved.value) return
        repo.saveEdits(editor.form.value.applyTo(recipe))
        _saved.value = true
    }

    companion object {
        /** Null when the recipe no longer exists. */
        fun open(id: String, repo: RecipeRepository): EditState? = repo.get(id)?.let { EditState(it, repo) }
    }
}
