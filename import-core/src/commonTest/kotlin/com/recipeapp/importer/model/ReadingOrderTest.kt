package com.recipeapp.importer.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingOrderTest {
    private fun w(t: String, x: Double, y: Double) = Word(t, x, x + 10, y, y + 10)

    @Test fun joinsWordsIntoLinesByYToleranceAndSortsByX() {
        val page1 = Page(0, 600.0, 800.0, listOf(w("world", 50.0, 101.0), w("Hello", 10.0, 100.0), w("Next", 10.0, 120.0)))
        val page2 = Page(1, 600.0, 800.0, listOf(w("Two", 10.0, 10.0)))
        val doc = ImportDocument(SourceKind.PDF, null, null, listOf(page2, page1), null, emptyList(), emptyList(), false)
        assertEquals("Hello world\nNext\nTwo", doc.readingOrderText())
    }
}
