package com.recipeapp.eval

import com.recipeapp.importer.model.RecipeDraft
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DraftFilesTest {
    private val corpusDir = File(requireNotNull(System.getProperty("corpus.dir")) { "corpus.dir not set" })
    private val corpus = Corpus(corpusDir)

    @BeforeTest
    fun needsPrivateCorpus() =
        assumeTrue(File(corpusDir, Corpus.MANIFEST).isFile, "corpus sources missing: see corpus/README.md")

    @Test
    fun exportsOneTextFilePerNonYoutubeSample() {
        val dir = Files.createTempDirectory("inputs").toFile()
        val files = DraftFiles.export(corpus, dir)
        assertEquals(DraftFiles.textEntries(corpus).map { "${it.id}.txt" }.sorted(), files.map { it.name }.sorted())
        assertTrue(files.none { it.name.startsWith("youtube") })
        assertTrue(files.all { it.readText().isNotBlank() })
    }

    @Test
    fun scoresPresentDraftsAndMissingOnesAsMissing() {
        val dir = Files.createTempDirectory("drafts").toFile()
        val entries = DraftFiles.textEntries(corpus)
        val present = entries.first()
        // The expected draft itself must score as a perfect match.
        val expected: RecipeDraft = corpus.expected(present)!!
        File(dir, "${present.id}.json").writeText(Json.encodeToString(RecipeDraft.serializer(), expected))

        val rows = DraftFiles.score(corpus, dir)
        assertEquals(entries.size, rows.size)
        val hit = rows.single { it.entry.id == present.id }.score!!
        assertEquals(hit.ingredientsExpected, hit.ingredientsMatched)
        assertEquals(hit.stepsExpected, hit.stepsMatched)
        val miss = rows.first { it.entry.id != present.id }
        assertNull(miss.draft)
        assertEquals(0, miss.score!!.ingredientsMatched)
        assertTrue("NO DRAFT" in DraftFiles.report(rows, "x"))
    }
}
