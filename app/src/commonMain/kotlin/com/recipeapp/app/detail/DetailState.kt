package com.recipeapp.app.detail

import com.recipeapp.app.importing.PickResult
import com.recipeapp.app.share.Sharer
import com.recipeapp.core.data.Clock
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.importing.ImageScaler
import com.recipeapp.core.markdown.MarkdownBundle
import com.recipeapp.core.markdown.MarkdownCodec
import com.recipeapp.core.model.ImportRecord
import com.recipeapp.core.model.Recipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** What happened when the recipe was added to the shopping list; [canView] when there is something to see there. */
data class ListNotice(val text: String, val canView: Boolean)

/** One recipe's detail screen. Every action writes through the repository and reloads [recipe]. */
class DetailState(
    private val id: String,
    private val repo: RecipeRepository,
    private val shopping: ShoppingRepository,
    private val images: ImageStore,
    private val sharer: Sharer,
    private val clock: Clock,
    private val scaler: ImageScaler? = null,
) {
    private val _recipe = MutableStateFlow(repo.get(id))
    /** Null when the recipe doesn't exist (or has been deleted). */
    val recipe: StateFlow<Recipe?> = _recipe

    val original: ImportRecord? = repo.getImportRecord(id)

    private val _message = MutableStateFlow<String?>(null)
    /** One-line result of the last share, or why a photo was not taken; null when there is nothing to show. */
    val message: StateFlow<String?> = _message

    /** Called once the message has been shown, so that the same one can show again. */
    fun clearMessage() { _message.value = null }

    private val _listNotice = MutableStateFlow<ListNotice?>(null)
    val listNotice: StateFlow<ListNotice?> = _listNotice

    private val _askAgain = MutableStateFlow(false)
    /** True while "Already on your list. Add it again?" is waiting for an answer. */
    val askAgain: StateFlow<Boolean> = _askAgain

    /**
     * Puts the recipe's ingredients on the shopping list. If it is there already this only asks; [again] answers
     * yes, and does nothing unless the question is waiting, so a double tap can't add a third set.
     */
    fun addToList(again: Boolean = false) {
        val current = _recipe.value ?: return
        if (again) {
            if (!_askAgain.value) return
            _askAgain.value = false
        } else if (shopping.isOnList(current.id)) {
            _askAgain.value = true
            return
        }
        val added = shopping.addRecipe(current)
        _listNotice.value = if (added == 0) {
            ListNotice("This recipe has no ingredients.", canView = false)
        } else {
            ListNotice("Added $added ${if (added == 1) "ingredient" else "ingredients"} to your shopping list.", canView = true)
        }
    }

    fun dismissAskAgain() { _askAgain.value = false }

    /** Tapping the star that is already the rating clears it. */
    fun setRating(stars: Int) = change { repo.setRating(id, if (stars == it.rating) 0 else stars) }

    /** Adds an entry to the cooked log, dated now. [rating] is the recipe's own rating, 0 for none. */
    fun markCooked(rating: Int, note: String) = change {
        if (rating != it.rating) repo.setRating(id, rating)
        repo.addCooked(id, clock.nowMillis(), note.trim().ifEmpty { null })
    }

    fun removeCooked(eventId: String) = change { repo.removeCooked(eventId) }
    fun saveNotes(markdown: String) = change { repo.update(it.copy(notes = markdown)) }
    fun knownTags(): List<String> = repo.tagsInUse()
    fun setTags(tags: List<String>) = change { repo.setTags(id, tags) }
    fun toggleArchived() = change { repo.setArchived(id, !it.archived) }
    fun delete() { repo.delete(id); _recipe.value = null }

    fun heroBytes(): ByteArray? = _recipe.value?.heroImage?.let(images::read)
    fun snapshotImages(): List<ByteArray> = original?.snapshotFiles.orEmpty().mapNotNull(images::read)

    /** Adds the picked photos to the notes: all of them, or none and a [message] saying why. */
    suspend fun addPhotos(picked: PickResult) {
        val photos = readyToKeep(picked) ?: return
        change { repo.addPhotos(id, photos) }
    }

    /** The one picked photo, ready to be cropped into the main image; null, with a [message], when it can't be used. */
    suspend fun photoToCrop(picked: PickResult): ByteArray? {
        if (picked is PickResult.Pages && picked.pages.size > 1) {
            _message.value = "Choose just one photo for the main image."
            return null
        }
        return readyToKeep(picked)?.singleOrNull()
    }

    /** Upright JPEGs of a sensible size, whatever the phone's camera made. */
    private suspend fun readyToKeep(picked: PickResult): List<ByteArray>? = when (picked) {
        is PickResult.Refused -> { _message.value = picked.message; null }
        is PickResult.Pages -> {
            val photos = withContext(Dispatchers.Default) {
                picked.pages.mapNotNull { page -> runCatching { scaler?.scale(page, PHOTO_MAX_SIDE, PHOTO_MAX_SIDE) }.getOrNull() }
            }
            if (photos.size == picked.pages.size) photos
            else { _message.value = if (picked.pages.size == 1) "That photo couldn't be read." else "Some of those photos couldn't be read, so none were added."; null }
        }
    }

    fun makeMainImage(path: String) = change { repo.makeHeroImage(id, path) }
    fun removePhoto(path: String) = change { repo.removePhoto(id, path) }

    /** Saves [jpeg] (a cropped page or photo) as the recipe's hero image. The one it replaces moves to the notes. */
    fun setHeroImage(jpeg: ByteArray) = change { repo.setHeroImage(id, jpeg, "image/jpeg") }

    fun shareText() = _recipe.value?.let { _message.value = sharer.shareText(it.title, MarkdownCodec.export(it, withImage = false)) }
    fun shareFile() = _recipe.value?.let { _message.value = sharer.shareBundle(MarkdownBundle.of(it, heroBytes())) }

    private fun change(action: (Recipe) -> Unit) {
        val current = _recipe.value ?: return
        action(current)
        _recipe.value = repo.get(id)
    }

    private companion object { const val PHOTO_MAX_SIDE = 2400 }
}
