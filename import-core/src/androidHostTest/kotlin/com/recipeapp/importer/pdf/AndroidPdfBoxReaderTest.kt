package com.recipeapp.importer.pdf

import androidx.test.core.app.ApplicationProvider
import com.recipeapp.importer.extract.LayoutRuleExtractor
import com.recipeapp.importer.extract.SingleColumnExpectations
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Runs every ATK corpus PDF through the Android reader and the layout extractor, with the same assertions as the
 * JVM `LayoutRuleExtractorAtkTest` (which checks the PDFBox 3 reader against the same hand transcriptions), so the
 * two readers are held to one draft. Word coordinates may differ between PDFBox 2 and 3; the draft must not.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidPdfBoxReaderTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val corpusDir = File(checkNotNull(System.getProperty("corpus.dir")))
    private val reader = AndroidPdfBoxReader(ApplicationProvider.getApplicationContext())

    private fun norm(s: String) = s.replace('\u00A0', ' ').trim().replace(Regex("\\s+"), " ")
    private fun groups(d: RecipeDraft) = d.ingredientGroups.map { g -> g.name to g.items.map { norm(it.raw) } }

    /** A file of the private corpus; skips the test when it is not there. */
    private fun privateFile(path: String): File = File(corpusDir, path).also {
        assumeTrue("corpus sources missing: see corpus/README.md", it.isFile)
    }

    private fun pdfEntries(): List<JsonObject> =
        (json.parseToJsonElement(privateFile("sources/manifest.json").readText()) as JsonArray)
            .map { it.jsonObject }
            .filter { it["kind"]!!.jsonPrimitive.content == SourceKind.PDF.name && it["expected"]?.jsonPrimitive?.content != null }

    @Test
    fun everyAtkPdfMatchesHandTranscription() {
        val entries = pdfEntries()
        assertTrue(entries.size >= 5, "expected the ATK PDFs in the manifest, got ${entries.size}")
        for (entry in entries) {
            val id = entry["id"]!!.jsonPrimitive.content
            val source = privateFile(entry["source"]!!.jsonPrimitive.content)
            val doc = reader.read(source.readBytes())
            assertEquals(SourceKind.PDF, doc.kind, id)
            val (actual, leftovers) = assertNotNull(LayoutRuleExtractor().extractWithLeftovers(doc), "$id: extractor returned null")
            val expected: RecipeDraft = json.decodeFromString(File(corpusDir, entry["expected"]!!.jsonPrimitive.content).readText())
            assertEquals(expected.title, actual.title, "$id title")
            assertEquals(expected.yield, actual.yield, "$id yield")
            assertEquals(expected.totalTime, actual.totalTime, "$id totalTime")
            assertEquals(groups(expected), groups(actual), "$id ingredients")
            assertEquals(expected.steps.map(::norm), actual.steps.map(::norm), "$id steps")
            assertEquals(emptyList(), leftovers, "$id: every ATK line is explained")
        }
    }

    @Test
    fun wordsAreWellFormedAndPagesKept() {
        val doc = reader.read(privateFile("sources/atk/French_Onion_White_Bean_Bake.pdf").readBytes())
        assertEquals(listOf(0, 1), doc.pages.map { it.index })
        for (w in doc.pages.flatMap { it.words }) {
            assertTrue(w.text.none { it.isWhitespace() } && w.x2 > w.x && w.y2 <= w.y, "bad word $w")
        }
    }

    @Test
    fun extractsEmbeddedPhoto() {
        val doc = reader.read(privateFile("sources/atk/Sausage_and_White_Bean_Soup_1.pdf").readBytes())
        assertEquals(1, doc.images.size)
        assertTrue(doc.images[0].bytes!!.isNotEmpty())
    }

    /** The committed browser printouts: the same expectations as the desktop reader's `SingleColumnPdfTest`. */
    @Test
    fun singleColumnPrintoutsAreRead() {
        fun read(name: String) = reader.read(File(corpusDir, "pdf/$name.pdf").readBytes())
        SingleColumnExpectations.lemonBarleySoup(read("lemon-barley-soup"))
        SingleColumnExpectations.appleOatBars(read("apple-oat-bars"))
        SingleColumnExpectations.skilletGreens(read("skillet-greens"))
        SingleColumnExpectations.beanAndSquashStew(read("bean-and-squash-stew"))
    }
}
