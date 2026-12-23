package com.recipeapp.core.markdown

import com.recipeapp.core.model.Recipe
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.SourceKind
import kotlinx.io.files.Path
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MarkdownBundleTest {
    private val recipe: Recipe = recipeOf(com.recipeapp.core.draft()).copy(title = "Pancakes & Syrup!", heroImage = "r1/h.jpg")
    private val bytes = pngHeader(8, 8)

    @Test fun `bundle names`() {
        val b = MarkdownBundle.of(recipe, bytes)
        assertEquals("pancakes-syrup.md", b.markdownName)
        assertEquals(setOf("images/r1.jpg"), b.images.keys)
        assertTrue(MarkdownBundle.of(recipe, null).images.isEmpty())
    }

    @Test fun `zip round trip keeps recipe and image`() {
        val back = MarkdownBundle.fromZip(MarkdownBundle.of(recipe, bytes).toZip())
        val imported = back.import()
        assertContentEquals(bytes, imported.draft.heroImage?.bytes)
        assertEquals("Pancakes & Syrup!", imported.draft.title)
    }

    @Test fun `folder round trip`() {
        val dir = Files.createTempDirectory("bundle").resolve("out")
        MarkdownBundle.of(recipe, bytes).writeToFolder(Path(dir.toString()))
        assertTrue(Files.exists(dir.resolve("pancakes-syrup.md")) && Files.exists(dir.resolve("images/r1.jpg")))
        val imported = MarkdownBundle.fromFolder(Path(dir.toString())).import()
        assertContentEquals(bytes, imported.draft.heroImage?.bytes)
        assertEquals(Provenance.MARKDOWN, imported.draft.provenance)
        assertEquals(canonical(recipe), canonical(imported.toRecipe("r1", SourceKind.WEB, 1_000) { "x" }.copy(heroImage = null)))
    }

    @Test fun `zip wrapped in a top-level folder and junk entries`() {
        val b = MarkdownBundle.of(recipe, bytes)
        val wrapped = b.entries().mapKeys { "wrap/${it.key}" } + mapOf("__MACOSX/wrap/._x.md" to byteArrayOf(0), "wrap/.DS_Store" to byteArrayOf(0))
        val back = MarkdownBundle.fromEntries(wrapped)
        assertEquals(b.markdownName, back.markdownName)
        assertEquals(setOf("images/r1.jpg"), back.images.keys)
    }

    @Test fun `zip without markdown fails and unsafe names are rejected`() {
        assertFailsWith<IllegalArgumentException> { MarkdownBundle.fromEntries(mapOf("a.txt" to bytes)) }
        val evil = java.io.ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { it.putNextEntry(ZipEntry("../evil.md")); it.write(1); it.closeEntry() }
        }.toByteArray()
        assertFailsWith<IllegalArgumentException> { ZipFiles.unpack(evil) }
    }
}
