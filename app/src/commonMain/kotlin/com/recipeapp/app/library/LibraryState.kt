package com.recipeapp.app.library

import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.model.LibraryFilter
import com.recipeapp.core.model.RecipeSummary
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class LibraryLayout { LIST, GRID }

/**
 * State-holder convention: a plain class built with its dependencies and a [CoroutineScope], exposing
 * [StateFlow]s and plain methods. No Compose or lifecycle types, so JVM tests drive it directly.
 * The app creates it with `remember(graph)`, so that it outlives the Library screen.
 */
class LibraryState(repo: RecipeRepository, scope: CoroutineScope) {
    private val _filter = MutableStateFlow(LibraryFilter())
    val filter: StateFlow<LibraryFilter> = _filter

    private val _layout = MutableStateFlow(LibraryLayout.GRID)
    val layout: StateFlow<LibraryLayout> = _layout

    /** Null until the first query returns. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val recipes: StateFlow<List<RecipeSummary>?> =
        _filter.flatMapLatest { repo.observeLibrary(it) }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Every tag used in the active (or archived) library, for the tag chips; a selected tag always stays listed. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val availableTags: StateFlow<List<String>> =
        _filter.map { it.archived }.flatMapLatest { archived ->
            repo.observeLibrary(LibraryFilter(archived = archived)).map { list ->
                list.flatMap { it.tags }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
            }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Whether any recipe is archived; null until the first query returns. */
    val hasArchived: StateFlow<Boolean?> =
        repo.observeLibrary(LibraryFilter(archived = true)).map { it.isNotEmpty() }.stateIn(scope, SharingStarted.Eagerly, null)

    fun setQuery(query: String) = update { copy(query = query) }
    fun toggleTag(tag: String) = update {
        copy(tags = if (tags.any { it.equals(tag, true) }) tags.filterNot { it.equals(tag, true) }.toSet() else tags + tag)
    }
    fun setMinRating(stars: Int) = update { copy(minRating = if (stars == minRating) 0 else stars) }
    /** true = cooked, false = never cooked; choosing the current value again clears it. */
    fun setCooked(cooked: Boolean?) = update { copy(cooked = if (cooked == this.cooked) null else cooked) }
    fun setArchived(archived: Boolean) = update { copy(archived = archived, tags = emptySet()) }
    fun toggleSource(kind: SourceKind) = update { copy(sourceKinds = if (kind in sourceKinds) sourceKinds - kind else sourceKinds + kind) }
    /** Back to the whole active library; the search stays. */
    fun clearFilters() = update { LibraryFilter(query = query) }
    /** Drops the search too. */
    fun clearAll() = update { LibraryFilter() }
    fun setLayout(layout: LibraryLayout) { _layout.value = layout }

    private fun update(f: LibraryFilter.() -> LibraryFilter) { _filter.value = _filter.value.f() }
}
