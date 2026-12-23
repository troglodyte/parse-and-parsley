package com.recipeapp.app.library

import com.recipeapp.app.TestEnv
import com.recipeapp.core.model.LibraryFilter
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryStateTest {
    private val env = TestEnv()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val state = LibraryState(env.repo, scope)

    @AfterTest fun stop() = scope.cancel()

    /**
     * Waits until the list reaches [expected]. The state holder starts its first query when it is built, which can
     * run before the test inserts its rows (an empty list is a valid first emission), and the flow re-queries
     * asynchronously after each change, so the only deterministic check is "eventually equals", never "first value".
     */
    private fun titlesAre(vararg expected: String) = runBlocking {
        withTimeout(5_000) { state.recipes.first { it?.map { r -> r.title }?.sorted() == expected.sorted() } }
    }

    @Test fun queryNarrowsByTitleAndIngredient() {
        env.save("Pancakes", "flour"); env.save("Soup", "carrot")
        titlesAre("Pancakes", "Soup")
        state.setQuery("carrot"); titlesAre("Soup")
        state.setQuery("pan"); titlesAre("Pancakes")
    }

    @Test fun tagRatingCookedAndSourceChips() {
        val a = env.save("A", "x", kind = SourceKind.PDF); val b = env.save("B", "x")
        env.repo.setTags(a.id, listOf("dinner")); env.repo.setRating(a.id, 4); env.repo.addCooked(a.id, 1, null)
        titlesAre("A", "B")
        state.toggleTag("dinner"); titlesAre("A")
        state.toggleTag("Dinner"); titlesAre("A", "B")           // toggling is case-insensitive
        state.setMinRating(4); titlesAre("A")
        state.setMinRating(4); titlesAre("A", "B")               // same value clears
        state.setCooked(false); titlesAre("B")
        state.setCooked(false); titlesAre("A", "B")
        state.toggleSource(SourceKind.WEB); titlesAre("B")
        state.clearFilters(); titlesAre("A", "B")
        assertEquals(b.id, env.repo.get(b.id)!!.id)
    }

    @Test fun archivedViewAndTagList() {
        val a = env.save("A", "x"); env.save("B", "x")
        env.repo.setTags(a.id, listOf("Zed", "alpha"))
        env.repo.setArchived(a.id, true)
        titlesAre("B")
        state.setArchived(true); titlesAre("A")
        val tags = runBlocking { withTimeout(5_000) { state.availableTags.first { it.isNotEmpty() } } }
        assertEquals(listOf("alpha", "Zed"), tags)
        state.setArchived(false); titlesAre("B")
    }

    @Test fun gridIsTheDefaultAndTheListCanBeChosen() {
        assertEquals(LibraryLayout.GRID, state.layout.value)
        state.setLayout(LibraryLayout.LIST)
        assertEquals(LibraryLayout.LIST, state.layout.value)
    }

    @Test fun clearingFiltersKeepsTheSearchAndClearingAllDropsIt() {
        state.setQuery("soup"); state.setMinRating(3); state.setArchived(true)
        state.clearFilters()
        assertEquals(LibraryFilter(query = "soup"), state.filter.value)
        state.setArchived(true)
        state.clearAll()
        assertEquals(LibraryFilter(), state.filter.value)
    }
}
