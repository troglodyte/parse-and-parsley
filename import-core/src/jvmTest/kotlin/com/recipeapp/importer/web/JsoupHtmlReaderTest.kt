package com.recipeapp.importer.web

import com.recipeapp.importer.corpusFile
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

class JsoupHtmlReaderTest {
    private fun read(name: String) =
        JsoupHtmlReader().read(corpusFile("web/$name").decodeToString(), "https://example.com/x")

    @Test
    fun foodwishesTourtiere() {
        val text = assertNotNull(read("foodwishes-2017-tourtiere.html").plainText)
        assertContains(text, "Ingredients for one 9-inch Tourtière:")
        assertContains(text, "1/8 teaspoon ground clove")
        assertFalse(text.contains("nightsmusic"))
        assertFalse(text.contains(".post-body {"))
    }

    @Test
    fun frenchCookingAcademyBourride() {
        val text = assertNotNull(read("french-cooking-academy-la-bourride.html").plainText)
        assertContains(text, "For the aioli")
        assertContains(text, "Method")
    }

    @Test
    fun plainTextLineStructure() {
        val html = """<html><head><title>T</title></head><body><article>
            <h1>Soup</h1><p>Intro text</p><h2>Ingredients</h2>
            <ul><li>1 cup <b>rice</b></li><li>salt</li></ul>
            <p>Line one<br>Line two</p><nav>skip</nav></article></body></html>"""
        val text = assertNotNull(JsoupHtmlReader().read(html, "https://example.com/x").plainText)
        assertEquals(
            listOf("# Soup", "Intro text", "# Ingredients", "1 cup rice", "salt", "Line one", "Line two"),
            text.lines(),
        )
    }

    @Test
    fun emptyHeadingsProduceNoLine() {
        val html = """<html><head><title>Soup Title</title></head><body><article>
            <h1></h1><h2>Ingredients</h2><ul><li>1 cup rice</li></ul><h3> </h3><ul><li>salt</li></ul>
            </article></body></html>"""
        val text = assertNotNull(JsoupHtmlReader().read(html, "https://example.com/x").plainText)
        assertEquals(listOf("# Ingredients", "1 cup rice", "salt"), text.lines())
    }
}
