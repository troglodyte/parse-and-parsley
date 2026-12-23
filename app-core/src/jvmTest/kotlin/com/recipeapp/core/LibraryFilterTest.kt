package com.recipeapp.core

import com.recipeapp.core.model.LibraryFilter
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryFilterTest {
    private val env = Env()
    private val repo = env.repo

    private fun add(title: String, ings: List<String> = listOf("salt"), kind: SourceKind = SourceKind.WEB): String {
        env.clock.advance()
        return repo.saveNew(draft(title, ings), kind).id
    }

    private fun titles(f: LibraryFilter) = runBlocking { repo.observeLibrary(f).first() }.map { it.title }.sorted()

    @Test
    fun `search matches title, ingredient and tag`() {
        add("Lemon tart", listOf("2 lemons"))
        val soup = add("Soup", listOf("1 leek"))
        add("Toast", listOf("bread"))
        repo.setTags(soup, listOf("winter"))
        assertEquals(listOf("Lemon tart"), titles(LibraryFilter(query = "lemon")))
        assertEquals(listOf("Soup"), titles(LibraryFilter(query = "LEEK")))
        assertEquals(listOf("Soup"), titles(LibraryFilter(query = "wint")))
        assertEquals(listOf("Lemon tart"), titles(LibraryFilter(query = "tart lemons")))
        assertEquals(3, titles(LibraryFilter(query = "")).size)
    }

    @Test
    fun `tag filter requires every tag`() {
        val a = add("A"); val b = add("B"); add("C")
        repo.setTags(a, listOf("quick", "dinner"))
        repo.setTags(b, listOf("quick"))
        assertEquals(listOf("A", "B"), titles(LibraryFilter(tags = setOf("quick"))))
        assertEquals(listOf("A"), titles(LibraryFilter(tags = setOf("Quick", "dinner"))))
    }

    @Test
    fun `min rating filter`() {
        val a = add("A"); val b = add("B"); add("C")
        repo.setRating(a, 5); repo.setRating(b, 3)
        assertEquals(listOf("A"), titles(LibraryFilter(minRating = 4)))
        assertEquals(listOf("A", "B"), titles(LibraryFilter(minRating = 3)))
    }

    @Test
    fun `cooked and not cooked filter`() {
        val a = add("A"); add("B")
        repo.addCooked(a, 10, null)
        assertEquals(listOf("A"), titles(LibraryFilter(cooked = true)))
        assertEquals(listOf("B"), titles(LibraryFilter(cooked = false)))
        assertEquals(listOf("A", "B"), titles(LibraryFilter(cooked = null)))
    }

    @Test
    fun `archived recipes show only when asked`() {
        val a = add("A"); add("B")
        repo.setArchived(a, true)
        assertEquals(listOf("B"), titles(LibraryFilter()))
        assertEquals(listOf("A"), titles(LibraryFilter(archived = true)))
    }

    @Test
    fun `source kind filter`() {
        add("W", kind = SourceKind.WEB); add("P", kind = SourceKind.PDF); add("Y", kind = SourceKind.YOUTUBE)
        assertEquals(listOf("P", "Y"), titles(LibraryFilter(sourceKinds = setOf(SourceKind.PDF, SourceKind.YOUTUBE))))
    }

    @Test
    fun `summary carries cooked count and last cooked`() {
        val a = add("A")
        repo.addCooked(a, 10, null); repo.addCooked(a, 30, null)
        val s = runBlocking { repo.observeLibrary(LibraryFilter()).first() }.single()
        assertEquals(2, s.cookedCount)
        assertEquals(30L, s.lastCookedAt)
    }

    @Test
    fun `summary carries the saved total time`() {
        add("A")
        assertEquals("30 min", runBlocking { repo.observeLibrary(LibraryFilter()).first() }.single().totalTime)
    }

    @Test
    fun `library flow re-emits after a write to a related table`() = runBlocking {
        val a = add("A")
        val seen = mutableListOf<Int>()
        val job = launch { repo.observeLibrary(LibraryFilter()).collect { seen += it.single().cookedCount } }
        withTimeout(5_000) { while (seen.isEmpty()) kotlinx.coroutines.delay(10) }
        repo.addCooked(a, 1, null)
        withTimeout(5_000) { while (seen.last() != 1) kotlinx.coroutines.delay(10) }
        job.cancel()
    }
}
