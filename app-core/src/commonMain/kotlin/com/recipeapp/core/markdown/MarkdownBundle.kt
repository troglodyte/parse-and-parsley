package com.recipeapp.core.markdown

import com.recipeapp.core.model.Recipe
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.write

/**
 * `<slug>.md` plus `images/<id>.<ext>`, as a folder or a zip. [images] keys are the paths used in the
 * Markdown (`images/x.jpg`). Reading accepts a zip that wraps everything in one top-level folder.
 */
class MarkdownBundle(val markdownName: String, val markdown: String, val images: Map<String, ByteArray>) {
    fun entries(): Map<String, ByteArray> = linkedMapOf(markdownName to markdown.encodeToByteArray()) + images

    fun toZip(): ByteArray = ZipFiles.pack(entries())

    fun writeToFolder(dir: Path) {
        SystemFileSystem.createDirectories(dir)
        for ((name, bytes) in entries()) {
            val target = Path(dir, name)
            target.parent?.let { SystemFileSystem.createDirectories(it) }
            SystemFileSystem.sink(target).buffered().use { it.write(bytes) }
        }
    }

    fun import(): ImportedMarkdown = MarkdownCodec.import(markdown, images)

    companion object {
        /** The image is included only when the recipe has one and [heroBytes] is given. */
        fun of(recipe: Recipe, heroBytes: ByteArray?): MarkdownBundle {
            val path = MarkdownCodec.imagePath(recipe)
            val withImage = path != null && heroBytes != null
            return MarkdownBundle(
                markdownName = slug(recipe.title) + ".md",
                markdown = MarkdownCodec.export(recipe, withImage),
                images = if (withImage) mapOf(path!! to heroBytes!!) else emptyMap(),
            )
        }

        fun fromZip(bytes: ByteArray): MarkdownBundle = fromEntries(ZipFiles.unpack(bytes))

        fun fromFolder(dir: Path): MarkdownBundle {
            val entries = LinkedHashMap<String, ByteArray>()
            fun walk(path: Path, prefix: String) {
                for (child in SystemFileSystem.list(path)) {
                    val name = prefix + child.name
                    if (SystemFileSystem.metadataOrNull(child)?.isDirectory == true) {
                        walk(child, "$name/")
                    } else {
                        entries[name] = SystemFileSystem.source(child).buffered().use { it.readByteArray() }
                    }
                }
            }
            walk(dir, "")
            return fromEntries(entries)
        }

        /** Picks the shallowest `.md` file; images are those under `images/` beside it. */
        fun fromEntries(entries: Map<String, ByteArray>): MarkdownBundle {
            val visible = entries.filterKeys { k -> k.split('/').none { it.startsWith(".") || it == "__MACOSX" } }
            val mdPath = visible.keys.filter { it.endsWith(".md", ignoreCase = true) }.minByOrNull { it.count { c -> c == '/' } }
                ?: throw IllegalArgumentException("no .md file in bundle")
            val dir = mdPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val images = visible.filterKeys { it.startsWith(dir + "images/") }.mapKeys { it.key.removePrefix(dir) }
            return MarkdownBundle(mdPath.removePrefix(dir), visible.getValue(mdPath).decodeToString(), images)
        }

        fun slug(title: String): String =
            title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(60).trim('-').ifEmpty { "recipe" }
    }
}
