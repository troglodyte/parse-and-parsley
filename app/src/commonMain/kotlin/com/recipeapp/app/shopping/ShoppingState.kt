package com.recipeapp.app.shopping

import com.recipeapp.app.share.Sharer
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.shopping.ListEntry
import com.recipeapp.core.shopping.ShoppingView
import com.recipeapp.core.shopping.StoreCategory
import com.recipeapp.core.shopping.byRecipeView
import com.recipeapp.core.shopping.combinedView
import com.recipeapp.core.shopping.shoppingText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class ShoppingMode { COMBINED, BY_RECIPE }

private const val MODE_KEY = "shopping.view"

/** The shopping list screen. Writes go to [shopping]; [view] follows what is stored. */
class ShoppingState(
    private val shopping: ShoppingRepository,
    private val settings: RecipeRepository,
    private val sharer: Sharer,
    scope: CoroutineScope,
) {
    private val _mode = MutableStateFlow(
        ShoppingMode.entries.firstOrNull { it.name == settings.getSetting(MODE_KEY) } ?: ShoppingMode.COMBINED,
    )
    val mode: StateFlow<ShoppingMode> = _mode

    /** Null while loading. */
    val view: StateFlow<ShoppingView?> =
        combine(shopping.observeLines(), shopping.observeCategories(), _mode) { lines, overrides, mode ->
            when (mode) {
                ShoppingMode.COMBINED -> combinedView(lines, overrides)
                ShoppingMode.BY_RECIPE -> byRecipeView(lines, overrides)
            }
        }.stateIn(scope, SharingStarted.Eagerly, null)

    /** The entry whose details are open, by one of its lines, so it can be followed through changes. */
    private val opened = MutableStateFlow<String?>(null)

    /** The open entry as it is now; null when none is open or it has left the list. */
    val details: StateFlow<ListEntry?> =
        combine(view, opened) { view, id -> view?.entries()?.firstOrNull { entry -> entry.lines.any { it.id == id } } }
            .stateIn(scope, SharingStarted.Eagerly, null)

    private val _message = MutableStateFlow<String?>(null)
    /** One-line result of the last Send, or null. */
    val message: StateFlow<String?> = _message

    fun setMode(mode: ShoppingMode) {
        settings.putSetting(MODE_KEY, mode.name)
        _mode.value = mode
    }

    /** False when [text] is blank and nothing was added. */
    fun add(text: String): Boolean = shopping.addManual(text)

    fun toggle(entry: ListEntry) = shopping.setChecked(entry.ids(), !entry.lines.all { it.checked })
    fun remove(entry: ListEntry) {
        closeDetails()
        shopping.delete(entry.ids())
    }
    fun removeRecipe(additionId: String) = shopping.removeAddition(additionId)
    fun setCategory(entry: ListEntry, category: StoreCategory) = shopping.setCategory(entry.nameKey, category.name)
    fun clearDone() = shopping.clearDone()
    fun clearAll() = shopping.clearAll()

    fun openDetails(entry: ListEntry) { opened.value = entry.lines.first().id }
    fun closeDetails() { opened.value = null }

    /** Shares what is left to buy in the current view; null when that is nothing, or the sharer has nothing to say. */
    fun send(): String? {
        val text = view.value?.let(::shoppingText).orEmpty()
        if (text.isEmpty()) return null
        return sharer.shareText("Shopping list", text).also { _message.value = it }
    }

    private fun ListEntry.ids() = lines.map { it.id }
    private fun ShoppingView.entries() = sections.flatMap { it.entries } + done
}
