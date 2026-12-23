package com.recipeapp.app.drafts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.recipeapp.app.edit.EditState
import com.recipeapp.app.importing.ImportState
import com.recipeapp.app.review.ReviewState
import com.recipeapp.core.data.RecipeRepository

/**
 * Decides whose work is in the one draft slot. A screen takes the slot only when it first has something to store,
 * so merely opening an import or another recipe leaves a waiting draft alone, and only the screen holding the slot
 * can empty it. Main thread only.
 */
class DraftKeeper(private val store: DraftStore, private val repo: RecipeRepository) {
    /** The stored draft; the library offers it. */
    var draft: Draft? by mutableStateOf(load())
        private set

    /** The [EditState] or [ReviewState] whose work [draft] is; null while it waits to be opened. */
    private var owner: Any? = null

    private fun load(): Draft? {
        val found = store.read()
        if (found != null && isStale(found)) {
            store.clear()
            return null
        }
        return found
    }

    /** An edit whose recipe is gone, or a review that was saved just before the app was killed. */
    private fun isStale(draft: Draft) = when (draft) {
        is Draft.Edit -> repo.get(draft.recipeId) == null
        is Draft.Review -> repo.get(draft.memo.recipeId) != null
    }

    /** Drops a waiting draft that has nothing left to finish. */
    fun dropStale() { if (draft?.let(::isStale) == true) discard() }

    /** The editor for recipe [id], with the draft of it if there is one. Null when the recipe no longer exists. */
    fun openEdit(id: String): EditState? {
        val state = EditState.open(id, repo) ?: return null
        val waiting = (draft as? Draft.Edit)?.takeIf { it.recipeId == id } ?: return state
        state.restore(waiting.form, waiting.baseRating)
        owner = state
        if (!state.editor.isDirty) release(state) // it matches what was saved
        return state
    }

    /** Puts the waiting review back into [into]; false when none is waiting. */
    fun resumeReview(into: ImportState): Boolean {
        val waiting = draft as? Draft.Review ?: return false
        owner = into.resume(waiting.memo)
        return true
    }

    /** Stores an edit while it differs from the saved recipe. */
    fun keep(edit: EditState) {
        if (edit.draftEnded || edit.saved.value) return
        if (edit.editor.isDirty) put(edit, Draft.Edit(edit.recipeId, edit.editor.form.value, edit.baseRating))
        else release(edit)
    }

    /** Stores a review, changed or not: making it again takes time, and may cost a cloud AI call. */
    fun keep(review: ReviewState) {
        if (review.draftEnded || review.savedId.value != null) return
        put(review, Draft.Review(review.memo()))
    }

    /** The work was saved or given up: its draft goes, and it can't be stored again. */
    fun end(edit: EditState) { edit.draftEnded = true; release(edit) }

    fun end(review: ReviewState) { review.draftEnded = true; release(review) }

    /** The user turned the waiting draft down, or it can no longer be opened. */
    fun discard() {
        owner = null
        draft = null
        store.clear()
        store.await() // gone before anything else happens, so that a kill can't bring it back
    }

    /** Blocks until what was kept is on disk. */
    fun flush() = store.await()

    private fun put(by: Any, work: Draft) {
        owner = by
        draft = work
        store.write(work)
    }

    private fun release(by: Any) { if (owner === by) discard() }
}
