package com.recipeapp.importer.extract

import com.recipeapp.importer.corpusFile
import com.recipeapp.importer.extract.CorpusExpectations.groups
import com.recipeapp.importer.extract.CorpusExpectations.normalise
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Page
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Word
import com.recipeapp.importer.pdf.PdfBoxReader
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LayoutRuleExtractorAtkTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("pdfEntries")
    fun matchesHandTranscription(entry: ManifestEntry) {
        val doc = PdfBoxReader().read(corpusFile(entry.source.removePrefix("sources/")))
        val (actual, leftovers) = assertNotNull(LayoutRuleExtractor().extractWithLeftovers(doc), "extractor returned null")
        val expected = CorpusExpectations.expectedDraft(entry)

        assertEquals(expected.title, actual.title, "title")
        assertEquals(expected.yield, actual.yield, "yield")
        assertEquals(expected.totalTime, actual.totalTime, "totalTime")
        assertEquals(groups(expected), groups(actual), "ingredients")
        assertEquals(expected.steps.map(::normalise), actual.steps.map(::normalise), "steps")
        assertEquals(emptyList(), leftovers, "every ATK line is explained")
    }

    @Test
    fun returnsNullWithoutColumns() {
        val words = listOf("Pasta", "Boil", "water.", "Add", "pasta.").mapIndexed { i, t ->
            Word(t, x = 72.0, x2 = 72.0 + 6 * t.length, y = 100.0 + 20 * i, y2 = 90.0 + 20 * i)
        }
        val doc = ImportDocument(
            kind = SourceKind.PDF, sourceUrl = null, title = null,
            pages = listOf(Page(0, 612.0, 792.0, words)),
            plainText = null, images = emptyList(), structuredData = emptyList(), needsOcr = false,
        )
        assertNull(LayoutRuleExtractor().extract(doc))
    }

    companion object {
        @JvmStatic
        fun pdfEntries(): List<ManifestEntry> = CorpusExpectations.entries(SourceKind.PDF)
    }
}
