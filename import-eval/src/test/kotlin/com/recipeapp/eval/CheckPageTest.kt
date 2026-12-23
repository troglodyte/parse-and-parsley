package com.recipeapp.eval

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CheckPageTest {
    private fun expectedJson(title: String, step: String = "Boil.") = """{
 "title": "$title", "yield": "Serves 4", "totalTime": "30 minutes", "description": null,
 "ingredientGroups": [{"name": "For the aioli", "items": [{"raw": "1 cup flour", "quantity": null, "unit": null, "name": null, "preparation": null}]}],
 "steps": ["$step"], "notes": [], "sourceUrl": null, "heroImage": null, "provenance": "TEXT_RULES"}"""

    private fun corpus(): Corpus {
        val dir = Files.createTempDirectory("check-page").toFile()
        File(dir, "expected").mkdirs()
        File(dir, "sources/atk").mkdirs()
        File(dir, "sources/web").mkdirs()
        PDDocument().use { d -> d.addPage(PDPage()); d.save(File(dir, "sources/atk/a.pdf")) }
        File(dir, "sources/web/w.html").writeText("<html><body><h1>Soup</h1><p>Boil it.</p></body></html>")
        File(dir, "expected/atk-a.json").writeText(expectedJson("Atk Soup"))
        File(dir, "expected/web-french-cooking-academy-la-bourride.json").writeText(expectedJson("Evil <script>alert(1)</script>", "Step <script>x</script>"))
        File(dir, Corpus.MANIFEST).writeText("""[
 {"id":"atk-a","source":"sources/atk/a.pdf","kind":"PDF","expected":"expected/atk-a.json","verifiedByUser":true},
 {"id":"web-french-cooking-academy-la-bourride","source":"sources/web/w.html","kind":"WEB","expected":"expected/web-french-cooking-academy-la-bourride.json","verifiedByUser":false,"knownRuleGap":"bouquet-garni-heading","reviewNotes":["Odd <b>capitals</b>."]},
 {"id":"youtube-x","source":"sources/youtube/x.json","kind":"YOUTUBE","expected":null,"verifiedByUser":false}
]""")
        return Corpus(dir)
    }

    private val html: String by lazy { val c = corpus(); CheckPage.render(CheckPage.load(c), CheckPage.skippedCount(c)) }

    @Test fun containsSampleIdsAndOmitsYoutube() {
        assertTrue("id=\"atk-a\"" in html)
        assertTrue("id=\"web-french-cooking-academy-la-bourride\"" in html)
        assertFalse("youtube-x" in html)
        assertTrue("YouTube samples appear once their cloud drafts exist" in html)
    }

    @Test fun escapesThirdPartyText() {
        assertFalse("<script>alert(1)" in html)
        assertFalse("<script>x</script>" in html)
        assertTrue("Evil &lt;script&gt;alert(1)&lt;/script&gt;" in html)
        assertTrue("Odd &lt;b&gt;capitals" in html)
    }

    @Test fun pdfSampleEmbedsPngDataUri() {
        assertTrue("src=\"data:image/png;base64," in html)
    }

    @Test fun showsRuleGapBoxOnlyWhereNeeded() {
        assertTrue("Please look at:" in html)
        assertTrue("bouquet-garni-heading" in html)
        assertTrue(html.split("Please look at:").size == 2)
    }

    @Test fun verifiedSamplesStartTicked() {
        assertTrue("data-id=\"atk-a\" checked" in html)
        assertFalse("data-id=\"web-french-cooking-academy-la-bourride\" checked" in html)
        assertTrue("<strong id=\"count\">1</strong> of 2 verified" in html)
    }
}
